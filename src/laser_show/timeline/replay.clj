(ns laser-show.timeline.replay
  "A recorded show's replay (performance recording PR-P,
   plans/2026-12-02-performance-recording/04-replay-and-automation.md),
   pure: every query a show's replay needs, so that neither show time nor
   the pulses know item types.

   - index: what a show replays, from the items that play
     (model/playing-items), built only when the show changes;
   - pulses-at: the show's own presses at a beat, shaped as pulses/view,
     a function of the beat (a seek gives what playing to it gives);
   - look?, look-at, look-ctx: the show's recorded look (its FX items), on
     its own frames only;
   - dark?: a recorded BLACKOUT, which only takes the show's own light away;
   - look-effects, fx-items: what a pass's look changes become (04 §7.8).

   The saved shapes are docs/RECORDED_SHOWS.md's C-2."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.pulses :as pulses]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.takes :as takes]
            [laser-show.vibes.faders :as faders]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const eps 1e-9)

(def ^:private released
  "The sources a press is held for (its :timeline/duration)."
  #{:hit :accent :flash})

(def ^:private press-roles #{:hit :accent :flash :vibe})

(def sources
  "The sources a show's own view can hold, in the order it is built."
  [:hit :accent :flash :vibe :cue])


;; The index

(defn- strip-masters [items]
  (into []
        (keep (fn [item]
                (cond
                  (chains/group? item) (let [g (update item :items strip-masters)]
                                         (when (seq (:items g)) g))
                  (faders/master-effect? item) nil
                  :else item)))
        items))

(defn- start-of ^double [item] (double (or (model/clip-start item) 0.0)))

(defn- end-of ^double [item]
  (+ (start-of item) (double (or (model/clip-length item) 0.0))))

(defn- pulses? [item]
  (and (= :press (:type item))
       (contains? press-roles (:role item))
       (not (and (= :vibe (:role item)) (false? (get-in item [:press :pulse?]))))))

(defn- cue-origin
  "A recorded clip's :cue press, its origin start − offset, when that lies
   inside it (offset ≤ 0, the origin before its end); else nil."
  [item]
  (when (and (some? (get-in item [:recorded :role]))
             (not (contains? takes/no-light-types (:type item))))
    (let [s (start-of item)
          o (double (or (:timeline/offset item) 0.0))
          origin (- s o)]
      (when (and (<= o 0.0) (< origin (end-of item)))
        origin))))

(defn- same-lane? [a b]
  (and (= (:track-id a) (:track-id b)) (= (:take-id a) (:take-id b))))

(defn- near? [^double a ^double b] (< (Math/abs (- a b)) eps))

(defn- role-index
  "{:starts :ends :wrap-ends} of one role's presses and {:starts :ends
   :unwrapped} of its holds, from its playing press items, continued holds
   followed back to the press that began them (04 §7.3)."
  [items loop-span]
  (let [items (vec (sort-by start-of items))
        ;; roots: [kind i]; entries keep each item's own end and its root
        step (fn [{:keys [presses holds seen] :as acc} item]
               (let [s (start-of item) e (end-of item)]
                 (if-not (get-in item [:press :continued?])
                   (-> acc
                       (update :presses conj {:start s :end e})
                       (update :seen conj {:item item :end e :root [:press (count presses)]}))
                   (if-let [pred (some #(when (and (same-lane? (:item %) item) (near? (double (:end %)) s)) %) (rseq seen))]
                     (let [[kind i] (:root pred)
                           path (if (= :press kind) [:presses i :end] [:holds i :end])]
                       (-> acc
                           (update-in path #(max (double %) e))
                           (update :seen conj {:item item :end e :root (:root pred)})))
                     (-> acc
                         (update :holds conj {:start s :end e :item item})
                         (update :seen conj {:item item :end e :root [:hold (count holds)]}))))))
        {:keys [presses holds seen]} (reduce step {:presses [] :holds [] :seen []} items)
        ;; A hold at the loop's start continues, once wrapped, a press of
        ;; its lane that ends at the loop's end
        [presses holds] (if-let [[ls le] loop-span]
                          (reduce (fn [[ps hs] [hi h]]
                                    (if-let [pred (when (near? (double (:start h)) (double ls))
                                                    (some #(when (and (same-lane? (:item %) (:item h))
                                                                      (near? (double (:end %)) (double le))
                                                                      (= :press (first (:root %))))
                                                             %)
                                                          seen))]
                                      [(assoc-in ps [(second (:root pred)) :wrap-end] (:end h))
                                       (assoc-in hs [hi :unwrapped?] true)]
                                      [ps hs]))
                                  [presses holds]
                                  (map-indexed vector holds))
                          [presses holds])]
    {:starts (double-array (map :start presses))
     :ends (double-array (map :end presses))
     :wrap-ends (double-array (map #(double (or (:wrap-end %) Double/NaN)) presses))
     :holds (mapv #(select-keys % [:start :end :unwrapped?]) holds)}))

(defn- cue-index [origins]
  (let [os (double-array (sort origins))]
    {:starts os :ends os :wrap-ends (double-array (repeat (alength os) Double/NaN)) :holds []}))

(defn- loop-span [cue]
  (let [{:keys [enabled? start duration]} (:loop cue)]
    (when (and enabled? (number? start) (number? duration) (pos? (double duration)))
      [(double start) (+ (double start) (double duration))])))

(defn index
  "The replay index of cue (04 §7.2) from playing, the items of it that play
   (model/playing-items), or nil when it replays nothing (an old show: R-6).
   {:presses {source {:starts :ends :wrap-ends :holds}} :looks [{:start :end
   :cell :offset :effects :order}] :blackouts [[s e] …] :look? :bed?}: no
   :vibe press with :pulse? false; each FX item's :effects through
   effects/point-effects and without a Master again, so an edit that put a
   zone pattern or a Master in one plays its other point effects only."
  [cue playing]
  (let [lp (loop-span cue)
        by-role (group-by :role (filter pulses? playing))
        origins (keep cue-origin playing)
        presses (cond-> (into {} (map (fn [[role items]] [role (role-index items lp)])) by-role)
                  (seq origins) (assoc :cue (cue-index origins)))
        fx (keep-indexed (fn [i item]
                           (when (= :fx (:type item))
                             {:start (start-of item) :end (end-of item) :cell (:fx/cell item)
                              :offset (double (or (:fx/beat-offset item) 0.0))
                              :effects (strip-masters (effects/point-effects (vec (:effects item []))))
                              :order i}))
                         playing)
        looks (vec (sort-by (juxt :start :order) fx))
        blackouts (vec (sort (keep #(when (= :blackout (:type %)) [(start-of %) (end-of %)]) playing)))
        bed? (boolean (some #(and (= :bed (get-in % [:recorded :voice]))
                                  (not (contains? takes/no-light-types (:type %))))
                            playing))]
    (when (or (seq presses) (seq looks) (seq blackouts) bed?)
      {:presses presses
       :looks looks
       :blackouts blackouts
       :look? (boolean (seq looks))
       :bed? bed?})))


;; A show's presses at a beat

(defn- upper
  "How many of the ascending xs are ≤ x."
  ^long [^doubles xs ^double x]
  (loop [lo 0 hi (alength xs)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (<= (aget xs mid) x) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn- lower
  "How many of the ascending xs are < x."
  ^long [^doubles xs ^double x]
  (loop [lo 0 hi (alength xs)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (< (aget xs mid) x) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn- source-view
  [source {:keys [^doubles starts ^doubles ends ^doubles wrap-ends holds]} beat ms-per-beat lp]
  (let [beat (double beat)
        ms-per-beat (double ms-per-beat)
        b+ (+ beat eps)
        k (upper starts b+)
        [lo hi len] (if lp
                      [(lower starts (double (first lp))) (lower starts (double (second lp)))
                       (- (double (second lp)) (double (first lp)))]
                      [0 k 0.0])
        lo (long lo) hi (long hi) len (double len)
        cur-end (min k hi)
        ;; newest press: this cycle's latest, else the cycle before's
        [ni prior?] (cond
                      (> cur-end lo) [(dec cur-end) false]
                      (and lp (> hi (max k lo))) [(dec hi) true]
                      :else [nil false])
        ni (when ni (long ni))
        press-age (when ni (+ (- beat (aget starts ni)) (if prior? len 0.0)))
        press-end-age (when ni
                        (if prior?
                          (let [w (aget wrap-ends ni)]
                            (if (Double/isNaN w) (+ (- beat (aget ends ni)) len) (- beat w)))
                          (- beat (aget ends ni))))
        hold (reduce (fn [best {:keys [start end unwrapped?]}]
                       (let [s (double start)
                             age (cond
                                   (and lp unwrapped?) nil
                                   (and lp (or (< s (double (first lp))) (>= s (double (second lp))))) nil
                                   (<= s b+) (- beat s)
                                   lp (+ (- beat s) len)
                                   :else nil)]
                         (if (and age (or (nil? best) (<= (double age) (double (:age best)))))
                           {:age age :end-age (if (and lp (> s b+)) (+ (- beat (double end)) len) (- beat (double end)))}
                           best)))
                     nil
                     holds)
        use-hold? (and hold (or (nil? press-age) (<= (double (:age hold)) (double press-age))))]
    (when (or ni hold)
      (let [age (double (if use-hold? (:age hold) press-age))
            end-age (double (if use-hold? (:end-age hold) press-end-age))
            r? (contains? released source)
            held? (and r? (neg? end-age))
            recent (let [cur (range (dec cur-end) (dec lo) -1)
                         before (when lp (range (dec hi) (dec (max k lo)) -1))]
                     (into []
                           (comp (take pulses/max-recent)
                                 (map (fn [[i p?]] (+ (- beat (aget starts (long i))) (if p? len 0.0)))))
                           (concat (map #(vector % false) cur) (map #(vector % true) before))))]
        {:count (if ni (inc (long ni)) 0)
         :beats age
         :ms (* age ms-per-beat)
         :held? held?
         :since-release (when (and r? (not held?)) end-age)
         :recent recent}))))

(defn pulses-at
  "The show's own view at its beat (04 §7.3), shaped as pulses/view: for
   each source with a press that counts, {:count :beats :ms :held?
   :since-release :recent}, and :any from HIT, ACCENT and FLASH. :ms at the
   show's tempo bpm. Once the run has wrapped (wrapped?, while loop is on),
   only presses inside the loop count, those after the beat one loop length
   older. {} for a nil index."
  [index beat {:keys [bpm wrapped? loop]}]
  (let [presses (:presses index)]
    (if (empty? presses)
      {}
      (let [beat (double beat)
            ms-per-beat (/ 60000.0 (double (or bpm 120.0)))
            lp (when wrapped? (loop-span {:loop loop}))
            v (reduce-kv (fn [acc source idx]
                           (if-let [s (source-view source idx beat ms-per-beat lp)]
                             (assoc acc source s)
                             acc))
                         {}
                         presses)]
        (pulses/with-any v)))))


;; The look

(defn look?
  "Does the show play its own look: an FX item plays, anywhere in it?"
  [index]
  (boolean (:look? index)))

(defn look-at
  "The show's look chains at its window beat: [{:offset :effects :cells}
   …], the FX items that play there, one per cell (the later start wins; of
   two with one start, the later in the show's items), but a cell in
   live-cells (it applies live on the show's frames: a cell applies at most
   once), grouped by :fx/beat-offset. nil when none."
  [index beat live-cells]
  (let [beat (double beat)
        winners (reduce (fn [acc {:keys [start end cell] :as l}]
                          (if (and (<= (double start) beat) (< beat (double end)))
                            (assoc acc cell l)
                            acc))
                        {}
                        (:looks index))
        playing (sort-by (juxt :start :order) (remove #(contains? live-cells (:cell %)) (vals winners)))]
    (when (seq playing)
      (let [offsets (distinct (map :offset playing))]
        (mapv (fn [o]
                (let [ls (filter #(== (double o) (double (:offset %))) playing)]
                  {:offset o :effects (into [] (mapcat :effects) ls) :cells (mapv :cell ls)}))
              offsets)))))

(defn look-ctx
  "The clock a look chain runs on: the show's timing-ctx, its beats moved on
   by offset (:fx/beat-offset, so its clock runs as the grid's did in its
   pass) and its ms by as long at the show's tempo."
  [timing-ctx offset]
  (let [o (double offset)]
    (if (zero? o)
      timing-ctx
      (let [ms (* o (/ 60000.0 (double (or (:bpm timing-ctx) 120.0))))]
        (assoc timing-ctx
               :accumulated-beats (+ (double (or (:accumulated-beats timing-ctx) 0.0)) o)
               :effective-beats (+ (double (or (:effective-beats timing-ctx) 0.0)) o)
               :accumulated-ms (+ (double (or (:accumulated-ms timing-ctx) 0.0)) ms)
               :time-ms (+ (double (or (:time-ms timing-ctx) 0.0)) ms))))))

(defn dark?
  "Does a recorded BLACKOUT play at the show's window beat?"
  [index beat]
  (let [beat (double beat)]
    (boolean (some (fn [[s e]] (and (<= (double s) beat) (< beat (double e)))) (:blackouts index)))))


;; What a pass's look becomes (04 §7.8)

(defn look-effects
  "An FX item's copy of an effect cell's items: its point effects, with
   fresh ids, never a Master, a zone pattern or a Map cycle (S-1). nil when
   nothing is left."
  [items]
  (let [out (strip-masters (effects/point-effects (vec (or items []))))]
    (when (seq out)
      (chains/deep-copy-items out))))

(defn- fx-name [vibe-name cell-name cell]
  (let [n (or (not-empty cell-name) (str "Cell " (inc (long (first cell))) "." (inc (long (second cell)))))]
    (if (not-empty vibe-name) (str vibe-name " · " n) n)))

(defn fx-items
  "The FX items of a pass's look changes (04 §7.8): changes in beat order,
   each {:beat :on {cell {:name :items}} :off #{cell} :by :vibe :vibe-name}
   (:by :set by default); a cell is on from the change that switched it on
   to the one that switched it off, or the span's end. Each takes the :vibe
   and :vibe-name of the change that switched it on. Fresh ids, by start; a
   cell whose look-effects is nil makes none."
  [changes {:keys [span beat-offset session pass]}]
  (let [[_ e] span
        close (fn [acc cell end]
                (if-let [{:keys [start] :as o} (get-in acc [:open cell])]
                  (cond-> (update acc :open dissoc cell)
                    (> (double end) (double start)) (update :done conj (assoc o :end end :cell cell)))
                  acc))
        acc (reduce (fn [acc {:keys [beat on off by vibe vibe-name]}]
                      (let [acc (reduce #(close %1 %2 beat) acc (concat off (keys on)))]
                        (reduce-kv (fn [acc cell {:keys [name items]}]
                                     (-> acc
                                         (assoc-in [:open cell] {:start (double beat) :order (:n acc)
                                                                 :name name :items items :by (or by :set)
                                                                 :vibe vibe :vibe-name vibe-name})
                                         (update :n inc)))
                                   acc
                                   on)))
                    {:open {} :done [] :n 0}
                    changes)
        acc (reduce #(close %1 %2 e) acc (keys (:open acc)))]
    (into []
          (keep (fn [{:keys [start end cell name items by vibe vibe-name]}]
                  (when-let [fx (look-effects items)]
                    {:id (random-uuid) :type :fx :name (fx-name vibe-name name cell)
                     :effects fx :fx/cell cell :fx/beat-offset (double (or beat-offset 0.0))
                     :timeline/start (double start) :timeline/duration (- (double end) (double start))
                     :recorded {:vibe vibe :by by :session session :pass pass}})))
          (sort-by (juxt :start :order) (:done acc)))))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
