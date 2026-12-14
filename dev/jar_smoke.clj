(ns ^{:clojure.tools.namespace.repl/load false} jar-smoke
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.app :as app]
            [laser-show.common.build-info :as build-info]
            [laser-show.common.log-file :as log-file]
            [laser-show.common.timing :as timing]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.persistent :as persistent])
  (:import [ch.qos.logback.classic LoggerContext]
           [ch.qos.logback.core.joran.util ConfigurationWatchListUtil]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]
           [java.util ServiceLoader ServiceLoader$Provider]
           [javafx.application Platform]
           [org.slf4j LoggerFactory]
           [org.slf4j.spi SLF4JServiceProvider]))

(def ^:private window-ms
  60000)

(defn- isolate!
  ^java.io.File []
  (let [dir (.toFile (Files/createTempDirectory "laser-show-jar-smoke" (make-array FileAttribute 0)))]
    (System/setProperty "laser-show.rig-file" (str (io/file dir "rig.edn")))
    (System/setProperty "laser-show.addons-dir" (str (io/file dir "addons")))
    (System/setProperty "laser-show.recent-file" (str (io/file dir "recent.edn")))
    dir))

(defn- on-fx-thread
  [f]
  (let [result (promise)]
    #_{:clj-kondo/ignore [:discouraged-java-method]}
    (Platform/runLater #(deliver result (try [:ok (f)] (catch Throwable t [:error t]))))
    (let [[status value] (deref result 5000 [:timeout])]
      (if (= :error status) (throw value) value))))

(defn- wait-for-main-window! []
  (let [deadline (+ (System/nanoTime) (* window-ms 1000000))]
    (loop []
      (cond
        (on-fx-thread #(some-> (events/main-stage) .isShowing)) true
        (< (System/nanoTime) deadline) (do (timing/park-until (+ (System/nanoTime) 100000000) (constantly true))
                                           (recur))
        :else (throw (ex-info (str "The main window didn't show within " window-ms " ms") {}))))))

(defn- slf4j-providers
  []
  (mapv #(.getName (.type ^ServiceLoader$Provider %))
        (iterator-seq (.iterator (.stream (ServiceLoader/load SLF4JServiceProvider))))))

(defn- check-logging!
  []
  (let [providers (slf4j-providers)
        factory (LoggerFactory/getILoggerFactory)
        config (when (instance? LoggerContext factory)
                 (ConfigurationWatchListUtil/getMainWatchURL ^LoggerContext factory))]
    (when-not (= ["ch.qos.logback.classic.spi.LogbackServiceProvider"] providers)
      (throw (ex-info (str "SLF4J's providers are " providers ", not logback's alone") {:providers providers})))
    (when-not (instance? LoggerContext factory)
      (throw (ex-info (str "SLF4J's logger factory is a " (.getName (class factory)) ", not logback's") {})))
    (when-not (some-> config str (.endsWith "/logback.xml"))
      (throw (ex-info (str "Logback's configuration isn't logback.xml: " config) {})))
    config))

(defn- check-default-show!
  []
  (let [url (io/resource (str persistent/default-show-resource "content.edn"))]
    (when-not (= "jar" (some-> ^java.net.URL url .getProtocol))
      (throw (ex-info (str "The default show isn't read from the jar: " url) {})))
    (when-not @persistent/default-show
      (throw (ex-info "The default show in the jar doesn't read" {})))
    (when-not (= (get-in @persistent/default-show ["content.edn" :chains :cue-chains])
                 (get-in (state/get-raw-state) [:chains :cue-chains]))
      (throw (ex-info "The app didn't start on the default show" {})))
    url))

(defn- check-version!
  []
  (let [expected (str/trim (slurp "VERSION"))
        actual (build-info/version)]
    (when-not (= expected actual)
      (throw (ex-info (str "The jar says its version is " actual ", not VERSION's " expected)
                      {:expected expected :actual actual})))
    actual))

(defn- check-log-file!
  [^java.io.File dir]
  (let [path (log-file/attach! (assoc log-file/standard :dir (str (io/file dir "logs"))))
        line (str "Jar smoke: a line for the log file " (random-uuid))]
    (log/info line)
    (when-not (str/includes? (slurp path) line)
      (throw (ex-info (str "The log file " path " doesn't hold the line just logged") {:path path})))
    path))

(defn- smoke!
  []
  (let [dir (isolate!)]
    (try
      (app/start-test!)
      (wait-for-main-window!)
      (when-not (app/test-mode?)
        (throw (ex-info "start-test! didn't leave the app in test mode" {})))
      (let [config (check-logging!)
            show (check-default-show!)
            version (check-version!)
            log-path (check-log-file! dir)]
        (println "Jar smoke: the main window showed, and the app logs through logback, from" (str config))
        (println "  Its version is" version "and it logged to" log-path)
        (println "  It started on the default show, from" (str show))
        (println "  The rig file and the add-ons folder were in" (str dir)))
      0
      (catch Throwable t
        (binding [*out* *err*]
          (println "Jar smoke failed:"))
        (.printStackTrace t)
        1)
      (finally
        (app/stop!)))))

(defn -main
  "Run the smoke, then exit with its code."
  [& _]
  (let [code (smoke!)]
    (shutdown-agents)
    (System/exit code)))
