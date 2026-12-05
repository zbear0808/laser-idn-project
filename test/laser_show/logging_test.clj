(ns laser-show.logging-test
  "The app logs through logback (resources/logback.xml) on every classpath,
   the uberjar's too. There SLF4J takes the first provider in the jar's
   merged META-INF/services file, so a second provider on the classpath
   decides which logger the shipped app uses (06 #2: beat-carabiner brought
   slf4j-timbre's). The test aliases point logback at
   test-resources/logback-test.xml instead, which logs to a file."
  (:require [clojure.test :refer [deftest is]])
  (:import [ch.qos.logback.classic Logger LoggerContext]
           [ch.qos.logback.core Appender ConsoleAppender]
           [java.util ServiceLoader ServiceLoader$Provider]
           [org.slf4j LoggerFactory]
           [org.slf4j.spi SLF4JServiceProvider]))

(defn- slf4j-providers
  "The class names of the SLF4J providers on the classpath, as SLF4J's own
   ServiceLoader finds them, without making any of them."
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
