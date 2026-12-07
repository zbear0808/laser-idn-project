;; dtype-next 11.027: what its buffers and tensors do as points and frames.
;; Run from fcr4's root:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -Sdeps "$(cat scratch/deps.edn)" -M:mac-arm:dev:dtype -i scratch/fc_dtype.clj
(require '[tech.v3.datatype :as dtype]
         '[tech.v3.datatype.functional :as dfn]
         '[tech.v3.tensor :as dtt]
         '[laser-show.animation.types :as t]
         '[laser-show.animation.safety :as safety]
         '[laser-show.idn.frame-rules :as frame-rules])
(import '[com.sun.management ThreadMXBean]
        '[java.lang.management ManagementFactory])
(set! *warn-on-reflection* true)

(def ^ThreadMXBean tmx (ManagementFactory/getThreadMXBean))
(defn alloc ^long [] (.getCurrentThreadAllocatedBytes tmx))
(def ^{:tag 'objects} sink (object-array 1))
(defn bytes-per-call ^double [f ^long warm ^long reps]
  (let [^clojure.lang.IFn f f]
    (dotimes [_ warm] (aset sink 0 (.invoke f)))
    (let [b0 (alloc)]
      (dotimes [_ reps] (aset sink 0 (.invoke f)))
      (/ (double (- (alloc) b0)) reps))))

(def lit [0.5 -0.25 1.0 0.0 0.75])
(defmacro try-> [& body] `(try ~@body (catch Throwable e# (symbol (str "THROWS:" (.getSimpleName (class e#)))))))

(let [p (dtype/->buffer (double-array lit))
      n 1000
      a (double-array (* 5 n))
      t (dtt/reshape a [n 5])]
  (println "point:" (class p))
  (doseq [[k v] (array-map
                 :vector? (try-> (vector? p))
                 := (try-> [(= p lit) (= lit p)])
                 :hash= (try-> (= (hash p) (hash lit)))
                 :nth (try-> (nth p 0))
                 :invoke (try-> (p t/X))
                 :get (try-> (get p t/X))
                 :destructure (try-> (let [[x y] p] [x y]))
                 :assoc (try-> (class (assoc p 2 0.0)))
                 :pr-str (try-> (pr-str p))
                 :t-blanked? (try-> (t/blanked? p))
                 :safety-keeps-it? (try-> (= 2 (count (safety/apply-safety {:limit [-0.9 -0.9 0.9 0.9]} [p p]))))
                 :sanitize-keeps-it? (try-> (= 2 (count (frame-rules/sanitize-frame [p p])))))]
    (println (format "  %-18s %s" (name k) (pr-str v))))
  (println "tensor [n 5]:" (class t) "| row:" (class (nth t 0)) "| vector? row" (vector? (nth t 0)))
  (println "bytes: ->buffer of a double[5]" (bytes-per-call #(dtype/->buffer (double-array 5)) 20000 10000)
           "| make-container :float64 5" (bytes-per-call #(dtype/make-container :float64 5) 20000 10000)
           "| reshape double[5000] [1000 5]" (bytes-per-call #(dtt/reshape a [n 5]) 2000 1000)
           "| (nth tensor i), a row" (bytes-per-call #(nth t 7) 20000 10000)
           "| (.ndReadDouble t i k)" (bytes-per-call #(.ndReadDouble ^tech.v3.datatype.NDBuffer t 7 1) 20000 10000)
           "| dfn/* a column of 1000 by 1.1" (bytes-per-call #(dtype/clone (dfn/* (dtt/select t :all 0) 1.1)) 200 100)))
(shutdown-agents)
(System/exit 0)
