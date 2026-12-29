(ns laser-show.timeline.marker
  "Editing a show's effects at the insert marker: what an effect's curves are
   worth there, which its editor shows, and a hand edit turned into points
   there (written) or, as a knob in Ableton, an override of its curves
   (overridden)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.tracks :as tracks]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn place
  "Where the marker at show beat beat edits effect instance e of show cue:
   {:effect :op :origin :beat}, :op an envelope op without its key and edit,
   :origin the show beat of its curves' beat 0, :beat held inside its clip;
   nil when e is gone."
  [cue e beat]
  (let [has-e? (fn [fx] (= e (:id fx)))
        beat (double beat)]
    (or (some (fn [clip]
                (when-let [fx (u/seek has-e? (automation/effects-in clip))]
                  (let [origin (double (takes/origin clip))
                        [w0 w1] (automation/envelope-window clip)]
                    {:effect fx
                     :op {:op :set-envelope :clip-id (:id clip) :effect-instance-id e}
                     :origin origin
                     :beat (Math/clamp beat (+ origin (double w0)) (+ origin (double w1)))})))
              (:items cue))
        (when-let [{:keys [track-id effect]} (get (tracks/track-effect-owners (:tracks cue)) e)]
          {:effect effect
           :op {:op :set-track-envelope :track-id track-id :effect-instance-id e}
           :origin 0.0
           :beat (max 0.0 beat)}))))

(defn values-at
  "{key value} of effect instance e's curves in show cue at the marker, beat:
   what its editor shows in place of those params. Not an overridden one's,
   nor a parameter's that has a modulator."
  [cue e beat]
  (let [{:keys [effect origin beat]} (place cue e beat)
        specs (effects/automatable-specs (:effect-id effect))
        off (:automation-off effect)]
    (reduce-kv (fn [acc k pts]
                 (let [spec (get specs k)]
                   (if (and spec (seq pts) (not (contains? off k)) (not (reg/modulated? (get-in effect [:params k]))))
                     (assoc acc k (curves/scaled (curves/value-at pts (- (double beat) (double origin))) spec))
                     acc)))
               {}
               (:automation effect))))

(defn with-values
  "cue with effect instance e's params as its editor shows them, values
   (values-at) in place of its own: what a hand edit starts from."
  [cue e values]
  (if (empty? values)
    cue
    (automation/update-effect cue e #(update % :params merge values))))

(defn- params-of
  [cue e beat]
  (:params (:effect (place cue e beat))))

(defn- moved-keys
  [shown after e beat]
  (let [was (params-of shown e beat)
        now (params-of after e beat)]
    (filterv #(not= (get was %) (get now %)) (distinct (concat (keys was) (keys now))))))

(defn- with-own-params
  [after before e beat ks]
  (let [own (params-of before e beat)]
    (automation/update-effect after e
                              (fn [fx]
                                (assoc fx :params
                                       (reduce (fn [ps k] (if (contains? own k) (assoc ps k (get own k)) (dissoc ps k)))
                                               (:params fx) ks))))))

(defn overridden
  "after, show cue before after a hand edit of effect instance e made from
   shown (with-values): each parameter it moved overridden
   (automation/override-on-edit), the others' params their own again."
  [before shown after e beat]
  (let [moved (moved-keys shown after e beat)
        still (remove (set moved) (moved-keys shown before e beat))]
    (automation/override-on-edit (with-own-params after before e beat still) e moved)))

(defn- writable?
  [spec v]
  (and (some? spec) (not (reg/modulated? v))
       (or (:step? spec) (some? (cue-timing/finite v)))))

(defn written
  "after, show cue before after a hand edit of effect instance e made from
   shown (with-values), with each parameter it moved set as a point at the
   marker, starting its curve when it has none, and its param as it was. One
   automation can't drive keeps its param; a modulator overrides its curve."
  [before shown after e beat]
  (let [{:keys [op origin beat]} (place after e beat)
        specs (effects/automatable-specs (:effect-id (:effect (place after e beat))))
        values (params-of after e beat)
        ks (filterv #(writable? (get specs %) (get values %)) (moved-keys shown after e beat))
        edits (mapv (fn [k]
                      (assoc op :param-key k :edit :set
                             :point [(- (double beat) (double origin)) (curves/unscaled (get values k) (get specs k))]))
                    ks)
        rest-overridden (overridden before shown (with-own-params after shown e beat ks) e beat)
        kept (with-own-params rest-overridden before e beat ks)]
    (if (seq edits)
      (reduce (fn [cue k] (automation/re-enabled cue e k))
              (model/apply-op kept {:op :edit-automation :edits edits})
              ks)
      kept)))
