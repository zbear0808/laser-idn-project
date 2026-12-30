(ns laser-show.common.process-priority.linux-guard-test
  "The kernel kills the whole process when RealtimeKit's limit passes unguarded, so each of these runs in
   a JVM of its own. A machine that refuses the real-time class shows only that the refusal is told."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.common.app-dirs :as app-dirs])
  (:import [java.util.concurrent TimeUnit]))

(def ^:private linux? (= :linux (:os (app-dirs/platform))))

(defn- in-a-jvm
  [& args]
  (let [process (.start (doto (ProcessBuilder. ^java.util.List
                                               (into [(str (io/file (System/getProperty "java.home") "bin" "java"))
                                                      "--enable-native-access=ALL-UNNAMED"
                                                      "-cp" (System/getProperty "java.class.path")
                                                      "clojure.main" "-m" "laser-show.common.process-priority.stuck-thread"]
                                                     args))
                          (.redirectErrorStream true)))
        printed (future (slurp (.getInputStream process)))
        ended? (.waitFor process 120 TimeUnit/SECONDS)]
    (when-not ended? (.destroyForcibly process))
    {:exit (when ended? (.exitValue process))
     :printed @printed
     :answer (some->> (str/split-lines @printed) (filter #(str/starts-with? % "{")) last edn/read-string)}))

(deftest ^:os-specific the-handler-leaves-a-busy-jvm-running-test
  (when linux?
    (let [{:keys [exit answer printed]} (in-a-jvm "signal")]
      (is (= 0 exit) printed)
      (if (= :x86-64 (:arch (app-dirs/platform)))
        (do (is (= [true true [50000 200000]] ((juxt :guarded? :sums-ok? :limits) answer)) printed)
            (is (pos? (:acted answer)) printed))
        (is (false? (:guarded? answer)) printed)))))

(defn- told-or-refused
  [{:keys [exit answer printed]} expected]
  (is (= 0 exit) printed)
  (if (= :refused (:outcome answer))
    (is (not-any? #{:granted} (vals (:raw answer))) (str "refused only where the machine refuses\n" printed))
    (is (= expected (select-keys answer (keys expected))) printed)))

(deftest ^:os-specific a-stuck-real-time-thread-is-lowered-before-the-kernel-kills-the-app-test
  (when linux?
    (doseq [[role guard] [["clock" "both"] ["sender" "handler"] ["sender" "watchdog"]]]
      (told-or-refused (in-a-jvm "stuck" role guard) {:outcome :lowered :left 0 :again? true}))))

(deftest ^:os-specific real-time-threads-that-fill-the-computer-are-lowered-test
  (when linux?
    (told-or-refused (in-a-jvm "overload") {:outcome :lowered :left 0})))
