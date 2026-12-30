(ns laser-show.animation.modulators
  "The modulator types, one row each, registered with their evaluator
   and, for a per-point type or a wave a Spread shifts along the shape, its
   compiler (modulator-evaluators). Load it to fill the modulator registry."
  (:require
   [laser-show.animation.modulator-registry :as reg]
   [laser-show.animation.modulator-evaluators :as mod-eval]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def source-labels
  "How the editor names what a reaction follows (a :choice param's :labels);
   a cue's steps' Step on and Restart on take the same words."
  {:own "Its cue's start"
   :hit "HIT"
   :accent "ACCENT"
   :flash "FLASH"
   :vibe "Vibe change"
   :any "HIT, ACCENT or FLASH"
   :cue "Any cue start"
   :zone-step "Zone step key"})

(def restart-on-param
  "Restart on: count from the newest press of a source (pulses/rebase)
   instead of from the cue's start. :own is today's behaviour. Time-driven
   keyframe animations offer the same (keyframe-modulator-panel)."
  {:key :restart-on :label "Restart on" :type :choice
   :choices [:own :hit :accent :flash :vibe :any :cue :zone-step] :labels source-labels :default :own})

(defn- source-param
  [default]
  {:key :source :label "Follows" :type :choice
   :choices [:hit :accent :flash :vibe :any :cue :zone-step] :labels source-labels :default default})

(def ^:private min-max
  [{:key :min :label "Min" :type :float :min -10.0 :max 10.0 :default 0.0}
   {:key :max :label "Max" :type :float :min -10.0 :max 10.0 :default 1.0}])

(def ^:private knob-min-max
  (mapv #(assoc % :knob? true) min-max))

(def ^:private timed
  (into knob-min-max
        [{:key :period :label "Period" :type :float :min 0.0625 :max 16.0 :default 1.0}
         {:key :time-unit :label "Unit" :type :choice :choices [:beats :seconds] :default :beats}
         {:key :loop-mode :label "Mode" :type :choice :choices [:loop :once] :default :loop}
         {:key :once-periods :label "# Periods" :type :float :min 0.125 :max 8.0 :default 1.0}]))

(def ^:private phase {:key :phase :label "Phase" :type :float :min 0.0 :max 1.0 :default 0.0 :knob? true})

(def ^:private spread
  {:key :spread :label "Spread" :type :float :min -8.0 :max 8.0 :default 0.0 :knob? true})

(def across-labels
  "What a wave's Across is called, by its choice."
  {:points "Points" :x "X" :y "Y" :radius "Radius" :angle "Angle"})

(def ^:private across
  {:key :across :label "Across" :type :choice :choices [:points :x :y :radius :angle]
   :labels across-labels :default :points})

(def ^:private wave-params (conj timed phase spread across restart-on-param))

(def ^:private square-params
  (conj timed {:key :duty-cycle :label "Duty Cycle" :type :float :min 0.0 :max 1.0 :default 0.5} phase spread across restart-on-param))

(def ^:private decay-params
  (into knob-min-max
        [{:key :duration :label "Duration" :type :float :min 0.0625 :max 16.0 :default 1.0}
         {:key :time-unit :label "Unit" :type :choice :choices [:beats :seconds] :default :beats}
         {:key :decay-curve :label "Curve" :type :choice :choices [:linear :exp :log :ease-in-out] :default :exp}
         restart-on-param]))

(def ^:private envelope-params
  [(source-param :hit)
   {:key :min :label "Rest" :type :float :min -10.0 :max 10.0 :default 0.0 :knob? true}
   {:key :max :label "Peak" :type :float :min -10.0 :max 10.0 :default 1.0 :knob? true}
   {:key :attack :label "Attack" :type :float :min 0.0 :max 4.0 :default 0.0}
   {:key :release :label "Release" :type :float :min 0.0625 :max 16.0 :default 1.0}
   {:key :curve :label "Curve" :type :choice :choices [:linear :exp :log :ease-in-out] :default :exp}
   {:key :hold? :label "Hold while down" :type :boolean :default true}])

(def ^:private step-params
  (into [(source-param :hit)] cat
        [knob-min-max
         [{:key :steps :label "Steps" :type :int :min 2 :max 16 :default 4}
          {:key :order :label "Order" :type :choice :choices [:up :down :ping-pong :scatter] :default :up}
          {:key :wrap? :label "Wrap round" :type :boolean :default false}
          {:key :glide :label "Glide" :type :float :min 0.0 :max 4.0 :default 0.0}
          {:key :values :label "Palette" :type :number-list :default []}]]))

(def ^:private energy-params
  (into [(source-param :any)] cat
        [knob-min-max
         [{:key :rise :label "Rise per tap" :type :float :min 0.05 :max 1.0 :default 0.25}
          {:key :fall :label "Fall per beat" :type :float :min 0.01 :max 2.0 :default 0.25}]]))

(def ^:private macro-params
  (into [{:key :slot :label "Fader" :type :choice :choices [:slider-1 :slider-2]
          :labels {:slider-1 "1: Intensity" :slider-2 "2: Morph"} :default :slider-1}]
        (conj min-max {:key :default :label "Until moved" :type :float :min 0.0 :max 1.0 :default 0.0})))

(def ^:private rises "Rises from Min to Max each period: ")

(def ^:private modulator-table
  [{:id :sine :name "Sine" :icon "∿" :category :wave :params wave-params :retrigger? true}
   {:id :triangle :name "Triangle" :icon "△" :category :wave :params wave-params :retrigger? true}
   {:id :sawtooth :name "Sawtooth" :icon "⟋|" :category :wave :params wave-params :retrigger? true}
   {:id :ease-in :name "Ease In" :icon "╯" :category :wave :params wave-params :retrigger? true
    :description (str rises "slow start, fast finish")}
   {:id :ease-out :name "Ease Out" :icon "╭" :category :wave :params wave-params :retrigger? true
    :description (str rises "fast start, slow finish")}
   {:id :ease-in-out :name "Ease In-Out" :icon "∫" :category :wave :params wave-params :retrigger? true
    :description (str rises "slow start and slow finish")}
   {:id :square :name "Square" :icon-name :wave-square :category :wave :params square-params :retrigger? true}
   {:id :random :name "Random" :icon-name :shuffle :category :wave :params (conj timed restart-on-param) :retrigger? true}
   {:id :decay :name "Decay" :icon "↘" :category :wave :params decay-params :retrigger? true}
   {:id :envelope :name "Envelope" :icon "⋀" :category :pulse :params envelope-params
    :description "On press: punch on each press, or swell while held"}
   {:id :step :name "Step" :icon "⊓" :category :pulse :params step-params
    :description "On press: the next value on each press"}
   {:id :energy :name "Energy" :icon "⚡" :category :pulse :params energy-params
    :description "On press: rises as you tap, falls when you stop"}
   {:id :pos-x :name "Position X" :icon "↔" :category :special :params knob-min-max}
   {:id :pos-y :name "Position Y" :icon "↕" :category :special :params knob-min-max}
   {:id :radial :name "Radial" :icon "◎" :category :special
    :params (conj knob-min-max {:key :normalize? :label "Normalize" :type :boolean :default true})}
   {:id :point-index :name "Point Index" :icon-name :arrow-up-9-1 :category :special
    :params (conj knob-min-max {:key :wrap? :label "Wrap" :type :boolean :default false})}
   {:id :angle :name "Angle" :icon "∠" :category :special :params knob-min-max}
   {:id :midi :name "MIDI CC" :icon "🎹" :category :external :description "MIDI CC input modulator"
    :params (into [{:key :channel :label "Channel" :type :int :min 1 :max 16 :default 1}
                   {:key :cc :label "CC #" :type :int :min 0 :max 127 :default 1}]
                  min-max)}
   {:id :osc :name "OSC" :icon-name :ear-listen :category :external :description "OSC input modulator"
    :params (into [{:key :path :label "Path" :type :text :default "/control"}] min-max)}
   {:id :macro :name "Fader" :icon-name :sliders :category :external :params macro-params
    :description "Fader 1 (Intensity) or 2 (Morph): whichever control is learned for it"}
   {:id :unified-keyframe-param :name "Unified Keyframe Param" :icon "⬡" :category :internal :params []
    :description "Internal modulator for per-point keyframe param evaluation"}])

(doseq [{:keys [id] :as m} modulator-table
        :let [compiler (get mod-eval/modulator-compilers id)
              spread-compiler (get mod-eval/spread-compilers id)]]
  (reg/register-modulator! (assoc (merge {:icon-style :solid} m)
                                 :evaluator (get mod-eval/modulator-evaluators id)
                                 :per-point? (some? compiler)
                                 :retrigger? (true? (:retrigger? m))))
  (when-let [c (or compiler spread-compiler)]
    (reg/register-compiler! id c)))
