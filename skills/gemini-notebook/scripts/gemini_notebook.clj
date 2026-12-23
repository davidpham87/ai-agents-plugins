#!/usr/bin/env bb
(ns gemini-notebook
  "Babashka CLI & pure client for the Gemini Notebook remote MCP server."
  (:require [babashka.classpath :as cp]
            [babashka.fs :as fs]
            [babashka.http-client :as http]
            [babashka.process :as proc]
            [cheshire.core :as json]
            [clojure.string :as str])
  (:import [java.util Base64]))

(def mcp-url "https://notebook.googleapis.com/mcp")
(def protocol-version "2026-07-28")
(def max-upload-bytes (* 4 1024 1024))
(def oauth-scopes
  (str "https://www.googleapis.com/auth/cloud-platform,"
       "https://www.googleapis.com/auth/notebook"))

(def mime-by-ext
  {"pdf"  "application/pdf"
   "md"   "text/markdown"
   "txt"  "text/plain"
   "html" "text/html"
   "htm"  "text/html"
   "csv"  "text/csv"
   "json" "application/json"
   "png"  "image/png"
   "jpg"  "image/jpeg"
   "jpeg" "image/jpeg"
   "webp" "image/webp"
   "mp3"  "audio/mpeg"
   "wav"  "audio/wav"
   "docx" (str "application/vnd.openxmlformats-officedocument"
               ".wordprocessingml.document")})

(def bool-flags #{"--dry-run" "--raw" "--include-token" "--help"})

(defn normalize-notebook-name
  "Ensures notebook resource name starts with 'notebooks/'."
  [nb-id]
  (let [s (str/trim (str nb-id))]
    (if (str/starts-with? s "notebooks/")
      s
      (str "notebooks/" s))))

(defn guess-mime
  "Infers MIME type from file extension, defaulting to octet-stream."
  [path]
  (let [ext (some-> path fs/extension str/lower-case)]
    (get mime-by-ext ext "application/octet-stream")))

(defn- flag->kw [flag]
  (-> flag (subs 2) keyword))

(defn- step-cli [tokens pos opts]
  (let [tok (first tokens)]
    (cond
      (bool-flags tok)
      [(subvec tokens 1) pos (assoc opts (flag->kw tok) true)]

      (and (str/starts-with? tok "--") (> (count tokens) 1))
      [(subvec tokens 2) pos (assoc opts (flag->kw tok) (second tokens))]

      :else
      [(subvec tokens 1) (conj pos tok) opts])))

(defn parse-cli-args
  "Purely parses argv into {:cmd :args :opts} map."
  [argv]
  (loop [tokens (vec argv)
         pos    []
         opts   {}]
    (if (seq tokens)
      (let [[t p o] (step-cli tokens pos opts)]
        (recur t p o))
      {:cmd  (some-> (first pos) keyword)
       :args (vec (rest pos))
       :opts opts})))

(defn build-headers
  "Builds MCP Streamable HTTP headers for a JSON-RPC call."
  [{:keys [token project rpc-method tool-name]}]
  (cond-> {"Authorization"        (str "Bearer " token)
           "x-goog-user-project"  project
           "Content-Type"         "application/json"
           "MCP-Protocol-Version" protocol-version
           "Mcp-Method"           rpc-method}
    tool-name (assoc "Mcp-Name" tool-name)))

(defn redact-headers
  "Redacts Authorization header value for safe logging and dry runs."
  [headers]
  (cond-> headers
    (contains? headers "Authorization")
    (assoc "Authorization" "Bearer <REDACTED>")))

(defn build-rpc-body
  "Builds JSON-RPC 2.0 body map for tools/list or tools/call."
  [{:keys [id rpc-method tool-name arguments] :or {id 1}}]
  (let [meta-map {"io.modelcontextprotocol/protocolVersion" protocol-version}
        params   (if (= rpc-method "tools/call")
                   {"name"      tool-name
                    "arguments" (or arguments {})
                    "_meta"     meta-map}
                   {"_meta" meta-map})]
    {"jsonrpc" "2.0"
     "id"      id
     "method"  rpc-method
     "params"  params}))

(defn- opt-int [v]
  (when v (Long/parseLong (str v))))

(defn- require-arg [args idx label]
  (let [v (nth args idx nil)]
    (when (str/blank? (str v))
      (throw (ex-info (str "Missing argument: " label)
                      {:type :cli/missing-arg :label label})))
    v))

(defmulti build-tool-spec
  "Maps parsed CLI command map to MCP RPC spec."
  :cmd)

(defmethod build-tool-spec :tools [_]
  {:rpc-method "tools/list"})

(defmethod build-tool-spec :list [{:keys [opts]}]
  {:rpc-method "tools/call"
   :tool-name  "list_notebooks"
   :arguments  (cond-> {}
                 (:page-size opts)
                 (assoc "pageSize" (opt-int (:page-size opts)))
                 (:page-token opts)
                 (assoc "pageToken" (:page-token opts))
                 (:filter opts)
                 (assoc "filter" (:filter opts)))})

(defmethod build-tool-spec :get [{:keys [args]}]
  {:rpc-method "tools/call"
   :tool-name  "get_notebook"
   :arguments  {"name" (normalize-notebook-name
                        (require-arg args 0 "notebook-name"))}})

(defmethod build-tool-spec :create [{:keys [args]}]
  {:rpc-method "tools/call"
   :tool-name  "create_notebook"
   :arguments  {"notebook"
                {"displayName" (require-arg args 0 "display-name")}}})

(defmethod build-tool-spec :rename [{:keys [args]}]
  (let [nb-name (normalize-notebook-name
                 (require-arg args 0 "notebook-name"))
        title   (require-arg args 1 "new-display-name")]
    {:rpc-method "tools/call"
     :tool-name  "update_notebook"
     :arguments  {"notebook"   {"name" nb-name "displayName" title}
                  "updateMask" "displayName"}}))

(defmethod build-tool-spec :sources [{:keys [args opts]}]
  (let [parent (normalize-notebook-name
                (require-arg args 0 "notebook-name"))]
    {:rpc-method "tools/call"
     :tool-name  "list_sources"
     :arguments  (cond-> {"parent" parent}
                   (:page-size opts)
                   (assoc "pageSize" (opt-int (:page-size opts)))
                   (:page-token opts)
                   (assoc "pageToken" (:page-token opts)))}))

(defmethod build-tool-spec :get-source [{:keys [args]}]
  {:rpc-method "tools/call"
   :tool-name  "get_source"
   :arguments  {"name" (require-arg args 0 "source-name")}})

(defmethod build-tool-spec :add-url [{:keys [args]}]
  (let [parent (normalize-notebook-name
                (require-arg args 0 "notebook-name"))
        title  (require-arg args 1 "display-name")
        url    (require-arg args 2 "url")]
    {:rpc-method "tools/call"
     :tool-name  "create_source"
     :arguments  {"parent" parent
                  "source" {"displayName" title
                            "webContent"  {"url" url}}}}))

(defmethod build-tool-spec :add-text [{:keys [args opts]}]
  (let [parent  (normalize-notebook-name
                 (require-arg args 0 "notebook-name"))
        title   (require-arg args 1 "display-name")
        content (require-arg args 2 "text-or-file")
        mime    (or (:mime opts) "text/markdown")]
    {:rpc-method "tools/call"
     :tool-name  "create_source"
     :arguments  {"parent" parent
                  "source" {"displayName" title
                            "mimeType"    mime
                            "textContent" {"content" content}}}}))

(defmethod build-tool-spec :upload [{:keys [args opts]}]
  (let [parent (normalize-notebook-name
                (require-arg args 0 "notebook-name"))
        b64    (require-arg args 1 "base64-content")
        mime   (or (:mime opts) "application/pdf")
        title  (:name opts)]
    {:rpc-method "tools/call"
     :tool-name  "upload_source"
     :arguments  (cond-> {"parent"   parent
                          "content"  b64
                          "mimeType" mime}
                   title (assoc "displayName" title))}))

(defmethod build-tool-spec :call [{:keys [args]}]
  (let [tool-name (require-arg args 0 "tool-name")
        raw-json  (or (nth args 1 nil) "{}")
        parsed    (json/parse-string raw-json)]
    {:rpc-method "tools/call"
     :tool-name  tool-name
     :arguments  parsed}))

(defmethod build-tool-spec :default [{:keys [cmd]}]
  (throw (ex-info (str "Unknown command: " (some-> cmd name))
                  {:type :cli/unknown-cmd :cmd cmd})))

(defn build-request
  "Builds complete HTTP request map for POSTing to the MCP server."
  [{:keys [token project spec]}]
  {:method  :post
   :url     mcp-url
   :headers (build-headers (assoc spec :token token :project project))
   :body    (json/generate-string (build-rpc-body spec))})

(defn unwrap-response
  "Extracts structuredContent or error from an open JSON-RPC envelope."
  [envelope raw?]
  (cond
    raw?
    envelope

    (contains? envelope "error")
    {:ok false :error (get envelope "error")}

    (get-in envelope ["result" "isError"])
    {:ok false :error (get envelope "result")}

    (some? (get-in envelope ["result" "structuredContent"]))
    {:ok true :data (get-in envelope ["result" "structuredContent"])}

    :else
    {:ok true :data (get envelope "result")}))

(defn build-mcp-config
  "Builds portable mcpServers JSON map for Cursor or MCP clients."
  [{:keys [project token]}]
  {"mcpServers"
   {"gemini-notebook-api"
    {"url"     mcp-url
     "headers" {"Authorization"       (str "Bearer "
                                           (or token "YOUR_ACCESS_TOKEN"))
                "x-goog-user-project" (or project "YOUR_PROJECT_ID")}}}})

(defn build-setup-commands
  "Returns local shell commands to enable API and mint an OAuth token."
  [project]
  [(str "export PROJECT_ID=" (or project "YOUR_PROJECT_ID"))
   (str "gcloud services enable notebook.googleapis.com "
        "--project=\"$PROJECT_ID\" --quiet")
   (str "gcloud auth application-default login "
        "--scopes=\"" oauth-scopes "\"")
   (str "export GEMINI_NOTEBOOK_TOKEN="
        "$(gcloud auth application-default print-access-token --quiet)")])

(def usage-lines
  ["Usage: bb gemini_notebook.clj <command> [args] [flags]"
   ""
   "Commands:"
   "  tools                                  List remote MCP tools"
   "  list                                   List notebooks"
   "  get <nb-id>                            Get notebook metadata"
   "  create <display-name>                  Create a notebook"
   "  rename <nb-id> <new-name>              Rename a notebook"
   "  sources <nb-id>                        List notebook sources"
   "  get-source <source-name>               Get source state"
   "  add-url <nb-id> <title> <url>          Add URL/YouTube source"
   "  add-text <nb-id> <title> <text|file>   Add text/Markdown source"
   "  upload <nb-id> <file>                  Upload file (<= 4 MiB)"
   "  upload-rest <nb-id> <file>             REST resumable (<= 200 MiB)"
   "  call <tool-name> '<json-args>'         Raw MCP tool call"
   "  mcp-config                             Print mcpServers JSON"
   "  setup-cmds [project-id]                Print local gcloud setup"
   ""
   "Flags:"
   "  --project ID   --token TOK   --mime MIME   --name TITLE"
   "  --page-size N  --page-token T  --filter EXPR"
   "  --dry-run      --raw         --include-token  --help"])

(defn usage-text []
  (str/join "\n" usage-lines))

;; --- Side-effecting I/O boundary ---

(defn- gcloud-value [& args]
  (let [{:keys [exit out err]} (apply proc/sh (concat ["gcloud"] args))]
    (when-not (zero? exit)
      (throw (ex-info (str "gcloud failed: " (str/trim err))
                      {:type :gcloud/error :exit exit})))
    (str/trim out)))

(defn- resolve-project [{:keys [project]} dry-run?]
  (or project
      (System/getenv "GEMINI_NOTEBOOK_PROJECT")
      (System/getenv "GOOGLE_CLOUD_PROJECT")
      (when dry-run? "YOUR_PROJECT_ID")
      (let [p (gcloud-value "config" "get-value" "project" "--quiet")]
        (when (str/blank? p)
          (throw (ex-info "No GCP project set; pass --project ID."
                          {:type :auth/missing-project})))
        p)))

(defn- resolve-token [{:keys [token]} dry-run?]
  (or token
      (System/getenv "GEMINI_NOTEBOOK_TOKEN")
      (when dry-run? "DRY_RUN_TOKEN")
      (gcloud-value "auth" "application-default"
                    "print-access-token" "--quiet")))

(defn- read-upload-arg! [path]
  (when-not (fs/exists? path)
    (throw (ex-info (str "File not found: " path) {:type :io/missing})))
  (let [size (fs/size path)]
    (when (> size max-upload-bytes)
      (throw (ex-info (str "File exceeds 4 MiB MCP limit (" size " bytes). "
                           "Use REST UploadSource for files up to 200 MiB.")
                      {:type :upload/too-large :size size})))
    (.encodeToString (Base64/getEncoder) (fs/read-all-bytes path))))

(defn- hydrate-command [{:keys [cmd args opts] :as parsed}]
  (case cmd
    :add-text (let [raw (nth args 2 nil)]
                (if (and raw (fs/exists? raw))
                  (assoc-in parsed [:args 2] (slurp raw))
                  parsed))
    :upload   (let [path (nth args 1 nil)
                    mime (or (:mime opts) (some-> path guess-mime))
                    name (or (:name opts) (some-> path fs/file-name))]
                (-> parsed
                    (assoc-in [:args 1] (when path (read-upload-arg! path)))
                    (update :opts merge {:mime mime :name name})))
    parsed))

(defn- post-mcp! [req]
  (let [resp (http/post (:url req)
                        {:headers          (:headers req)
                         :body             (:body req)
                         :throw            false
                         :connect-timeout  15000
                         :timeout          60000})]
    {:status (:status resp)
     :body   (try (json/parse-string (:body resp))
                  (catch Exception _ (:body resp)))}))

(defn- print-json [data]
  (println (json/generate-string data {:pretty true})))

(defn- handle-meta-cmd [{:keys [cmd args opts]}]
  (case cmd
    :setup-cmds (do (doseq [line (build-setup-commands (first args))]
                      (println line))
                    true)
    :mcp-config (let [proj (resolve-project opts true)
                      tok  (when (:include-token opts)
                             (resolve-token opts false))]
                  (print-json (build-mcp-config {:project proj :token tok}))
                  true)
    false))

(defn- execute-rpc! [{:keys [opts] :as parsed}]
  (let [dry?    (boolean (:dry-run opts))
        spec    (build-tool-spec (hydrate-command parsed))
        project (resolve-project opts dry?)
        token   (resolve-token opts dry?)
        req     (build-request {:token token :project project :spec spec})]
    (if dry?
      (print-json {:dry_run true
                   :method  "POST"
                   :url     (:url req)
                   :headers (redact-headers (:headers req))
                   :body    (json/parse-string (:body req))})
      (let [{:keys [status body]} (post-mcp! req)
            out (if (map? body)
                  (unwrap-response body (:raw opts))
                  {:ok false :status status :body body})]
        (print-json out)
        (when (or (>= status 400) (false? (:ok out)))
          (System/exit 1))))))

(defn- handle-upload-rest! [{:keys [args opts]}]
  (when-let [dir (some-> *file* fs/parent str)]
    (cp/add-classpath dir))
  (let [exec-fn (requiring-resolve
                 'gemini-notebook-rest/execute-upload-rest!)
        dry?    (boolean (:dry-run opts))
        parent  (normalize-notebook-name (require-arg args 0 "nb-id"))
        path    (require-arg args 1 "file-path")
        res     (exec-fn {:token        (resolve-token opts dry?)
                          :project      (resolve-project opts dry?)
                          :parent       parent
                          :display-name (or (:name opts) (fs/file-name path))
                          :mime-type    (or (:mime opts) (guess-mime path))
                          :file-path    path
                          :dry-run?     dry?})]
    (print-json res)
    (when (false? (:ok res))
      (System/exit 1))))

(defn -main [& argv]
  (try
    (let [{:keys [cmd opts] :as parsed} (parse-cli-args argv)]
      (cond
        (or (nil? cmd) (:help opts)) (println (usage-text))
        (= cmd :upload-rest)         (handle-upload-rest! parsed)
        (handle-meta-cmd parsed)     nil
        :else                        (execute-rpc! parsed)))
    (catch Exception e
      (binding [*out* *err*]
        (println "ERROR:" (ex-message e)))
      (System/exit 1))))

(when (= *file* (System/getProperty "babashka.file"))
  (apply -main *command-line-args*))
