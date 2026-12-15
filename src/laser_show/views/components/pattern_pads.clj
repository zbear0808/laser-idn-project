(ns laser-show.views.components.pattern-pads
  "The pattern pads (As set, Off, a chip per style, then STEP): the strip the Grid and
   Perform tabs show while the show has a zone pattern. A chip takes the press, never
   the focus, and switches every pattern that follows the pads, at once without a running
   clock, else on the next beat (the bar with Shift or Switch on the bar); in use is
   blue, waiting amber and blinking at 4 Hz from the newest tick."
  (:require [cljfx.api :as fx]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [laser-show.views.components.vibe-pads :as vibe-pads])
  (:import [javafx.scene Node]))

(def ^:private blink-half-ns
  125000000)

(defn- redraw-blink!
  [^Node node snapshot pending?]
  (let [tick (clock-view/fresh-tick snapshot)]
    (clock-view/blink! node (and pending? tick (odd? (quot (long (:at-ns tick)) blink-half-ns))))))

(defn- chip-text
  [{:keys [name active? pending]}]
  (cond active? (str "● " name) pending (str name " ◌") :else name))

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
                  [{:fx/type applied-value/applied-control
                    :property :selected
                    :address [:pattern-pad pad :bar?]
                    :value bar?
                    :on-change (fn [on?] {:event/type :pattern-pads/set-pad-bar :pad pad :bar? on?})
                    :desc {:fx/type :check-menu-item
                           :id (str node-id "-bar")
                           :text "Switch on the bar"}}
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

(defn- chip
  [context id pad classes data text]
  (let [pointer {:event/type :pattern-pads/pointer :pad pad}]
    {:fx/type :label
     :id id
     :text text
     :min-width :use-pref-size
     :focus-traversable false
     :pick-on-bounds true
     :style-class (into ["pattern-pad" "pattern-pad-small"] classes)
     :on-mouse-pressed pointer
     :on-touch-pressed pointer
     :context-menu (pad-menu context id pad data)}))

(defn pattern-pad
  "The chip of pad (one of zone-patterns/pad-ids): \"● Chase\" in use, \"Chase ◌\"
   waiting, its controls in its tooltip."
  [{:keys [fx/context pad]}]
  (let [{:keys [active? pending learning? bindings] :as data} (fx/sub-ctx context routing-subs/pattern-pad pad)
        id (node-id pad)
        desc (-> (chip context id pad (cond-> []
                                active? (conj "pattern-pad-active")
                                pending (conj "pattern-pad-pending")
                                learning? (conj "pattern-pad-learning"))
                       data (chip-text data))
                 (assoc :user-data (some? pending)
                        :tooltip {:fx/type :tooltip :text (tooltip pad bindings)}))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-blink!
     :every-ms 40
     :desc desc}))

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
        desc (assoc (chip context id :step (cond-> ["pattern-step-pad"] learning? (conj "pattern-pad-learning")) data "STEP")
                    :tooltip {:fx/type :tooltip :text (tooltip :step bindings)})]
    (assoc desc
           :content-display :right
           :graphic-text-gap 5
           :graphic (pulse (str id "-pulse") 6 6))))

(defn pattern-strip
  "The strip of the Grid and Perform tabs: \"Pattern:\", a chip for As set, Off and
   each style, then STEP; it wraps when narrow. Always there, hidden while the show has
   no zone pattern."
  [{:keys [fx/context]}]
  (let [shown? (fx/sub-ctx context routing-subs/zone-patterns-in-use?)]
    {:fx/type :flow-pane
     :id "pattern-strip"
     :hgap 6
     :vgap 4
     :alignment :center-right
     :visible shown?
     :managed shown?
     :children (if shown?
                 (-> [{:fx/type :label :text "Pattern:" :style-class ["label" "switch-pad-strip-label"]}]
                     (into (map (fn [pad] {:fx/type pattern-pad :fx/key pad :pad pad})) zone-patterns/pad-ids)
                     (conj {:fx/type :label :text "│" :style-class ["label" "switch-pad-strip-label"]}
                           {:fx/type step-pad :fx/key :step}))
                 [])}))
