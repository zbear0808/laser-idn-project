(ns laser-show.routing.compose
  "What one laser draws from a tick, before its projector effects. Pure: the
   tick's cues ({key frame} each) and routing go in, its frame comes out, so
   the engines, the preview and the cue warnings agree. Each cue's pictures go
   to the laser's left half, whole or right half, fitted into each half, then
   the cues are joined in order (projector-frame)."
  (:require [laser-show.animation.frame :as frame]
            [laser-show.animation.frames :as frames]
            [laser-show.common.util :as u]
            [laser-show.routing.rig :as rig])
  (:import [java.util Arrays]
           [laser_show.animation.frame Frame]))

(set! *warn-on-reflection* true)

(defn- ref-order [ref]
  (if (keyword? ref)
    [0 (or (namespace ref) "") (name ref)]
    [1 "" (str ref)]))

(defn key-order
  "A frame key's sort tuple: single refs by namespace and name, then vector
   keys ref by ref (a prefix first), so order never depends on a cue's map."
  [k]
  (if (vector? k)
    [1 (reduce (fn [tail r] [(ref-order r) tail]) nil (rseq k))]
    [0 (ref-order k)]))

(defn- compare-refs
  ^long [a b]
  (let [ka (keyword? a)
        kb (keyword? b)]
    (cond
      (not= ka kb) (if ka -1 1)
      ka (let [c (compare (or (namespace a) "") (or (namespace b) ""))]
           (if (zero? c) (compare (name a) (name b)) c))
      :else (compare (str a) (str b)))))

(defn compare-keys
  "(compare (key-order a) (key-order b)) without building either tuple: every
   laser and the preview sort each cue's keys each tick."
  ^long [a b]
  (let [va (vector? a)
        vb (vector? b)]
    (cond
      (and va vb) (let [na (count a) nb (count b)]
                    (loop [i 0]
                      (cond
                        (and (== i na) (== i nb)) 0
                        (== i na) -1
                        (== i nb) 1
                        :else (let [c (compare-refs (nth a i) (nth b i))]
                                (if (zero? c) (recur (inc i)) c)))))
      va 1
      vb -1
      :else (compare-refs a b))))

(defn in-key-order
  "coll in the key-order of (kf x), as (sort-by (comp key-order kf) coll)
   puts it (both sorts are stable), with no tuples built: a coll of one or
   none as it is."
  [kf coll]
  (if (next coll)
    (sort (fn [x y] (compare-keys (kf x) (kf y))) coll)
    coll))

(defn- any-points? [f]
  (pos? (frame/n f)))

(defn- region-of
  [regions]
  (cond
    (some nil? regions) nil
    (or (some #{:both} regions) (and (some #{:L} regions) (some #{:R} regions))) :both
    :else (first regions)))

(defn- agreed
  [sides]
  (let [[s & more] (distinct sides)]
    (when-not more s)))

(defn contributions
  "[{:keys [k] :frame :region :side} …] of one cue's keys with entries for
   pid, in key order; :region nil (whole), :L, :R or :both."
  [zone-frames routing pid]
  (->> zone-frames
       (keep (fn [[k f]]
               (when (any-points? f)
                 (let [entries (u/mapcatv #(rig/resolve-ref-for routing % pid) (rig/key-refs k))]
                   (when (seq entries)
                     {:keys [k]
                      :frame f
                      :region (region-of (map #(nth % 1) entries))
                      :side (agreed (map #(nth % 2) entries))})))))
       (in-key-order (comp first :keys))
       vec))

(defn- append!
  [acc k v]
  (assoc! acc k (if-let [cur (get acc k)] (conj cur v) [v])))

(defn fan-out
  "{pid [contribution …]} of one cue's lit keys, pushed out through (:refs
   routing) in key order. Equal to contributions for every laser in
   (:outputs routing); lasers nothing reaches are absent."
  [zone-frames routing]
  (let [refs (:refs routing)
        ordered (in-key-order key (filter #(any-points? (val %)) zone-frames))]
    (persistent!
     (reduce (fn [acc [k f]]
               (let [ks (rig/key-refs k)
                     first-es (when (== 1 (count ks)) (get refs (nth ks 0)))]
                 (if (and first-es (== 1 (count first-es)))
                   (let [entry (nth first-es 0)]
                     (append! acc (nth entry 0)
                              {:keys [k] :frame f :region (nth entry 1) :side (nth entry 2)}))
                   (let [per-pid (reduce (fn [m ref]
                                           (reduce (fn [m entry] (append! m (nth entry 0) entry))
                                                   m
                                                   (get refs ref)))
                                         (transient {})
                                         ks)]
                     (reduce-kv (fn [acc pid entries]
                                  (append! acc pid
                                           {:keys [k]
                                            :frame f
                                            :region (region-of (map #(nth % 1) entries))
                                            :side (agreed (map #(nth % 2) entries))}))
                                acc
                                (persistent! per-pid))))))
             (transient {})
             ordered))))

(defn merge-pictures
  "contribs with identical? frames merged into one picture, keys together,
   regions merged (a whole wins; halves make :both), a side only when shared."
  [contribs]
  (reduce (fn [acc c]
            (if-let [i (u/index-where #(identical? (:frame %) (:frame c)) acc)]
              (update acc i (fn [m] {:keys (into (:keys m) (:keys c))
                                     :frame (:frame m)
                                     :region (region-of [(:region m) (:region c)])
                                     :side (when (= (:side m) (:side c)) (:side m))}))
              (conj acc c)))
          []
          contribs))

(defn cue-pictures
  "[{pid [picture …]} …], one map per cue in order: fan-out of each cue's
   zone-frames with identical? frames merged."
  [cues routing]
  (mapv (fn [cue]
          (update-vals (fan-out (:zone-frames cue) routing) merge-pictures))
        cues))

(defn- pictures [zone-frames routing pid]
  (merge-pictures (contributions zone-frames routing pid)))

(defn- tagged-apart?
  [pictures]
  (let [tagged (filter #(and (nil? (:region %)) (:side %)) pictures)
        lefts (filterv #(= :left (:side %)) tagged)
        rights (filterv #(= :right (:side %)) tagged)]
    (boolean (some (fn [l] (some #(not (identical? (:frame l) (:frame %))) rights)) lefts))))

(defn split-sides?
  "Does pid split its :left and :right pictures between its halves: it has
   halves, and over the tick's cues a whole :left picture and a different
   :right one reach it?"
  [cues routing pid]
  (boolean (and (get-in routing [:outputs pid :regions])
                (tagged-apart? (u/mapcatv #(pictures (:zone-frames %) routing pid) cues)))))

(defn- plan-of
  [pictures regions split?]
  (reduce (fn [plan {:keys [frame region side]}]
            (if (= :both region)
              (if regions
                (-> plan (update :L conj frame) (update :R conj frame))
                (update plan :whole conj frame))
              (let [bucket (cond region region
                                 (and split? (= :left side)) :L
                                 (and split? (= :right side)) :R
                                 :else :whole)]
                (if (and (not= :whole bucket) (nil? regions))
                  plan
                  (update plan bucket conj frame)))))
          {:L [] :whole [] :R []}
          pictures))

(defn cue-plan
  "{:L [f …] :whole [f …] :R [f …]} of one cue on pid, a picture on both
   halves in :L and :R, with split? the :left and :right ones in their halves;
   nil when the cue doesn't reach pid."
  [zone-frames routing pid split?]
  (let [ps (pictures zone-frames routing pid)]
    (when (seq ps)
      (plan-of ps (get-in routing [:outputs pid :regions]) split?))))

(defn plan-points
  "How many points projector-frame draws of plan, from the counts: every
   frame's points and 2 per join (frames/concatenate-frames' blanking jump)."
  [plan]
  (let [buckets [(:L plan) (:whole plan) (:R plan)]
        n (transduce (map count) + 0 buckets)]
    (if (zero? n)
      0
      (+ (transduce (comp cat (map count)) + 0 buckets) (* 2 (dec n))))))

(defn- fit-packed
  [^Frame frame ^double cx ^double cy ^double s]
  (let [n (.-n frame)
        len (* 5 n)
        a (Arrays/copyOf ^doubles (.-a frame) (int len))]
    (loop [at 0]
      (when (< at len)
        (aset a at (+ cx (* s (aget a at))))
        (aset a (inc at) (+ cy (* s (aget a (inc at)))))
        (recur (+ at 5))))
    (frame/of-doubles a n)))

(defn fit-region
  "frame fitted into a half, [cx cy s]: each point (x, y) moves to
   (cx + s·x, cy + s·y), its colour unchanged; a Frame's is a Frame."
  [frame [cx cy s]]
  (let [cx (double cx) cy (double cy) s (double s)]
    (if (instance? Frame frame)
      (fit-packed frame cx cy s)
      (let [n (frame/n frame)]
        (loop [i 0 out (transient [])]
          (if (< i n)
            (let [x (+ cx (* s (frame/x frame i)))
                  y (+ cy (* s (frame/y frame i)))
                  p (frame/point frame i)]
              (recur (inc i) (conj! out (if (== 5 (count p))
                                          [x y (nth p 2) (nth p 3) (nth p 4)]
                                          (assoc p 0 x 1 y)))))
            (persistent! out)))))))

(defn- pieces
  [plan fits]
  (if (and (empty? (:L plan)) (empty? (:R plan)))
    (:whole plan)
    (let [half (fn [k] (when-let [fit (get fits k)] (mapv #(fit-region % fit) (get plan k))))]
      (into (or (half :L) []) cat [(:whole plan) (half :R)]))))

(defn projector-frame
  "{:frame :regions} pid draws of the tick's cues, before its projector
   effects, :regions 0-2; nil when nothing reaches it. The 4-arity reads
   pid's pictures from pictures (cue-pictures)."
  ([cues routing pid]
   (when (contains? (:outputs routing) pid)
     (projector-frame cues (cue-pictures cues routing) routing pid)))
  ([_cues pictures routing pid]
   (when-let [out (get-in routing [:outputs pid])]
     (let [per-cue (mapv #(get % pid []) pictures)]
       (when (some seq per-cue)
         (let [regions (:regions out)
               split? (boolean (and regions (tagged-apart? (into [] cat per-cue))))
               plans (into [] (comp (filter seq) (map #(plan-of % regions split?))) per-cue)]
           (cond-> {:frame (or (frames/concatenate-frames (if (== 1 (count plans))
                                                            (pieces (nth plans 0) regions)
                                                            (u/mapcatv #(pieces % regions) plans)))
                               [])
                    :regions (count (filter (fn [k] (some #(seq (get % k)) plans)) [:L :R]))}
             (and (nil? regions) (some #(some :region %) per-cue)) (assoc :no-room? true))))))))

(defn- drawn-points
  [pictures out]
  (plan-points (plan-of pictures (:regions out) false)))

(defn cue-points
  "How many points pid draws of one cue (plan-points), 0 when the cue
   doesn't reach it."
  [zone-frames routing pid]
  (if-let [out (get-in routing [:outputs pid])]
    (drawn-points (merge-pictures (contributions zone-frames routing pid)) out)
    0))

(defn- heaviest-item
  [zone-frames routing pid]
  (let [halves? (some? (get-in routing [:outputs pid :regions]))
        times (memoize (fn [k]
                         (let [regions (into [] (comp (mapcat #(rig/resolve-ref-for routing % pid))
                                                      (map #(nth % 1)))
                                             (rig/key-refs k))]
                           (cond (empty? regions) 0
                                 (and halves? (= :both (region-of regions))) 2
                                 :else 1))))]
    (reduce (fn [best [id by-key]]
              (let [points (reduce-kv (fn [n k p] (+ n (* (long (times k)) (long p)))) 0 by-key)]
                (if (and (pos? points) (or (nil? best) (> points (:points best))))
                  {:id id :points points}
                  best)))
            nil
            (:item-points (meta zone-frames)))))

(defn- decimate-settings
  [{:keys [scan-rate fit decimate-kpps decimate-fps]}]
  (let [min-fps (double (:min-fps fit))]
    (cond-> {}
      (and decimate-kpps (> (* 1000.0 (double decimate-kpps)) (double scan-rate)))
      (assoc :kpps (long (Math/floor (/ (double scan-rate) 1000.0))))

      (and decimate-fps (< (double decimate-fps) min-fps))
      (assoc :fps (long (Math/ceil min-fps))))))

(defn- worst-laser
  [routing by-pid]
  (->> (:outputs routing)
       (keep (fn [[pid {:keys [index scan-rate fit decimate-budget] :as out}]]
               (let [own (if-let [ps (get by-pid pid)]
                           (drawn-points ps out)
                           0)
                     decimated? (and decimate-budget (< (long decimate-budget) own))
                     points (if decimated? (long decimate-budget) own)
                     fps (when (pos? points) (/ (double scan-rate) points))]
                 (when (and fps (< fps (double (:min-fps fit))))
                   (let [settings (when decimated? (decimate-settings out))]
                     (cond-> {:projector pid :points points :fps fps :min-fps (:min-fps fit)
                              :scan-rate scan-rate :index index}
                       (seq settings) (assoc :decimate settings)))))))
       (sort-by (juxt :fps #(or (:index %) Long/MAX_VALUE) (comp str :projector)))
       first))

(defn cue-warnings
  "{cell {:projector :points :fps :min-fps :scan-rate :item :decimate}} per cue a
   laser would draw under its :min-fps, at its worst laser, counting a Decimate's
   budget; an estimate, read from the cues' pictures (cue-pictures)."
  [cues pictures routing]
  (if (seq (:outputs routing))
    (into {}
          (keep identity)
          (map (fn [{:keys [cell zone-frames]} by-pid]
                 (when-let [worst (worst-laser routing by-pid)]
                   [cell (let [item (heaviest-item zone-frames routing (:projector worst))]
                           (cond-> (dissoc worst :index)
                             item (assoc :item item)))]))
               cues
               pictures))
    {}))
