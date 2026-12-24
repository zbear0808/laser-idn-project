(require '[laser-show.backend.multi-engine :as me]
         '[laser-show.backend.output-errors :as oe]
         '[laser-show.backend.output-runtime :as rt]
         '[laser-show.idn.frame-rules :as fr]
         '[laser-show.animation.effects :as effects]
         '[laser-show.animation.effects.calibration]
         '[laser-show.animation.effects.shape]
         '[laser-show.animation.frame :as frame]
         '[laser-show.animation.safety :as safety])

(def show-frame
  (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0] [0.0 0.5 1.0 1.0 1.0]]))

(def unknown-effect
  {:id #uuid "00000000-0000-0000-0000-0000000000c2" :effect-id :acme/keystone :enabled? true :params {}})

(effects/register-effect!
 {:id :replay-not-a-frame :name "Not a frame" :category :calibration :parameters []
  :frame-op (fn [_ _ _ _] (fn [_] [[0.0 0.0 1.0 1.0 1.0]]))})

(def failing-chain
  [{:id #uuid "00000000-0000-0000-0000-0000000000c3" :effect-id :replay-not-a-frame :enabled? true :params {}}
   {:id #uuid "00000000-0000-0000-0000-0000000000c4" :effect-id :scale :enabled? true :clamp-after? false :params {:x-scale 1.1}}])

(def unreadable-chain
  [{:type :group :items 5}])

(def lifting-chain
  (let [lift [[0.0 0.0] [0.5 1.0] [1.0 1.0]]]
    [{:id #uuid "00000000-0000-0000-0000-0000000000c5" :effect-id :rgb-curves :enabled? true
      :params {:r-curve-points lift :g-curve-points lift :b-curve-points lift}}]))

(def pin-of-text
  [{:id #uuid "00000000-0000-0000-0000-0000000000c6" :effect-id :corner-pin :enabled? true :params {:tl-x "-0.9"}}])

(defn saved-calibration [{:keys [items saved]}]
  (if saved saved {:items (vec items)}))

(defn snapshot [{:keys [zone calibrating playing? brightness nothing?] :or {brightness 0.3} :as inputs}]
  {:engine-inputs {:projectors {:p {:safety zone}}
                   :projector-effects {:p (saved-calibration inputs)}
                   :calibrating calibrating
                   :brightness brightness
                   :wall-ms 0}
   :playing? playing?
   :composed {:p (delay (when-not nothing? {:frame show-frame :fit {:points-in 3 :points 3 :scan-rate 30000}}))}})

(defn app-state [{:keys [zone] :as inputs}]
  {:projectors {:p {:safety zone}}
   :chains {:projector-effects {:p (saved-calibration inputs)}}})

(defn status [inputs]
  (select-keys (rt/projector-status {:stats {:frames-sent 1 :draw-fps 60.0} :running? true :thread :alive}
                                    (rt/status-errors (app-state inputs) (oe/snapshot) :p)
                                    :p (System/nanoTime))
               [:state :error :detail]))

(defn send! [label inputs]
  (let [wire (fr/sanitize-frame (or (me/projector-frame :p (snapshot inputs)) []) nil)]
    (println (format "  %-44s lit points on the wire: %d, brightest %.3f, status: %s"
                     label (count (remove #(frame/blanked-at? wire %) (range (frame/n wire))))
                     (reduce max 0.0 (mapcat #(subvec % 2 5) (frame/->vectors wire))) (pr-str (status inputs))))))

(println "FS1, DarkWhenCalibrationUnknown: the test pattern with an unknown calibration effect")
(oe/clear!)
(send! "PatternThroughSafety, SendSanitized" {:zone nil :items [unknown-effect] :calibrating :p})

(println "FS2, OkOnlyWithoutCause: nothing drawn, with a cause")
(oe/clear!)
(send! "NoFrame, SendSanitized: unknown effect" {:zone nil :items [unknown-effect] :playing? false})
(oe/clear!)
(send! "NoFrame, SendSanitized: zone with :foo" {:zone {:limit [-1 -1 1 1] :foo 1} :playing? false})
(send! "then the show plays: ZoneUnreadable" {:zone {:limit [-1 -1 1 1] :foo 1} :playing? true})

(println "FS3, ErrorOnlyWithCause: the unknown effect removed")
(oe/clear!)
(send! "ShowThroughSafety, SendSanitized" {:zone nil :items [unknown-effect] :playing? true})
(send! "EditChain to none, ShowThroughSafety" {:zone nil :items [] :playing? true})
(println "  and disabled instead of removed")
(oe/clear!)
(send! "ShowThroughSafety, SendSanitized" {:zone nil :items [unknown-effect] :playing? true})
(send! "EditChain to unknownOff, ShowThroughSafety" {:zone nil :items [(assoc unknown-effect :enabled? false)] :playing? true})

(println "FS4, ErrorOnlyWithCause: a cause gone while nothing draws")
(oe/clear!)
(send! "PatternThrows, SendSanitized" {:zone nil :items [] :calibrating :p :brightness nil})
(send! "EditDraw to idle, NoFrame" {:zone nil :items [] :playing? false})
(oe/clear!)
(send! "ZoneUnreadable, SendSanitized" {:zone {:limit [-1 -1 1 1] :foo 1} :items [] :playing? true})
(send! "EditDraw to idle, EditZone to nil, NoFrame" {:zone nil :items [] :playing? false})
(oe/clear!)
(send! "ShowThroughSafety, SendSanitized" {:zone nil :items [unknown-effect] :playing? true})
(send! "EditChain to none, EditDraw to idle, NoFrame" {:zone nil :items [] :playing? false})

(println "FS5, ErrorWhenForcedDark: a chase that reaches the laser on alternate ticks, apply-safety throwing")
(oe/clear!)
(with-redefs [safety/apply-safety (fn [_ _] (throw (ex-info "zone failed" {})))]
  (send! "ShowSafetyThrows, SendSanitized" {:zone nil :items [] :playing? true})
  (send! "Tick, ComposedNothing: off tick" {:zone nil :items [] :playing? true :nothing? true})
  (send! "Tick, ShowSafetyThrows: on tick" {:zone nil :items [] :playing? true})
  (send! "Tick, ComposedNothing: off tick" {:zone nil :items [] :playing? true :nothing? true})
  (send! "EditDraw to idle, NoFrame" {:zone nil :items [] :playing? false}))

(println "FS6, DarkWhenCalibrationFails: a calibration chain that throws as a whole")
(doseq [[label items] [["readable" failing-chain] ["unreadable" unreadable-chain]]]
  (oe/clear!)
  (send! (str "ShowThroughSafety, " label) {:zone nil :items items :playing? true})
  (oe/clear!)
  (send! (str "PatternThroughSafety, " label) {:zone nil :items items :calibrating :p}))
(send! "EditChain to none, ShowThroughSafety" {:zone nil :items [] :playing? true})

(println "FS7, PatternWithinCeiling: the test pattern at half power through a curve that lifts it")
(oe/clear!)
(send! "PatternThroughSafety, SendSanitized" {:zone nil :items lifting-chain :calibrating :p :brightness 0.5})

(println "FS8, DarkWhenOneEffectFails: a Corner Pin whose corner is text")
(oe/clear!)
(send! "ShowThroughSafety, SendSanitized" {:zone nil :items pin-of-text :playing? true})
(oe/clear!)
(send! "PatternThroughSafety, SendSanitized" {:zone nil :items pin-of-text :calibrating :p})
(send! "EditChain to throwsOff, ShowThroughSafety" {:zone nil :items [(assoc (first pin-of-text) :enabled? false)] :playing? true})

(println "FS9, DarkWhenCalibrationMisshapen: a saved calibration that isn't {:items [...]}")
(doseq [saved [5 pin-of-text {:itmes pin-of-text} {:items [{:type :group :enabled? true :itmes pin-of-text}]}]]
  (oe/clear!)
  (send! (str "NoFrame, " (subs (pr-str saved) 0 (min 24 (count (pr-str saved))))) {:zone nil :saved saved :playing? false})
  (send! "ShowThroughSafety, SendSanitized" {:zone nil :saved saved :playing? true})
  (oe/clear!)
  (send! "PatternThroughSafety, SendSanitized" {:zone nil :saved saved :calibrating :p}))
(send! "EditChain to none, ShowThroughSafety" {:zone nil :items [] :playing? true})

(System/exit 0)
