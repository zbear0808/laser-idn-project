(ns laser-show.timeline.shared-effects
  "The effects several clips of a timeline all have, for the cards that switch, remove and
   edit them together. Each clip has its own copy; nothing in the show ties them. Pure."
  (:require [clojure.string :as str]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.common.util :as u]
            [laser-show.timeline.region :as region]))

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
  (boolean (:enabled? fx true)))

(defn- keyframed?
  [fx]
  (boolean (get-in fx [:keyframe-modulator :enabled?])))

(defn- drawn?
  [fx]
  (boolean (or (seq (:automation fx)) (seq (:modulation fx)))))

(defn- spec-of
  [fx k]
  (u/seek #(= k (:key %)) (:parameters (effects/get-effect (:effect-id fx)))))

(defn- played
  [fx k]
  (let [default (:default (spec-of fx k))
        v (get-in fx [:params k] default)
        v (if (and (reg/modulated? v) (not (reg/active-modulator? v))) (reg/get-static-value v default) v)]
    (if-let [n (cue-timing/finite v)] n v)))

(defn aligned
  "fx with parameter k stored as from has it when both play the same value there: a
   modulator switched off in one only would otherwise take another edit than the other's."
  [fx from k]
  (if (and (contains? (:params fx) k) (contains? (:params from) k) (= (played fx k) (played from k)))
    (assoc-in fx [:params k] (get-in from [:params k]))
    fx))

(def ^:private most-settings
  3)

(defn- settings-apart
  [[fx :as all]]
  (let [ks (distinct (concat (map :key (:parameters (effects/get-effect (:effect-id fx)))) (mapcat (comp keys :params) all)))]
    (cond-> (into []
                  (comp (remove (fn [k] (apply = (map #(played % k) all))))
                        (map (fn [k] (or (:label (spec-of fx k)) (name k)))))
                  ks)
      (not (apply = (map #(not (false? (:clamp-after? %))) all))) (conj "Clamp after this transform"))))

(defn- settings-text
  [settings]
  (let [more (- (count settings) (long most-settings))]
    (str (str/join ", " (take most-settings settings))
         (when (pos? more) (str " and " more " more"))
         (if (next settings) " are" " is") " set differently.")))

(defn- why-apart
  [all]
  (let [of (count all)
        in (fn [n] (str "in " (if (= n of) (str "all " of) (str n " of " of)) " clips."))
        keyframed (count (filter keyframed? all))
        drawn (count (filter drawn? all))
        off (count (remove on? all))
        settings (settings-apart all)
        apart (cond-> []
                (pos? keyframed) (conj (str "Keyframes are on " (in keyframed)))
                (pos? drawn) (conj (str "Curves move it " (in drawn)))
                (seq settings) (conj (settings-text settings)))
        switch (when (< 0 off of) (str "It is off " (in off)))]
    (cond
      (seq apart) (str/join " " (cond-> apart switch (conj switch) true (conj "Select one clip to edit it.")))
      switch (str switch " Click its switch to make them alike."))))

(defn shared-effects
  "The own effects that all of cue's clips in ids that can hold one have, in the first clip's
   order: its nth of a kind with each other clip's nth. :effect is the first's, :shared-with
   the rest, :why what keeps them from being edited together, in words, or nil."
  [cue ids]
  (let [takers (region/effect-takers cue ids)
        [[first-index first-clip] & others] (filterv (fn [[_ item]] (contains? takers (:id item))) (map-indexed vector (:items cue)))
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
                         :why (why-apart all)
                         :switch-mixed? (not (apply = (map on? all)))
                         :shared-with (mapv (fn [[owner-id] copy] {:owner-id owner-id :effect-instance-id (:id copy)})
                                            others copies)})))))
          (by-kind first-clip))))
