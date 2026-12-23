#!/usr/bin/env bb
(ns vibe-run-test
  "Unit and property-based tests for vibe-run."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing run-tests]]
            [clojure.test.check.clojure-test :refer [defspec]]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]
            [vibe-run :as vr]))

(def gen-mode (gen/elements (keys vr/modes)))
(def gen-read-mode (gen/elements (vec vr/read-only-modes)))
(def gen-output (gen/elements (vec vr/output-formats)))
(def gen-prompt (gen/not-empty gen/string-alphanumeric))

(def gen-opts
  (gen/hash-map
   :mode   gen-mode
   :output gen-output
   :prompt gen-prompt))

(defn- enabled-tool-values
  "Extract all values following `--enabled-tools` in an argv vector."
  [argv]
  (->> (partition 2 1 argv)
       (keep (fn [[flag val]] (when (= flag "--enabled-tools") val)))
       set))

(defspec read-modes-never-enable-write-tools 100
  (prop/for-all [mode gen-read-mode
                 output gen-output
                 prompt gen-prompt]
    (let [tools (enabled-tool-values
                 (vr/build-argv {:mode mode :output output :prompt prompt}))]
      (and (not (contains? tools "edit"))
           (not (contains? tools "write_file"))
           (seq tools)))))

(defspec no-mode-ever-enables-invalid-grep-tool 100
  (prop/for-all [opts gen-opts]
    (not (contains? (enabled-tool-values (vr/build-argv opts)) "grep"))))

(defspec auto-approve-only-in-expected-modes 100
  (prop/for-all [opts gen-opts]
    (let [argv      (vr/build-argv opts)
          has?      (boolean (some #{"--auto-approve"} argv))
          expected? (contains? #{"search" "edit" "code"} (:mode opts))]
      (= has? expected?))))

(defspec argv-always-contains-safety-flags 100
  (prop/for-all [opts gen-opts]
    (let [argv (set (vr/build-argv opts))]
      (and (contains? argv "--trust")
           (contains? argv "--max-turns")
           (contains? argv "--time-limit")
           (contains? argv "--output")))))

(defspec valid-opts-pass-validation 100
  (prop/for-all [opts gen-opts]
    (empty? (vr/validate-opts opts))))

(deftest write-modes-enforce-least-privilege
  (let [edit-tools (enabled-tool-values
                    (vr/build-argv {:mode "edit" :output "text" :prompt "x"}))
        code-argv  (vr/build-argv {:mode "code" :output "text" :prompt "x"})
        code-tools (enabled-tool-values code-argv)]
    (is (= #{"read_file" "edit" "write_file"} edit-tools))
    (is (= #{"read_file" "edit" "write_file" "bash"} code-tools))
    (is (some #{"high"} code-argv))
    (is (some #{"12"} code-argv))
    (is (some #{"300"} code-argv))))

(deftest mode-guards-prefix-search-and-owned-files
  (let [s-out (:prompt (vr/with-mode-guard {:mode "search" :prompt "find x"}))
        c-out (:prompt (vr/with-mode-guard {:mode "code"
                                            :owned-files "a.py,b.py"
                                            :prompt "fix bug"}))]
    (is (str/starts-with? s-out "[Read-only research:"))
    (is (str/starts-with? c-out "[Owned files only: a.py,b.py."))))

(deftest validate-opts-rejects-bad-inputs
  (testing "unknown mode, missing prompt, and conflicting prompt flags"
    (is (seq (vr/validate-opts {:mode "bogus" :output "text" :prompt "hi"})))
    (is (seq (vr/validate-opts {:mode "read" :output "text"})))
    (is (seq (vr/validate-opts {:mode "read"
                                :output "text"
                                :prompt "hi"
                                :prompt-file "a.txt"})))
    (is (seq (vr/validate-opts {:mode "code"
                                :output "text"
                                :prompt "hi"
                                :max-turns 0})))))

(deftest env-error-guards-recursion-and-missing-bin
  (let [env-err #'vr/env-error]
    (is (= 2 (:code (env-err {:vibe-session "1" :vibe-bin "/usr/bin/vibe"}))))
    (is (= 127 (:code (env-err {:vibe-session nil :vibe-bin nil}))))
    (is (nil? (env-err {:vibe-session nil :vibe-bin "/usr/bin/vibe"})))))

(when (= *file* (System/getProperty "babashka.file"))
  (let [{:keys [fail error]} (run-tests 'vibe-run-test)]
    (when (pos? (+ fail error))
      (System/exit 1))))
