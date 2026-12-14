(ns laser-show.logging-test
  "The app logs through logback (resources/logback.xml) on every classpath,
   the uberjar's too, where a second SLF4J provider would decide the logger.
   The test aliases log to a file (test-resources/logback-test.xml)."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [laser-show.test-support.isolation :as isolation])
  (:import [ch.qos.logback.classic Level Logger LoggerContext]
           [ch.qos.logback.classic.joran JoranConfigurator]
           [ch.qos.logback.core Appender ConsoleAppender]
           [java.util ServiceLoader ServiceLoader$Provider]
           [org.slf4j LoggerFactory]
           [org.slf4j.spi SLF4JServiceProvider]))

(defn- slf4j-providers
  []
  (mapv #(.getName (.type ^ServiceLoader$Provider %))
        (iterator-seq (.iterator (.stream (ServiceLoader/load SLF4JServiceProvider))))))

(deftest one-slf4j-provider-test
  (is (= ["ch.qos.logback.classic.spi.LogbackServiceProvider"] (slf4j-providers))
      "only logback's: exclude any other from the dependency that brings it (deps.edn)")
  (is (instance? LoggerContext (LoggerFactory/getILoggerFactory))))

(deftest tests-log-to-a-file-test
  (let [^LoggerContext context (LoggerFactory/getILoggerFactory)
        ^Logger root (.getLogger context Logger/ROOT_LOGGER_NAME)
        appenders (iterator-seq (.iteratorForAppenders root))]
    (is (= #{"FILE" "WARNINGS"} (set (map #(.getName ^Appender %) appenders)))
        "test-resources/logback-test.xml's: run the tests through a test alias (deps.edn), which names it")
    (is (not-any? #(instance? ConsoleAppender %) appenders)
        "nothing to the console, so a run prints only clojure.test's report")
    (is (some? (System/getProperty "laser-show.test-log")) "the file the test runner prints")))

(defn- logging-shipped-level
  [logger-name]
  (let [context (LoggerContext.)
        configurator (doto (JoranConfigurator.) (.setContext context))]
    (try
      (.doConfigure configurator (io/resource "logback.xml"))
      (.getLevel (.getLogger context ^String logger-name))
      (finally (.stop context)))))

(deftest shipped-logback-is-info-test
  (isolation/with-system-properties {"laser-show.log-level" nil}
    (fn []
      (is (= Level/INFO (logging-shipped-level "laser-show")))
      (is (= Level/INFO (logging-shipped-level "laser_show")))))
  (isolation/with-system-properties {"laser-show.log-level" "DEBUG"}
    (fn []
      (is (= Level/DEBUG (logging-shipped-level "laser-show")) "the :dev alias's level"))))
