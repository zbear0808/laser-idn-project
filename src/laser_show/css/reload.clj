(ns laser-show.css.reload
  "Reloads the CSS namespaces at runtime (the dev menu, hot reload), found from the src
   directory, so a new CSS file needs no list."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.dev.reload :as reload]))

(defn css-namespaces
  "The laser-show.css namespaces under src, each after those it requires."
  []
  (let [src-dir (io/file "src")]
    (reload/in-dependency-order (reload/dependency-graph src-dir)
                                (filter #(str/starts-with? (str %) "laser-show.css.")
                                        (keys (reload/source-files src-dir))))))

(defn reload-all-styles!
  "Reloads every CSS namespace, a colour before the styles made from it, and dispatches
   :dev/reloaded {:kind :styles}, which re-renders with the new URLs. reload/load-all!'s
   result, or {:success? false :error msg}."
  []
  (try
    (let [result (reload/load-all! (css-namespaces))]
      ((requiring-resolve 'laser-show.events.core/dispatch!)
       {:event/type :dev/reloaded :kind :styles})
      result)
    (catch Exception e
      (log/error e "Style reload failed")
      {:success? false :error (ex-message e)})))
