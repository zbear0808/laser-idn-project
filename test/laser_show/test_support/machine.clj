(ns laser-show.test-support.machine
  "One line about the machine a test run is on: its cores, its load and the
   other JVMs that are busy, so a timing can say whether it ran alone
   (AGENTS.md, Parallel Agents). The test runner prints it before a run of
   ^:timing or ^:performance tests and after a red run.

   A busy JVM is found with ps: ProcessHandle can't read another process's
   CPU time on macOS. The load average is printed but decides nothing: on
   macOS it reads about 4x the cores in use."
  (:require [clojure.java.shell :as sh]
            [clojure.string :as str])
  (:import [java.lang ProcessHandle]
           [java.lang.management ManagementFactory]))

(def ^:private busy-percent
  "Above this a JVM is busy: an idle one, a stray REPL say, sits near 0."
  25.0)

(defn ps-lines
  "ps's pid, %CPU and command for every process, or nil where there is no
   ps (Windows) or it fails."
  []
  (try
    (let [{:keys [exit out]} (sh/sh "ps" "-axo" "pid=,pcpu=,comm=")]
      (when (zero? exit) (str/split-lines out)))
    (catch java.io.IOException _ nil)))

(defn other-busy-jvms
  "[[pid cpu-percent] …] of the other java processes over busy-percent, or
   nil when ps can't be read."
  []
  (when-let [lines (ps-lines)]
    (let [me (str (.pid (ProcessHandle/current)))]
      (vec (for [line lines
                 :let [[pid cpu comm] (str/split (str/trim line) #"\s+" 3)
                       cpu (some-> cpu parse-double)]
                 :when (and comm cpu (not= me pid)
                            (re-find #"(^|/)java$" comm)
                            (< busy-percent cpu))]
             [(parse-long pid) cpu])))))

(defn describe
  "\"<os> <arch>, N cores, load L, Java V, …\", ending with the other busy
   JVMs, or that there are none, when ps can be read. busy is
   other-busy-jvms's answer."
  ([] (describe (other-busy-jvms)))
  ([busy]
   (let [load (.getSystemLoadAverage (ManagementFactory/getOperatingSystemMXBean))]
     (str (System/getProperty "os.name") " " (System/getProperty "os.arch")
          ", " (.availableProcessors (Runtime/getRuntime)) " cores"
          ", load " (if (neg? load) "n/a" (format "%.1f" load))
          ", Java " (System/getProperty "java.version")
          (cond (nil? busy) nil
                (empty? busy) ", no other busy JVM"
                :else (str ", other busy JVMs: "
                           (str/join ", " (for [[pid cpu] busy] (format "%d (%.0f%%)" pid cpu)))))))))
