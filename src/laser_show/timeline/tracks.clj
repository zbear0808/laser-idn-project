(ns laser-show.timeline.tracks
  "Track-tree predicates, traversal and mute/solo queries shared by the
   timeline model, region ops and automation. Pure leaf namespace."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn track-group?
  "True if track is a group/folder."
  [track]
  (or (= (:type track) :group)
      (contains? track :items)))

(defn leaf-track?
  "True if track is a leaf track (not a group)."
  [track]
  (not (track-group? track)))

(defn curve-track?
  "True if track is a curve track ({:curve-of ...})."
  [track]
  (some? (:curve-of track)))

(defn find-track
  "Find a track by its ID recursively in tracks, or nil."
  [tracks track-id]
  (when-let [path (chains/find-path-by-id tracks track-id)]
    (get-in (vec tracks) path)))

(defn every-track
  "Flat seq of every track and folder in tracks, depth-first."
  [tracks]
  (rest (tree-seq (fn [t] (and (map? t) (track-group? t)))
                  #(:items % [])
                  {:type :group :items tracks})))

(defn lane-order
  "Top-to-bottom ids of every leaf track that holds clips (not folders or
   curve tracks)."
  [tracks]
  (into []
        (comp (filter #(and (leaf-track? %) (not (curve-track? %))))
              (map :id))
        (every-track tracks)))

(defn clip-track-ids
  "Set of ids of the tracks a clip, a take or a recording pass can go on."
  [tracks]
  (set (lane-order tracks)))

(defn leaf-track-ids
  "Set of ids of every leaf (non-folder) track in tracks."
  [tracks]
  (into #{} (comp (filter leaf-track?) (map :id)) (every-track tracks)))

(defn first-leaf-track
  "First leaf track that is not a curve track, depth-first, or nil."
  [tracks]
  (u/seek #(and (leaf-track? %) (not (curve-track? %))) (every-track tracks)))

(defn track-effects?
  "True if any track or folder in tracks carries effects."
  [tracks]
  (boolean (some #(seq (:effects %)) (every-track tracks))))

(defn find-effect-in
  "First non-group effect with :id matching effect-id inside fxs (recursing
   into effect groups), or nil."
  [fxs effect-id]
  (some (fn [fx]
          (cond
            (chains/group? fx) (find-effect-in (:items fx) effect-id)
            (= effect-id (:id fx)) fx
            :else nil))
        fxs))

(defn track-effect-owners
  "{effect-instance-id {:track-id :folder? :effect-id :effect}} of every
   effect on tracks and folders, disabled or in groups."
  [tracks]
  (letfn [(effects-of [acc owner fxs]
            (reduce (fn [acc fx]
                      (cond
                        (chains/group? fx) (effects-of acc owner (:items fx))
                        (some? (:id fx)) (assoc acc (:id fx) (assoc owner :effect-id (:effect-id fx) :effect fx))
                        :else acc))
                    acc
                    fxs))
          (walk [acc level]
            (reduce (fn [acc t]
                      (let [folder? (track-group? t)
                            acc (effects-of acc {:track-id (:id t) :folder? folder?} (:effects t))]
                        (if folder? (walk acc (:items t [])) acc)))
                    acc
                    level))]
    (walk {} tracks)))

(defn muted-track-ids
  "Ids of tracks with :muted? true, plus every descendant of a muted folder."
  [tracks]
  (letfn [(walk [acc level muted-parent?]
            (reduce (fn [acc t]
                      (let [muted? (or muted-parent? (true? (:muted? t)))
                            acc (cond-> acc muted? (conj (:id t)))]
                        (if (track-group? t)
                          (walk acc (:items t []) muted?)
                          acc)))
                    acc level))]
    (walk #{} tracks false)))

(defn effective-muted-track-ids
  "Ids of tracks silenced by :muted? or because another existing track is
   soloed (session-only set soloed). Stale solo ids that match no leaf track
   are ignored so deleting the soloed track never blacks out the show."
  [tracks soloed]
  (let [muted (muted-track-ids tracks)]
    (if (empty? soloed)
      muted
      (let [soloed (set soloed)
            soloed-leaves (letfn [(walk [acc level parent-solo?]
                                    (reduce (fn [acc t]
                                              (let [s? (or parent-solo? (contains? soloed (:id t)))]
                                                (if (track-group? t)
                                                  (walk acc (:items t []) s?)
                                                  (cond-> acc s? (conj (:id t))))))
                                            acc level))]
                            (walk #{} tracks false))]
        (if (empty? soloed-leaves)
          muted
          (into muted (remove soloed-leaves) (leaf-track-ids tracks)))))))

(defn descendant-ids
  "Set of ids of every descendant of track."
  [track]
  (into #{}
        (comp (drop 1) (map :id))
        (tree-seq track-group? #(:items % []) track)))
