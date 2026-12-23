(ns test-gemini-notebook
  "Unit, contract, and property-based tests for gemini-notebook."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.test.check :as tc]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [gemini-notebook :as gn]
            [gemini-notebook-rest :as gnr]))

(def non-blank-str
  (gen/such-that (complement str/blank?) gen/string-alphanumeric))

(defn- check-prop! [label n p]
  (let [res (tc/quick-check n p)]
    (is (true? (:pass? res))
        (str label " failed: " (pr-str res)))))

(deftest parse-cli-args-examples
  (testing "flags and positional arguments parse cleanly"
    (is (= {:cmd  :add-url
            :args ["nb-1" "Docs" "https://example.com"]
            :opts {:project "my-proj" :dry-run true}}
           (gn/parse-cli-args
            ["add-url" "nb-1" "Docs" "https://example.com"
             "--project" "my-proj" "--dry-run"])))))

(deftest build-tool-spec-examples
  (testing "covers notebook MCP tools"
    (is (= "tools/list"
           (:rpc-method (gn/build-tool-spec {:cmd :tools}))))
    (is (= "list_notebooks"
           (:tool-name (gn/build-tool-spec
                        {:cmd :list :opts {:page-size "10"}}))))
    (is (= {"name" "notebooks/abc"}
           (:arguments (gn/build-tool-spec
                        {:cmd :get :args ["abc"]}))))
    (is (= {"notebook" {"displayName" "Research"}}
           (:arguments (gn/build-tool-spec
                        {:cmd :create :args ["Research"]}))))
    (is (= {"notebook"   {"name" "notebooks/abc" "displayName" "New"}
            "updateMask" "displayName"}
           (:arguments (gn/build-tool-spec
                        {:cmd :rename :args ["abc" "New"]}))))))

(deftest source-tool-spec-examples
  (testing "source commands normalize notebook names and build payloads"
    (is (= {"parent" "notebooks/1"}
           (:arguments (gn/build-tool-spec
                        {:cmd :sources :args ["1"]}))))
    (is (= {"name" "notebooks/1/sources/s1"}
           (:arguments (gn/build-tool-spec
                        {:cmd :get-source :args ["notebooks/1/sources/s1"]}))))
    (is (= {"parent" "notebooks/1"
            "source" {"displayName" "Doc"
                      "webContent"  {"url" "https://example.com"}}}
           (:arguments (gn/build-tool-spec
                        {:cmd  :add-url
                         :args ["1" "Doc" "https://example.com"]}))))
    (is (= {"parent" "notebooks/1"
            "source" {"displayName" "Note"
                      "mimeType"    "text/markdown"
                      "textContent" {"content" "# Hi"}}}
           (:arguments (gn/build-tool-spec
                        {:cmd  :add-text
                         :args ["1" "Note" "# Hi"]}))))
    (is (= {"parent"      "notebooks/1"
            "content"     "YQ=="
            "mimeType"    "text/plain"
            "displayName" "a.txt"}
           (:arguments (gn/build-tool-spec
                        {:cmd  :upload
                         :args ["1" "YQ=="]
                         :opts {:mime "text/plain" :name "a.txt"}}))))))

(deftest contract-open-map-unwrap
  (testing "tolerates extra unknown fields from future API versions"
    (let [env {"jsonrpc" "2.0"
               "id"      1
               "future"  {"x" 42}
               "result"  {"structuredContent" {"name" "notebooks/x"
                                               "newField" true}
                          "extraMeta"         "ignored"}}]
      (is (= {:ok true :data {"name" "notebooks/x" "newField" true}}
             (gn/unwrap-response env false))))
    (is (= {:ok false :error {"code" -32602 "message" "bad"}}
           (gn/unwrap-response {"error" {"code" -32602 "message" "bad"}}
                               false)))))

(deftest config-and-setup-commands
  (testing "mcp-config keeps placeholder token when omitted"
    (let [cfg (gn/build-mcp-config {:project "p1"})]
      (is (= "Bearer YOUR_ACCESS_TOKEN"
             (get-in cfg ["mcpServers" "gemini-notebook-api"
                          "headers" "Authorization"])))
      (is (= "p1"
             (get-in cfg ["mcpServers" "gemini-notebook-api"
                          "headers" "x-goog-user-project"])))))
  (testing "setup commands include --quiet and notebook scope"
    (let [cmds (gn/build-setup-commands "p1")]
      (is (some #(str/includes? % "--quiet") cmds))
      (is (some #(str/includes? % "auth/notebook") cmds)))))

(deftest pbt-invariants
  (check-prop! "normalize-notebook-idempotent" 100
    (prop/for-all [s non-blank-str]
      (let [once  (gn/normalize-notebook-name s)
            twice (gn/normalize-notebook-name once)]
        (and (str/starts-with? once "notebooks/") (= once twice)))))
  (check-prop! "redact-headers-never-leaks-token" 100
    (prop/for-all [tok non-blank-str proj non-blank-str]
      (let [h (gn/build-headers {:token tok :project proj
                                 :rpc-method "tools/list"})
            r (gn/redact-headers h)]
        (and (= "Bearer <REDACTED>" (get r "Authorization"))
             (= proj (get r "x-goog-user-project"))))))
  (check-prop! "rpc-body-preserves-protocol-version" 100
    (prop/for-all [tool non-blank-str id gen/small-integer]
      (let [b (gn/build-rpc-body {:id id :rpc-method "tools/call"
                                  :tool-name tool :arguments {"k" "v"}})]
        (and (= "2.0" (get b "jsonrpc"))
             (= id (get b "id"))
             (= tool (get-in b ["params" "name"]))
             (= gn/protocol-version
                (get-in b ["params" "_meta"
                           "io.modelcontextprotocol/protocolVersion"]))))))
  (check-prop! "mime-inference-always-non-blank" 100
    (prop/for-all [stem non-blank-str
                   ext  (gen/elements ["pdf" "md" "txt" "png" "xyz" ""])]
      (let [p (if (empty? ext) stem (str stem "." ext))]
        (not (str/blank? (gn/guess-mime p)))))))

(deftest rest-upload-examples
  (testing "resumable start sets required headers and omits token in step 2"
    (let [s (gnr/build-resumable-start-req
             {:token "secret" :project "p1" :parent "notebooks/n1"
              :display-name "Report" :mime-type "application/pdf" :size 1024})
          f (gnr/build-resumable-finish-req "https://upload.example/abc")]
      (is (= (str "https://notebook.googleapis.com/upload/v1/"
                  "notebooks/n1/sources:upload")
             (:url s)))
      (is (= "resumable" (get-in s [:headers "X-Goog-Upload-Protocol"])))
      (is (= "1024"
             (get-in s [:headers "X-Goog-Upload-Header-Content-Length"])))
      (is (= "Bearer <REDACTED>"
             (get-in (gnr/redact-start-req s) [:headers "Authorization"])))
      (is (nil? (get-in f [:headers "Authorization"])))
      (is (= "upload, finalize"
             (get-in f [:headers "X-Goog-Upload-Command"])))))
  (testing "find-header-ci matches mixed-case and lowercase headers"
    (is (= "https://u"
           (gnr/find-header-ci {"x-goog-upload-url" "https://u"}
                               "X-Goog-Upload-URL")))
    (is (thrown? clojure.lang.ExceptionInfo
                 (gnr/validate-rest-size 0)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (gnr/validate-rest-size (inc gnr/max-rest-upload-bytes))))))

(deftest rest-upload-pbt
  (check-prop! "rest-finish-never-sends-auth-header" 100
    (prop/for-all [slug non-blank-str]
      (let [req (gnr/build-resumable-finish-req
                 (str "https://upload.example/" slug))]
        (not (contains? (:headers req) "Authorization")))))
  (check-prop! "rest-start-redact-never-leaks-token" 100
    (prop/for-all [tok non-blank-str proj non-blank-str sz (gen/choose 1 5000)]
      (let [req (gnr/build-resumable-start-req
                 {:token tok :project proj :parent "notebooks/a"
                  :display-name "Doc" :mime-type "application/pdf" :size sz})
            red (gnr/redact-start-req req)]
        (and (= "Bearer <REDACTED>" (get-in red [:headers "Authorization"]))
             (= (str sz)
                (get-in red [:headers
                             "X-Goog-Upload-Header-Content-Length"])))))))
