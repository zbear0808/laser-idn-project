(require '[clj-kondo.core :as k] '[clojure.string :as str])
(let [res (k/run! {:lint ["src" "dev" "test"] :parallel true :cache false
                   :config {:output {:analysis true} :analysis {:keywords false}}})
      {:keys [var-definitions var-usages]} (:analysis res)
      defs (->> var-definitions
                (filter #(re-find #"^src/" (:filename %)))
                (remove :private)
                (remove #(re-find #"\$|^-" (str (:name %)))))
      uses (group-by (juxt :to :name) var-usages)
      rows (for [d defs
                 :let [us (get uses [(:ns d) (:name d)])
                       ext (remove #(= (:from %) (:ns d)) us)
                       src-ext (filter #(re-find #"^(src|dev)/" (:filename %)) ext)
                       test-ext (filter #(re-find #"^test/" (:filename %)) ext)
                       self (filter #(= (:from %) (:ns d)) us)]
                 :when (and (empty? src-ext) (empty? self))]
             [(if (seq test-ext) "test-only" "none") (:filename d) (:row d) (:name d) (:defined-by d) (count test-ext)])]
  (doseq [r (sort-by (juxt second #(nth % 2)) rows)] (println (str/join "\t" r))))
