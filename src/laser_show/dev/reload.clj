(ns laser-show.dev.reload
  "App code reload for development: (reload-app-code!) reloads every code
   namespace and re-renders; (discover-namespaces) lists them."
  (:require [clojure.tools.logging :as log]
            [clojure.tools.namespace.dependency :as ns-dep]
            [clojure.tools.namespace.file :as ns-file]
            [clojure.tools.namespace.find :as ns-find]
            [clojure.tools.namespace.parse :as ns-parse]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def ^:private excluded-prefixes
  #{"laser-show.state"})

(defn- excluded-namespace?
  [ns-sym]
  (let [ns-str (str ns-sym)]
    (some #(str/starts-with? ns-str %) excluded-prefixes)))

(defn- dependency-graph
  [src-dir]
  (reduce (fn [graph file]
            (let [decl (ns-file/read-file-ns-decl file)
                  ns-sym (ns-parse/name-from-ns-decl decl)]
              (reduce #(ns-dep/depend %1 ns-sym %2)
                      graph
                      (filter #(str/starts-with? (str %) "laser-show.") (ns-parse/deps-from-ns-decl decl)))))
          (ns-dep/graph)
          (ns-find/find-sources-in-dir src-dir)))

(defn- in-dependency-order
  [src-dir namespaces]
  (let [sorted (ns-dep/topo-sort (dependency-graph src-dir))]
    (into (vec (remove (set sorted) namespaces))
          (filter (set namespaces))
          sorted)))

(defn discover-namespaces
  "The laser-show namespaces under src, scanned now, in dependency order,
   without the state namespaces (so app state survives a reload)."
  []
  (let [src-dir (io/file "src")]
    (->> (ns-find/find-namespaces-in-dir src-dir)
         (filter #(str/starts-with? (str %) "laser-show."))
         (remove excluded-namespace?)
         (in-dependency-order src-dir))))

(defn- load-failure
  [ns-sym]
  (try
    (require ns-sym :reload)
    nil
    (catch Throwable t
      (log/error t "Failed to reload" ns-sym)
      ns-sym)))

(defn reload-app-code!
  "Reloads every code namespace, republishes the registries and re-renders
   (:dev/reloaded :app); state, devices, the window and the show clock keep
   running. An edited effect map needs a remount. {:success? :reloaded-count} or {:success? false :error}."
  []
  (try
    (let [namespaces (discover-namespaces)
          _ (log/info "Reloading" (count namespaces) "namespaces")
          failed (into [] (keep load-failure) namespaces)
          dispatch! (requiring-resolve 'laser-show.events.core/dispatch!)]
      (dispatch! ((requiring-resolve 'laser-show.animation.registries/published-event)))
      (dispatch! {:event/type :dev/reloaded :kind :app})
      (if (seq failed)
        {:success? false :failed failed :error (str "Could not reload " (str/join ", " failed))}
        {:success? true :reloaded-count (count namespaces)}))
    (catch Exception e
      (log/error e "App reload failed")
      {:success? false :error (ex-message e)})))
