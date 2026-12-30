(ns laser-show.timeline.shared-effects
  "The effects several clips of a timeline all have, for the cards that switch, remove and
   edit them together. Each clip has its own copy; nothing in the show ties them. Pure."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.timeline.takes :as takes]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- by-kind
  [{:keys [effects]}]
  (first (reduce (fn [[found counts] [i fx]]
                   (let [kind (:effect-id fx)
                         n (get counts kind 0)]
                     [(conj found {:kind [kind n] :index i :effect fx}) (assoc counts kind (inc (long n)))]))
                 [[] {}]
                 (remove (comp chains/group? second) (map-indexed vector effects)))))

(defn- on?
  [fx]
  (:enabled? fx true))

(defn- drawn?
  [fx]
  (or (seq (:automation fx)) (seq (:modulation fx)) (get-in fx [:keyframe-modulator :enabled?])))

(defn shared-effects
  "The own effects that all of cue's clips in ids that can hold one have, in the first clip's
   order: its nth of a kind with each other clip's nth. :effect is the first's, :shared-with
   the rest; :editable? when all are equal, with no curve or keyframes."
  [cue ids]
  (let [holders (filterv (fn [[_ item]] (and (contains? ids (:id item)) (takes/takes-effects? item)))
                         (map-indexed vector (:items cue)))
        [[first-index first-clip] & others] holders
        others (mapv (fn [[_ clip]] [(:id clip) (into {} (map (juxt :kind :effect)) (by-kind clip))]) others)]
    (into []
          (keep (fn [{:keys [kind index effect]}]
                  (let [copies (mapv (fn [[_ effects]] (get effects kind)) others)]
                    (when (every? some? copies)
                      (let [all (into [effect] copies)]
                        {:effect effect
                         :owner-id (:id first-clip)
                         :item-path [first-index]
                         :effect-path [index]
                         :editable? (boolean (and (apply = (map #(-> % (dissoc :id) (assoc :enabled? (on? %))) all))
                                                  (not (drawn? effect))))
                         :switch-mixed? (not (apply = (map (comp boolean on?) all)))
                         :shared-with (mapv (fn [[owner-id] copy] {:owner-id owner-id :effect-instance-id (:id copy)})
                                            others copies)})))))
          (by-kind first-clip))))
