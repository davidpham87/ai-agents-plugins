#!/usr/bin/env bb
(ns vibe-run
  "Research and bounded code-execution runner for Mistral Vibe (`vibe -p`)."
  (:require [babashka.fs :as fs]
            [babashka.process :as proc]
            [cheshire.core :as json]
            [clojure.string :as str]
            [clojure.tools.cli :as cli]))

(def modes
  {"read"       {:tools        ["read_file"]
                 :auto-approve false
                 :thinking     nil
                 :max-turns    6
                 :time-limit   120}
   "audit"      {:tools        ["read_file"]
                 :auto-approve false
                 :thinking     "high"
                 :max-turns    6
                 :time-limit   180}
   "search"     {:tools        ["read_file" "bash"]
                 :auto-approve true
                 :thinking     nil
                 :max-turns    8
                 :time-limit   150}
   "web"        {:tools        ["read_file" "web_search" "web_fetch"]
                 :auto-approve false
                 :thinking     nil
                 :max-turns    8
                 :time-limit   180}
   "web-search" {:tools        ["web_search" "web_fetch"]
                 :auto-approve false
                 :thinking     nil
                 :max-turns    6
                 :time-limit   150}
   "edit"       {:tools        ["read_file" "edit" "write_file"]
                 :auto-approve true
                 :thinking     "high"
                 :max-turns    8
                 :time-limit   180}
   "code"       {:tools        ["read_file" "edit" "write_file" "bash"]
                 :auto-approve true
                 :thinking     "high"
                 :max-turns    12
                 :time-limit   300}})

(def read-only-modes #{"read" "audit" "search" "web" "web-search"})
(def write-modes #{"edit" "code"})
(def output-formats #{"text" "json" "streaming"})

(def cli-options
  [["-m" "--mode MODE" "Mode: read, audit, search, web, web-search, edit, code"
    :default "read"]
   ["-p" "--prompt TEXT" "Scoped research or coding prompt text"]
   ["-f" "--prompt-file PATH" "Read prompt text from file"]
   ["-F" "--owned-files FILES" "Comma-separated files Vibe may modify"]
   ["-w" "--workdir DIR" "Working directory for Vibe (--workdir)"]
   ["-M" "--model ALIAS" "Model alias override (e.g. mistral-5-flash)"]
   ["-t" "--thinking LEVEL" "Thinking level override (low, medium, high, max)"]
   [nil "--max-turns N" "Max assistant turns"
    :parse-fn parse-long]
   [nil "--time-limit SEC" "Time limit in seconds"
    :parse-fn parse-long]
   [nil "--max-tokens N" "Max cumulative prompt + completion tokens"
    :parse-fn parse-long]
   [nil "--max-price USD" "Max cumulative cost in USD"
    :parse-fn parse-double]
   ["-o" "--output FMT" "Output format: text, json, streaming"
    :default "text"]
   [nil "--system-prompt-file PATH" "Custom system prompt file"]
   [nil "--output-dir DIR" "Write export.json and session journal to DIR"]
   [nil "--dry-run" "Print resolved command as JSON without invoking vibe"]
   ["-h" "--help" "Show usage and exit"]])

(defn- env-error
  "Return an error map if Vibe recursion or missing binary blocks execution."
  [{:keys [vibe-session vibe-bin]}]
  (cond
    (not (str/blank? vibe-session))
    {:code 2 :msg "Refusing to recurse: VIBE_SESSION is already set."}
    (str/blank? vibe-bin)
    {:code 127
     :msg  "Mistral Vibe CLI (`vibe`) is not installed or not on PATH."}
    :else nil))

(defn check-env
  "Inspect current environment for `VIBE_SESSION` and `vibe` executable."
  []
  (env-error {:vibe-session (System/getenv "VIBE_SESSION")
              :vibe-bin     (some-> (fs/which "vibe") str)}))

(defn validate-opts
  "Validate parsed CLI options, returning a vector of error strings."
  [opts]
  (let [has-prompt? (or (not (str/blank? (:prompt opts)))
                        (not (str/blank? (:prompt-file opts))))]
    (cond-> []
      (not (contains? modes (:mode opts)))
      (conj (str "Unknown --mode: " (:mode opts)))
      (not (contains? output-formats (:output opts)))
      (conj (str "Unknown --output: " (:output opts)))
      (not has-prompt?)
      (conj "Provide --prompt TEXT or --prompt-file PATH (or pipe via stdin).")
      (and (:prompt opts) (:prompt-file opts))
      (conj "Pass only one of --prompt or --prompt-file, not both.")
      (some-> (:max-turns opts) (<= 0))
      (conj "--max-turns must be a positive integer.")
      (some-> (:time-limit opts) (<= 0))
      (conj "--time-limit must be a positive integer."))))

(defn- tool-flags
  "Expand enabled tool names into repeated `--enabled-tools` CLI flags."
  [tools]
  (mapcat (fn [tool] ["--enabled-tools" tool]) tools))

(defn- opt-flag
  "Return `[flag val]` when `val` is non-nil and non-blank."
  [flag val]
  (when (and (some? val) (not (str/blank? (str val))))
    [flag (str val)]))

(defn- optional-flags
  "Collect optional CLI flags derived from mode defaults and user overrides."
  [spec opts]
  (concat
   (when (:auto-approve spec) ["--auto-approve"])
   (opt-flag "--thinking" (or (:thinking opts) (:thinking spec)))
   (opt-flag "--model" (:model opts))
   ["--max-turns" (str (or (:max-turns opts) (:max-turns spec)))
    "--time-limit" (str (or (:time-limit opts) (:time-limit spec)))]
   (opt-flag "--max-tokens" (:max-tokens opts))
   (opt-flag "--max-price" (:max-price opts))
   (opt-flag "--workdir" (:workdir opts))
   (opt-flag "--system-prompt-file" (:system-prompt-file opts))
   (opt-flag "--output-dir" (:output-dir opts))))

(defn build-argv
  "Build the scoped `vibe` argv vector from validated options."
  [opts]
  (let [spec       (get modes (:mode opts))
        prompt-arg (if (:prompt-file opts)
                     ["--prompt-file" (:prompt-file opts)]
                     ["-p" (:prompt opts)])]
    (vec
     (concat ["vibe" "--trust" "--output" (:output opts)]
             (tool-flags (:tools spec))
             (optional-flags spec opts)
             prompt-arg))))

(defn- read-stdin-if-piped
  "Read stdin when neither prompt flag was passed and input is available."
  [opts]
  (if (or (:prompt opts) (:prompt-file opts) (System/console))
    opts
    (let [text (slurp *in*)]
      (if (str/blank? text) opts (assoc opts :prompt text)))))

(def ^:private search-guard-prefix
  "[Read-only research: do not edit, create, or delete files.]\n")

(defn- owned-files-prefix
  "Format the blast-radius header for write modes when `--owned-files` is set."
  [owned-files]
  (when-not (str/blank? owned-files)
    (str "[Owned files only: " owned-files
         ". Do not modify other files or run git commit.]\n")))

(defn with-mode-guard
  "Prefix inline prompts with read-only or owned-file scope reminders."
  [opts]
  (let [mode (:mode opts)]
    (cond
      (not (:prompt opts)) opts
      (= "search" mode)
      (update opts :prompt #(str search-guard-prefix %))
      (contains? write-modes mode)
      (if-let [hdr (owned-files-prefix (:owned-files opts))]
        (update opts :prompt #(str hdr %))
        opts)
      :else opts)))

(defn- with-temp-prompt-file
  "Execute `f` with a temp prompt file when long prompts exceed 8,000 chars."
  [opts f]
  (if (and (:prompt opts) (> (count (:prompt opts)) 8000))
    (let [tmp (fs/create-temp-file {:prefix "mistral-vibe-" :suffix ".txt"})]
      (try
        (spit (str tmp) (:prompt opts))
        (f (-> opts (dissoc :prompt) (assoc :prompt-file (str tmp))))
        (finally
          (fs/delete-if-exists tmp))))
    (f opts)))

(defn- print-help
  "Print CLI usage summary."
  [summary]
  (println "Usage: bb --config /dev/null vibe_run.clj [OPTIONS]")
  (println)
  (println summary)
  (println)
  (println "Modes: read (default), audit, search, web, web-search, edit, code"))

(defn- exec-argv
  "Run the constructed `vibe` command and propagate its exit code."
  [argv]
  (let [res (apply proc/shell {:continue true :in :inherit} argv)]
    (when-not (zero? (:exit res))
      (binding [*out* *err*]
        (println (str "[mistral-vibe] vibe exited with code " (:exit res)))))
    (:exit res)))

(defn- dispatch-run
  "Run dry-run print or live `vibe` execution after env checks."
  [opts]
  (let [guarded (with-mode-guard opts)]
    (if (:dry-run guarded)
      (do
        (println (json/generate-string {:argv (build-argv guarded)}
                                       {:pretty true}))
        0)
      (if-let [{:keys [code msg]} (check-env)]
        (do
          (binding [*out* *err*] (println (str "[mistral-vibe] " msg)))
          code)
        (with-temp-prompt-file guarded #(exec-argv (build-argv %)))))))

(defn -main
  "Parse arguments, validate options, and invoke Mistral Vibe CLI."
  [& args]
  (let [{:keys [options errors summary]} (cli/parse-opts args cli-options)]
    (cond
      (:help options) (do (print-help summary) 0)
      (seq errors) (do (binding [*out* *err*]
                         (run! println errors)) 2)
      :else (let [opts (read-stdin-if-piped options)
                  errs (validate-opts opts)]
              (if (seq errs)
                (do (binding [*out* *err*] (run! println errs)) 2)
                (dispatch-run opts))))))

(when (= *file* (System/getProperty "babashka.file"))
  (System/exit (apply -main *command-line-args*)))
