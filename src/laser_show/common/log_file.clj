(ns laser-show.common.log-file
  "The log file a stranger can send, and the JVM-wide hooks that fill it:
   attach! adds a rolling file appender to logback's root logger,
   route-timbre! sends timbre's records (beat-carabiner's) through
   clojure.tools.logging to logback, and log-uncaught! logs what a dying
   thread drops. Only -main calls them, so tests and a REPL write no user log."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [taoensso.timbre :as timbre])
  (:import [ch.qos.logback.classic Logger LoggerContext]
           [ch.qos.logback.classic.encoder PatternLayoutEncoder]
           [ch.qos.logback.core.rolling FixedWindowRollingPolicy RollingFileAppender SizeBasedTriggeringPolicy]
           [ch.qos.logback.core.util FileSize]
           [org.slf4j LoggerFactory]))

(def standard
  "The log file's name, the size it rolls at and how many rolled files it
   keeps: laser-show.log and 4 more of 5 MB, 25 MB at most."
  {:file-name "laser-show.log" :max-file-bytes 5242880 :rolled-files 4})

(def ^:private appender-name
  "LASER-SHOW-FILE")

(def ^:private pattern
  "%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n")

(defn- root-logger
  ^Logger [^LoggerContext context]
  (.getLogger context Logger/ROOT_LOGGER_NAME))

(defn- rolled-pattern
  ^String [dir ^String file-name]
  (str (io/file dir (str (str/replace file-name #"\.log$" "") ".%i.log"))))

(defn- file-appender
  ^RollingFileAppender [^LoggerContext context ^String path {:keys [dir file-name max-file-bytes rolled-files]}]
  (let [encoder (doto (PatternLayoutEncoder.)
                  (.setContext context)
                  (.setPattern pattern)
                  (.start))
        appender (doto (RollingFileAppender.)
                   (.setContext context)
                   (.setName appender-name)
                   (.setFile path)
                   (.setAppend true)
                   (.setEncoder encoder))
        rolling (doto (FixedWindowRollingPolicy.)
                  (.setContext context)
                  (.setParent appender)
                  (.setFileNamePattern (rolled-pattern dir file-name))
                  (.setMinIndex 1)
                  (.setMaxIndex (int rolled-files))
                  (.start))
        trigger (doto (SizeBasedTriggeringPolicy.)
                  (.setContext context)
                  (.setMaxFileSize (FileSize. (long max-file-bytes)))
                  (.start))]
    (doto appender
      (.setRollingPolicy rolling)
      (.setTriggeringPolicy trigger)
      (.start))))

(defn attach!
  "Adds the rolling log file, dir/file-name, to logback's root logger: it
   rolls at max-file-bytes into rolled-files more, and a run appends to it.
   Each line is written before the call that logged it returns. The file's
   absolute path; once attached, a second call changes nothing and returns
   the attached file's."
  [{:keys [dir file-name] :as opts}]
  (let [^LoggerContext context (LoggerFactory/getILoggerFactory)
        root (root-logger context)]
    (if-let [^RollingFileAppender attached (.getAppender root appender-name)]
      (.getFile attached)
      (let [path (.getAbsolutePath (io/file dir file-name))]
        (.addAppender root (file-appender context path opts))
        path))))

(def ^:private timbre-levels
  {:trace :trace :debug :debug :info :info :warn :warn :error :error :fatal :fatal :report :info})

(def timbre-appender
  "A timbre appender that logs each record through clojure.tools.logging,
   under the namespace that logged it, so logback's levels and the log file
   take beat-carabiner's lines."
  {:enabled? true
   :fn (fn [{:keys [level ?ns-str ?err msg_]}]
         (log/log ?ns-str (timbre-levels level) ?err (force msg_)))})

(defn route-timbre!
  "Timbre at INFO, through timbre-appender instead of its println."
  []
  (timbre/merge-config!
   {:min-level [["*" :info]]
    :appenders {:println {:enabled? false}
                :tools-logging timbre-appender}}))

(defn log-uncaught!
  "Every thread's uncaught exception logged at ERROR with its thread's name."
  []
  (Thread/setDefaultUncaughtExceptionHandler
   (reify Thread$UncaughtExceptionHandler
     (uncaughtException [_ thread throwable]
       (log/error throwable (str "Uncaught on thread " (.getName thread)))))))
