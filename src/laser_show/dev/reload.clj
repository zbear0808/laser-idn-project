(ns laser-show.dev.reload
  "App code reload for development: (reload-app-code!) reloads the namespaces whose files changed
   and those that depend on them, and re-renders, or reloads nothing when only a restart will do."
  (:require [clojure.tools.logging :as log]
            [clojure.tools.namespace.dependency :as ns-dep]
            [clojure.tools.namespace.file :as ns-file]
            [clojure.tools.namespace.find :as ns-find]
            [clojure.tools.namespace.parse :as ns-parse]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.io File]
           [java.lang.management ManagementFactory]))

(def ^:private live-type-namespaces
  '#{laser-show.animation.frame laser-show.idn.stream})

(defonce ^:private !loaded-at (atom {}))

(defn- state-namespace?
  [ns-sym]
  (str/starts-with? (str ns-sym) "laser-show.state"))

(defn source-files
  "{ns File} of the Clojure files under src-dir."
  [src-dir]
  (into {}
        (map (fn [file] [(ns-parse/name-from-ns-decl (ns-file/read-file-ns-decl file)) file]))
        (ns-find/find-sources-in-dir src-dir)))

(defn dependency-graph
  "A tools.namespace graph of which app namespace under src-dir requires which."
  [src-dir]
  (reduce (fn [graph file]
            (let [decl (ns-file/read-file-ns-decl file)
                  ns-sym (ns-parse/name-from-ns-decl decl)]
              (reduce #(ns-dep/depend %1 ns-sym %2)
                      graph
                      (filter #(str/starts-with? (str %) "laser-show.") (ns-parse/deps-from-ns-decl decl)))))
          (ns-dep/graph)
          (ns-find/find-sources-in-dir src-dir)))

(defn in-dependency-order
  "namespaces as a vector, each after those of graph it requires."
  [graph namespaces]
  (let [sorted (ns-dep/topo-sort graph)]
    (into (vec (remove (set sorted) namespaces))
          (filter (set namespaces))
          sorted)))

(defn changed-since-load
  "The namespaces of files ({ns File}) written since they were loaded: at loaded-at's ms, or
   started-ms for one not in it."
  [files loaded-at started-ms]
  (into #{}
        (keep (fn [[ns-sym ^File file]]
                (when (> (.lastModified file) (long (get loaded-at ns-sym started-ms)))
                  ns-sym)))
        files))

(defn reload-plan
  "{:namespaces :restart-for} of the changed namespaces of graph: them and their dependents, in
   dependency order, without the state namespaces; and those of changed that need a restart: a
   state namespace, or one that would redefine a class (Frame, Encoder) the running output holds."
  [graph changed]
  (let [with-dependents #(conj (ns-dep/transitive-dependents graph %) %)]
    {:namespaces (in-dependency-order graph (into #{} (comp (mapcat with-dependents) (remove state-namespace?)) changed))
     :restart-for (vec (sort (filter #(or (state-namespace? %) (some live-type-namespaces (with-dependents %)))
                                     changed)))}))

(defn current-plan
  "reload-plan for the files under src now."
  []
  (let [src-dir (io/file "src")]
    (reload-plan (dependency-graph src-dir)
                 (changed-since-load (source-files src-dir) @!loaded-at
                                     (.getStartTime (ManagementFactory/getRuntimeMXBean))))))

(defn- load-failure
  [ns-sym]
  (try
    (require ns-sym :reload)
    nil
    (catch Throwable t
      (log/error t "Failed to reload" ns-sym)
      ns-sym)))

(defn load-all!
  "Loads each of namespaces again, in this order, going on past one that doesn't load
   (logged): {:success? true :reloaded-count}, or {:success? false :failed :error}.
   current-plan still counts them as changed."
  [namespaces]
  (log/info "Reloading" (count namespaces) "namespaces")
  (let [failed (into [] (keep load-failure) namespaces)]
    (if (seq failed)
      {:success? false :failed failed :error (str "Could not reload " (str/join ", " failed))}
      {:success? true :reloaded-count (count namespaces)})))

(defn- reload!
  [namespaces]
  (let [started-ms (System/currentTimeMillis)
        result (load-all! namespaces)
        loaded (remove (set (:failed result)) namespaces)
        dispatch! (requiring-resolve 'laser-show.events.core/dispatch!)]
    (swap! !loaded-at into (map (fn [ns-sym] [ns-sym started-ms])) loaded)
    (dispatch! ((requiring-resolve 'laser-show.animation.registries/published-event)))
    (dispatch! {:event/type :dev/reloaded :kind :app})
    result))

(defn reload-app-code!
  "Reloads current-plan's namespaces and re-renders; the show keeps running. An edited effect map
   needs a remount. {:success? true :reloaded-count} or {:success? false :error}, with :restart-for
   when it reloaded nothing because the app has to restart."
  []
  (try
    (let [{:keys [namespaces restart-for]} (current-plan)]
      (if (seq restart-for)
        {:success? false :restart-for restart-for :error (str "Restart the app to load " (str/join ", " restart-for))}
        (reload! namespaces)))
    (catch Exception e
      (log/error e "App reload failed")
      {:success? false :error (ex-message e)})))
