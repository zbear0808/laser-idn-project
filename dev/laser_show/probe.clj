(ns laser-show.probe
  "A one-shot headless probe of the app, in a JVM of its own, for agents that
   share a worktree (the app-repl skill's \"A one-shot probe, no REPL\"):
   clj -M:<platform>:dev:test-ui-headless:probe path/to/script.clj loads the
   script into user with plorer's helpers, on an isolated start-test! app, then
   exits 0, or 1 with the trace."
  (:require [clojure.main :as main]
            [laser-show.app :as app]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.output.addons :as addons]
            [laser-show.test-support.isolation :as isolation])
  (:import [java.io PrintWriter Writer]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private helpers-file ".agents/skills/plorer/helpers.clj")

(def ^:private window-ms
  30000)

(defonce ^:private shots-dir
  (delay (.toFile (Files/createTempDirectory "laser-show-probe" (make-array FileAttribute 0)))))

(defn helper
  "The var of plorer's helper sym (such as 'click!) in user, where the probe
   loads them; throws when they aren't loaded."
  [sym]
  (or (ns-resolve 'user sym)
      (throw (ex-info (str "No user/" sym ": plorer's helpers (" helpers-file ") aren't loaded") {}))))

(defn shot!
  "Save a screenshot of target (a window, node or selector; default: the
   main window) as <name>.png in the probe's temp folder, print its path for
   the read tool, and return it."
  ([name] (shot! ((helper 'main-window)) name))
  ([target name]
   (let [path ((helper 'shot!) target name (str @shots-dir))]
     (println "Screenshot:" path)
     path)))

(defn- load-in-user
  [path]
  (binding [*ns* (the-ns 'user)]
    (load-file path)))

(defn- print-failure
  [label ^Throwable t]
  (binding [*out* *err*]
    (println "Probe of" label "failed:" (main/ex-str (main/ex-triage (Throwable->map t))))
    (let [w (PrintWriter. ^Writer *err*)]
      (.printStackTrace t w)
      (.flush w))))

(defn run
  "Call (f) on an isolated app start-test! mounted, with plorer's helpers in
   user: 0 when it returned, 1 when it or the start threw (the trace, naming
   label, on *err*). The app is stopped after, either way."
  [label f]
  (try
    (let [isolated? (some? (isolation/isolate!))]
      (println "Probe: app folder" (app-dirs/app-dir) (if isolated? "(a temp folder)" "(as set)")
               "and add-ons folder" (str (addons/addons-dir))))
    (app/start-test!)
    (load-in-user helpers-file)
    ((helper 'wait-for) (helper 'main-window) window-ms)
    (f)
    0
    (catch Throwable t
      (print-failure label t)
      1)
    (finally
      (app/stop!))))

(defn run-script
  "run, with the script at path loaded in user: -main without System/exit."
  [path]
  (run path #(load-in-user path)))

(defn -main
  "Probe with one script, then exit with run-script's code."
  [& args]
  (let [code (if (= 1 (count args))
               (run-script (first args))
               (binding [*out* *err*]
                 (println "Usage: clj -M:<platform>:dev:test-ui-headless:probe path/to/script.clj")
                 1))]
    (flush)
    (shutdown-agents)
    (System/exit code)))
