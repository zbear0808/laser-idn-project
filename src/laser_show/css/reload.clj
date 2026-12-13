(ns laser-show.css.reload
  "Reloads the CSS namespaces at runtime (the dev menu, hot reload), found from the src
   directory, so a new CSS file needs no list."
  (:require [clojure.tools.namespace.find :as ns-find]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(defn- discover-css-namespaces
  []
  (let [src-dir (io/file "src")
        css-ns? #(str/starts-with? (str %) "laser-show.css.")
        core-ns 'laser-show.css.core
        namespaces (->> (ns-find/find-namespaces-in-dir src-dir)
                        (filter css-ns?)
                        (remove #{core-ns})
                        sort
                        vec)]
    (conj namespaces core-ns)))

(defn reload-all-styles!
  "Reloads every CSS namespace and dispatches :dev/reloaded {:kind :styles}, which
   re-renders with the new URLs. {:success? true :reloaded-count n}, or {:success? false
   :error msg}."
  []
  (try
    (let [namespaces (discover-css-namespaces)]
      (doseq [ns-sym namespaces]
        (require ns-sym :reload))
      
      ((requiring-resolve 'laser-show.events.core/dispatch!)
       {:event/type :dev/reloaded :kind :styles})
      
      {:success? true :reloaded-count (count namespaces)})
    (catch Exception e
      {:success? false
       :error (.getMessage e)})))
