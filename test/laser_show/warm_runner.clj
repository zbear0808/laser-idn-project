(ns laser-show.warm-runner
  "The server behind clj -M:warm (scripts/warm_tests.clj): one JVM per checkout that
   runs focused tests through laser-show.test-runner, after unloading each changed
   namespace and all that depend on one, so the run loads them from source. It exits
   when its own code, deps.edn or a resource changed, a client leaves mid-run, or it
   sits idle for half an hour."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.set :as set]
            [clojure.string :as str]
            [clojure.test :as test]
            [clojure.tools.namespace.file :as ns-file]
            [clojure.tools.namespace.find :as ns-find]
            [clojure.tools.namespace.parse :as ns-parse]
            [clojure.tools.namespace.reload :as ns-reload]
            [laser-show.test-runner :as runner]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.isolation :as isolation]
            [laser-show.test-support.strict-events :as strict])
  (:import [ch.qos.logback.classic LoggerContext]
           [ch.qos.logback.classic.joran JoranConfigurator]
           [java.io BufferedReader File PrintWriter]
           [java.lang ProcessHandle]
           [java.net InetAddress ServerSocket Socket SocketTimeoutException]
           [org.slf4j LoggerFactory]))

(def ^:private source-dirs ["src" "test"])

(def ^:private restart-paths ["deps.edn" "resources" "test-resources"])

(def ^:private idle-ms (* 30 60 1000))

(defn- stamp [^File f]
  [(.lastModified f) (.length f)])

(defn- stamps [paths]
  (into {}
        (comp (mapcat #(file-seq (io/file %)))
              (filter #(.isFile ^File %))
              (map (juxt str stamp)))
        paths))

(defn- read-source
  [^File f before]
  (let [at (stamp f)]
    (if (= at (:stamp before))
      before
      (try
        (let [decl (ns-file/read-file-ns-decl f)]
          {:stamp at
           :ns (some-> decl ns-parse/name-from-ns-decl)
           :deps (some-> decl ns-parse/deps-from-ns-decl set)})
        (catch Exception _
          (assoc before :stamp at))))))

(defn read-sources
  "{path {:stamp :ns :deps}} of each Clojure file under dirs, reading only those whose
   time or size differs from before, the last call's answer ({} at first). A file whose
   ns form can't be read keeps its last :ns and :deps."
  [before dirs]
  (into {}
        (for [dir dirs
              f (ns-find/find-sources-in-dir (io/file dir))
              :let [path (str f)]]
          [path (read-source f (before path))])))

(defn- dependents
  [sources]
  (reduce (fn [m [n dep]] (update m dep (fnil conj #{}) n))
          {}
          (for [{:keys [ns deps]} (vals sources), dep deps]
            [ns dep])))

(defn- with-dependents
  [sources nses]
  (let [users (dependents sources)]
    (loop [found (set nses)
           todo (seq nses)]
      (if-let [[n & more] todo]
        (let [new-ones (remove found (users n))]
          (recur (into found new-ones) (into more new-ones)))
        found))))

(defn stale-namespaces
  "{:changed :stale} between two read-sources answers: the namespaces whose file changed,
   came or went, and those with everything that depends on one, before or after."
  [before after]
  (let [changed (into (sorted-set)
                      (comp (filter #(not= (before %) (after %)))
                            (mapcat (juxt (comp :ns before) (comp :ns after)))
                            (remove nil?))
                      (set/union (set (keys before)) (set (keys after))))]
    {:changed changed
     :stale (if (seq changed)
              (into changed (mapcat #(with-dependents % changed)) [before after])
              changed)}))

(defn unload!
  "Remove the loaded ones of nses, so the next require loads each from its file: a var
   or test deleted there is gone. How many it removed. One that failed to load, which
   Clojure removed but still counts as loaded, is made to load again too."
  [nses]
  (let [loaded (filterv find-ns nses)]
    (run! ns-reload/remove-lib (into loaded (remove find-ns) (loaded-libs)))
    (count loaded)))

(defn- fresh-log!
  []
  (let [context (LoggerFactory/getILoggerFactory)]
    (.reset ^LoggerContext context)
    (doto (JoranConfigurator.)
      (.setContext context)
      (.doConfigure (io/file (System/getProperty "logback.configurationFile"))))))

(defn- run-tests!
  [args {:keys [changed stale]} isolated-paths]
  (let [unloaded (unload! stale)]
    (when (seq changed)
      (println (str "Reloading " unloaded " namespace(s) after a change to "
                    (str/join ", " (take 5 changed))
                    (when (< 5 (count changed)) (str " and " (- (count changed) 5) " more")))))
    (run! #(test-files/delete-tree! (io/file %)) isolated-paths)
    (fresh-log!)
    (runner/run (into ["-d" "test/laser_show" "-e" ":timing" "-e" ":performance"] args))))

(defn- answer!
  [args {:keys [sources resources isolated-paths]}]
  (let [now (read-sources @sources source-dirs)
        {:keys [stale] :as changes} (stale-namespaces @sources now)]
    (cond
      (= ["--stop"] args) :stop
      (empty? args) (do (println "Name the tests to run: -n <namespace>, -v <ns/test> or part of a name. The whole suite runs in a fresh JVM (clj -M:<platform>:test).")
                        1)
      (not= resources (stamps restart-paths)) :restart
      (contains? stale 'laser-show.warm-runner) :restart
      :else (do (reset! sources now)
                (run-tests! args changes isolated-paths)))))

(defn- halt-if-client-leaves!
  [^BufferedReader in running?]
  (doto (Thread. ^Runnable (fn []
                             (let [left? (try (neg? (.read in)) (catch java.io.IOException _ true))]
                               (when (and left? @running?)
                                 (.halt (Runtime/getRuntime) 1))))
                 "warm-client-watch")
    (.setDaemon true)
    (.start)))

(defn- serve-one!
  [^Socket socket token server]
  (with-open [socket socket
              in (io/reader socket :encoding "UTF-8")
              out (PrintWriter. (io/writer socket :encoding "UTF-8") true)]
    (let [request (edn/read-string (.readLine ^BufferedReader in))
          running? (atom true)
          status (if (not= token (:token request))
                   :not-this-checkout
                   (do
                     (halt-if-client-leaves! in running?)
                     (binding [*out* out
                               *err* out
                               test/*test-out* out]
                       (try
                         (answer! (:args request) server)
                         (catch Throwable t
                           (.printStackTrace t out)
                           1)))))]
      (reset! running? false)
      (.print out (str (char 0) (pr-str status) "\n"))
      (.flush out)
      status)))

(defn- accept
  ^Socket [^ServerSocket listener]
  (try (.accept listener) (catch SocketTimeoutException _ nil)))

(defn -main
  "Serve until told to stop, a change needs a new JVM or it has been idle; the port, a
   token and the pid go to port-file once it listens."
  [port-file]
  (System/setProperty strict/property "true")
  (let [isolated-paths (vals (isolation/isolate!))
        server {:sources (atom (read-sources {} source-dirs))
                :resources (stamps restart-paths)
                :isolated-paths isolated-paths}
        token (str (random-uuid))]
    (require 'laser-show.app)
    (with-open [listener (ServerSocket. 0 5 (InetAddress/getLoopbackAddress))]
      (.setSoTimeout listener idle-ms)
      (spit port-file (pr-str {:port (.getLocalPort listener) :token token :pid (.pid (ProcessHandle/current))}))
      (loop []
        (let [status (if-let [socket (accept listener)]
                       (try (serve-one! socket token server)
                            (catch java.io.IOException _ :client-gone))
                       :stop)]
          (when-not (#{:stop :restart} status)
            (recur))))
      (io/delete-file port-file true))
    (System/exit 0)))
