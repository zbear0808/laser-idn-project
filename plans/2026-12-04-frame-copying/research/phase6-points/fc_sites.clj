;; Count the point and frame readers and makers in the frame path's source.
;; Run from fcr4's root: clj -M:mac-arm:dev -i scratch/fc_sites.clj
(require '[clojure.tools.reader :as r]
         '[clojure.tools.reader.reader-types :as rt]
         '[clojure.java.io :as io]
         '[clojure.string :as str])

(def roots ["src/laser_show/animation" "src/laser_show/routing" "src/laser_show/idn"
            "src/laser_show/backend" "src/laser_show/services" "src/laser_show/views/components/preview.clj"
            "src/laser_show/output"])

(defn clj-files [root]
  (let [f (io/file root)]
    (if (.isFile f) [f] (filter #(str/ends-with? (.getName ^java.io.File %) ".clj") (file-seq f)))))

(defn read-forms [^java.io.File f]
  (let [src (slurp f)
        rdr (rt/indexing-push-back-reader src 1 (.getPath f))
        ns-form (atom nil)]
    (binding [r/*read-eval* false
              r/*alias-map* (fn [_] 'x)
              *ns* (create-ns 'scratch.sites)]
      (loop [out []]
        (let [form (r/read {:eof ::eof :read-cond :allow :features #{:clj}} rdr)]
          (if (= form ::eof) out (recur (conj out form))))))))

(def coord-syms '#{t/X t/Y t/R t/G t/B X Y R G B api/X api/Y api/R api/G api/B})
(def coord? (fn [x] (or (contains? coord-syms x) (and (integer? x) (<= 0 x 4)))))
(def point-makers '#{t/make-point t/blanked-point t/update-point-xy t/update-point-rgb t/clamp-point-xy
                     make-point blanked-point update-point-xy update-point-rgb})
(def binders '#{let loop when-let if-let when-some if-some doseq for binding with-open dotimes let*})
(def fns '#{fn defn defn- fn* letfn})

(def hits (atom []))
(defn hit! [cat file form & [note]]
  (swap! hits conj {:cat cat :file file :line (:line (meta form)) :form (let [s (pr-str form)] (subs s 0 (min 90 (count s)))) :note note}))

(defn seq-pattern? [x] (and (vector? x) (some symbol? x) (not (some #{'&} (take 1 x)))))

(defn walk-bindings [file pat]
  (cond
    (vector? pat) (do (when (and (>= (count (remove #{'& :as} pat)) 2) (every? #(or (symbol? %) (vector? %) (map? %) (keyword? %)) pat))
                        (hit! :destructure file pat))
                      (doseq [p pat] (walk-bindings file p)))
    (map? pat) (doseq [[k v] pat] (when (or (vector? k) (map? k)) (walk-bindings file k)))
    :else nil))

(defn walk [file form]
  (cond
    (seq? form)
    (let [[op & args] form]
      (cond
        (and (= op 'nth) (coord? (second args))) (hit! :nth-const file form)
        (and (= op 'get) (coord? (second args))) (hit! :get-const file form)
        (and (symbol? op) (not (namespace op)) (= 1 (count args)) (contains? coord-syms (first args))
             (not (#{'nth 'get 'inc 'dec 'int 'long 'double} op)))
        (hit! :invoke-const file form)
        (and (seq? op) (= 1 (count args)) (contains? coord-syms (first args))) (hit! :invoke-const file form)
        (= op 'vector?) (hit! :vector? file form)
        (= op 'subvec) (hit! :subvec file form)
        (= op 'peek) (hit! :peek file form)
        (= op 't/blanked?) (hit! :blanked? file form)
        (contains? point-makers op) (hit! :maker file form)
        (= op 'conj!) (hit! :conj! file form)
        (and (= op 'into) (vector? (first args))) (hit! :into-vec file form)
        (#{'mapv 'filterv} op) (hit! :mapv file form)
        :else nil)
      (when (and (not (#{'nth 'get} op)) (some #(contains? coord-syms %) args)
                 (not (and (symbol? op) (not (namespace op)) (= 1 (count args)))))
        (hit! :other-coord-use file form))
      (when (contains? binders op)
        (let [bv (first args)]
          (when (vector? bv) (doseq [[pat _] (partition 2 bv)] (walk-bindings file pat)))))
      (when (contains? fns op)
        (doseq [x args]
          (cond (vector? x) (doseq [p x] (walk-bindings file p))
                (and (seq? x) (vector? (first x))) (doseq [p (first x)] (walk-bindings file p)))))
      (doseq [a form] (walk file a)))

    (vector? form)
    (do (when (and (= 5 (count form)) (not-any? #(or (string? %) (keyword? %) (vector? %) (map? %)) form)
                   (some #(or (number? %) (seq? %)) form))
          (hit! :literal-5 file form))
        (doseq [a form] (walk file a)))

    (map? form) (doseq [[k v] form] (walk file k) (walk file v))
    (set? form) (doseq [a form] (walk file a))
    :else nil))

(doseq [root roots, f (clj-files root)]
  (let [file (str/replace (.getPath ^java.io.File f) "src/laser_show/" "")]
    (try (doseq [form (read-forms f)] (walk file form))
         (catch Exception e (println "READ FAIL" file (.getMessage e))))))

(defn area [file] (first (str/split file #"/")))

(println "== counts by category and area ==")
(doseq [[cat hs] (sort-by key (group-by :cat @hits))]
  (println (format "%-16s %4d  %s" (name cat) (count hs)
                   (pr-str (into (sorted-map) (frequencies (map (comp area :file) hs)))))))

(println "\n== sites ==")
(doseq [[cat hs] (sort-by key (group-by :cat @hits))
        :when (not (#{:conj! :mapv} cat))]
  (println "--" (name cat))
  (doseq [{:keys [file line form]} (sort-by (juxt :file :line) hs)]
    (println (format "  %s:%s  %s" file line form))))
(shutdown-agents)
(System/exit 0)
