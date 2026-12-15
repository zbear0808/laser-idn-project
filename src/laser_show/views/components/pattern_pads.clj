(ns laser-show.views.components.pattern-pads
  "The pattern pads (As set, Off, a chip per style, then STEP): the strip the Grid and
   Perform tabs show while the show has a zone pattern. A pad switches every pattern
   that follows the pads, at once without a running clock, else on the next beat (the
   bar with Shift or Switch on the bar); in use is blue, waiting amber and blinking."
  (:require [cljfx.api :as fx]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.switch-pad :as switch-pad]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [laser-show.views.components.vibe-pads :as vibe-pads]))

(defn- learn-target
  [pad]
  (if (= :step pad) {:type :zone-step} {:type :pattern-pad :target pad}))

(def ^:private tooltips
  {:as-set "Every pattern plays the style it was made with"
   :off "Patterns that follow the pads stop moving"
   :alternate "Every other zone, in turn"
   :chase "One zone after another"
   :ping-pong "Along the zones and back"
   :random "A different zone each step, never the same twice"
   :shift "What's in the zones moves along"
   :swap "The first two zones trade what's in them"
   :step "Steps the patterns that step on the Zone step key"})

(defn tooltip
  "A pattern pad's tooltip: what its style does (id, or :step), then its
   controls."
  [id bindings]
  (str (tooltips id) (when (seq bindings) (str " · " (trigger-bank/bindings-text bindings "")))))

(defn- pad-menu
  [context node-id pad {:keys [bar? bindings]}]
  {:fx/type :context-menu
   :items (into (if (= :step pad)
                  []
                  [(switch-pad/bar-item node-id [:pattern-pad pad :bar?] bar?
                                        (fn [on?] {:event/type :pattern-pads/set-pad-bar :pad pad :bar? on?}))
                   {:fx/type :separator-menu-item}])
                (trigger-bank/learn-menu-items
                 context
                 {:id-prefix node-id
                  :noun "Control"
                  :target (learn-target pad)
                  :bindings bindings
                  :clear {:event/type :pattern-pads/clear-control :pad pad}}))})

(defn- node-id [pad]
  (str "pattern-chip-" (name pad)))

(defn- shell
  [context id pad classes data]
  (switch-pad/shell {:id id
                     :classes (into ["pattern-pad" "pattern-pad-small"] classes)
                     :pointer {:event/type :pattern-pads/pointer :pad pad}
                     :menu (pad-menu context id pad data)}))

(defn pattern-pad
  "The chip of pad (one of zone-patterns/pad-ids): \"● Chase\" in use, \"Chase ◌\"
   waiting, its controls in its tooltip."
  [{:keys [fx/context pad]}]
  (let [{:keys [active? pending learning? bindings] :as data} (fx/sub-ctx context routing-subs/pattern-pad pad)
        id (node-id pad)
        desc (-> (shell context id pad (cond-> []
                                 active? (conj "pattern-pad-active")
                                 pending (conj "pattern-pad-pending")
                                 learning? (conj "pattern-pad-learning"))
                        data)
                 (assoc :user-data (some? pending)
                        :tooltip {:fx/type :tooltip :text (tooltip pad bindings)}))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'switch-pad/redraw-blink!
     :every-ms 40
     :desc (switch-pad/small desc (switch-pad/small-text data))}))

(defn- pulse
  [id width height]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'vibe-pads/redraw-pulse!
   :desc {:fx/type :region
          :id id
          :user-data :zone-step
          :opacity 0.0
          :mouse-transparent true
          :min-width width :pref-width width :max-width width
          :min-height height :pref-height height :max-height height
          :style-class "pattern-step-pulse"}})

(defn step-pad
  "STEP: presses the Zone step key at once, its dot flashing on each press."
  [{:keys [fx/context]}]
  (let [{:keys [learning? bindings] :as data} (fx/sub-ctx context routing-subs/step-pad)
        id (node-id :step)
        desc (assoc (shell context id :step (cond-> ["pattern-step-pad"] learning? (conj "pattern-pad-learning")) data)
                    :tooltip {:fx/type :tooltip :text (tooltip :step bindings)})]
    (assoc (switch-pad/small desc "STEP")
           :content-display :right
           :graphic-text-gap 5
           :graphic (pulse (str id "-pulse") 6 6))))

(defn pattern-strip
  "The strip of the Grid and Perform tabs: \"Pattern:\", a chip for As set, Off and
   each style, then STEP; it wraps when narrow."
  [{:keys [fx/context]}]
  (let [shown? (fx/sub-ctx context routing-subs/zone-patterns-in-use?)]
    (switch-pad/strip {:id "pattern-strip"
                       :label "Pattern:"
                       :flow? true
                       :shown? shown?
                       :pads (when shown?
                               (-> (mapv (fn [pad] {:fx/type pattern-pad :fx/key pad :pad pad}) zone-patterns/pad-ids)
                                   (conj {:fx/type :label :text "│" :style-class ["label" "switch-pad-strip-label"]}
                                         {:fx/type step-pad :fx/key :step})))})))
