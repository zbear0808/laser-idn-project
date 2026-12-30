(ns warm-tests
  "clj -M:warm <test runner args>: runs focused unit and UI tests in this checkout's warm
   JVM (laser-show.warm-runner, which reloads what changed), starting one when there is
   none; exits as the tests do. clj -M:warm --stop ends it. Its files are in
   test-results/warm."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.io File Reader RandomAccessFile]
           [java.net ConnectException InetAddress Socket]
           [java.util.concurrent TimeUnit]))

(def ^:private port-file (io/file "test-results" "warm" "server.edn"))

(def ^:private server-log (io/file "test-results" "warm" "server.log"))

(def ^:private start-timeout-s 180)

(defn- platform []
  (let [os (str/lower-case (System/getProperty "os.name"))]
    (cond
      (str/includes? os "win") "win"
      (not (str/includes? os "mac")) "linux"
      (= "aarch64" (System/getProperty "os.arch")) "mac-arm"
      :else "mac")))

(defn- server-command []
  ["clojure" (str "-M:" (platform) ":test:test-ui:test-ui-headless:warm-server") (str port-file)])

(defn- fail! [& parts]
  (binding [*out* *err*] (println (str "warm: " (apply str parts))))
  (System/exit 2))

(defn- server []
  (when (.isFile ^File port-file)
    (edn/read-string (slurp port-file))))

(defn- copy-answer!
  [^Reader in]
  (loop []
    (let [c (.read in)]
      (case c
        -1 :lost
        0 (edn/read-string (slurp in))
        (do (.write *out* c)
            (when (= 10 c) (.flush *out*))
            (recur))))))

(defn- ask!
  [{:keys [port token]} args]
  (try
    (with-open [socket (Socket. (InetAddress/getLoopbackAddress) (int port))
                in (io/reader socket :encoding "UTF-8")
                out (io/writer socket :encoding "UTF-8")]
      (.write out (str (pr-str {:token token :args args}) "\n"))
      (.flush out)
      (copy-answer! in))
    (catch ConnectException _ :no-server)))

(defn- start!
  []
  (io/delete-file port-file true)
  (println "Starting this checkout's warm test JVM; later runs reuse it.")
  (flush)
  (let [command (server-command)
        ^Process process (try
                           (.start (doto (ProcessBuilder. ^java.util.List command)
                                     (.redirectErrorStream true)
                                     (.redirectOutput ^File server-log)))
                           (catch java.io.IOException e
                             (fail! "can't start it (" (ex-message e) "). Run it in another terminal, then try again: "
                                    (str/join " " command))))
        deadline (+ (System/nanoTime) (* start-timeout-s 1000000000))]
    (loop []
      (or (server)
          (cond
            (.waitFor process 100 TimeUnit/MILLISECONDS) (fail! "it stopped while starting: see " server-log)
            (< deadline (System/nanoTime)) (do (.destroy process)
                                               (fail! "it didn't start in " start-timeout-s " s: see " server-log))
            :else (recur))))))

(defn- ensure-server!
  [gone]
  (with-open [file (RandomAccessFile. (io/file "test-results" "warm" "start.lock") "rw")
              _lock (.lock (.getChannel file))]
    (let [running (server)]
      (if (and running (not= gone running))
        running
        (start!)))))

(defn- run-warm!
  [args]
  (loop [running (ensure-server! nil)
         starts 0]
    (let [status (ask! running args)]
      (cond
        (int? status) status
        (= :lost status) (fail! "the warm JVM died during the run: see " server-log)
        (= 2 starts) (fail! "no warm JVM stays up: see " server-log)
        :else (recur (ensure-server! running) (inc starts))))))

(defn- fresh-only-variables []
  (filter #(re-find #"_SEEDS?$|^LASER_SHOW_|^VIBE_SOAK_" %) (sort (keys (System/getenv)))))

(defn -main
  "Run the tests args select, or stop the server on --stop; exits with the tests' status,
   or 2 when they couldn't run."
  [& args]
  (io/make-parents port-file)
  (when-let [variables (seq (fresh-only-variables))]
    (fail! (str/join ", " variables) " can't reach a JVM that's already running: use a fresh one (clj -M:" (platform) ":test …)"))
  (let [args (vec args)
        status (if (= ["--stop"] args)
                 (do (some-> (server) (ask! args)) 0)
                 (run-warm! args))]
    (flush)
    (System/exit status)))
