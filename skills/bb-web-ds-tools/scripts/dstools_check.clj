(ns dstools-check
  "Health-check script for davidpham87/bb-web-ds-tools agent tooling."
  (:require [babashka.fs :as fs]
            [babashka.process :as proc]
            [clojure.string :as str]))

(defn- env-path
  "Resolves a path from an env var or default under HOME."
  [var-name default-rel]
  (or (System/getenv var-name)
      (str (fs/path (System/getenv "HOME") default-rel))))

(defn- check-result
  "Builds a uniform check outcome map."
  [label ok? detail]
  {:check/label label
   :check/ok?   (boolean ok?)
   :check/detail detail})

(defn- check-path
  "Verifies that a required filesystem path exists."
  [label path]
  (check-result label (fs/exists? path) path))

(defn- check-cmd
  "Runs a command map and verifies exit code 0 and optional substring."
  [label cmd {:keys [in expect]}]
  (let [opts (cond-> {:out :string :err :string :continue true}
               in (assoc :in in))
        res  (apply proc/sh opts cmd)
        out  (str/trim (str (:out res)))
        err  (str/trim (str (:err res)))
        hit? (or (nil? expect) (str/includes? out expect))
        ok?  (and (zero? (:exit res)) hit?)]
    (check-result label ok? (if ok? out (or (not-empty err) out)))))

(defn- core-checks
  "Checks local install paths and zero-dep datasets CLI fast path."
  [ds-home ds-cfg wrapper]
  [(check-path "repo-home" ds-home)
   (check-path "minimal-config" ds-cfg)
   (check-path "dstools-wrapper" wrapper)
   (check-cmd "data-convert-fast-path"
              [wrapper "data" "convert" "-f" "json" "-t" "edn" "-s" "columnar"]
              {:in "[{\"a\":1,\"b\":2},{\"a\":3,\"b\":4}]"
               :expect ":a [1 3]"})])

(defn- full-checks
  "Checks Maven-backed SQL and Malli CLI subcommands."
  [wrapper]
  [(check-cmd "sql-convert"
              [wrapper "sql" "convert"]
              {:in "{:select [:*] :from [:users]}"
               :expect "SELECT * FROM users"})
   (check-cmd "schema-infer"
              [wrapper "schema" "infer"]
              {:in "[{:a 1 :b \"x\"} {:a 2 :b \"y\"}]"
               :expect ":map"})])

(defn- print-report
  "Prints check results and returns true when all passed."
  [results]
  (doseq [{:check/keys [label ok? detail]} results]
    (let [tag (if ok? "PASS" "FAIL")]
      (println (str "[" tag "] " label " -> " detail))))
  (every? :check/ok? results))

(defn -main
  [& args]
  (let [full?   (some #{"--full"} args)
        ds-home (env-path "DSTOOLS_HOME" ".local/share/bb-web-ds-tools")
        ds-cfg  (env-path "DSTOOLS_CFG" ".local/share/bb-web-ds-tools.bb.edn")
        wrapper (env-path "DSTOOLS_BIN" ".local/bin/dstools")
        results (cond-> (core-checks ds-home ds-cfg wrapper)
                  full? (into (full-checks wrapper)))]
    (when-not (print-report results)
      (System/exit 1))))

(when (= *file* (System/getProperty "babashka.file"))
  (apply -main *command-line-args*))
