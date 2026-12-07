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
   - look-effects, fx-items: what a pass's look changes become (04 §7.8);
   - automation-at: the show's fader curves at a beat (P2, 04 §7.6), and
     thin, automation-items: what a pass's fader samples become.

   The saved shapes are docs/RECORDED_SHOWS.md's C-2."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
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

(defn- saved-offset
  "A clip's saved offset in beats, 0.0 unless it is a finite number: a
   hand-edited or foreign file can hold text or ##NaN there, and the index is
   built in show time's step, where a throw stops every show."
  [x]
  (or (cue-timing/finite x) 0.0))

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
          o (double (saved-offset (:timeline/offset item)))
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

(def fader-slots
  "The slots an :automation item can automate, and each one's name."
  {:slider-1 "Intensity" :slider-2 "Morph"})

(defn- clamp01 ^double [v] (Math/clamp (double v) 0.0 1.0))

(defn finite-point?
  "Is p a [beat value] of two finite numbers? A ##NaN would skip the dimmer
   (NaN < 1.0 is false) and reach the show's content."
  [p]
  (and (sequential? p)
       (let [[b v] p]
         (boolean (and (cue-timing/finite b) (cue-timing/finite v))))))

(defn moved?
  "Did the fader move over pts, [beat value] pairs of finite numbers in the
   order it played them: is a value more than 1e-6 from the first one's?"
  [pts]
  (when-let [[_ v0] (first pts)]
    (let [v0 (double v0)]
      (some (fn [[_ v]] (> (Math/abs (- (double v) v0)) 1e-6)) pts))))

(defn curve-points
  "pts, [show-beat value] pairs, as an :automation item's :points from show
   beat s, len beats long: each beat less s, kept in 0..len, each value in
   0..1."
  [pts s len]
  (let [s (double s) len (double len)]
    (mapv (fn [[b v]] [(-> (- (double b) s) (max 0.0) (min len)) (clamp01 v)]) pts)))

(defn- automation-index
  "{slot [{:start :end :offset :xs :vs} …]} of the playing :automation
   items, by start, then show order: each one's points as two ascending
   double arrays, own beats and values clamped to 0..1."
  [playing]
  (let [entries (keep-indexed
                 (fn [i item]
                   (when (and (= :automation (:type item)) (contains? fader-slots (:slot item)) (seq (:points item)))
                     (let [pts (sort-by first (filter finite-point? (:points item)))]
                       (when (seq pts)
                         {:slot (:slot item) :start (start-of item) :end (end-of item) :order i
                          :offset (max 0.0 (double (saved-offset (:timeline/offset item))))
                          :xs (double-array (map first pts))
                          :vs (double-array (map #(clamp01 (second %)) pts))}))))
                 playing)]
    (into {}
          (map (fn [[slot es]] [slot (vec (sort-by (juxt :start :order) es))]))
          (group-by :slot entries))))

(defn index
  "The replay index of cue (04 §7.2) from playing, the items of it that play
   (model/playing-items), or nil when it replays nothing (an old show: R-6).
   {:presses {source {:starts :ends :wrap-ends :holds}} :looks [{:start :end
   :cell :offset :effects :order}] :blackouts [[s e] …] :automation {slot
   [{:start :end :offset :xs :vs}]} :slots #{slot} :look? :bed?}: no
   :vibe press with :pulse? false; each FX item's :effects through
   effects/point-effects and without a Master again, so an edit that put a
   zone pattern or a Master in one plays its other point effects only."
  [cue playing]
  (let [lp (model/loop-of cue)
        by-role (group-by :role (filter pulses? playing))
        origins (keep cue-origin playing)
        presses (cond-> (into {} (map (fn [[role items]] [role (role-index items lp)])) by-role)
                  (seq origins) (assoc :cue (cue-index origins)))
        fx (keep-indexed (fn [i item]
                           (when (= :fx (:type item))
                             {:start (start-of item) :end (end-of item) :cell (:fx/cell item)
                              :offset (double (saved-offset (:fx/beat-offset item)))
                              :effects (strip-masters (effects/point-effects (vec (:effects item []))))
                              :order i}))
                         playing)
        looks (vec (sort-by (juxt :start :order) fx))
        blackouts (vec (sort (keep #(when (= :blackout (:type %)) [(start-of %) (end-of %)]) playing)))
        bed? (boolean (some #(and (= :bed (get-in % [:recorded :voice]))
                                  (not (contains? takes/no-light-types (:type %))))
                            playing))
        automation (automation-index playing)]
    (when (or (seq presses) (seq looks) (seq blackouts) bed? (seq automation))
      {:presses presses
       :looks looks
       :blackouts blackouts
       :automation automation
       :look? (boolean (seq looks))
       :bed? bed?
       :slots (set (keys automation))})))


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
            ms-per-beat (/ 60000.0 (double bpm))
            lp (when wrapped? (model/loop-of {:loop loop}))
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
      (let [ms (* o (/ 60000.0 (double (:bpm timing-ctx))))]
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


;; Faders (P2)

(defn- curve-at
  "The curve xs/vs at own beat x: a straight line between points, the first
   value before the first, the last after the last."
  ^double [^doubles xs ^doubles vs ^double x]
  (let [n (alength xs)
        k (upper xs x)]
    (cond
      (zero? k) (aget vs 0)
      (>= k n) (aget vs (dec n))
      :else (let [x0 (aget xs (dec k)) x1 (aget xs k)
                  v0 (aget vs (dec k)) v1 (aget vs k)
                  dx (- x1 x0)]
              (if (pos? dx)
                (+ v0 (* (- v1 v0) (/ (- x x0) dx)))
                v1)))))

(defn automation-at
  "{slot v} of the show's fader curves at its window beat (04 §7.6): each
   slot a playing :automation item covers there, at the item's own beat
   (beat − start + offset); of two, the later start wins, and of two with
   one start, the later in the show's items. A slot none covers is absent:
   it follows the live fader. {} for a nil index."
  [index beat]
  (let [beat (double beat)]
    (reduce-kv (fn [acc slot entries]
                 (let [e (reduce (fn [best {:keys [start end] :as e}]
                                   (if (and (<= (double start) beat) (< beat (double end))) e best))
                                 nil
                                 entries)]
                   (if e
                     (assoc acc slot (curve-at (:xs e) (:vs e) (+ (- beat (double (:start e))) (double (:offset e)))))
                     acc)))
               {}
               (:automation index))))

(def ^:private ^:const thin-chunk
  "thin runs on at most this many samples at once (sharing their ends), so
   its worst case is linear in the samples: about thin-chunk × n steps
   (RDP's quadratic worst case bounded per chunk; a 10-minute pass at 60
   samples a second is some 37 million steps, well under a second)."
  1024)

(defn- thin-run
  "Ramer–Douglas–Peucker on the vertical distance over pts (a vector)."
  [pts epsilon]
  (let [pts (vec pts)
        n (count pts)
        eps (double epsilon)]
    (if (<= n 2)
      pts
      (let [keep? (boolean-array n)]
        (aset keep? 0 true)
        (aset keep? (dec n) true)
        (loop [stack (list [0 (dec n)])]
          (when-let [[i j] (first stack)]
            (let [i (long i) j (long j)
                  [xi vi] (nth pts i) [xj vj] (nth pts j)
                  xi (double xi) vi (double vi) dx (- (double xj) xi) dv (- (double vj) vi)
                  [far d] (loop [k (inc i) far -1 d 0.0]
                            (if (< k j)
                              (let [[xk vk] (nth pts k)
                                    line (if (pos? dx) (+ vi (* dv (/ (- (double xk) xi) dx))) vi)
                                    dk (Math/abs (- (double vk) line))]
                                (if (> dk d) (recur (inc k) k dk) (recur (inc k) far d)))
                              [far d]))
                  far (long far)]
              (if (and (>= far 0) (> (double d) eps))
                (do (aset keep? far true)
                    (recur (conj (rest stack) [i far] [far j])))
                (recur (rest stack))))))
        (into [] (keep-indexed (fn [i p] (when (aget keep? (long i)) p))) pts)))))

(defn thin
  "samples ([beat value], ascending) thinned to the points a straight line
   through them needs (04 §7.6): the first and the last, and every sample
   a line between kept ones misses by more than epsilon in value at its
   beat (Ramer–Douglas–Peucker on the vertical distance), in chunks of
   thin-chunk samples whose ends are kept, so it stays linear."
  [samples epsilon]
  (let [pts (vec samples)
        n (count pts)]
    (if (<= n thin-chunk)
      (thin-run pts epsilon)
      (loop [i 0 out []]
        (let [j (min (dec n) (+ i (dec thin-chunk)))
              part (thin-run (subvec pts i (inc j)) epsilon)
              out (into out (if (seq out) (rest part) part))]
          (if (>= j (dec n)) out (recur j out)))))))

(def ^:private ^:const thin-epsilon
  "About half a 7-bit MIDI step (04 §7.6)."
  0.004)

(defn automation-items
  "The :automation items of a pass's fader samples (04 §7.8): samples
   {slot [[show beat value] …]}, opts {:span [s e] :session :pass}. One
   item per slot whose fader moved, over the span, its points the samples
   (finite ones, by beat) thinned (thin), each beat less s. Fresh ids; a slot that never moved
   makes none."
  [samples {:keys [span session pass]}]
  (let [[s e] span
        s (double s) len (- (double e) s)]
    (into []
          (keep (fn [slot]
                  (let [pts (vec (sort-by first (filter finite-point? (get samples slot))))]
                    (when (and (pos? len) (moved? pts))
                      {:id (random-uuid) :type :automation :name (fader-slots slot) :slot slot
                       :points (curve-points (thin pts thin-epsilon) s len)
                       :timeline/start s :timeline/duration len
                       :recorded {:session session :pass pass}}))))
          (sort (keys fader-slots)))))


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
