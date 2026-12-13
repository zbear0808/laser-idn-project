(ns laser-show.dev.reload
  "App code reload for development: (reload-app-code!) reloads every code
   namespace and re-renders; (discover-namespaces) lists them."
  (:require [clojure.tools.logging :as log]
            [clojure.tools.namespace.find :as ns-find]
            [clojure.tools.namespace.dependency :as ns-dep]
            [clojure.tools.namespace.parse :as ns-parse]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def ^:private excluded-prefixes
  #{"laser-show.state"})

(defn- excluded-namespace?
  [ns-sym]
  (let [ns-str (str ns-sym)]
    (some #(str/starts-with? ns-str %) excluded-prefixes)))

(defn- build-dependency-graph
  [src-dir]
  (let [clj-files (ns-find/find-sources-in-dir src-dir)]
    (reduce
     (fn [graph file]
       (try
         (let [decl (ns-parse/read-ns-decl (io/reader file))
               ns-sym (second decl)
               deps (ns-parse/deps-from-ns-decl decl)]
           (reduce (fn [g dep]
                     (if (str/starts-with? (str dep) "laser-show.")
                       (ns-dep/depend g ns-sym dep)
                       g))
                   graph
                   deps))
         (catch Exception _
           graph)))
     (ns-dep/graph)
     clj-files)))

(defn- topo-sort-namespaces
  [src-dir namespaces]
  (let [graph (build-dependency-graph src-dir)
        ns-set (set namespaces)]
    (->> (ns-dep/topo-sort graph)
         (filter ns-set)
         reverse
         (concat (remove (set (ns-dep/topo-sort graph)) namespaces))
         distinct
         vec)))

(defn discover-namespaces
  "The laser-show namespaces under src, scanned now, in dependency order,
   without the state namespaces (so app state survives a reload)."
  []
  (let [src-dir (io/file "src")]
    (->> (ns-find/find-namespaces-in-dir src-dir)
         (filter #(str/starts-with? (str %) "laser-show."))
         (remove excluded-namespace?)
         (topo-sort-namespaces src-dir))))

(defn reload-app-code!
  "Reloads every code namespace, republishes the registries and re-renders
   (:dev/reloaded :app); state, devices, the window and the show clock keep
   running. An edited effect map needs a remount. {:success? :reloaded-count} or {:success? false :error}."
  []
  (try
    (log/info "🔄 Reloading app code...")
    
    (log/info "  Discovering namespaces...")
    (let [namespaces (discover-namespaces)]
      (log/info "  Found" (count namespaces) "namespaces to reload")
      (log/info "  Reloading namespaces...")
      (doseq [ns-sym namespaces]
        (try
          (require ns-sym :reload)
          (catch Exception e
            (log/warn "  ⚠ Failed to reload" ns-sym ":" (.getMessage e)))))
      (log/info "  ✓ Code namespaces reloaded")
      
      ((requiring-resolve 'laser-show.events.core/dispatch!)
       ((requiring-resolve 'laser-show.animation.registries/published-event)))
      
      (log/info "  Triggering re-render...")
      ((requiring-resolve 'laser-show.events.core/dispatch!)
       {:event/type :dev/reloaded :kind :app})
      (log/info "  ✓ Re-render triggered")
      
      (log/info "✅ App reload complete!")
      (log/info "   Note: an edited effect or co-effect needs a remount")
      
      {:success? true :reloaded-count (count namespaces)})
    
    (catch Exception e
      (log/error "❌ App reload failed:" (.getMessage e))
      (.printStackTrace e)
      {:success? false
       :error (.getMessage e)})))
