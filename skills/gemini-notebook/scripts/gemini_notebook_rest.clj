(ns gemini-notebook-rest
  "Pure builders and streaming I/O for REST resumable UploadSource (<=200 MiB)."
  (:require [babashka.fs :as fs]
            [babashka.http-client :as http]
            [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def upload-base-url "https://notebook.googleapis.com/upload/v1")
(def max-rest-upload-bytes (* 200 1024 1024))

(defn validate-rest-size
  "Throws if file size is empty or exceeds the 200 MiB REST limit."
  [size]
  (when (<= size 0)
    (throw (ex-info "Cannot upload an empty file."
                    {:type :upload/empty :size size})))
  (when (> size max-rest-upload-bytes)
    (throw (ex-info (str "File exceeds 200 MiB REST limit (" size " bytes).")
                    {:type :upload/too-large :size size})))
  size)

(defn build-resumable-start-req
  "Builds step-1 POST request map to initiate a resumable UploadSource."
  [{:keys [token project parent display-name mime-type size]}]
  {:method  :post
   :url     (str upload-base-url "/" parent "/sources:upload")
   :headers {"Authorization"                       (str "Bearer " token)
             "x-goog-user-project"                 project
             "X-Goog-Upload-Protocol"              "resumable"
             "X-Goog-Upload-Command"               "start"
             "X-Goog-Upload-Header-Content-Length" (str size)
             "X-Goog-Upload-Header-Content-Type"   mime-type
             "Content-Type"                        "application/json"}
   :body    (json/generate-string
             {"source" {"displayName" display-name}})})

(defn build-resumable-finish-req
  "Builds step-2 POST request map. Intentionally omits Authorization."
  [upload-url]
  {:method  :post
   :url     upload-url
   :headers {"X-Goog-Upload-Command" "upload, finalize"
             "X-Goog-Upload-Offset"  "0"}})

(defn find-header-ci
  "Looks up an HTTP header value case-insensitively."
  [headers target]
  (let [needle (str/lower-case target)]
    (->> headers
         (some (fn [[k v]]
                 (when (= needle (str/lower-case (name k)))
                   v))))))

(defn redact-start-req
  "Returns a JSON-friendly dry-run view of step-1 with redacted token."
  [req]
  {:method  "POST"
   :url     (:url req)
   :headers (assoc (:headers req) "Authorization" "Bearer <REDACTED>")
   :body    (json/parse-string (:body req))})

(defn- parse-body [body]
  (try (json/parse-string body)
       (catch Exception _ body)))

(defn- start-upload! [req]
  (let [resp (http/post (:url req)
                        {:headers         (:headers req)
                         :body            (:body req)
                         :throw           false
                         :connect-timeout 15000
                         :timeout         60000})
        url  (find-header-ci (:headers resp) "x-goog-upload-url")]
    (if (and (< (:status resp) 400) (not (str/blank? url)))
      {:ok true :upload-url url}
      {:ok     false
       :status (:status resp)
       :error  (parse-body (:body resp))})))

(defn- finish-upload! [req file-path]
  (with-open [stream (io/input-stream (fs/file file-path))]
    (let [resp (http/post (:url req)
                          {:headers         (:headers req)
                           :body            stream
                           :throw           false
                           :connect-timeout 15000
                           :timeout         300000})]
      {:ok     (< (:status resp) 400)
       :status (:status resp)
       :data   (parse-body (:body resp))})))

(defn execute-upload-rest!
  "Runs dry-run preview or two-step streaming resumable UploadSource."
  [{:keys [token project parent display-name mime-type file-path dry-run?]}]
  (when-not (fs/exists? file-path)
    (throw (ex-info (str "File not found: " file-path) {:type :io/missing})))
  (let [size  (validate-rest-size (fs/size file-path))
        start (build-resumable-start-req
               {:token token :project project :parent parent
                :display-name display-name :mime-type mime-type :size size})]
    (if dry-run?
      {:ok true
       :dry_run true
       :step_1 (redact-start-req start)
       :step_2 (build-resumable-finish-req "<X-Goog-Upload-URL>")}
      (let [s-res (start-upload! start)]
        (if (:ok s-res)
          (finish-upload! (build-resumable-finish-req (:upload-url s-res))
                          file-path)
          s-res)))))
