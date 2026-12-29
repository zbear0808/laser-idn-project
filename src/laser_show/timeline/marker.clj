(ns laser-show.timeline.marker
  "Editing a show's effects at the insert marker: what an effect's curves are
   worth there, which its editor shows, and a hand edit turned into points
   there or, as a knob in Ableton, an override of its curves (edited)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.poses :as poses]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.tracks :as tracks]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn place
  "Where the marker at show beat beat edits effect instance e of cue: {:effect :op :origin :beat},
   :op an envelope op without key and edit, :origin the show beat of its curves' beat 0, :beat
   held inside its clip; nil when e is gone."
  [cue e beat]
  (let [has-e? (fn [fx] (= e (:id fx)))
        beat (double beat)]
    (or (some (fn [clip]
                (when-let [fx (u/seek has-e? (automation/effects-in clip))]
                  (let [origin (takes/origin clip)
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

(defn- shown-param
  [own v]
  (if (reg/modulated? own) (assoc own :value v) v))

(defn values-at
  "{key param} of effect instance e's curves in show cue at the marker, beat: what its editor
   shows for those params, a switched-off modulator's with that static value. Not an
   overridden curve's, nor one's whose parameter has a modulator on."
  [cue e beat]
  (let [{:keys [effect origin beat]} (place cue e beat)
        specs (effects/automatable-specs (:effect-id effect))
        off (:automation-off effect)]
    (reduce-kv (fn [acc k pts]
                 (let [spec (get specs k)
                       own (get-in effect [:params k])]
                   (if (and spec (seq pts) (not (contains? off k)) (not (reg/active-modulator? own)))
                     (let [at (automation/own-beat pts (- (double beat) (double origin)))]
                       (assoc acc k (shown-param own (curves/scaled (curves/value-at pts at) spec))))
                     acc)))
               {}
               (:automation effect))))

(defn value-now
  "What parameter k of effect instance e plays at own beat own without a curve, 0 to 1 of its
   range, where a new one starts: its poses' value there, else automation/static-value."
  [cue e k own]
  (let [fx (automation/effect-of cue e)
        spec (get (effects/automatable-specs (:effect-id fx)) k)
        posed (when (poses/posed? fx) (get (poses/params-at fx own) k))
        plays? (if (:step? spec) (some? posed) (cue-timing/finite posed))]
    (curves/unscaled (if plays? posed (automation/static-value fx k spec)) spec)))

(defn with-values
  "cue with effect instance e's params as its editor shows them, values
   (values-at) in place of its own: what a hand edit starts from."
  [cue e values]
  (if (empty? values)
    cue
    (automation/update-effect cue e #(update % :params merge values))))

(defn- with-own-params
  [after before e ks]
  (let [own (:params (automation/effect-of before e))]
    (automation/update-effect after e
                              (fn [fx]
                                (update fx :params
                                        #(reduce (fn [ps k] (if (contains? own k) (assoc ps k (get own k)) (dissoc ps k))) % ks))))))

(defn- point-value
  [spec param]
  (when (and spec (not (reg/active-modulator? param)))
    (let [v (reg/get-static-value param (:default spec))]
      (when (or (:step? spec) (cue-timing/finite v))
        (curves/unscaled v spec)))))

(defn- point-edits
  [after e beat ks]
  (let [{:keys [effect op origin beat]} (place after e beat)
        specs (effects/automatable-specs (:effect-id effect))]
    (into []
          (keep (fn [k]
                  (when-let [v (point-value (get specs k) (get-in effect [:params k]))]
                    (assoc op :param-key k :edit :set :point [(- (double beat) (double origin)) v]))))
          ks)))

(defn edited
  "after, show cue before after a hand edit of e made from shown (with-values): each parameter
   it moved a point at the marker, its param as it was, with points?; else, and where
   automation can't drive it, its curve overridden (automation/override-on-edit)."
  [before shown after e beat points?]
  (let [moved (automation/edited-keys shown after e)
        edits (if points? (point-edits after e beat moved) [])
        written (into #{} (map :param-key) edits)
        still (remove (set moved) (automation/edited-keys before shown e))
        kept (-> (with-own-params after before e (concat written still))
                 (automation/override-on-edit e (remove written moved)))]
    (reduce #(automation/re-enabled %1 e %2)
            (if (seq edits) (model/apply-op kept {:op :edit-automation :edits edits}) kept)
            written)))
