(ns laser-show.routing.zone-remap
  "The zone stage: a cue's frames by key move between places on the beat or a
   press, before the point effects. Pure. A pattern maps each key to another or
   drops it (move, gate, permute); frames landing on one key join in old-key
   order, each object once; no point or colour changes. Step
   ⌊offset + rate·t + 1e-9⌋, t the pattern clock's beats or a press count."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.pulses :as pulses]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]))

(def lit-styles
  "The styles that light some of the lane's places each step: they move a
   picture there (copying it when several are lit), or keep only what is
   lit. :steps is a step grid's (zones plan Z6): its places are data."
  #{:alternate :chase :ping-pong :random :steps})

(def permute-styles
  "The styles that trade what is in the lane's places: a bijection."
  #{:shift :swap})

(def pattern-defaults
  "What a pattern's parameters are when it doesn't say. routing.zone-patterns
   has their definitions, whose :defaults are these."
  {:style :alternate :zones [:auto/left :auto/right] :steps [] :source :auto :from :all :rate 1.0 :offset 0.0
   :step-on :clock :clock :global :path :loop :width 1 :seed 0 :follow-pads? true :restart-on :own})

(defn step-on
  "What a pattern steps on: its :step-on when that is a keyword (a pulse
   source or :clock), else pattern-defaults' :clock. A hand-edited file can
   hold text or a number there."
  [params]
  (let [s (:step-on params)]
    (if (keyword? s) s (:step-on pattern-defaults))))

(defn step-index
  "The step a pattern is at: ⌊offset + rate·t + 1e-9⌋ (vibe Phase 8: the
   allowance keeps a Step's 2.9999999999 on step 3). Negative for a
   backwards rate before t's start."
  ^long [offset rate t]
  (long (Math/floor (+ (double offset) (* (double rate) (double t)) 1e-9))))

(defn ring-index
  "Which of n places step is at along path: :loop goes round (step mod n),
   :bounce goes there and back (m = step mod (2n − 2), then m, or 2n − 2 − m
   past the end). One place, or none: 0."
  ^long [step n path]
  (let [n (long n)
        step (long step)]
    (cond
      (<= n 1) 0
      (= :bounce path) (let [span (- (* 2 n) 2)
                             m (mod step span)]
                         (if (< m n) m (- span m)))
      :else (mod step n))))

(defn scatter-index
  "Random's place for step of n: a golden-ratio walk that never repeats for 3
   or more and floors a negative step; for 2 (step + seed) mod 2; for 1, 0."
  ^long [step n seed]
  (let [n (long n)
        k (+ (long step) (long seed))]
    (cond
      (<= n 1) 0
      (= 2 n) (mod k 2)
      :else (pulses/step-index :scatter n k))))

(defn pattern-t
  "What a pattern's step counts at ctx {:beats :pulses}: its clock's beats
   (since :restart-on's newest press), or a pulse source's press count."
  ^double [params {:keys [beats pulses]}]
  (let [source (step-on params)]
    (if (= :clock source)
      (let [base (double (or (get beats (if (= :cue (:clock params)) :cue :global)) 0.0))
            restart (:restart-on params)]
        (if (and restart (not= :own restart))
          (double (:effective-beats (pulses/rebase {:effective-beats base :pulses pulses} restart true)))
          base))
      (double (or (get-in pulses [source :count]) 0)))))

(defn effective-style
  "The style a pattern plays: the pattern pads' live style (live: nil As
   set, :off, or a style) when the pattern follows the pads (:follow-pads?,
   true when unset), else its own. :off means it doesn't move."
  [params live]
  (if (and (some? live) (not (false? (:follow-pads? params))))
    live
    (:style params)))

(defn lane
  "A pattern's places in order: refs with :lane/lasers put as each laser of
   lasers (or Left and Right for one), unknown refs and repeats dropped."
  [refs known? lasers]
  (let [known? (or known? (constantly true))]
    (into []
          (comp (mapcat (fn [r]
                          (if (= :lane/lasers r)
                            (if (= 1 (count lasers)) [:auto/left :auto/right] (map rig/laser-ref lasers))
                            [r])))
                (filter #(and (keyword? %) (known? %)))
                (distinct))
          refs)))

(defn- clamp-width
  ^long [width n]
  (let [n (long n)]
    (max 1 (min n (long (cue-timing/finite-in width 1.0 (double (max 1 n)) 1.0))))))

(defn- window
  [l start width]
  (let [n (count l)]
    (into #{} (map #(nth l (mod (+ (long start) (long %)) n))) (range width))))

(defn grid-steps
  "A step grid's steps (zones plan Z6): its :steps when they are a vector
   of steps, else none. A step that isn't a collection of refs is a rest."
  [params]
  (let [steps (:steps params)]
    (if (sequential? steps) steps [])))

(defn- grid-step
  [params k]
  (let [steps (grid-steps params)
        n (count steps)]
    (when (pos? n)
      (let [step (nth steps (mod (long k) n))]
        (when (sequential? step) step)))))

(defn lit-set
  "The places of lane l lit at step for a lit style: Alternate, Chase,
   Ping-pong, Random (by :width, :path, :seed) or a step grid's :steps; one
   place lights on every step, none lights nothing."
  [style params l step]
  (let [n (count l)
        width (clamp-width (:width params) n)]
    (if (zero? n)
      #{}
      (case style
        :alternate (into #{} (keep-indexed (fn [i r] (when (= (mod i 2) (mod step 2)) r))) l)
        (:chase :ping-pong) (let [path (if (= :ping-pong style) :bounce (:path params))]
                              (if (= :bounce path)
                                (let [start (ring-index step (inc (- n width)) :bounce)]
                                  (into #{} (subvec l start (+ start width))))
                                (window l (ring-index step n :loop) width)))
        :random (let [seed (long (or (cue-timing/finite (:seed params)) (:seed pattern-defaults)))]
                  (window l (scatter-index step n seed) width))
        :steps (let [lit (set (grid-step params step))]
                 (into #{} (filter lit) l))
        #{}))))

(defn permutation
  "{from to} of the places of lane l that move at step for Shift or Swap; {}
   when none does."
  [style l step]
  (let [n (count l)]
    (if (< n 2)
      {}
      (case style
        :shift (let [k (mod (long step) n)]
                 (if (zero? k)
                   {}
                   (into {} (map-indexed (fn [i r] [r (nth l (mod (+ i k) n))])) l)))
        :swap (if (odd? (long step)) {(nth l 0) (nth l 1) (nth l 1) (nth l 0)} {})
        {}))))

(defn- join
  [fs]
  (let [once (reduce (fn [acc f] (if (some #(identical? % f) acc) acc (conj acc f))) [] fs)]
    (if (= 1 (count once))
      (first once)
      (frames/concatenate-frames once))))

(defn- rekey
  [frames f]
  (let [moves (mapv (fn [[k frame]] [k (f k) frame]) frames)]
    (if (every? (fn [[k k']] (= k k')) moves)
      frames
      (reduce-kv (fn [acc k' entries]
                   (if-let [frame (join (map #(nth % 2) (sort-by (comp compose/key-order first) entries)))]
                     (assoc acc k' frame)
                     acc))
                 {}
                 (group-by second (filterv #(some? (nth % 1)) moves))))))

(defn rekey-item-points
  "Z3's :item-points ([[item-id {key points}] …], an edited cue's) after the
   key function f: each item's points under the keys its frames went to, so
   an editor's \"Most points\" still finds the item's laser."
  [item-points f]
  (when item-points
    (mapv (fn [[id by-key]]
            [id (reduce-kv (fn [m k n] (if-let [k' (f k)] (update m k' (fnil + 0) n) m)) {} by-key)])
          item-points)))

(defn- holds? [k ref]
  (boolean (some #{ref} (targets/key-refs k))))

(defn- move-fn
  [from lit]
  (fn [k]
    (let [refs (targets/key-refs k)]
      (cond
        (= :any from) (targets/normalize-target lit)
        (some #{from} refs) (targets/normalize-target (into (remove #{from} refs) lit))
        :else k))))

(defn- gate-fn
  [l lit]
  (let [in-lane (set l)]
    (fn [k]
      (let [refs (targets/key-refs k)]
        (if (some in-lane refs)
          (targets/normalize-target (remove #(and (in-lane %) (not (contains? lit %))) refs))
          k)))))

(defn- ref-table-fn
  [table]
  (fn [k]
    (let [refs (targets/key-refs k)]
      (if (some #(contains? table %) refs)
        (targets/normalize-target (map #(get table % %) refs))
        k))))

(defn- moves-the-picture?
  [{:keys [source from]} frames]
  (case source
    :picture true
    :zones false
    (if (= :any from)
      (boolean (seq frames))
      (boolean (some #(holds? % from) (keys frames))))))

(defn- key-fn
  [style params l step frames]
  (cond
    (or (empty? frames) (empty? l)) nil
    (and (= :steps style) (empty? (grid-steps params))) nil
    (contains? lit-styles style) (let [lit (lit-set style params l step)]
                                   (if (moves-the-picture? params frames)
                                     (move-fn (:from params) lit)
                                     (gate-fn l lit)))
    (contains? permute-styles style) (let [perm (permutation style l step)]
                                       (when (seq perm) (ref-table-fn perm)))
    :else nil))

(defn- with-defaults [params]
  (reduce-kv (fn [p k v] (if (nil? (get p k)) (assoc p k v) p))
             params
             pattern-defaults))

(defn pattern-rate
  "A zone pattern's :rate as a double, (:rate pattern-defaults) when it
   isn't a finite number."
  [params]
  (or (cue-timing/finite (:rate params)) (:rate pattern-defaults)))

(defn offset
  "A zone pattern's :offset as a double, (:offset
   pattern-defaults) when it isn't a finite number."
  [params]
  (or (cue-timing/finite (:offset params)) (:offset pattern-defaults)))

(defn pattern-step
  "The step pattern params is at, at ctx (step-index of pattern-t)."
  ^long [params ctx]
  (let [params (with-defaults params)]
    (step-index (offset params) (pattern-rate params) (pattern-t params ctx))))

(defn run-pattern
  "{:frames :step :f} of one zone pattern (params resolved) on frames at ctx
   {:beats :pulses :known? :lasers :live-style}; :f nil when no key changed."
  [frames params ctx]
  (let [params (with-defaults params)
        style (effective-style params (:live-style ctx))
        step (pattern-step params ctx)
        l (lane (:zones params) (:known? ctx) (:lasers ctx))
        f (when (not= :off style) (key-fn style params l step frames))]
    {:frames (if f (rekey frames f) frames)
     :step step
     :f f}))

(defn routing-ctx
  "What the stage reads of a tick's routing (routing.rig/routing), the rig
   alone (07 invariant 9): {:known? (a ref a lane may name: any ref the rig
   knows) :lasers (E's ids, in rig order: Every laser)}."
  [routing]
  (let [refs (:refs routing)]
    {:known? #(contains? refs %)
     :lasers (into [] (comp (filter (comp some? :index val)) (map key))
                   (sort-by (comp :index val) (:outputs routing)))}))

(defn table-moves
  "{from to} of a Reroute :table's entries that move a picture, both in
   known?; {} for a table that isn't a map."
  [table known?]
  (if (map? table)
    (into {} (filter (fn [[from to]] (and (keyword? from) (keyword? to) (not= from to) (known? from) (known? to)))) table)
    {}))

(defn run-reroute
  "{:frames :step nil :f} of a Reroute on frames at ctx: each frame whose
   literal key holds a from moves under the mapped key; :f nil, and frames
   itself, when nothing moved."
  [frames params ctx]
  (let [table (table-moves (:table params) (:known? ctx))
        f (when (and (seq table) (seq frames)) (ref-table-fn table))
        out (if f (rekey frames f) frames)]
    {:frames out
     :step nil
     :f (when-not (identical? out frames) f)}))
