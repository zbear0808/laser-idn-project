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
            [laser-show.state.examples :as examples]
            [laser-show.state.persistent :as persistent])
  (:import [ch.qos.logback.classic LoggerContext]
           [ch.qos.logback.core.joran.util ConfigurationWatchListUtil]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]
           [java.util ServiceLoader ServiceLoader$Provider]
           [java.util.jar JarFile]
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
    (when-not (= (select-keys (get-in @persistent/default-show ["content.edn" :chains]) [:cue-chains :shows])
                 (select-keys (:chains (state/get-raw-state)) [:cue-chains :shows]))
      (throw (ex-info "The app didn't start on the default show" {})))
    url))

(defn- check-examples!
  []
  (doseq [{:keys [id]} examples/examples]
    (let [url (io/resource (str (examples/folder id) "content.edn"))]
      (when-not (= "jar" (some-> ^java.net.URL url .getProtocol))
        (throw (ex-info (str "The example " id " isn't read from the jar: " url) {})))
      (when-not (examples/read-example id)
        (throw (ex-info (str "The example " id " in the jar doesn't read") {})))))
  (count examples/examples))

(defn- app-jar
  ^java.io.File []
  (let [location (.getLocation (.getCodeSource (.getProtectionDomain (Class/forName "laser_show.app"))))
        file (io/file (.toURI location))]
    (when-not (and (.isFile file) (.endsWith (.getName file) ".jar"))
      (throw (ex-info (str "laser_show.app isn't loaded from a jar: " location) {})))
    file))

(defn- check-manifest!
  []
  (let [version (.trim ^String (slurp "VERSION"))
        attrs (with-open [jar (JarFile. (app-jar))]
                (.getMainAttributes (.getManifest jar)))
        attr #(.getValue attrs ^String %)]
    (when-not (= "ALL-UNNAMED" (attr "Enable-Native-Access"))
      (throw (ex-info (str "The manifest's Enable-Native-Access is " (pr-str (attr "Enable-Native-Access"))) {})))
    (when-not (= version (attr "Implementation-Version"))
      (throw (ex-info (str "The manifest's Implementation-Version is " (pr-str (attr "Implementation-Version"))
                           ", not VERSION's " (pr-str version)) {})))
    (when (empty? (attr "Laser-Show-Commit"))
      (throw (ex-info "The manifest has no Laser-Show-Commit" {})))
    {:version version :commit (attr "Laser-Show-Commit")}))

(defn- check-legal-files!
  []
  (doseq [path ["META-INF/LICENSE" "META-INF/LICENSE-EXCEPTIONS.md" "META-INF/THIRD-PARTY-NOTICES.md"
                "META-INF/licenses/EPL-1.0.txt"]]
    (when-not (= "jar" (some-> ^java.net.URL (io/resource path) .getProtocol))
      (throw (ex-info (str path " isn't in the jar") {:path path}))))
  (when-not (= (slurp "LICENSE") (slurp (io/resource "META-INF/LICENSE")))
    (throw (ex-info "The jar's META-INF/LICENSE isn't LICENSE" {}))))

(defn- check-no-unused-javafx!
  []
  (doseq [path ["javafx/scene/web/WebView.class" "javafx/scene/media/Media.class"
                "javafx/embed/swing/SwingFXUtils.class"]]
    (when (io/resource path)
      (throw (ex-info (str "The jar ships " path ", from a JavaFX module the app doesn't use") {:path path})))))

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
            example-count (check-examples!)
            {:keys [version commit]} (check-manifest!)
            built-version (check-version!)
            log-path (check-log-file! dir)]
        (check-legal-files!)
        (check-no-unused-javafx!)
        (println "Jar smoke: the main window showed, and the app logs through logback, from" (str config))
        (println (str "  The manifest says version " version " at commit " commit ", with native access enabled"))
        (println "  The licence files are in META-INF/, and javafx-web, -media and -swing aren't in the jar")
        (println "  Its version is" built-version "and it logged to" log-path)
        (println "  It started on the default show, from" (str show))
        (println "  Its" example-count "examples read from the jar")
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
