;; Starts the app from the jar the build makes, headless, and checks that it
;; logs through logback, configured from logback.xml (06 #1, #2). CI runs it
;; after "Build JAR" (.github/workflows/build-and-test.yml), from the repo
;; root and on the jar's own classpath, so this file isn't in the jar:
;;
;;   java -Dglass.platform=headless -Dprism.order=sw -Djava.awt.headless=true \
;;        -Dclojure.main.report=stderr -cp target/laser-show-<version>-standalone.jar \
;;        clojure.main -i dev/jar_smoke.clj -e '(jar-smoke/-main)'
;;
;; Loading it only defines: dev/ is on the :dev classpath, and a REPL's
;; refresh loads every namespace there, so a smoke run at load would mount
;; a test app over the REPL's own and exit its JVM. -main runs it. The rig
;; file and the add-ons folder are a temp folder's, and start-test! starts
;; no scan, device or show clock. Exits 0, or 1 with the trace.
(ns ^{:clojure.tools.namespace.repl/load false} jar-smoke
  (:require [clojure.java.io :as io]
            [laser-show.app :as app]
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
  "How long the main window may take to show, on a cold CI runner."
  60000)

(defn- isolate!
  "Point the rig file (state.persistent/default-rig-file) and the add-ons
   folder (output.addons/addons-dir) into a fresh temp folder, and return it."
  ^java.io.File []
  (let [dir (.toFile (Files/createTempDirectory "laser-show-jar-smoke" (make-array FileAttribute 0)))]
    (System/setProperty "laser-show.rig-file" (str (io/file dir "rig.edn")))
    (System/setProperty "laser-show.addons-dir" (str (io/file dir "addons")))
    (System/setProperty "laser-show.recent-file" (str (io/file dir "recent.edn")))
    dir))

(defn- on-fx-thread
  "(f)'s value on the FX thread, or what it threw, thrown here; nil when the
   FX thread doesn't get to it within 5 s."
  [f]
  (let [result (promise)]
    ;; Only reads the window list, from outside the app: no event to dispatch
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
  "The class names of the SLF4J providers in the jar's services file."
  []
  (mapv #(.getName (.type ^ServiceLoader$Provider %))
        (iterator-seq (.iterator (.stream (ServiceLoader/load SLF4JServiceProvider))))))

(defn- check-logging!
  "Throw unless logback is SLF4J's only provider and its logger factory,
   configured from logback.xml. Returns that file's URL."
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
  "Throw unless the default show is read from inside the jar (a jar: URL)
   and is the show start-test! mounted with no state given. Returns its URL."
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

(defn- smoke!
  "0 when the app started from the jar on the default show read from it,
   and logs through logback, else 1."
  []
  (let [dir (isolate!)]
    (try
      (app/start-test!)
      (wait-for-main-window!)
      (when-not (app/test-mode?)
        (throw (ex-info "start-test! didn't leave the app in test mode" {})))
      (let [config (check-logging!)
            show (check-default-show!)]
        (println "Jar smoke: the main window showed, and the app logs through logback, from" (str config))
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
