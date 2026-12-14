(ns laser-show.common.log-file-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [clojure.tools.logging :as log]
            [clojure.tools.logging.test :as log-test]
            [laser-show.common.log-file :as log-file]
            [laser-show.test-support.files :as test-files]
            [taoensso.timbre :as timbre])
  (:import [ch.qos.logback.classic Logger LoggerContext]
           [ch.qos.logback.core Appender]
           [ch.qos.logback.core.rolling FixedWindowRollingPolicy RollingFileAppender SizeBasedTriggeringPolicy]
           [java.io File]
           [org.slf4j LoggerFactory]))

(defn- log-file-root
  ^Logger []
  (.getLogger ^LoggerContext (LoggerFactory/getILoggerFactory) Logger/ROOT_LOGGER_NAME))

(defn- log-file-appenders
  []
  (filterv #(= "LASER-SHOW-FILE" (.getName ^Appender %))
           (iterator-seq (.iteratorForAppenders (log-file-root)))))

(defn- log-file-detach!
  []
  (doseq [^Appender a (log-file-appenders)]
    (.detachAppender (log-file-root) a)
    (.stop a)))

(defn- log-file-with-attached
  [f]
  (test-files/with-temp-dir "log-file-test"
    (fn [^File dir]
      (try
        (f dir (log-file/attach! (assoc log-file/standard :dir (str dir))))
        (finally (log-file-detach!))))))

(deftest attach-writes-info-and-not-debug-test
  (log-file-with-attached
   (fn [^File dir path]
     (is (= (str (io/file dir "laser-show.log")) path))
     (log/log "log-file-test.probe" :info nil "an INFO line")
     (log/log "log-file-test.probe" :debug nil "a DEBUG line")
     (let [text (slurp path)]
       (is (str/includes? text "INFO  log-file-test.probe - an INFO line"))
       (is (not (str/includes? text "a DEBUG line")) "the loggers' levels decide, as logback.xml sets them")))))

(deftest attach-twice-adds-one-appender-test
  (log-file-with-attached
   (fn [^File dir path]
     (is (= path (log-file/attach! (assoc log-file/standard :dir (str (io/file dir "elsewhere"))))))
     (is (= 1 (count (log-file-appenders)))))))

(deftest standard-rolls-at-5-mb-keeping-4-test
  (is (= {:file-name "laser-show.log" :max-file-bytes 5242880 :rolled-files 4} log-file/standard))
  (log-file-with-attached
   (fn [^File dir _]
     (let [^RollingFileAppender appender (first (log-file-appenders))
           ^FixedWindowRollingPolicy rolling (.getRollingPolicy appender)
           ^SizeBasedTriggeringPolicy trigger (.getTriggeringPolicy appender)]
       (is (= 1 (.getMinIndex rolling)))
       (is (= 4 (.getMaxIndex rolling)))
       (is (= (str (io/file dir "laser-show.%i.log")) (.getFileNamePattern rolling)))
       (is (= 5242880 (.getSize (.getMaxFileSize trigger))))
       (is (.isAppend appender) "a run appends to the current file")
       (is (.isStarted appender))))))

(deftest timbre-records-reach-tools-logging-test
  (log-test/with-log
    ((:fn log-file/timbre-appender) {:level :warn :?ns-str "beat-carabiner.core" :?err nil
                                     :msg_ (delay "Lost Carabiner")})
    (is (log-test/logged? "beat-carabiner.core" :warn "Lost Carabiner")))
  (let [e (RuntimeException. "gone")]
    (log-test/with-log
      ((:fn log-file/timbre-appender) {:level :error :?ns-str "beat-carabiner.core" :?err e
                                       :msg_ (delay "Carabiner failed")})
      (is (log-test/logged? "beat-carabiner.core" :error e "Carabiner failed")))))

(deftest route-timbre-sends-to-tools-logging-at-info-test
  (let [before timbre/*config*]
    (try
      (log-file/route-timbre!)
      (is (= [["*" :info]] (:min-level timbre/*config*)))
      (is (false? (get-in timbre/*config* [:appenders :println :enabled?])) "no println to a console a build doesn't have")
      (is (true? (get-in timbre/*config* [:appenders :tools-logging :enabled?])))
      (finally (alter-var-root #'timbre/*config* (constantly before))))))

(deftest uncaught-exceptions-are-logged-test
  (let [before (Thread/getDefaultUncaughtExceptionHandler)
        e (RuntimeException. "boom")]
    (try
      (log-file/log-uncaught!)
      (log-test/with-log
        (with-redefs [log/*logger-factory* log/*logger-factory*]
          (doto (Thread. ^Runnable (fn [] (throw e)) "log-file-test-thrower")
            (.start)
            (.join 5000)))
        (is (log-test/logged? 'laser-show.common.log-file :error e "Uncaught on thread log-file-test-thrower")))
      (finally (Thread/setDefaultUncaughtExceptionHandler before)))))
