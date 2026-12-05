(ns laser-show.test-support.machine-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.machine :as machine])
  (:import [java.lang ProcessHandle]))

(def ^:private me (.pid (ProcessHandle/current)))

(defn- ps [& lines] (constantly (vec lines)))

(deftest other-busy-jvms-are-read-from-ps-test
  (with-redefs [machine/ps-lines (ps "  101  190.0 /Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home/bin/java"
                                     "  102   99.0 /usr/bin/javac"
                                     "  103    3.1 java"
                                     "  104   40.5 java"
                                     (str "  " me "  300.0 java")
                                     "  105   80.0 /Applications/Blender.app/Contents/MacOS/Blender"
                                     "garbage")]
    (is (= [[101 190.0] [104 40.5]] (machine/other-busy-jvms))
        "java processes over 25 % CPU, not javac, not an idle one, not this JVM")))

(deftest without-ps-the-other-jvms-are-left-out-test
  (with-redefs [machine/ps-lines (constantly nil)]
    (is (nil? (machine/other-busy-jvms)))
    (let [line (machine/describe)]
      (is (not (str/includes? line "JVM")) line))))

(deftest describe-names-the-cores-and-the-load-test
  (let [cores (.availableProcessors (Runtime/getRuntime))]
    (testing "alone"
      (with-redefs [machine/ps-lines (ps "  103    3.1 java")]
        (let [line (machine/describe)]
          (is (str/includes? line (str cores " cores")) line)
          (is (re-find #"load \d+\.\d|load n/a" line) line)
          (is (str/includes? line (str "Java " (System/getProperty "java.version"))) line)
          (is (str/ends-with? line ", no other busy JVM") line))))
    (testing "not alone"
      (with-redefs [machine/ps-lines (ps "  101  190.0 java")]
        (is (str/ends-with? (machine/describe) ", other busy JVMs: 101 (190%)"))))))
