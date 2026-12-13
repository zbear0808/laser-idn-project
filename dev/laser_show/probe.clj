(ns laser-show.probe
  "A one-shot headless probe of the app, for agents that share a worktree,
   where only one of them can own its nREPL (the app-repl skill). From the
   repo root, in a JVM of its own:

     clj -M:<platform>:dev:test-ui-headless:probe path/to/script.clj

   It isolates the rig file and the add-ons folder (test-support.isolation),
   mounts the app with start-test! (no scan, device, input or show clock),
   loads plorer's helpers (.agents/skills/plorer/helpers.clj) into user,
   waits for the main window, and loads the script in user, where it calls
   the helpers as a REPL would. Then it stops the app, and the JVM exits 0,
   or 1 with the trace. (laser-show.probe/shot! \"name\") saves a screenshot
   into the probe's temp folder and prints its path."
  (:require [clojure.main :as main]
            [laser-show.app :as app]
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
  "Isolate the rig file and the add-ons folder, mount the app with
   start-test!, load plorer's helpers into user, wait for the main window,
   then call (f). Returns 0 when f returned, or 1 when it, or the start
   before it, threw (with the trace on *err*, naming label). The app is
   stopped after, either way."
  [label f]
  (try
    (let [isolated (isolation/isolate!)]
      (println "Probe: rig file" (System/getProperty "laser-show.rig-file")
               "and add-ons folder" (System/getProperty "laser-show.addons-dir")
               (if (seq isolated) "(temp folders)" "(as set)")))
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
  "Probe with the script at path, as -main does, and return its exit code:
   0 when it ran, 1 when it, or the start before it, threw (with the trace
   on *err*). The app is stopped after, either way."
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
