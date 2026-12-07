;; Bytes and time per point to make and to read, for each candidate point and
;; frame representation, on a 1,000-point frame of random coordinates.
;; Run from fcr4's root (bytes only, exact counts):
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -Sdeps "$(cat scratch/deps.edn)" -M:mac-arm:dev:fcj -i scratch/fc_cost.clj
;; With the defaults, and the wall-clock timings (hold the shared lock):
;;   clj -J-Dfc.time=true -Sdeps "$(cat scratch/deps.edn)" -M:mac-arm:dev:fcj -i scratch/fc_cost.clj
(load-file "scratch/fc_types.clj")
(require '[fc.types :as ft]
         '[ham-fisted.api :as hamf]
         '[laser-show.animation.types :as t])
(import '[fc.types VP5 PtView IPoint FlatFrame]
        '[fcj FlatPoint]
        '[ham_fisted ArrayLists$DoubleArraySubList]
        '[clojure.lang IFn]
        '[com.sun.management ThreadMXBean]
        '[java.lang.management ManagementFactory])

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^ThreadMXBean tmx (ManagementFactory/getThreadMXBean))
(defn alloc ^long [] (.getCurrentThreadAllocatedBytes tmx))
(def ^{:tag 'objects} sink (object-array 1))

(def ^:const N 1000)
(def ^{:tag 'doubles} src
  (let [r (java.util.Random. 42) a (double-array (* 5 N))]
    (dotimes [i (* 5 N)] (aset a i (- (* 2.0 (.nextDouble r)) 1.0)))
    a))

;; Making a frame of N points from src

(defn make-pv [^doubles s]
  (loop [i 0 out (transient [])]
    (if (== i N)
      (persistent! out)
      (let [j (* 5 i)]
        (recur (inc i) (conj! out [(aget s j) (aget s (+ j 1)) (aget s (+ j 2)) (aget s (+ j 3)) (aget s (+ j 4))]))))))

(defn make-pv-make-point [^doubles s]
  (loop [i 0 out (transient [])]
    (if (== i N)
      (persistent! out)
      (let [j (* 5 i)]
        (recur (inc i) (conj! out (t/make-point (aget s j) (aget s (+ j 1)) (aget s (+ j 2)) (aget s (+ j 3)) (aget s (+ j 4)))))))))

(defn make-vof-api [^doubles s]
  (loop [i 0 out (transient [])]
    (if (== i N)
      (persistent! out)
      (let [j (* 5 i)]
        (recur (inc i) (conj! out (vector-of :double (aget s j) (aget s (+ j 1)) (aget s (+ j 2)) (aget s (+ j 3)) (aget s (+ j 4)))))))))

(defn make-vof [^doubles s]
  (loop [i 0 out (transient [])]
    (if (== i N)
      (persistent! out)
      (let [j (* 5 i)]
        (recur (inc i) (conj! out (ft/vof5 (aget s j) (aget s (+ j 1)) (aget s (+ j 2)) (aget s (+ j 3)) (aget s (+ j 4)))))))))

(defn make-vp5 [^doubles s]
  (loop [i 0 out (transient [])]
    (if (== i N)
      (persistent! out)
      (let [j (* 5 i)]
        (recur (inc i) (conj! out (VP5. (aget s j) (aget s (+ j 1)) (aget s (+ j 2)) (aget s (+ j 3)) (aget s (+ j 4)) nil)))))))

(defn make-java-point [^doubles s]
  (loop [i 0 out (transient [])]
    (if (== i N)
      (persistent! out)
      (let [j (* 5 i)]
        (recur (inc i) (conj! out (FlatPoint/of (aget s j) (aget s (+ j 1)) (aget s (+ j 2)) (aget s (+ j 3)) (aget s (+ j 4)))))))))

(defn make-hamf [^doubles s]
  (loop [i 0 out (transient [])]
    (if (== i N)
      (persistent! out)
      (let [j (* 5 i)
            a (double-array 5)]
        (aset a 0 (aget s j)) (aset a 1 (aget s (+ j 1))) (aset a 2 (aget s (+ j 2)))
        (aset a 3 (aget s (+ j 3))) (aset a 4 (aget s (+ j 4)))
        (recur (inc i) (conj! out (ArrayLists$DoubleArraySubList. a 0 5 nil)))))))

(defn make-flat [^doubles s]
  (let [a (double-array (* 5 N))]
    (dotimes [j (* 5 N)] (aset a j (aget s j)))
    (FlatFrame. a N nil)))

(defn make-flat-java [^doubles s]
  (let [a (double-array (* 5 N))]
    (dotimes [j (* 5 N)] (aset a j (aget s j)))
    (fcj.FlatFrame. a N)))

;; Reading every point's five values: nth plus double, as most readers do

(defmacro defread
  "A fn of a frame: the sum over its points p of sum-expr. Each one its own
   class, so each call site in it has a type profile of its own (RT/nth's
   is shared by every caller in the JVM)."
  [name [p] sum-expr]
  `(defn ~name ^double [frame#]
     (let [n# (count frame#)]
       (loop [i# 0 acc# 0.0]
         (if (== i# n#)
           acc#
           (let [~p (nth frame# i#)]
             (recur (inc i#) (+ acc# ~sum-expr))))))))

(defmacro def-read-styles
  "read-nth-<suffix>: (nth p k) through RT/nth; read-invoke-<suffix>:
   (p t/X), a call site of its own; read-indexed-<suffix>: (.nth ^Indexed p k),
   a call site of its own; read-destructure-<suffix>: [x y r g b]."
  [suffix]
  (let [nm (fn [style] (symbol (str "read-" style "-" suffix)))
        p (gensym "p")
        ip (with-meta (gensym "ip") {:tag 'clojure.lang.Indexed})]
    `(do
       (defread ~(nm "nth") [~p]
         (+ (double (nth ~p 0)) (double (nth ~p 1)) (double (nth ~p 2)) (double (nth ~p 3)) (double (nth ~p 4))))
       (defread ~(nm "invoke") [~p]
         (+ (double (~p t/X)) (double (~p t/Y)) (double (~p t/R)) (double (~p t/G)) (double (~p t/B))))
       (defread ~(nm "indexed") [~p]
         (let [~ip ~p]
           (+ (double (.nth ~ip 0)) (double (.nth ~ip 1)) (double (.nth ~ip 2)) (double (.nth ~ip 3)) (double (.nth ~ip 4)))))
       (defread ~(nm "destructure") [~p]
         (let [[x# y# r# g# b#] ~p]
           (+ (double x#) (double y#) (double r#) (double g#) (double b#)))))))

(def-read-styles pv)
(def-read-styles vof)
(def-read-styles vp5)
(def-read-styles java)
(def-read-styles hamf)
(def-read-styles flat)
(def-read-styles flatjava)
(def-read-styles flatproxy)
(def-read-styles mixed2)
(def-read-styles mixed4)

(defn read-reduce ^double [frame]
  (double (reduce (fn [acc p] (+ (double acc) (double (nth p 0)) (double (nth p 1)) (double (nth p 2))
                                 (double (nth p 3)) (double (nth p 4))))
                  0.0 frame)))

(defn read-vof-hinted ^double [frame]
  (let [n (count frame)]
    (loop [i 0 acc 0.0]
      (if (== i n)
        acc
        (let [p (nth frame i)]
          (recur (inc i) (+ acc (ft/vof-get p 0) (ft/vof-get p 1) (ft/vof-get p 2) (ft/vof-get p 3) (ft/vof-get p 4))))))))

(defn read-vp5-hinted ^double [frame]
  (let [n (count frame)]
    (loop [i 0 acc 0.0]
      (if (== i n)
        acc
        (let [^VP5 p (nth frame i)]
          (recur (inc i) (+ acc (.-x p) (.-y p) (.-r p) (.-g p) (.-b p))))))))

(defn read-ipoint ^double [frame]
  (let [n (count frame)]
    (loop [i 0 acc 0.0]
      (if (== i n)
        acc
        (let [^IPoint p (nth frame i)]
          (recur (inc i) (+ acc (.getd p 0) (.getd p 1) (.getd p 2) (.getd p 3) (.getd p 4))))))))

(defn read-java-hinted ^double [frame]
  (let [n (count frame)]
    (loop [i 0 acc 0.0]
      (if (== i n)
        acc
        (let [^FlatPoint p (nth frame i)]
          (recur (inc i) (+ acc (.getd p 0) (.getd p 1) (.getd p 2) (.getd p 3) (.getd p 4))))))))

(defn read-hamf-hinted ^double [frame]
  (let [n (count frame)]
    (loop [i 0 acc 0.0]
      (if (== i n)
        acc
        (let [^ArrayLists$DoubleArraySubList p (nth frame i)]
          (recur (inc i) (+ acc (.getDouble p 0) (.getDouble p 1) (.getDouble p 2) (.getDouble p 3) (.getDouble p 4))))))))

(defn read-flat-array ^double [^FlatFrame f]
  (let [^doubles a (.-a f) n (* 5 (.-n f))]
    (loop [j 0 acc 0.0]
      (if (== j n) acc (recur (inc j) (+ acc (aget a j)))))))

(defn read-flat-java ^double [^fcj.FlatFrame f]
  (let [n (.-n f)]
    (loop [i 0 acc 0.0]
      (if (== i n)
        acc
        (recur (inc i) (+ acc (.getd f i 0) (.getd f i 1) (.getd f i 2) (.getd f i 3) (.getd f i 4)))))))

;; Scale (make and read): x × 1.1 and y × 0.9 clamped to -1..1, colour kept,
;; as t/update-point-xy does today

(defn- clamp1 ^double [^double v] (if (Double/isFinite v) (Math/clamp v -1.0 1.0) v))

(defn scale-pv [frame]
  (mapv (fn [p] (t/update-point-xy p (* 1.1 (double (p t/X))) (* 0.9 (double (p t/Y))))) frame))

(defn scale-vof [frame]
  (mapv (fn [p] (ft/vof5 (clamp1 (* 1.1 (ft/vof-get p 0))) (clamp1 (* 0.9 (ft/vof-get p 1)))
                         (ft/vof-get p 2) (ft/vof-get p 3) (ft/vof-get p 4)))
        frame))

(defn scale-vof-unhinted [frame]
  (mapv (fn [p] (ft/vof5 (clamp1 (* 1.1 (double (p t/X)))) (clamp1 (* 0.9 (double (p t/Y))))
                         (p t/R) (p t/G) (p t/B)))
        frame))

(defn scale-vp5 [frame]
  (mapv (fn [^VP5 p] (VP5. (clamp1 (* 1.1 (.-x p))) (clamp1 (* 0.9 (.-y p))) (.-r p) (.-g p) (.-b p) nil)) frame))

(defn scale-vp5-unhinted [frame]
  (mapv (fn [p] (VP5. (clamp1 (* 1.1 (double (p t/X)))) (clamp1 (* 0.9 (double (p t/Y))))
                      (double (p t/R)) (double (p t/G)) (double (p t/B)) nil))
        frame))

(defn scale-flat [^FlatFrame f]
  (let [^doubles a (.-a f) n (.-n f) b (double-array (* 5 n))]
    (dotimes [i n]
      (let [j (* 5 i)]
        (aset b j (clamp1 (* 1.1 (aget a j))))
        (aset b (+ j 1) (clamp1 (* 0.9 (aget a (+ j 1)))))
        (aset b (+ j 2) (aget a (+ j 2)))
        (aset b (+ j 3) (aget a (+ j 3)))
        (aset b (+ j 4) (aget a (+ j 4)))))
    (FlatFrame. b n nil)))

(defn scale-hamf [frame]
  (mapv (fn [^ArrayLists$DoubleArraySubList p]
          (let [a (double-array 5)]
            (aset a 0 (clamp1 (* 1.1 (.getDouble p 0)))) (aset a 1 (clamp1 (* 0.9 (.getDouble p 1))))
            (aset a 2 (.getDouble p 2)) (aset a 3 (.getDouble p 3)) (aset a 4 (.getDouble p 4))
            (ArrayLists$DoubleArraySubList. a 0 5 nil)))
        frame))

;; One point alone, kept

(def ^{:tag 'doubles} p5 (double-array [0.5 -0.25 1.0 0.0 0.75]))
(defn one-pv [] [(aget p5 0) (aget p5 1) (aget p5 2) (aget p5 3) (aget p5 4)])
(defn one-vof [] (ft/vof5 (aget p5 0) (aget p5 1) (aget p5 2) (aget p5 3) (aget p5 4)))
(defn one-vof-api [] (vector-of :double (aget p5 0) (aget p5 1) (aget p5 2) (aget p5 3) (aget p5 4)))
(defn one-vp5 [] (VP5. (aget p5 0) (aget p5 1) (aget p5 2) (aget p5 3) (aget p5 4) nil))
(defn one-java [] (FlatPoint/of (aget p5 0) (aget p5 1) (aget p5 2) (aget p5 3) (aget p5 4)))
(defn one-hamf [] (ArrayLists$DoubleArraySubList. (aclone p5) 0 5 nil))
(defn one-view [] (PtView. p5 0))
(defn one-java-view [] (FlatPoint. p5 0))

;; The harness

(defn bytes-per-call ^double [f ^long warm ^long reps]
  (let [^IFn f f]
    (dotimes [_ warm] (aset sink 0 (.invoke f)))
    (let [b0 (alloc)]
      (dotimes [_ reps] (aset sink 0 (.invoke f)))
      (/ (double (- (alloc) b0)) reps))))

(defn ns-per-call
  "Median and min ns per call over 15 samples of ~20 ms, after 1 s of warm-up."
  [f]
  (let [^IFn f f
        end (+ (System/nanoTime) 1000000000)]
    (while (< (System/nanoTime) end) (aset sink 0 (.invoke f)))
    (let [t0 (System/nanoTime)
          _ (dotimes [_ 20] (aset sink 0 (.invoke f)))
          per (/ (double (- (System/nanoTime) t0)) 20.0)
          k (max 1 (long (/ 2.0e7 per)))
          samples (sort (for [_ (range 15)]
                          (let [t0 (System/nanoTime)]
                            (dotimes [_ k] (aset sink 0 (.invoke f)))
                            (/ (double (- (System/nanoTime) t0)) k))))]
      [(nth samples 7) (first samples)])))

(def frames
  {:pv (make-pv src) :vof (make-vof src) :vp5 (make-vp5 src) :java (make-java-point src)
   :hamf (make-hamf src) :flat (make-flat src) :flat-java (make-flat-java src)
   :flat-proxy (ft/proxy-frame (.-a ^FlatFrame (make-flat src)) N)
   :mixed2 (vec (map-indexed (fn [i p] (if (even? i) p (into [] p))) (make-vp5 src)))
   :mixed4 (vec (map-indexed (fn [i p] (case (int (mod i 4)) 0 (into [] p) 1 p 2 (apply vector-of :double p) (PtView. (double-array p) 0)))
                             (make-vp5 src)))})

(def cases
  [["point alone" "pv [x y r g b]" one-pv 1]
   ["point alone" "vector-of :double (API, 5 args)" one-vof-api 1]
   ["point alone" "vector-of :double (Vec ctor)" one-vof 1]
   ["point alone" "VP5 deftype" one-vp5 1]
   ["point alone" "Java FlatPoint (own array)" one-java 1]
   ["point alone" "hamf DoubleArraySubList (own array)" one-hamf 1]
   ["point alone" "PtView of a shared array" one-view 1]
   ["point alone" "Java FlatPoint view" one-java-view 1]
   ["make frame" "pv literal" #(make-pv src) N]
   ["make frame" "pv t/make-point" #(make-pv-make-point src) N]
   ["make frame" "vector-of API" #(make-vof-api src) N]
   ["make frame" "vector-of Vec ctor" #(make-vof src) N]
   ["make frame" "VP5" #(make-vp5 src) N]
   ["make frame" "Java FlatPoint" #(make-java-point src) N]
   ["make frame" "hamf DoubleArraySubList" #(make-hamf src) N]
   ["make frame" "flat double[5n] + FlatFrame" #(make-flat src) N]
   ["make frame" "flat double[5n] + Java FlatFrame" #(make-flat-java src) N]
   ["read nth+double" "pv" #(read-nth-pv (:pv frames)) N]
   ["read nth+double" "vector-of" #(read-nth-vof (:vof frames)) N]
   ["read nth+double" "VP5" #(read-nth-vp5 (:vp5 frames)) N]
   ["read nth+double" "Java FlatPoint" #(read-nth-java (:java frames)) N]
   ["read nth+double" "hamf" #(read-nth-hamf (:hamf frames)) N]
   ["read nth+double" "flat FlatFrame (PtView)" #(read-nth-flat (:flat frames)) N]
   ["read nth+double" "flat Java FlatFrame" #(read-nth-flatjava (:flat-java frames)) N]
   ["read nth+double" "flat proxy frame" #(read-nth-flatproxy (:flat-proxy frames)) N]
   ["read nth+double" "PV and VP5 alternating" #(read-nth-mixed2 (:mixed2 frames)) N]
   ["read nth+double" "PV, VP5, Vec, PtView" #(read-nth-mixed4 (:mixed4 frames)) N]
   ["read (p t/X)" "pv" #(read-invoke-pv (:pv frames)) N]
   ["read (p t/X)" "vector-of" #(read-invoke-vof (:vof frames)) N]
   ["read (p t/X)" "VP5" #(read-invoke-vp5 (:vp5 frames)) N]
   ["read (p t/X)" "Java FlatPoint" #(read-invoke-java (:java frames)) N]
   ["read (p t/X)" "hamf" #(read-invoke-hamf (:hamf frames)) N]
   ["read (p t/X)" "flat FlatFrame (PtView)" #(read-invoke-flat (:flat frames)) N]
   ["read (p t/X)" "flat Java FlatFrame" #(read-invoke-flatjava (:flat-java frames)) N]
   ["read (p t/X)" "flat proxy frame" #(read-invoke-flatproxy (:flat-proxy frames)) N]
   ["read (p t/X)" "PV and VP5 alternating" #(read-invoke-mixed2 (:mixed2 frames)) N]
   ["read (p t/X)" "PV, VP5, Vec, PtView" #(read-invoke-mixed4 (:mixed4 frames)) N]
   ["read .nth ^Indexed" "pv" #(read-indexed-pv (:pv frames)) N]
   ["read .nth ^Indexed" "vector-of" #(read-indexed-vof (:vof frames)) N]
   ["read .nth ^Indexed" "VP5" #(read-indexed-vp5 (:vp5 frames)) N]
   ["read .nth ^Indexed" "Java FlatPoint" #(read-indexed-java (:java frames)) N]
   ["read .nth ^Indexed" "hamf" #(read-indexed-hamf (:hamf frames)) N]
   ["read .nth ^Indexed" "flat FlatFrame (PtView)" #(read-indexed-flat (:flat frames)) N]
   ["read .nth ^Indexed" "flat Java FlatFrame" #(read-indexed-flatjava (:flat-java frames)) N]
   ["read .nth ^Indexed" "flat proxy frame" #(read-indexed-flatproxy (:flat-proxy frames)) N]
   ["read .nth ^Indexed" "PV and VP5 alternating" #(read-indexed-mixed2 (:mixed2 frames)) N]
   ["read .nth ^Indexed" "PV, VP5, Vec, PtView" #(read-indexed-mixed4 (:mixed4 frames)) N]
   ["read destructure" "pv" #(read-destructure-pv (:pv frames)) N]
   ["read destructure" "vector-of" #(read-destructure-vof (:vof frames)) N]
   ["read destructure" "VP5" #(read-destructure-vp5 (:vp5 frames)) N]
   ["read destructure" "Java FlatPoint" #(read-destructure-java (:java frames)) N]
   ["read destructure" "hamf" #(read-destructure-hamf (:hamf frames)) N]
   ["read destructure" "flat FlatFrame (PtView)" #(read-destructure-flat (:flat frames)) N]
   ["read destructure" "flat Java FlatFrame" #(read-destructure-flatjava (:flat-java frames)) N]
   ["read destructure" "flat proxy frame" #(read-destructure-flatproxy (:flat-proxy frames)) N]
   ["read destructure" "PV and VP5 alternating" #(read-destructure-mixed2 (:mixed2 frames)) N]
   ["read destructure" "PV, VP5, Vec, PtView" #(read-destructure-mixed4 (:mixed4 frames)) N]
   ["read reduce" "pv" #(read-reduce (:pv frames)) N]
   ["read reduce" "VP5" #(read-reduce (:vp5 frames)) N]
   ["read hinted" "vector-of (.-tail)" #(read-vof-hinted (:vof frames)) N]
   ["read hinted" "VP5 (.-x)" #(read-vp5-hinted (:vp5 frames)) N]
   ["read hinted" "VP5 (IPoint .getd)" #(read-ipoint (:vp5 frames)) N]
   ["read hinted" "Java FlatPoint (.getd)" #(read-java-hinted (:java frames)) N]
   ["read hinted" "hamf (.getDouble)" #(read-hamf-hinted (:hamf frames)) N]
   ["read hinted" "flat FlatFrame, PtView (IPoint .getd)" #(read-ipoint (:flat frames)) N]
   ["read hinted" "flat aget" #(read-flat-array (:flat frames)) N]
   ["read hinted" "flat Java FlatFrame (.getd f i k)" #(read-flat-java (:flat-java frames)) N]
   ["scale" "pv (t/update-point-xy)" #(scale-pv (:pv frames)) N]
   ["scale" "vector-of hinted" #(scale-vof (:vof frames)) N]
   ["scale" "vector-of unhinted reads" #(scale-vof-unhinted (:vof frames)) N]
   ["scale" "VP5 hinted" #(scale-vp5 (:vp5 frames)) N]
   ["scale" "VP5 unhinted reads" #(scale-vp5-unhinted (:vp5 frames)) N]
   ["scale" "hamf hinted" #(scale-hamf (:hamf frames)) N]
   ["scale" "flat double[5n]" #(scale-flat (:flat frames)) N]])

(def time? (Boolean/getBoolean "fc.time"))

(println "Java" (System/getProperty "java.version")
         "| GC" (mapv #(.getName ^java.lang.management.GarbageCollectorMXBean %) (ManagementFactory/getGarbageCollectorMXBeans))
         "| EA off?" (some #(= % "-XX:-DoEscapeAnalysis") (.getInputArguments (ManagementFactory/getRuntimeMXBean)))
         "| compact headers?" (some #(= % "-XX:+UseCompactObjectHeaders") (.getInputArguments (ManagementFactory/getRuntimeMXBean))) "| load" (.getSystemLoadAverage (ManagementFactory/getOperatingSystemMXBean)))
(println (format "%-18s %-40s %10s %10s %10s" "what" "how" "B/point" "ns/point" "min ns/pt"))
(def only (some-> (System/getProperty "fc.only") re-pattern))
(doseq [[what how f per] cases
        :when (or (nil? only) (re-find only (str what " " how)))]
  (let [per (long per)
        b (/ (bytes-per-call f (if (== per 1) 200000 3000) (if (== per 1) 100000 500)) per)
        [med mn] (if time? (ns-per-call f) [Double/NaN Double/NaN])]
    (println (format "%-18s %-40s %10.1f %10.2f %10.2f" what how b (/ (double med) per) (/ (double mn) per)))))
(println "load" (.getSystemLoadAverage (ManagementFactory/getOperatingSystemMXBean)))
(shutdown-agents)
(System/exit 0)
