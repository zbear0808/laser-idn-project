(ns laser-show.timeline.envelope-ranges
  "What a stretch of time does to the automation a show keeps in show beats:
   its tracks' and folders' envelopes and its Master slots. Copy, clear,
   paste, move, insert and delete, each leaving what plays outside the
   stretch as it was. A copy is runs, each its points from the stretch's
   start to its end, both included. Pure."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.param-curves :as curves]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.tracks :as tracks]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- beat-of
  ^double [p]
  (double (nth p 0)))

(defn- up-to
  [pts ^double beat]
  (conj (into [] (take-while #(< (beat-of %) beat)) pts)
        [beat (curves/value-before pts beat)]))

(defn- onward
  [pts ^double beat]
  (let [k (curves/index-after pts beat)
        shape (when (< 0 k (count pts)) (nth (nth pts (dec k)) 2 nil))
        v (curves/value-at pts beat)]
    (into [(if (some? shape) [beat v shape] [beat v])] (subvec pts k))))

(defn- moved-to
  [pts ^double from ^double to]
  (mapv #(assoc % 0 (+ to (- (beat-of %) from))) pts))

(defn- joined
  [left right]
  (if (= (peek left) (subvec (first right) 0 2))
    (into (pop left) right)
    (into left right)))

(defn- level-after?
  [pts ^double beat]
  (and (>= beat (beat-of (peek pts)))
       (== (curves/value-before pts beat) (curves/value-at pts beat))))

(defn- copied
  [pts [from to]]
  (let [from (double from)
        to (double to)]
    (conj (into [] (take-while #(< (beat-of %) to)) (onward pts from))
          [to (curves/value-before pts to)])))

(defn- cleared
  [pts [from to]]
  (let [from (double from)
        to (double to)]
    (if (some #(< from (beat-of %) to) pts)
      (into (up-to pts from) (onward pts to))
      pts)))

(defn- laid
  [pts run]
  (if (empty? pts)
    run
    (let [lo (beat-of (first run))
          hi (beat-of (peek run))]
      (joined (if (pos? lo) (joined (up-to pts lo) run) run)
              (onward pts hi)))))

(defn- inserted
  [pts ^double at ^double length]
  (let [end (+ at length)]
    (cond
      (<= at (beat-of (first pts))) (moved-to pts at end)
      (level-after? pts at) pts
      :else (let [left (up-to pts at)]
              (joined (conj left [end (nth (peek left) 1)])
                      (moved-to (onward pts at) at end))))))

(defn- deleted
  [pts ^double from ^double to]
  (cond
    (<= to (beat-of (first pts))) (moved-to pts to from)
    (level-after? pts from) pts
    :else (let [right (moved-to (onward pts to) to from)]
            (if (pos? from) (joined (up-to pts from) right) right))))

(defn- map-effects
  [tracks f]
  (letfn [(on-effects [track-id fxs]
            (mapv #(if (chains/group? %) (update % :items (partial on-effects track-id)) (f track-id %)) fxs))
          (on-level [level]
            (mapv (fn [t]
                    (cond-> t
                      (seq (:effects t)) (update :effects (partial on-effects (:id t)))
                      (tracks/track-group? t) (update :items on-level)))
                  level))]
    (on-level tracks)))

(defn- update-tracks
  [cue f]
  (cond-> cue (seq (:tracks cue)) (update :tracks map-effects f)))

(defn- update-points
  [fx f]
  (cond-> fx (seq (:automation fx)) (update :automation update-vals f)))

(defn- update-every-envelope
  [cue f]
  (cond-> (update-tracks cue (fn [_ fx] (update-points fx f)))
    (seq (get-in cue [:master :automation])) (update-in [:master :automation] update-vals f)))

(defn- runs-of
  [pts spans origin]
  (mapv #(moved-to (copied pts %) origin 0.0) spans))

(defn clear
  "cue with the envelopes of spans' tracks ({track-id [[from to] …]}) a
   straight line across each span."
  [cue spans]
  (update-tracks cue (fn [track-id fx]
                       (if-let [track-spans (seq (get spans track-id))]
                         (update-points fx #(reduce cleared % track-spans))
                         fx))))

(defn copy
  "{track-id {effect-id {key runs}}} of the envelopes of spans' tracks and
   folders ({track-id [[from to] …]}), a run per span, beats from origin."
  [cue spans origin]
  (reduce-kv (fn [acc effect-id {:keys [track-id effect]}]
               (let [track-spans (get spans track-id)
                     env (:automation effect)]
                 (if (and (seq track-spans) (seq env))
                   (assoc-in acc [track-id effect-id] (update-vals env #(runs-of % track-spans origin)))
                   acc)))
             {}
             (tracks/track-effect-owners (:tracks cue))))

(defn copy-master
  "{slot runs} of cue's Master automation over [from to), beats from from."
  [cue from to]
  (update-vals (get-in cue [:master :automation] {}) #(runs-of % [[from to]] from)))

(defn- lay-runs
  [curves copies at]
  (reduce-kv (fn [acc k runs]
               (assoc acc k (reduce (fn [pts run] (laid pts (moved-to (automation/normal-points run) 0.0 at)))
                                    (get acc k [])
                                    runs)))
             curves
             copies))

(defn paste
  "cue with copy's envelopes of track-ids laid back on their own effects at
   beat at; an effect that's gone takes none."
  [cue envelopes track-ids at]
  (let [envelopes (select-keys envelopes track-ids)]
    (if (empty? envelopes)
      cue
      (update-tracks cue (fn [track-id fx]
                           (if-let [copies (get-in envelopes [track-id (:id fx)])]
                             (update fx :automation lay-runs copies at)
                             fx))))))

(defn paste-master
  "cue with copy-master's runs laid on its Master slots at beat at."
  [cue master at]
  (cond-> cue (seq master) (update-in [:master :automation] lay-runs master at)))

(defn move
  "cue with the envelopes of spans' tracks ({track-id [[from to] …]}) moved
   by delta beats with their values at both edges, every span read before
   any is written."
  [cue spans delta]
  (let [spans (update-vals spans takes/merge-spans)]
    (paste (clear cue spans) (copy cue spans 0.0) (keys spans) delta)))

(defn insert-time
  "cue's envelopes and Master automation with length beats put in at at,
   each holding its value there across them."
  [cue at length]
  (update-every-envelope cue #(inserted % at length)))

(defn delete-time
  "cue's envelopes and Master automation with [from to) taken out: what
   came after it follows on from from."
  [cue from to]
  (update-every-envelope cue #(deleted % from to)))

(defn- valid-runs?
  [runs]
  (and (sequential? runs)
       (every? #(and (sequential? %) (seq %) (every? curves/finite-point? %)) runs)))

(defn- map-of?
  [valid? m]
  (and (map? m) (every? valid? (vals m))))

(defn valid-copy?
  "Can envelopes (copy's) and master (copy-master's) be pasted? Either may be nil."
  [envelopes master]
  (and (or (nil? envelopes) (map-of? (partial map-of? (partial map-of? valid-runs?)) envelopes))
       (or (nil? master) (map-of? valid-runs? master))))
