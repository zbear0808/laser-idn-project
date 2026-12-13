(ns laser-show.animation.pulses
  "Pulses: presses as effects see them. App state counts them at
   [:playback :pulses] {source {:id n :held?}}; the show clock stamps them on
   its pulse clock, which no Stop or tempo shift moves, and every cue's render
   sees their ages (view). rebase (Restart on), envelope, step-value and
   energy follow them. Pure."
  (:require [laser-show.animation.time :as time]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def sources
  "What a reaction can follow: :hit, :accent, :flash, :any (of those three),
   :vibe (a change), :cue (any start) and :zone-step (the Zone step key);
   the last three have no release."
  [:hit :accent :flash :vibe :any :cue :zone-step])

(def ^:private any-of
  [:hit :accent :flash])

(def max-recent
  "How many presses a stamp keeps the beats of (:recent, for Energy)."
  16)

(defn seed
  "Stamps for the presses already in app-pulses, none of them seen as a
   press, so a clock that starts again doesn't replay them
   (show-time/reset-runtime!)."
  [app-pulses]
  (into {} (keep (fn [[source {:keys [id]}]] (when id [source {:id id}]))) app-pulses))

(defn- press-stamp
  [stamp {:keys [id held?]} n beat ms]
  {:id id
   :count (+ (long (or (:count stamp) 0)) (long n))
   :press-beat beat
   :press-ms ms
   :held? (true? held?)
   :release-beat (when (false? held?) beat)
   :recent (into [] (take max-recent) (concat (repeat n beat) (:recent stamp)))})

(defn- stamp-one [stamp {:keys [id held?] :as pulse} beat ms]
  (cond
    (not= id (:id stamp))
    (press-stamp stamp pulse (max 1 (- (long id) (long (or (:id stamp) 0)))) beat ms)

    (and (:held? stamp) (not held?))
    (assoc stamp :held? false :release-beat beat)

    :else stamp))

(defn stamp
  "The stamps after a tick at pulse-clock now from app-pulses: each source's
   presses since the last tick stamped now (:count, :recent), a held press let
   go stamped let go; a source app state no longer has forgotten."
  [stamps app-pulses pulse-clock]
  (let [beat (double (:accumulated-beats pulse-clock))
        ms (double (:accumulated-ms pulse-clock))]
    (reduce-kv (fn [acc source pulse]
                 (if (:id pulse)
                   (assoc acc source (stamp-one (get stamps source) pulse beat ms))
                   acc))
               {}
               app-pulses)))

(defn- age [{:keys [count press-beat press-ms held? release-beat recent]} ^double beat ^double ms]
  {:count count
   :beats (- beat (double press-beat))
   :ms (- ms (double press-ms))
   :held? (boolean held?)
   :since-release (when release-beat (- beat (double release-beat)))
   :recent (mapv #(- beat (double %)) recent)})

(defn- newer [a b]
  (if (<= (double (:beats a)) (double (:beats b))) a b))

(defn- any-pulse [pulses]
  (assoc (select-keys (reduce newer pulses) [:beats :ms :held? :since-release])
         :count (transduce (map :count) + pulses)
         :recent (into [] (take max-recent) (sort (mapcat :recent pulses)))))

(defn with-any
  "view with :any made from its HIT, ACCENT and FLASH (any-pulse), or
   without one when it has none of them."
  [view]
  (let [roles (keep view any-of)]
    (if (seq roles)
      (assoc view :any (any-pulse roles))
      (dissoc view :any))))

(defn view
  "{source {:count :beats :ms :held? :since-release :recent}} of stamps at
   pulse-clock now: the newest press's ages, newest first in :recent; :any
   joins HIT, ACCENT and FLASH."
  [stamps pulse-clock]
  (let [beat (double (:accumulated-beats pulse-clock))
        ms (double (:accumulated-ms pulse-clock))
        v (reduce-kv (fn [acc source s]
                       (if (:press-beat s) (assoc acc source (age s beat ms)) acc))
                     {}
                     stamps)
        roles (keep v any-of)]
    (cond-> v
      (seq roles) (assoc :any (any-pulse roles)))))

(defn- merge-recent
  [a b]
  (loop [out (transient []) a (seq a) b (seq b) n 0]
    (if (or (= n max-recent) (and (nil? a) (nil? b)))
      (persistent! out)
      (let [x (first a) y (first b)]
        (if (or (nil? y) (and (some? x) (<= (double x) (double y))))
          (recur (conj! out x) (next a) b (inc n))
          (recur (conj! out y) a (next b) (inc n)))))))

(defn- join-source [live show]
  (assoc (select-keys (newer live show) [:beats :ms :held? :since-release])
         :count (+ (long (or (:count live) 0)) (long (or (:count show) 0)))
         :recent (merge-recent (:recent live) (:recent show))))

(defn join-views
  "A show's replayed view joined with live, for that show's frames: per
   source the newer press, the counts added, :recent merged; live itself
   when show is empty."
  [live show]
  (if (empty? show)
    live
    (with-any (reduce-kv (fn [acc source s]
                           (if (= :any source)
                             acc
                             (let [l (get acc source)]
                               (assoc acc source (if l (join-source l s) s)))))
                         (dissoc (or live {}) :any)
                         show))))

(def ^:private long-ago
  1.0e9)

(defn rebase
  "The context a modulator restarting on source sees: the time since its
   newest press as beats and ms, no phase glide, the count as :pulse-count;
   before the first press a looping one runs as without, a once one rests."
  [context source loop?]
  (if-let [{:keys [count beats ms]} (get (:pulses context) source)]
    (assoc context
           :accumulated-beats beats :effective-beats beats
           :accumulated-ms ms :time-ms ms
           :phase-offset 0.0 :pulse-count count)
    (if loop?
      context
      (assoc context
             :accumulated-beats long-ago :effective-beats long-ago
             :accumulated-ms long-ago :time-ms long-ago
             :phase-offset 0.0 :pulse-count 0))))

(defn envelope
  "An Envelope's value: :min at rest, a press ramps to :max over :attack beats,
   holds while down if :hold? (a source with a release), then falls back over
   :release beats along :curve. :max may be below :min."
  ^double [{:keys [min max attack release curve hold?]} pulse]
  (let [lo (double min)
        hi (double max)]
    (if-not pulse
      lo
      (let [a (double (:beats pulse))
            attack (double attack)
            release (double release)
            since (:since-release pulse)]
        (cond
          (< a attack) (+ lo (* (- hi lo) (/ a attack)))
          (and hold? (:held? pulse)) hi
          :else (let [start (if (and hold? since) (clojure.core/max attack (- a (double since))) attack)
                      p (if (pos? release) (Math/clamp (/ (- a start) release) 0.0 1.0) 1.0)]
                  (+ lo (* (time/decay-curve-factor curve p) (- hi lo)))))))))

(def ^:private ^:const phi 0.6180339887)

(defn step-index
  "Which of n positions a Step is at after count presses, in order :up,
   :down, :ping-pong or :scatter (a golden-ratio walk that never repeats a
   position with 3 or more)."
  ^long [order n count]
  (let [n (long n)
        k (long count)]
    (if (<= n 1)
      0
      (case order
        :down (- (dec n) (rem k n))
        :ping-pong (let [i (rem k (- (* 2 n) 2))]
                     (if (< i n) i (- (* 2 n) 2 i)))
        :scatter (if (= 2 n)
                   (rem k n)
                   (rem (+ (quot n 2) (long (Math/floor (* (u/fmod (* (double k) phi) 1.0) (double n))))) n))
        (rem k n)))))

(defn- position-count ^long [{:keys [values steps]}]
  (if (seq values)
    (count values)
    (max 1 (long steps))))

(defn- position
  ^double [{:keys [min max wrap? values]} ^long n ^long i]
  (if (seq values)
    (double (nth values i))
    (let [lo (double min)
          hi (double max)]
      (if (<= n 1)
        lo
        (+ lo (* (double i) (/ (- hi lo) (double (if wrap? n (dec n))))))))))

(defn- smoothstep ^double [^double t]
  (* t t (- 3.0 (* 2.0 t))))

(defn- turns
  ^double [^double from ^double to ^double span]
  (if (pos? span)
    (Math/rint (/ (- to from) span))
    0.0))

(defn step-value
  "A Step's value at its press count: among the palette's :values, else :steps
   even steps from :min to :max; :glide moves there over beats, :wrap? the
   shorter way round its circle, always inside its own range."
  ^double [{:keys [order glide wrap? values min max] :as config} pulse]
  (let [n (position-count config)
        k (long (or (:count pulse) 0))
        to (position config n (step-index order n k))
        glide (double glide)
        beats (double (or (:beats pulse) 0.0))]
    (if (and (pos? k) (pos? glide) (< beats glide))
      (let [from (position config n (step-index order n (dec k)))
            lo (double min)
            hi (if (seq values) (+ lo 360.0) (double max))
            span (- hi lo)
            round (if wrap? (turns from to span) 0.0)
            v (+ from (* (smoothstep (/ beats glide)) (- (- to (* round span)) from)))]
        (cond
          (zero? round) v
          (> v hi) (- v span)
          (< v lo) (+ v span)
          :else v))
      to)))

(defn energy
  "Energy's value from its source's recent presses: each adds :rise, it falls
   by :fall a beat, between 0 (:min) and 1 (:max)."
  ^double [{:keys [min max rise fall]} pulse]
  (let [lo (double min)
        hi (double max)
        recent (:recent pulse)]
    (if (empty? recent)
      lo
      (let [rise (double rise)
            fall (double fall)
            oldest-first (rseq (vec recent))
            e (double (loop [e 0.0
                             prev (double (first oldest-first))
                             ages oldest-first]
                        (if-let [s (seq ages)]
                          (let [a (double (first s))]
                            (recur (Math/clamp (+ (clojure.core/max 0.0 (- e (* fall (- prev a)))) rise) 0.0 1.0) a (next s)))
                          (clojure.core/max 0.0 (- e (* fall prev))))))]
        (+ lo (* e (- hi lo)))))))
