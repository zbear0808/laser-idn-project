(ns build-test
  (:require [build]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :as test :refer [deftest is testing]]))

(deftest package-version-examples-test
  (is (= "26.12.7" (build/package-version "0.1.0-alpha.1" "2026-12-20" 7)))
  (is (= "27.1.12" (build/package-version "0.1.0-alpha.2" "2027-01-09" 12)))
  (is (= "27.3.40" (build/package-version "0.1.0" "2027-03-02" 40)))
  (testing "a later run of the same month is a higher version"
    (is (= "26.12.8" (build/package-version "0.1.0-alpha.1" "2026-12-31" 8)))))

(defn- build-test-rejects?
  [& args]
  (try (apply build/package-version args)
       false
       (catch clojure.lang.ExceptionInfo _ true)))

(deftest package-version-rejects-test
  (testing "an MSI build field over 65535"
    (is (build-test-rejects? "0.1.0-alpha.1" "2026-12-20" 70000)))
  (testing "a VERSION that isn't x.y.z[-pre]"
    (is (build-test-rejects? "1.0" "2026-12-20" 3))
    (is (build-test-rejects? "0.1.0-" "2026-12-20" 3))
    (is (build-test-rejects? " 0.1.0" "2026-12-20" 3)))
  (testing "month 13"
    (is (build-test-rejects? "0.1.0" "2026-13-01" 3)))
  (testing "a first field of 0"
    (is (build-test-rejects? "0.1.0" "2100-01-01" 3)))
  (testing "a run number that isn't a positive integer"
    (is (build-test-rejects? "0.1.0" "2026-12-20" 0))
    (is (build-test-rejects? "0.1.0" "2026-12-20" "7"))))

(deftest release-java-options-test
  (let [opts (build/release-java-options)]
    (is (= (get-in (edn/read-string (slurp "deps.edn")) [:aliases :laser-show :jvm-opts]) opts))
    (is (seq opts))
    (is (not-any? #(re-find #"^-Xmx" %) opts))))

(deftest print-java-options-test
  (let [printed (with-out-str (build/print-java-options nil))]
    (is (= (build/release-java-options) (str/split (str/trim-newline printed) #" "))
        "a shell splits the line into the flags")
    (is (not (str/includes? printed "\r")) "on Windows too, where println ends a line with CR LF"))
  (is (thrown? clojure.lang.ExceptionInfo
               (with-redefs [build/release-java-options (constantly ["-Da=b c"])]
                 (build/print-java-options nil)))
      "a flag a shell would split in two"))

(deftest jpackage-args-test
  (let [args (build/jpackage-args :win "msi" "26.12.7")
        value-of (fn [args flag] (second (drop-while #(not= flag %) args)))]
    (testing "each release JVM flag is one --java-options"
      (is (= (build/release-java-options)
             (map second (filter #(= "--java-options" (first %)) (partition 2 1 args))))))
    (is (= "26.12.7" (value-of args "--app-version")))
    (is (= build/upgrade-uuid (value-of args "--win-upgrade-uuid")))
    (is (every? (set args) ["--win-menu" "--win-shortcut" "--win-dir-chooser"]))
    (is (= "packaging/macos" (value-of (build/jpackage-args :mac-arm "dmg" "26.12.7") "--resource-dir")))
    (is (every? (set (build/jpackage-args :linux "deb" "26.12.7")) ["--linux-shortcut" "lasershow"]))
    (is (= "packaging/linux" (value-of (build/jpackage-args :linux "deb" "26.12.7") "--resource-dir")))
    (is (every? #(.isFile (io/file "packaging/linux" %)) ["postinst" "prerm"]))))

(deftest shipped-basis-test
  (let [shipped (set (keys (:libs (build/shipped-basis (build/make-platform-basis :linux)))))
        openjfx (set (keep #(when (= "org.openjfx" (namespace %)) (name %)) shipped))]
    (is (not-any? #(re-find #"^javafx-(web|media|swing)" %) openjfx))
    (is (every? openjfx ["javafx-base$linux" "javafx-controls$linux" "javafx-graphics$linux"]))
    (is (contains? shipped 'org.clojure/clojure))))

(defn run
  "Runs these tests, and exits 0 when they pass: clojure -T:build build-test/run."
  [_]
  (let [{:keys [fail error]} (test/run-tests 'build-test)]
    (shutdown-agents)
    (System/exit (if (zero? (+ fail error)) 0 1))))
