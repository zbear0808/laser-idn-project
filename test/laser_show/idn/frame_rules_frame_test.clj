(ns laser-show.idn.frame-rules-frame-test
  "sanitize-frame, cut-frame and the encoders on a packed Frame against the
   vector path on the same points (frame/->vectors), compared by bits: the
   points, the frame itself where it comes back (without its metadata, as
   vec leaves a vector), and every byte of each IDN layout's message and of
   a sample layout's. The frames are
   frame-rules-as-before-test's, each packed as a Frame holds it: its points
   of five numbers, made by from-vectors, the builder, a take of a longer
   Frame (the array runs on past its points), or with metadata. The vector
   path's digests are recorded in frame_rules_frame_golden.edn for the
   default seed. SANITIZE_FRAME_SEED=<seed> runs one seed,
   SANITIZE_FRAME_SEEDS=<n> seeds 1 to n.

   This is a safety test (AGENTS.md, Safety Stage): when it fails, fix the
   code or stop and report. Its seed, its cases and its golden change only
   with the owner's yes."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.frame-rules-as-before-test :as before]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.output.api :as api]
            [laser-show.output.sample-format :as sf]
            [laser-show.test-support.walk :as walk])
  (:import [java.nio BufferOverflowException ByteBuffer]
           [java.util SplittableRandom]
           [laser_show.animation.frame Frame]))

(def ^:private fr-default-seed 20261221)

(def ^:private fr-seeds (walk/seeds "SANITIZE_FRAME" [fr-default-seed]))

(def ^:private ^:const fr-cases 20000)

(def ^:private fr-frame @#'before/p4-frame)

(def ^:private fr-golden-file "test/laser_show/idn/frame_rules_frame_golden.edn")

(def ^:private fr-doubles-class (class (double-array 0)))

(defn- fr-holdable
  [p]
  (let [p (if (instance? fr-doubles-class p) (vec p) p)]
    (when (and (sequential? p) (<= 5 (count p)) (every? number? (take 5 p)))
      (mapv double (take 5 p)))))

(defn- fr-points
  [f]
  (into [] (keep fr-holdable) (if (nil? f) [] (seq f))))

(defn- fr-pack
  [^SplittableRandom rng points]
  (case (.nextInt rng 5)
    0 (let [b (frame/builder (count points))]
        (doseq [[x y r g bl] points] (.add b x y r g bl))
        (.build b))
    1 (frame/take (frame/from-vectors (into points [[0.9 0.9 1.0 1.0 1.0] [##NaN 0.0 1.0 1.0 1.0] [0.1 0.2 0.0 0.0 0.0]]))
                  (count points))
    2 (let [f (frame/from-vectors points)] (if (frame/frame? f) (with-meta f {:tick 7}) f))
    (frame/from-vectors points)))

(defn- fr-bits [v] (Double/doubleToLongBits (double v)))

(defn- fr-point-bits [f]
  (mapv #(mapv fr-bits %) (frame/->vectors f)))

(defn- fr-outcome
  [f]
  (try {:value (f)} (catch Throwable e {:thrown (class e)})))

(defn- fr-itself?
  [value input]
  (or (identical? value input)
      (and (frame/frame? value) (frame/frame? input) (some? (meta input)) (nil? (meta value))
           (identical? (.-a ^Frame value) (.-a ^Frame input)) (== (frame/n value) (frame/n input)))))

(defn- fr-digest
  [input {:keys [value thrown]}]
  (if thrown
    [:thrown (.getName ^Class thrown)]
    [(fr-itself? value input) (frame/n value) (hash (fr-point-bits value))]))

(def ^:private fr-limits [nil 0 1 2 3 4 31 32 33 1056])

(defn- fr-limit [^SplittableRandom rng]
  (if (zero? (.nextInt rng 4)) (+ 2 (.nextInt rng 40)) (nth fr-limits (.nextInt rng (count fr-limits)))))

(defn- fr-cut [^SplittableRandom rng]
  (if (zero? (.nextInt rng 4)) (+ 2 (.nextInt rng 40)) (nth fr-limits (inc (.nextInt rng (dec (count fr-limits)))))))

(defn- fr-run
  [seed]
  (let [rng (SplittableRandom. (long seed))]
    (vec (repeatedly fr-cases
                     #(let [f (fr-pack rng (fr-points (fr-frame rng)))]
                        [f (fr-limit rng) (fr-cut rng)])))))

(defn- fr-vector-digest
  [[f limit cut]]
  (let [v (frame/->vectors f)]
    [(fr-digest v (fr-outcome #(frame-rules/sanitize-frame v)))
     (fr-digest v (fr-outcome #(frame-rules/sanitize-frame v limit)))
     (fr-digest v (fr-outcome #(frame-rules/cut-frame v cut)))]))

(defn- fr-packed-digest
  [[f limit cut]]
  (let [before (fr-point-bits f)
        outcomes [(fr-outcome #(frame-rules/sanitize-frame f))
                  (fr-outcome #(frame-rules/sanitize-frame f limit))
                  (fr-outcome #(frame-rules/cut-frame f cut))]]
    {:digests (mapv #(fr-digest f %) outcomes)
     :kinds (mapv (fn [{:keys [value]}] (cond (fr-itself? value f) :itself (frame/frame? value) :frame (= [] value) :empty :else (class value)))
                  outcomes)
     :written? (not= before (fr-point-bits f))}))

(defn- fr-differences
  [cases]
  (into []
        (keep-indexed
         (fn [i [f :as c]]
           (let [expected (fr-vector-digest c)
                 {:keys [digests kinds written?]} (fr-packed-digest c)]
             (when (or (not= expected digests) written?
                       (and (frame/frame? f) (not-every? #{:itself :frame :empty} kinds)))
               {:case i :points (frame/->vectors f) :limit (second c) :cut (nth c 2)
                :vector expected :packed digests :kinds kinds :written? written?}))))
        cases))

(defn- fr-summary
  [cases]
  (let [digests (mapv fr-vector-digest cases)]
    [(count digests) (hash digests)]))

(defn- fr-golden []
  (edn/read-string (slurp (io/resource "laser_show/idn/frame_rules_frame_golden.edn"))))

(defn- fr-lit [x y] [x y 1.0 1.0 1.0])

(defn- fr-ten []
  (mapv #(let [v (* 0.1 (double %))] (if (= 3 %) (fr-lit v v) [v v 0.0 0.0 0.0])) (range 10)))

(deftest packed-sanitizes-as-vectors-test
  (doseq [as [frame/->vectors identity]
          :let [packed? (= identity as)]]
    (testing (str (if packed? "a Frame" "its vectors") ", E11: a NaN point dropped, a dark copy of the first in front")
      (let [out (frame-rules/sanitize-frame (as (frame/from-vectors [(fr-lit 0.1 0.1) [##NaN 0.0 1.0 1.0 1.0] (fr-lit 0.2 0.2)])))]
        (is (= [[0.1 0.1 0.0 0.0 0.0] [0.1 0.1 1.0 1.0 1.0] [0.2 0.2 1.0 1.0 1.0]] (frame/->vectors out)))
        (is (= packed? (frame/frame? out)))))
    (testing (str (if packed? "a Frame" "its vectors") ", E12: all good, dark first, two points: the frame itself")
      (let [f (as (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [0.5 0.5 1.0 1.0 1.0]]))]
        (is (identical? f (frame-rules/sanitize-frame f)))))
    (testing (str (if packed? "a Frame" "its vectors") ", E13: cut to 4 with the fourth lit: three kept, then a dark copy of the third")
      (let [out (frame-rules/cut-frame (as (frame/from-vectors (fr-ten))) 4)]
        (is (= [[0.0 0.0 0.0 0.0 0.0] [0.1 0.1 0.0 0.0 0.0] [0.2 0.2 0.0 0.0 0.0] [0.2 0.2 0.0 0.0 0.0]]
               (frame/->vectors out)))
        (is (= packed? (frame/frame? out)))
        (is (= (frame/->vectors out) (frame/->vectors (api/cut-frame (as (frame/from-vectors (fr-ten))) 4)))))))
  (let [golden (fr-golden)]
    (doseq [seed fr-seeds
            :let [cases (fr-run seed)]]
      (when-let [recorded (get-in golden [:sanitize seed])]
        (testing (str "seed " seed ": the vector path sanitizes and cuts as recorded")
          (is (= recorded (fr-summary cases)))))
      (let [differences (fr-differences cases)]
        (when (seq differences)
          (println (str "SANITIZE FRAME FAILURE, seed " seed " (SANITIZE_FRAME_SEED=" seed "): "
                        (count differences) " cases; the first:\n" (pr-str (first differences)))))
        (is (empty? differences) (str "seed " seed ": a Frame sanitizes or cuts otherwise than its vectors"))))))

(def ^:private fr-configs
  [(output-config/make-config 8 16) (output-config/make-config 16 16)
   (output-config/make-config 8 8) (output-config/make-config 16 8)])

(defn- fr-message
  [enc f offset include-config?]
  (try
    (let [^ByteBuffer buf (stream/create-packet-buffer hello/HEADER_SIZE)]
      (stream/write-message! buf enc f offset 1000 40040 include-config? false true)
      (let [out (byte-array (.position buf))]
        (.position buf 0)
        (.get buf out)
        (vec out)))
    (catch Throwable e [:thrown (class e)])))

(def ^:private fr-layouts
  [{:byte-order :big :fields [[:x :s16] [:y :s16] [:r :u8] [:g :u8] [:b :u8]]}
   {:byte-order :little :fields [[:x :u12] [:y :u16] [:r :u16] [:g :u12] [:b :u8] [:i :u8]
                                 [:dark? :u8] [:lit? :u8] [:zero :u8]]}
   {:fields [[:y :s8] [:x :u8] [:i :u16] [:lit? :u8]]}])

(defn- fr-encoded
  [compiled f start end]
  (try
    (let [buf (ByteBuffer/allocate (* (sf/bytes-per-point compiled) (max 0 (- (long end) (long start)))))
          k (sf/encode-points! compiled buf f start end)]
      [k (vec (.array buf))])
    (catch BufferOverflowException _ [:overflow])
    (catch Throwable e [:thrown (class e)])))

(defn- fr-long-frame
  [^SplittableRandom rng n]
  (frame/from-vectors (vec (repeatedly n #(vector (- (* 2.4 (.nextDouble rng)) 1.2) (- (* 2.4 (.nextDouble rng)) 1.2)
                                                  (.nextDouble rng) (if (.nextBoolean rng) 0.0 1.0) (.nextDouble rng))))))

(defn- fr-packet-frames
  []
  (let [rng (SplittableRandom. 20261223)
        sanitized (keep (fn [[f]] (let [s (frame-rules/sanitize-frame (frame/->vectors f))]
                                    (when (pos? (frame/n s)) (frame/from-vectors s))))
                        (take 400 (fr-run fr-default-seed)))
        long-ones (for [n [8000 9000 10000 12000]] (fr-long-frame rng n))]
    (concat sanitized long-ones
            (for [f long-ones] (frame/take f 9500))
            [(frame/from-vectors [[-1.0 1.0 0.0 1.0 0.5] [1.5 -1.5 2.0 -0.5 1e-7] [-0.0 0.0 1e-6 9.99e-7 0.5]])])))

(defn- fr-packet-cases
  []
  (let [frames (vec (fr-packet-frames))]
    (for [config fr-configs
          :let [enc (stream/encoder config 3 stream/DEFAULT_SERVICE_ID stream/SERVICE_MODE_GRAPHIC_DISCRETE)]
          [i f] (map-indexed vector frames)
          include-config? [true false]
          offset [0 hello/HEADER_SIZE]]
      {:label (str (output-config/config-name config) ", frame " i " of " (frame/n f) " points"
                   (when include-config? ", configured") ", at " offset)
       :frame f
       :message #(fr-message enc % offset include-config?)})))

(defn- fr-packets-summary
  []
  (let [digests (mapv (fn [{:keys [frame message]}] (hash (message (frame/->vectors frame)))) (fr-packet-cases))]
    [(count digests) (hash digests)]))

(defn record-frame-rules-frame-golden!
  "Write frame_rules_frame_golden.edn: the vector path's digests over the
   default seed's cases and its IDN messages, hashed."
  []
  (with-open [w (io/writer fr-golden-file)]
    (binding [*out* w]
      (println ";; [cases hash] of sanitize-frame's and cut-frame's vector path over each seed's Frames as ->vectors (laser-show.idn.frame-rules-frame-test).")
      (pprint/pprint {:sanitize {fr-default-seed (fr-summary (fr-run fr-default-seed))}
                       :packets (fr-packets-summary)}))))

(deftest a-frame-sanitizes-without-its-metadata-test
  (doseq [[label f] [["a vector" (with-meta [[0.0 0.0 0.0 0.0 0.0] [0.5 0.5 1.0 1.0 1.0]] {:tick 7})]
                     ["a Frame" (with-meta (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [0.5 0.5 1.0 1.0 1.0]]) {:tick 7})]]]
    (testing label
      (let [out (frame-rules/sanitize-frame f)]
        (is (nil? (meta out)) "nothing to change: its points, without metadata")
        (is (= (frame/->vectors f) (frame/->vectors out)))))))

(deftest packed-packets-as-vectors-test
  (testing "IDN-Stream messages: the vector path writes as recorded"
    (is (= (:packets (fr-golden)) (fr-packets-summary))))
  (testing "IDN-Stream messages: every layout, with and without the configuration, at two offsets, past one message too"
    (doseq [{:keys [label frame message]} (fr-packet-cases)]
      (is (= (message (frame/->vectors frame)) (message frame)) label)))
  (testing "sample layouts: every range, and one past the end"
    (doseq [layout fr-layouts
            :let [compiled (sf/compile-layout layout)]
            [i f] (map-indexed vector (take 60 (fr-packet-frames)))
            :let [cnt (frame/n f)]
            [start end] [[0 cnt] [1 cnt] [0 (quot cnt 2)] [cnt cnt] [0 (inc cnt)]]]
      (is (= (fr-encoded compiled (frame/->vectors f) start end) (fr-encoded compiled f start end))
          (str (pr-str layout) ", frame " i ", " start " to " end)))))
