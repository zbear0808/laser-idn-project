(ns laser-show.animation.frame-test
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.show-time :as show-time]
            [laser-show.animation.strokes :as strokes]
            [laser-show.animation.svg :as svg]
            [laser-show.animation.types :as t]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.frame-rules-as-before-test :as as-before]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.input.store :as store]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.test-support.rigs :as rigs]
            [laser-show.test-support.walk :as walk])
  (:import [clojure.lang IFn Indexed]
           [java.io File]
           [java.nio ByteBuffer]
           [java.nio.file Files]
           [java.util SplittableRandom]))

(def ^:private frame-seeds (walk/seeds "FRAME_FUZZ" [20261219]))

(defn- api-read-as-before
  [fr ^long i ^long c]
  (double (nth (nth fr i) c)))

(defn- stream-read-as-before
  [fr ^long i ^long c]
  (let [point (nth fr i)
        ^Indexed p (if (instance? Indexed point)
                     point
                     (let [^IFn f point]
                       [(f t/X) (f t/Y) (f t/R) (f t/G) (f t/B)]))]
    (double (.nth p (int c)))))

(defn- sf-read-as-before
  [fr ^long i ^long c]
  (let [point (nth fr i)]
    (double (nth point c))))

(defn- sf-dark-as-before
  [fr ^long i]
  (t/blanked? (nth fr i)))

(defn- outcome [f]
  (try {:value (f)} (catch Throwable e {:throws (class e)})))

(defn- bits [v]
  (if (double? v) (Double/doubleToLongBits v) v))

(def ^:private readers
  [[:x frame/x] [:y frame/y] [:r frame/r] [:g frame/g] [:b frame/b]])

(defn- point-differences
  [fr ^long i]
  (let [pt (nth fr i)]
    (into []
          cat
          [(for [[c [k read]] (map-indexed vector readers)
                 :let [new (outcome #(read fr i))
                       checked (outcome #(double (cue-timing/finite (get pt c))))]
                 [old-name old] [[:api (outcome #(api-read-as-before fr i c))]
                                 [:stream (outcome #(stream-read-as-before fr i c))]
                                 [:sf (outcome #(sf-read-as-before fr i c))]
                                 [:sanitize-checked checked]]
                 :when (and (contains? old :value)
                            (not= (bits (:value old)) (bits (:value new))))]
             [k old-name old new])
           (for [c (range 5)
                 :let [old (outcome #(t/channel pt c))
                       new (outcome #(frame/channel fr i c))]
                 :when (and (contains? old :value) (not= (bits (:value old)) (bits (:value new))))]
             [:channel c old new])
           (for [[k old new] [[:blanked (outcome #(sf-dark-as-before fr i)) (outcome #(frame/blanked-at? fr i))]
                              [:drawn (outcome #(t/drawn? pt)) (outcome #(frame/drawn-at? fr i))]]
                 :when (and (contains? old :value) (not= old new))]
             [k old new])])))

(deftest accessors-read-as-each-old-reader-test
  (doseq [seed frame-seeds]
    (let [rng (SplittableRandom. (long seed))
          problems (volatile! [])
          points (volatile! 0)]
      (dotimes [_ 4000]
        (let [in (#'as-before/p4-frame rng)
              fr (try (frame-rules/sanitize-frame in) (catch Throwable _ nil))]
          (when fr
            (is (== (count fr) (frame/n fr)))
            (dotimes [i (count fr)]
              (vswap! points inc)
              (when-let [diffs (not-empty (point-differences fr i))]
                (vswap! problems conj (pr-str {:point (nth fr i) :differences diffs})))))))
      (when (seq @problems)
        (println (str "FRAME ACCESSOR FAILURE, seed " seed " (FRAME_FUZZ_SEED=" seed "):\n"
                      (str/join "\n" (take 10 @problems)))))
      (is (empty? @problems) (str "seed " seed ": " (first @problems)))
      (is (< 20000 (long @points)) "the sanitized frames held enough points"))))

(deftest accessors-read-odd-points-test
  (let [fr [[0.1 0.2 0.3 0.4 0.5]
            (double-array [0.5 -0.5 1.0 0.0 0.0])
            (vector-of :double 0.25 0.75 0.0 0.0 0.0)
            [1 1/2 0 0 1 :extra]
            [0.0 nil "1" 0.0 0.0]]]
    (is (= 5 (frame/n fr)))
    (is (= [0.1 0.2 0.3 0.4 0.5] (mapv #(% fr 0) [frame/x frame/y frame/r frame/g frame/b])))
    (is (= [0.5 -0.5 1.0 0.0 0.0] (mapv #(% fr 1) [frame/x frame/y frame/r frame/g frame/b])) "an array point")
    (is (= [0.25 0.75] [(frame/x fr 2) (frame/y fr 2)]))
    (is (= [1.0 0.5 0.0 0.0 1.0] (mapv #(% fr 3) [frame/x frame/y frame/r frame/g frame/b])))
    (is (true? (frame/blanked-at? fr 2)))
    (is (false? (frame/blanked-at? fr 3)))
    (is (true? (frame/drawn-at? fr 0)))
    (is (false? (frame/drawn-at? fr 4)) "no number at y")
    (is (Double/isNaN (frame/channel fr 4 t/Y)))
    (is (Double/isNaN (frame/channel fr 4 t/R)) "text is no number")
    (is (== 0.5 (frame/channel fr 3 t/Y)))
    (is (thrown? IndexOutOfBoundsException (frame/x fr 5)))
    (testing "point i as a vector"
      (is (identical? (nth fr 0) (frame/point fr 0)))
      (is (= [0.5 -0.5 1.0 0.0 0.0] (frame/point fr 1)))
      (is (vector? (frame/point fr 1))))
    (testing "the frame as vectors"
      (is (= [[0.1 0.2 0.3 0.4 0.5] [0.5 -0.5 1.0 0.0 0.0]] (subvec (frame/->vectors fr) 0 2)))
      (is (every? vector? (frame/->vectors fr)))
      (is (identical? (nth fr 3) (nth (frame/->vectors fr) 3)))
      (is (= [] (frame/->vectors [])))
      (is (vector? (frame/->vectors nil))))))

(deftest builder-builds-what-the-makers-made-test
  (let [b (frame/builder 2)
        _ (.add b 0.1 0.2 1.0 0.5 0.0)
        _ (.add b -0.0 0.3 0.0 0.0 0.0)
        out (.build b)]
    (is (frame/frame? out))
    (is (= 2 (frame/n out) (count out)))
    (is (= [[0.1 0.2 1.0 0.5 0.0] [-0.0 0.3 0.0 0.0 0.0]] (frame/->vectors out)))
    (is (= (mapv #(mapv bits %) [(t/make-point 0.1 0.2 1.0 0.5 0.0) (t/make-point -0.0 0.3 0.0 0.0 0.0)])
           (mapv #(mapv bits %) (frame/->vectors out)))
        "bit for bit what make-point makes")
    (is (== (Double/doubleToRawLongBits -0.0) (Double/doubleToRawLongBits (frame/x out 1))) "-0.0 kept"))
  (testing "add stores what it is given: the caller clamps"
    (let [b (frame/builder 1)]
      (.add b 1.5 ##NaN 1.4 -0.2 ##Inf)
      (let [f (.build b)]
        (is (= [1.5 1.4 -0.2 ##Inf] [(frame/x f 0) (frame/r f 0) (frame/g f 0) (frame/b f 0)]))
        (is (Double/isNaN (frame/y f 0))))))
  (testing "it grows past the n it was made for"
    (let [b (frame/builder 1)]
      (dotimes [i 7] (.add b (* 0.1 i) 0.0 1.0 1.0 1.0))
      (let [f (.build b)]
        (is (= (mapv #(* 0.1 %) (range 7)) (mapv #(frame/x f %) (range 7))))
        (is (= [] (.build b)) "built once"))))
  (is (= [] (.build (frame/builder 0))) "no points: the vector []")
  (is (vector? (.build (frame/builder 0))))
  (is (= [] (.build (frame/builder 5))) "none added: []"))

(deftest builder-adds-points-of-a-frame-test
  (let [f (frame/from-vectors [[0.1 0.2 1.0 0.0 0.0] [0.3 0.4 0.0 1.0 0.0] [0.5 0.6 0.0 0.0 1.0]])
        v [[-0.1 -0.2 0.5 0.5 0.5] [1 -1 0 0 1]]
        b (frame/builder 2)]
    (.addPoints b f 1 3)
    (.add b 0.9 0.9 0.0 0.0 0.0)
    (.addPoints b v 0 2)
    (.addPoints b f 2 2)
    (is (= [[0.3 0.4 0.0 1.0 0.0] [0.5 0.6 0.0 0.0 1.0] [0.9 0.9 0.0 0.0 0.0] [-0.1 -0.2 0.5 0.5 0.5] [1.0 -1.0 0.0 0.0 1.0]]
           (frame/->vectors (.build b))))
    (is (= [[0.1 0.2 1.0 0.0 0.0] [0.3 0.4 0.0 1.0 0.0] [0.5 0.6 0.0 0.0 1.0]] (frame/->vectors f)) "its source as it was")
    (is (thrown? IndexOutOfBoundsException (.addPoints (frame/builder 1) f 2 4)))
    (is (thrown? Exception (.addPoints (frame/builder 1) [[nil 0.0 1.0 1.0 1.0]] 0 1)) "a vector's point with no number")))

(defn- contract-seeded-points
  [^SplittableRandom rng]
  (vec (for [_ (range (inc (.nextInt rng 12)))]
         (vec (repeatedly 5 #(case (.nextInt rng 8)
                               0 -0.0 1 0.0 2 ##NaN 3 ##Inf 4 ##-Inf 5 1.0
                               (- (* 2.0 (.nextDouble rng)) 1.0)))))))

(deftest frame-equals-and-hashes-by-its-bits-test
  (doseq [seed frame-seeds]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [_ 500]
        (let [pts (contract-seeded-points rng)
              f (frame/from-vectors pts)
              same (frame/from-vectors pts)]
          (is (= f same) (str "seed " seed ": " (pr-str pts)))
          (is (= (hash f) (hash same) (.hashCode ^Object f)))
          (is (not= f pts) "never = to a vector")
          (is (not= pts f))
          (is (= (mapv #(mapv bits %) pts) (mapv #(mapv bits %) (frame/->vectors f))) "->vectors gives its bits back")
          (let [i (.nextInt rng (count pts))
                c (.nextInt rng 5)
                v (get-in pts [i c])
                other (if (== 0 (Double/doubleToRawLongBits v)) -0.0 0.0)
                changed (frame/from-vectors (assoc-in pts [i c] other))]
            (is (not= f changed) (str "seed " seed ": one double moved, " (pr-str [i c v other]))))))))
  (testing "E10, by bits: -0.0 isn't 0.0, and NaN is NaN"
    (is (not= (frame/from-vectors [[0.0 0.1 1.0 1.0 1.0]]) (frame/from-vectors [[-0.0 0.1 1.0 1.0 1.0]])))
    (is (= (frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]]) (frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]])))
    (is (= #{(frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]])}
           (conj #{(frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]])} (frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]])))))
  (testing "points only: no more and no fewer"
    (is (not= (frame/from-vectors [[0.1 0.1 1.0 1.0 1.0]]) (frame/from-vectors [[0.1 0.1 1.0 1.0 1.0] [0.1 0.1 1.0 1.0 1.0]])))
    (is (= (frame/take (frame/from-vectors [[0.1 0.1 1.0 1.0 1.0] [0.2 0.2 0.0 0.0 0.0]]) 1)
           (frame/from-vectors [[0.1 0.1 1.0 1.0 1.0]]))
        "a Frame sharing a longer array"))
  (testing "metadata as a vector's: kept by with-meta, not part of ="
    (let [f (frame/from-vectors [[0.1 0.2 1.0 1.0 1.0]])
          m (with-meta f {:tick 3})]
      (is (= {:tick 3} (meta m)))
      (is (nil? (meta f)))
      (is (= f m))
      (is (identical? (.-a ^laser_show.animation.frame.Frame f) (.-a ^laser_show.animation.frame.Frame m)) "the same array")
      (is (= {:tick 3 :fit 1} (meta (vary-meta m assoc :fit 1)))))))

(deftest a-frame-is-no-collection-of-points-test
  (let [f (frame/from-vectors [[0.1 0.2 1.0 1.0 1.0] [0.3 0.4 0.0 0.0 0.0]])]
    (is (thrown? IllegalArgumentException (seq f)))
    (is (thrown? Exception (nth f 0)))
    (is (not (vector? f)))
    (is (not (sequential? f)))
    (is (= 2 (count f)) "count, as frame/n")
    (is (= "#frame [[0.1 0.2 1.0 1.0 1.0] [0.3 0.4 0.0 0.0 0.0]]" (pr-str f)))))

(deftest frame-accessors-read-the-array-test
  (let [pts [[0.1 0.2 0.3 0.4 0.5] [-0.0 ##NaN ##Inf 0.0 1e-7] [0.5 -0.5 0.0 0.0 0.0]]
        f (frame/from-vectors pts)
        a (double-array 5)]
    (is (= 3 (frame/n f)))
    (doseq [i (range 3)]
      (is (= (mapv bits (pts i)) (mapv bits [(frame/x f i) (frame/y f i) (frame/r f i) (frame/g f i) (frame/b f i)])))
      (is (= (mapv bits (pts i)) (mapv #(bits (frame/channel f i %)) (range 5))))
      (is (= (mapv bits (pts i)) (mapv bits (frame/point f i))))
      (is (vector? (frame/point f i)))
      (is (= (mapv bits (pts i)) (mapv bits (frame/indexed-at f i))))
      (frame/read-point! f i a)
      (is (= (mapv bits (pts i)) (mapv bits a)))
      (is (= (t/blanked? (pts i)) (frame/blanked-at? f i)) (pr-str (pts i)))
      (is (= (t/drawn? (pts i)) (frame/drawn-at? f i)) (pr-str (pts i))))
    (doseq [read [#(frame/x f %) #(frame/b f %) #(frame/channel f % 0) #(frame/point f %) #(frame/read-point! f % a)]
            i [-1 3 4]]
      (is (thrown? IndexOutOfBoundsException (read i)) (str "point " i)))
    (testing "past n on a shared, longer array"
      (is (thrown? IndexOutOfBoundsException (frame/x (frame/take f 2) 2))))))

(deftest take-keeps-the-first-points-test
  (let [pts [[0.1 0.2 1.0 1.0 1.0] [0.3 0.4 0.0 0.0 0.0] [0.5 0.6 1.0 0.0 0.0]]
        f (frame/from-vectors pts)]
    (is (identical? f (frame/take f 3)))
    (is (identical? f (frame/take f 10)))
    (is (= [] (frame/take f 0)))
    (is (= [] (frame/take f -2)))
    (is (= (subvec pts 0 2) (frame/->vectors (frame/take f 2))))
    (is (frame/frame? (frame/take f 2)))
    (is (= (subvec pts 0 1) (frame/take pts 1)) "a vector's is its subvec")
    (is (identical? pts (frame/take pts 3)))))

(deftest of-doubles-and-from-vectors-test
  (is (= [] (frame/of-doubles (double-array 10) 0)))
  (is (= [[1.0 2.0 3.0 4.0 5.0]] (frame/->vectors (frame/of-doubles (double-array [1 2 3 4 5 6 7 8 9 10]) 1))))
  (is (= [] (frame/from-vectors [])))
  (is (= [] (frame/from-vectors nil)))
  (let [f (frame/from-vectors [[0.1 0.2 1.0 1.0 1.0]])]
    (is (identical? f (frame/from-vectors f))))
  (is (thrown? Exception (frame/from-vectors [[0.1 nil 1.0 1.0 1.0]]))))

(deftest every-point-read-reads-a-channel-the-same-way-test
  (let [points {:vector [0.5 -0.5 1.0 0.0 0.0]
                :map {0 0.5 1 -0.5 2 1.0 3 0.0 4 0.0}
                :double-array (double-array [0.5 -0.5 1.0 0.0 0.0])
                :list (list 0.5 -0.5 1.0 0.0 0.0)}]
    (doseq [[shape p] points
            :let [f [p]]]
      (is (= [0.5 -0.5 1.0 0.0 0.0] (mapv #(frame/channel f 0 %) (range 5))) (str shape ": channel reads as x … b"))
      (is (= [(frame/x f 0) (frame/r f 0)] [0.5 1.0]) (str shape))
      (is (false? (frame/blanked-at? f 0)) (str shape ": lit"))
      (is (true? (frame/drawn-at? f 0)) (str shape ": drawn")))
    (testing "no number is NaN, never a throw"
      (is (Double/isNaN (frame/channel [[nil 0.0 1.0 1.0 1.0]] 0 t/X)))
      (is (Double/isNaN (frame/channel [[0.0 0.0 "x" nil nil]] 0 t/R)))
      (is (Double/isNaN (frame/channel [[0.0 0.0]] 0 t/B)))
      (is (Double/isNaN (frame/channel [{0 0.0}] 0 t/Y)))
      (doseq [p [[nil 0.0 1.0 1.0 1.0] [0.0 0.0 "x" nil nil] [0.0 0.0] {0 0.0}]]
        (is (not (frame/drawn-at? [p] 0)) (pr-str p)))
      (is (not (frame/blanked-at? [[nil 0.0 1.0 1.0 1.0]] 0)) "a bad x with lit colours isn't dark")
      (is (frame/blanked-at? [[0.0 0.0 "x" nil nil]] 0) "no colour number is dark"))))

(deftest read-point-reads-as-x-to-b-test
  (let [a (double-array 5)]
    (doseq [p [[0.5 -0.5 1.0 0.0 0.25] [1 -1 1 0 0] (with-meta [0.1 0.2 0.3 0.4 0.5] {:m 1}) [0.1 0.2 0.3 0.4 0.5 0.6]
               (double-array [0.5 -0.5 1.0 0.0 0.25]) {0 0.5 1 -0.5 2 1.0 3 0.0 4 0.25} (vector-of :double 0.1 0.2 0.3 0.4 0.5)]
            :let [f [[0.0 0.0 0.0 0.0 0.0] p]]]
      (frame/read-point! f 1 a)
      (is (= (mapv #(Double/doubleToLongBits %) [(frame/x f 1) (frame/y f 1) (frame/r f 1) (frame/g f 1) (frame/b f 1)])
             (mapv #(Double/doubleToLongBits %) a))
          (pr-str p)))))

(defn- packed-number-bits [v]
  (if (number? v) (Double/doubleToLongBits (double v)) [(some-> (class v) .getName) v]))

(defn- packed-digest
  [f]
  (if (nil? f)
    :none
    (let [vs (frame/->vectors f)]
      [(count vs) (hash (mapv #(mapv packed-number-bits %) vs))])))

(def ^:private packed-contexts
  [{:time-ms 0.0 :effective-beats 0.0 :accumulated-beats 0.0 :bpm 120.0}
   {:time-ms 1234.5 :effective-beats 2.469 :accumulated-beats 2.469 :bpm 120.0}])

(defn- packed-param-variants
  [preset]
  (let [defaults (presets/get-default-params (:id preset))]
    (for [{:keys [key type min max choices]} (:parameters preset)
          v (case type
              (:float :int) (when (and (number? min) (number? max))
                              [(+ (double min) (* 0.37 (- (double max) (double min))))])
              :choice choices
              (:bool :boolean) [true false]
              nil)
          :when (not= v (get defaults key))]
      {key v})))

(defn- packed-rig-show-params
  []
  (into (sorted-set-by #(compare (pr-str %1) (pr-str %2)))
        (for [show rig-shows/show-names
              node (tree-seq coll? seq (rig-shows/show-file show))
              :when (and (map? node) (keyword? (:preset-id node)) (map? (:params node)))]
          [(:preset-id node) (:params node)])))

(def ^:private packed-ilda-files
  ["GHOST.ild" "TEST_12K.ILD" "TEST_30K.ILD" "laser-dac-test.ild"])

(defn- packed-ilda-bytes ^bytes [name]
  (Files/readAllBytes (.toPath (io/file "test-resources/ilda-files" name))))

(defn- packed-ilda-file!
  [name]
  (let [data (packed-ilda-bytes name)
        sha (ilda-store/sha-256 data)
        index (ilda/index data)]
    (ilda-store/put! sha name data index)
    {:sha sha :name name :frames (count (:frames index))}))

(defn- packed-preset-cases
  []
  (let [files (mapv packed-ilda-file! packed-ilda-files)
        ilda-params (for [file files
                          extra [{} {:playback :bounce :fps 7.0} {:timing :beats :beats 3.0}]]
                      (assoc extra :file file))
        pin-params [{} {:red 1.5 :green -0.2 :blue 0.3} {:red 0.0 :green 0.0 :blue 0.0} {:num-points 7}]
        text-params [{:text "HI"} {:text "café"} {:fit? false :text "HELLO WORLD"}
                     {:motion :scroll} {:motion :scroll :window 1.0 :text "HELLO"}]
        per-preset (fn [preset]
                     (distinct (concat pin-params
                                       (packed-param-variants preset)
                                       (case (:id preset) :text text-params :ilda ilda-params []))))]
    (concat
     (for [preset presets/all-presets
           params (per-preset preset)
           [ci ctx] (map-indexed vector packed-contexts)]
       [[:preset (:id preset) params ci] (packed-digest (presets/generate-frame-with-params (:id preset) params ctx))])
     (for [[preset-id params] (packed-rig-show-params)
           [ci ctx] (map-indexed vector packed-contexts)]
       [[:rig-show-preset preset-id params ci] (packed-digest (presets/generate-frame-with-params preset-id params ctx))]))))

(defn- packed-ilda-cases
  []
  (for [name packed-ilda-files
        :let [data (packed-ilda-bytes name)
              index (ilda/index data)]]
    [[:ilda name] [(count (:frames index))
                   (hash (mapv #(packed-digest (ilda/decode-frame data %)) (:frames index)))]]))

(defn- packed-svg-cases
  []
  (for [^File f (sort-by #(.getName ^File %) (.listFiles (io/file "test-resources/svg")))
        :when (str/ends-with? (.getName f) ".svg")]
    [[:svg (.getName f)]
     (try (packed-digest (:frame (svg/frame-of (Files/readAllBytes (.toPath f)))))
          (catch clojure.lang.ExceptionInfo e [:refused (:reason (ex-data e))]))]))

(defn- packed-strokes [& polylines]
  (mapv #(double-array (mapcat identity %)) polylines))

(defn- packed-stroke-cases
  []
  (let [rnd (java.util.Random. 20261219)
        random (vec (repeatedly 4 (fn [] (vec (repeatedly (inc (.nextInt rnd 6))
                                                          #(vector (- (* 2.0 (.nextDouble rnd)) 1.0)
                                                                   (- (* 2.0 (.nextDouble rnd)) 1.0)))))))
        sets {:two-runs (packed-strokes [[0 0] [1 0]] [[0 1] [0.5 1]])
              :dot (packed-strokes [[0.2 0.3]])
              :random (apply packed-strokes random)
              :vertical (packed-strokes [[0.1 -0.5] [0.1 0.5] [0.4 0.5]])}]
    (for [[label ss] (sort-by key sets)
          [wi [scale dx lo hi spacing rgb]] (map-indexed vector
                                                       [[1.0 0.0 ##-Inf ##Inf 0.25 [1.0 0.0 0.0]]
                                                        [0.7 0.1 -0.3 0.4 0.05 [0.2 0.6 1.0]]
                                                        [1.3 -0.6 0.0 0.0 0.1 [1.0 1.0 1.0]]
                                                        [0.5 0.0 -1.0 1.0 0.013 [0.0 0.5 0.0]]])]
      [[:strokes label wi] (packed-digest (strokes/draw ss scale dx lo hi spacing rgb))])))

(def ^:private ^:const packed-lasers 8)
(def ^:private ^:const packed-points 500)
(def ^:private ^:const packed-tick-ns 16666667)

(defn- packed-stress-play!
  []
  (let [rig (rigs/stress-rig packed-lasers)]
    (state/init-state! (-> (domains/build-initial-state)
                           (assoc :projectors (:projectors rig) :rig (:rig rig) :zone-groups (:zone-groups rig))
                           (tg/set-cues {[0 0] {:items (rigs/stress-items packed-lasers packed-points)}})
                           (assoc-in [:timing :bpm] domains/default-bpm))))
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (store/clear-continuous-values!)
  (events/event-handler {:event/type :grid/trigger-cell :col 0 :row 0}))

(defn- packed-packet-hash
  [enc f]
  (let [^ByteBuffer buf (stream/create-packet-buffer hello/HEADER_SIZE)]
    (stream/write-message! buf enc f hello/HEADER_SIZE 1000 40040 false false false)
    (let [out (byte-array (.position buf))]
      (.position buf 0)
      (.get buf out)
      (hash (vec out)))))

(defn- packed-stage-cases
  []
  (try
    (packed-stress-play!)
    (with-redefs [events/dispatch! (fn [_])]
      (let [enc (stream/encoder output-config/standard-config 0 stream/DEFAULT_SERVICE_ID stream/SERVICE_MODE_GRAPHIC_DISCRETE)
            ps (mapv rigs/pid (range 1 (inc packed-lasers)))]
        (vec (for [tick [0 1 30]
                   :let [snapshot (show-clock/tick! (* (long tick) packed-tick-ns))]
                   p ps
                   :let [composed (:frame (some-> (get (:composed snapshot) p) deref))
                         drawn (me/projector-frame p snapshot)
                         clean (frame-rules/sanitize-frame drawn)]
                   [stage digest] [[:tick (packed-digest composed)]
                                   [:frames (packed-digest drawn)]
                                   [:sanitize (packed-digest clean)]
                                   [:packet (packed-packet-hash enc clean)]]]
               [[:stage stage tick p] digest]))))
    (finally
      (show-time/reset-runtime!)
      (output-errors/clear!)
      (state/init-state! (domains/build-initial-state)))))

(defn- packed-cases
  []
  (into (sorted-map-by #(compare (pr-str %1) (pr-str %2)))
        (concat (packed-preset-cases) (packed-ilda-cases) (packed-svg-cases) (packed-stroke-cases)
                (packed-stage-cases))))

(def ^:private packed-golden-file "test/laser_show/animation/frame_packed_golden.edn")

(defn record-packed-golden!
  "Write frame_packed_golden.edn from today's producers and the stress cue's
   stages: only when a producer is meant to draw otherwise, and then only its
   lines may change."
  []
  (let [cases (packed-cases)]
    (with-open [w (io/writer packed-golden-file)]
      (binding [*out* w
                *print-namespace-maps* false]
        (println ";; {case [points hash]} of every producer's frame and the stress cue's stages, by doubleToLongBits (laser-show.animation.frame-test).")
        (println "{:arch" (pr-str (System/getProperty "os.arch")))
        (println " :cases")
        (pprint/pprint cases)
        (println "}")))))

(deftest packed-producers-draw-as-before-test
  (let [{:keys [arch cases]} (edn/read-string (slurp (io/resource "laser_show/animation/frame_packed_golden.edn")))]
    (if (= arch (System/getProperty "os.arch"))
      (let [now (packed-cases)]
        (is (= (set (keys cases)) (set (keys now))) "the same cases")
        (doseq [[k v] cases]
          (is (= v (get now k)) (str (pr-str k) " draws otherwise than recorded"))))
      (println (str "frame-packed: recorded on " arch ", not checked on " (System/getProperty "os.arch")
                    ": Math's sin, cos and pow may differ in the last bit between CPUs")))))
