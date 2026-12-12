(ns laser-show.timeline.takes-walk-test
  "A seeded walk over a show with takes (performance recording PR-T §9,
   plans/2026-12-02-performance-recording/03-takes-and-comping.md@e842569c): 300
   steps a seed of passes (both modes, sometimes onto a take that's there,
   sometimes with a pass's quiet layers), comps, splits, moves between
   lanes, nudges, trims, an effect on a copy, deletes, duplicates, take
   edits and a track's delete, over voice clips, groups, presses, FX,
   automation and BLACKOUT items. After every step:
   1. the show is identical to its normalization;
   2. R-4 on the lanes: a lane item stays one, unless the step deleted it or
      a partner (walk-partners: the walk's own statement of the groups),
      its take or its track, or moved it off its lane; a split's halves
      cover its window with its origin; a deleted take's or track's items
      are nowhere;
   3. R-4 on the main lane: what a pass or a comp removed or cut was backed
      before it (by the walk's own backed?, not the model's), or is in a
      take afterwards, cut to the span, with its origin and otherwise
      equal; with nothing unbacked to keep, no Kept take; the main lane in
      the span holds only backed copies; everything outside the span or
      off the track's main lane is unchanged, and a straddling item's
      first part outside keeps its id, start and origin (C-3); an
      overdub's take holds no copy of a layer its :quiet silenced;
   4. S-1: no target appears that wasn't there, and a new copy's target is
      its source's;
   5. R-5: with presets/generate-frame stubbed, the show renders at beats
      1, 5 and 9 as it does with its lane items and takes removed;
   6. spans cover their items, and content-end reaches every span's end;
   7. §7.10.6 of plans/2026-12-04-param-automation: the walk's first clips
      carry a Scale envelope, and no step writes an envelope's points or
      makes one: each after the step is on an item that had it before with
      the same origin (a split's halves, a comp's copies), but for a move
      or a duplicate, which keep only the points, so it plays at every beat
      it still covers as it did.
   A failure prints TAKES_FUZZ_SEED=<n> and the steps, shrunk
   (walk/shrink). TAKES_FUZZ_SEEDS=200 before merging."
  (:require [clojure.test :refer [deftest is]]
            [clojure.walk :as cwalk]
            [laser-show.animation.presets :as presets]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.takes :as takes])
  (:import [java.util Random UUID]))

(def ^:private t1 (UUID. 1 1))
(def ^:private t2 (UUID. 1 2))
(def ^:private t3 (UUID. 1 3))
(def ^:private folder (UUID. 1 9))

(def ^:private targets-pool [:auto/left :auto/right :graphics])

(defn- pick [^Random rnd xs]
  (when (seq xs) (nth (vec xs) (.nextInt rnd (count xs)))))

(defn- fresh-id [^Random rnd] (UUID. 7 (.nextLong rnd)))

(defn- beat [^Random rnd lo hi]
  (max 0.0 (+ (double lo) (* 0.01 (.nextInt rnd (max 1 (int (* 100 (- (double hi) (double lo))))))))))

(defn- gen-item
  [^Random rnd s e pass]
  (let [start (beat rnd (- (double s) 1.0) (+ (double e) 1.0))
        dur (+ 0.1 (* 0.01 (.nextInt rnd 400)))
        base {:id (fresh-id rnd) :timeline/start start :timeline/duration dur}
        rec {:session :rec-1 :pass pass}]
    (case (.nextInt rnd 6)
      0 (assoc base :type :preset :preset-id :circle :enabled? true :effects [] :target (pick rnd targets-pool)
               :recorded (assoc rec :role :hit :voice :hit))
      1 (assoc base :type :group :enabled? true :target (pick rnd targets-pool) :recorded (assoc rec :role :accent :voice :accent)
               :items [{:id (fresh-id rnd) :type :preset :preset-id :square :enabled? true :effects []
                        :timeline/start start :timeline/duration (* 0.5 dur)}])
      2 (assoc base :type :press :role (pick rnd [:hit :vibe :flash]) :press {:src :input} :recorded rec :timeline/duration 0.25
               :timeline/start (if (.nextBoolean rnd) (double s) start))
      3 (assoc base :type :fx :effects [{:id (fresh-id rnd) :effect-id :scale :enabled? true :params {:x-scale 0.9 :y-scale 0.9}}]
               :fx/cell [4 1] :fx/beat-offset 0.0 :recorded (assoc rec :vibe :v :by (pick rnd [:set :flash]))
               :timeline/start (if (.nextBoolean rnd) (double s) start))
      4 (assoc base :type :automation :slot (pick rnd [:slider-1 :slider-2]) :points [[0.0 1.0] [2.0 0.5]] :recorded rec)
      5 (assoc base :type :blackout :recorded rec))))

(defn- envelope [^Random rnd]
  {:x-scale [[0.0 (* 0.01 (.nextInt rnd 100))] [4.0 (* 0.01 (.nextInt rnd 100))]]})

(defn- initial-cue [^Random rnd]
  (model/normalize-timeline-cue
   {:editor-type :timeline
    :tracks [{:id folder :type :group :items [{:id t1 :type :track} {:id t2 :type :track}]}
             {:id t3 :type :track}]
    :items (vec (for [_ (range (+ 2 (.nextInt rnd 4)))]
                  (let [s (beat rnd 0.0 24.0)]
                    {:id (fresh-id rnd) :type :preset :preset-id :circle :enabled? true
                     :effects [{:id (fresh-id rnd) :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
                                :automation (envelope rnd)}]
                     :target (pick rnd targets-pool) :track-id (pick rnd [t1 t2 t3])
                     :timeline/start s :timeline/duration (+ 0.5 (* 0.01 (.nextInt rnd 800)))})))}))

(defn- leaves [cue] (vec (sort (model/leaf-track-ids (:tracks cue)))))

(defn- takes-of [cue t] (:takes (model/find-track (:tracks cue) t)))

(defn- gen-step
  [^Random rnd cue pass]
  (let [items (:items cue)
        ids (map :id items)
        t (or (pick rnd (leaves cue)) t1)
        k (:id (pick rnd (takes-of cue t)))
        copies (filter :take/source items)
        lane-items (filter :take-id items)
        s (* 0.5 (.nextInt rnd 48))
        span [s (+ s (pick rnd [0.03 1.0 4.0 8.0 8.0 12.0]))]]
    (case (.nextInt rnd 22)
      (0 1 2 3) {:op :add-take :track-id t
                 :take {:id (if (and k (.nextBoolean rnd)) k (fresh-id rnd)) :span span
                        :mode (pick rnd [:replace :overdub]) :recorded {:session :rec-1 :pass pass}
                        :quiet (pick rnd [nil nil {:tracks #{t}} {:tracks #{t} :fx? true :bed? true :blackout? true :slots #{:slider-1}}])
                        :items (vec (repeatedly (.nextInt rnd 4) #(gen-item rnd (first span) (second span) pass)))}}
      (4 5) {:op :comp :track-id t :take-id k :start (first span) :end (second span)}
      6 {:op :comp :track-id t :take-id k}
      7 {:op :split-clips :clip-ids #{(pick rnd ids)} :at (beat rnd 0.0 32.0)}
      8 {:op :move-clips :clip-ids #{(pick rnd ids)} :delta (pick rnd [-1.0 0.0 0.5 2.0]) :to-track (pick rnd (leaves cue))
         :to-take (when (.nextBoolean rnd) (:id (pick rnd (mapcat #(takes-of cue %) (leaves cue)))))}
      9 {:op :move-clips :clip-ids #{(pick rnd ids)} :delta (pick rnd [-0.05 0.05])}
      10 {:op :trim-start :clip-id (pick rnd ids) :to (beat rnd 0.0 32.0)}
      11 {:op :trim-end :clip-id (pick rnd ids) :to (beat rnd 0.0 32.0)}
      12 {:op :add-effect :clip-id (:id (pick rnd copies)) :effect-id :rotation :effect-instance-id (fresh-id rnd)}
      13 {:op :delete-clips :clip-ids #{(pick rnd ids)}}
      14 {:op :duplicate-clips :clip-ids #{(pick rnd (if (.nextBoolean rnd) lane-items items))}}
      15 {:op :set-clip-track :clip-id (pick rnd ids) :track-id (pick rnd (leaves cue))}
      16 {:op :delete-take :track-id t :take-id k}
      17 {:op :delete-takes :track-id t :unused? (.nextBoolean rnd)}
      18 {:op :duplicate-take :track-id t :take-id k :new-take-id (fresh-id rnd)}
      19 {:op :insert-take :track-id t :take-id (when (.nextBoolean rnd) k) :new-take-id (fresh-id rnd)}
      20 {:op :move-take :track-id t :take-id k :to (.nextInt rnd 4)}
      21 (if (zero? (.nextInt rnd 8))
           {:op :delete-tracks :track-ids #{(pick rnd [t1 t2 t3])}}
           {:op :show-takes :track-id t :shown? (.nextBoolean rnd)}))))

(defn- fix-step
  [step]
  (cond-> step
    (contains? step :clip-ids) (update :clip-ids #(into #{} (keep (fn [x] (if (map? x) (:id x) x))) %))))

(defn- strip
  [item]
  (cwalk/postwalk #(if (map? %) (dissoc % :id) %)
                  (dissoc item :take-id :take/source :timeline/start :timeline/duration :timeline/offset :track-id)))

(defn- close? [a b] (< (Math/abs (- (double (or a 0.0)) (double (or b 0.0)))) 1e-9))

(defn- end-of [item] (+ (double (:timeline/start item)) (double (:timeline/duration item))))

(defn- same-cut? [n cut]
  (and (close? (:timeline/start n) (:timeline/start cut))
       (close? (:timeline/duration n) (:timeline/duration cut))
       (takes/same-origin? n cut)
       (= (strip n) (strip cut))))

(defn- touches? [item [a b]]
  (let [s (double (:timeline/start item))]
    (if (contains? takes/mark-types (:type item))
      (and (<= (double a) s) (< s (double b)))
      (and (< s (double b)) (> (end-of item) (double a))))))

(defn- spans-minus [spans [a b]]
  (let [a (double a) b (double b)]
    (takes/merge-spans (mapcat (fn [[s e]]
                                 (let [s (double s) e (double e)]
                                   (if (or (<= e a) (>= s b))
                                     [[s e]]
                                     (cond-> []
                                       (< s a) (conj [s a])
                                       (> e b) (conj [b e])))))
                               spans))))

(defn- by-id [items] (into {} (map (juxt :id identity)) items))

(defn- backed?
  [items copy]
  (let [{:keys [take-id item-id]} (:take/source copy)
        src (when (and take-id (nil? (:take-id copy)))
              (some #(when (and (= item-id (:id %)) (= take-id (:take-id %)) (= (:track-id copy) (:track-id %))) %) items))
        cut (when src (model/clip-to src (:timeline/start copy) (end-of copy)))]
    (boolean (and cut (same-cut? copy cut)))))

(defn- removed-leaves [b a]
  (into #{} (remove (model/leaf-track-ids (:tracks a))) (model/leaf-track-ids (:tracks b))))

(defn- walk-partners
  [cue ids]
  (let [items (:items cue)
        take-rec (into {} (for [t (model/leaf-track-ids (:tracks cue)) k (takes-of cue t) :when (:recorded k)]
                            [[t (:id k)] (select-keys (:recorded k) [:session :pass])]))
        rec (fn [x] (let [{:keys [session pass]} (:recorded x)] (when (and (some? session) (some? pass)) [session pass])))
        role (fn [x] (if (= :press (:type x)) (:role x) (when-not (= :fx (:type x)) (get-in x [:recorded :role]))))
        same-start? (fn [a b] (and (number? (:timeline/start a)) (number? (:timeline/start b))
                                   (== (double (:timeline/start a)) (double (:timeline/start b)))))
        clip-pair? (fn [a b] (and (some? (role a)) (= (role a) (role b)) (= (:track-id a) (:track-id b))
                                  (= (:take-id a) (:take-id b)) (same-start? a b) (some? (rec a)) (= (rec a) (rec b))))
        lane (fn [x] (if-let [k (:take-id x)]
                       (when-let [r (take-rec [(:track-id x) k])] (when (and (:session r) (:pass r)) r))
                       :main))
        fx-pair? (fn [f p] (and (= :fx (:type f)) (= :press (:type p))
                                (= (:role p) (if (= :flash (get-in f [:recorded :by])) :flash :vibe))
                                (same-start? f p) (some? (rec f)) (= (rec f) (rec p))
                                (some? (lane f)) (= (lane f) (lane p))))
        pair? (fn [a b] (or (clip-pair? a b) (fx-pair? a b) (fx-pair? b a)))]
    (loop [in (set ids)]
      (let [members (filter #(contains? in (:id %)) items)
            more (into in (keep (fn [x] (when (some #(pair? x %) members) (:id x)))) items)]
        (if (= more in) in (recur more))))))

(defn- lane-problems
  [b a {:keys [op] :as step}]
  (let [a-by (by-id (:items a))
        partners (walk-partners b (or (:clip-ids step) (some-> (:clip-id step) hash-set) #{}))
        gone-takes (into #{}
                         (for [t (model/leaf-track-ids (:tracks b))
                               k (map :id (takes-of b t))
                               :when (not-any? #(= k (:id %)) (takes-of a t))]
                           [t k]))
        dead-tracks (removed-leaves b a)
        moved (case op
                :move-clips (if (:to-track step) partners #{})
                :set-clip-track partners
                :delete-clips partners
                #{})
        edited (case op
                 (:move-clips :split-clips :trim-start :trim-end :add-effect) partners
                 #{})]
    (for [l (:items b)
          :let [k (:take-id l) t (:track-id l) l' (a-by (:id l))]
          :when k
          problem [(cond
                     (or (contains? gone-takes [t k]) (contains? dead-tracks t))
                     (when (and l' (not (contains? moved (:id l))))
                       (str "a lane item of a deleted take or track is still there: " (:id l)))

                     (contains? moved (:id l)) nil

                     (nil? l') (str "a lane item went: " (:id l))

                     (not= [t k] [(:track-id l') (:take-id l')]) (str "a lane item left its lane: " (:id l))

                     (and (= :split-clips op) (contains? edited (:id l)) (not= l l'))
                     (let [right (some #(when (and (not (contains? (set (map :id (:items b))) (:id %)))
                                                   (= k (:take-id %)) (close? (:timeline/start %) (end-of l')))
                                          %)
                                       (:items a))]
                       (when-not (and right (close? (:timeline/start l') (:timeline/start l)) (close? (end-of right) (end-of l))
                                      (takes/same-origin? l l') (takes/same-origin? l right))
                         (str "a split's halves don't cover its window with its origin: " (:id l))))

                     (contains? edited (:id l)) nil

                     (not= l l') (str "a lane item changed: " (:id l)))]
          :when problem]
      problem)))

(defn- pieces-of
  [b {:keys [op track-id take-id start end take]}]
  (when (contains? (model/leaf-track-ids (:tracks b)) track-id)
    (case op
      :add-take (let [[s e] (:span take)]
                  (when (and (number? s) (number? e) (Double/isFinite (double s)) (Double/isFinite (double e)))
                    (let [s (max 0.0 (double s)) e (double e)]
                      (when (>= (- e s) model/min-clip-length) [[s e]]))))
      :comp (when-let [k (some #(when (= take-id (:id %)) %) (takes-of b track-id))]
              (seq (filterv (fn [[x y]] (>= (- (double y) (double x)) model/min-clip-length))
                            (if (and (number? start) (number? end))
                              (takes/intersect (:spans k) [start end])
                              (:spans k)))))
      nil)))

(defn- main-problems
  [b a {:keys [op track-id take] :as step}]
  (when-let [pieces (seq (pieces-of b step))]
    (let [t track-id
          k (if (= :add-take op) (:id take) (:take-id step))
          overdub? (and (= :add-take op) (= :overdub (:mode take)))
          heard-pass (some-> (:quiet take) (dissoc :tracks))
          heard? #(takes/plays? % #{} {} heard-pass)
          main? #(and (= t (:track-id %)) (nil? (:take-id %)))
          b-ids (set (map :id (:items b)))
          a-by (by-id (:items a))
          before-takes (set (map :id (takes-of b t)))
          new-takes (remove #(contains? before-takes (:id %)) (takes-of a t))
          kept (filter #(not= k (:id %)) new-takes)
          kept-ids (set (map :id kept))
          new-lane (filter #(and (= t (:track-id %)) (contains? (conj kept-ids k) (:take-id %)) (not (b-ids (:id %)))) (:items a))
          changed (filter #(and (main? %) (some (partial touches? %) pieces) (not= % (a-by (:id %)))) (:items b))
          needs (for [m changed
                      :when (not (backed? (:items b) m))
                      piece pieces
                      :let [cut (model/clip-to m (first piece) (second piece))]
                      :when cut]
                  [m cut])
          pass-ids (set (map :id (:items take)))]
      (concat
       (for [[m cut] needs
             :when (not-any? #(same-cut? % cut) new-lane)]
         (str "main-lane content no take backs was lost: " (:id m)))
       (when (and (empty? (filter (fn [[m _]] (or (not overdub?) (not (heard? m)))) needs)) (seq kept))
         ["a Kept take with nothing unbacked to keep"])
       (when (< 1 (count kept)) ["more than one Kept take"])
       (for [n (filter main? (:items a))
             :when (some (partial touches? n) pieces)
             :when (not (backed? (:items a) n))]
         (str "an unbacked main-lane item in the span afterwards: " (:id n)))
       (for [m (:items b)
             :when (not (and (main? m) (some (partial touches? m) pieces)))
             :when (not= m (a-by (:id m)))]
         (str "an item outside the span, or off the track's main lane, changed: " (:id m)))
       (for [m changed
             :when (not (contains? takes/mark-types (:type m)))
             :let [outside (reduce spans-minus [[(:timeline/start m) (end-of m)]] pieces)
                   [gs] (first (filter (fn [[x y]] (>= (- (double y) (double x)) model/min-clip-length)) outside))
                   m' (a-by (:id m))]
             :when gs
             :when (not (and m' (close? (:timeline/start m') gs) (takes/same-origin? m m')))]
         (str "a straddling item's outside part lost its id, start or origin: " (:id m)))
       (when (and overdub? heard-pass)
         (for [n new-lane
               :when (= k (:take-id n))
               :when (not (pass-ids (:id n)))
               :when (not (heard? (dissoc n :take-id)))]
           (str "an overdub copied a layer its pass kept quiet: " (:id n))))))))

(defn- all-targets [x]
  (let [found (volatile! #{})]
    (cwalk/postwalk #(do (when (and (map? %) (contains? % :target)) (vswap! found conj (:target %))) %) x)
    @found))

(defn- target-problems
  [b a step]
  (let [allowed (into (all-targets [(:items b) (:tracks b)]) (all-targets (get-in step [:take :items])))
        b-ids (set (map :id (:items b)))
        a-by (by-id (:items a))]
    (concat
     (for [t (all-targets [(:items a) (:tracks a)]) :when (not (allowed t))]
       (str "a new target: " t))
     (for [n (:items a)
           :when (and (:take/source n) (not (b-ids (:id n))))
           :let [src (a-by (get-in n [:take/source :item-id]))]
           :when (and src (not= (:target src) (:target n)))]
       (str "a copy's target isn't its source's: " (:id n))))))

(def ^:private point [[0.1 0.2 1.0 1.0 1.0]])

(defn- render [cue b]
  (frame-service/generate-frames-by-zone
   cue {:accumulated-beats b :effective-beats b :phase-offset 0.0 :accumulated-ms (* b 500.0) :time-ms (* b 500.0) :bpm 120.0}
   {}))

(defn- without-takes [cue]
  (letfn [(strip-tracks [ts] (mapv #(cond-> (dissoc % :takes) (:items %) (update :items strip-tracks)) ts))]
    (-> cue
        (update :items #(filterv (comp nil? :take-id) %))
        (update :tracks strip-tracks))))

(defn- render-problems
  [a]
  (let [plain (without-takes a)]
    (for [b [1.0 5.0 9.0]
          :when (not= (render a b) (render plain b))]
      (str "lanes changed what plays at beat " b))))

(defn- span-problems
  [a]
  (let [end (model/content-end a)]
    (concat
     (for [item (:items a)
           :let [k (:take-id item)]
           :when k
           :let [take (some #(when (= k (:id %)) %) (takes-of a (:track-id item)))]
           :when (not-any? (fn [[s e]] (and (<= (- (double s) 1e-9) (double (:timeline/start item))) (<= (end-of item) (+ (double e) 1e-9))))
                           (:spans take))]
       (str "no span covers a lane item: " (:id item)))
     (for [t (model/leaf-track-ids (:tracks a)) take (takes-of a t) [_ e] (:spans take)
           :when (< end (double e))]
       "content-end is before a span's end"))))

(defn- enveloped [cue]
  (for [item (:items cue) fx (:effects item) :when (:automation fx)]
    {:id (:id item) :origin (takes/origin item) :automation (:automation fx)}))

(defn- envelope-problems
  [b a step]
  (let [was (enveloped b)
        moves? (#{:move-clips :duplicate-clips} (:op step))]
    (for [{:keys [id origin automation]} (enveloped a)
          :when (not-any? #(and (= automation (:automation %))
                                (or moves? (close? origin (:origin %))))
                          was)]
      (str "an envelope was rewritten, made or moved off its origin: " id))))

(defn- step-problems [b a step]
  (vec (concat (when-not (identical? a (model/normalize-timeline-cue a)) ["not normalized"])
               (envelope-problems b a step)
               (lane-problems b a step)
               (main-problems b a step)
               (target-problems b a step)
               (render-problems a)
               (span-problems a))))

(defn- replay
  [seed steps]
  (with-redefs [random-uuid (walk/counting-uuids)
                presets/generate-frame (constantly point)]
    (loop [cue (initial-cue (Random. (long seed))) [s & more] (seq steps) i 0]
      (if (nil? s)
        nil
        (let [cue' (model/apply-op cue s {})
              problems (step-problems cue cue' s)]
          (if (seq problems)
            {:step i :problems problems}
            (recur cue' more (inc i))))))))

(defn- walk-seed
  [seed]
  (with-redefs [random-uuid (walk/counting-uuids)
                presets/generate-frame (constantly point)]
    (let [rnd (Random. (long seed))
          start (initial-cue rnd)]
      (loop [cue start steps [] i 0]
        (if (= i 300)
          [steps nil]
          (let [step (fix-step (gen-step rnd cue (inc (quot i 20))))
                cue' (model/apply-op cue step {})
                problems (step-problems cue cue' step)
                steps (conj steps step)]
            (if (seq problems)
              [steps {:step i :problems problems}]
              (recur cue' steps (inc i)))))))))

(deftest envelopes-ride-with-their-clips-test
  (with-redefs [random-uuid (walk/counting-uuids)
                presets/generate-frame (constantly point)]
    (let [rnd (Random. 1)
          start (initial-cue rnd)
          ends (loop [cue start i 0 seen []]
                 (if (= i 300)
                   seen
                   (let [step (fix-step (gen-step rnd cue (inc (quot i 20))))
                         cue' (model/apply-op cue step {})]
                     (recur cue' (inc i) (conj seen (count (enveloped cue')))))))]
      (is (pos? (count (enveloped start))) "the walk starts with envelopes")
      (is (some #(> % (count (enveloped start))) ends) "and a step copies one, so the walk checks a copy's")
      (is (seq (envelope-problems start (assoc-in start [:items 0 :effects 0 :automation :x-scale 0 1] 0.123) {:op :trim-end}))
          "the check sees a rewritten envelope")
      (is (seq (envelope-problems start (update-in start [:items 0 :timeline/start] + 1.0) {:op :trim-end}))
          "and one moved off its origin by anything but a move"))))

(deftest takes-walk-test
  (doseq [seed (walk/seeds "TAKES_FUZZ" [1 2 3 4 5])]
    (let [[steps failure] (walk-seed seed)]
      (when failure
        (let [{small :steps f :failure} (walk/shrink steps #(replay seed %))]
          (is (nil? failure)
              (str "TAKES_FUZZ_SEED=" seed " step " (:step failure) ": " (:problems failure)
                   "\nshrunk to " (count small) " steps: " (pr-str small) "\n" (pr-str (:problems f))))))
      (is (nil? failure)))))
