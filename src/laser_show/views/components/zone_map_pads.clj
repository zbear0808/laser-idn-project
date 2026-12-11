(ns laser-show.views.components.zone-map-pads
  "The zone map pads (zones plan Z4, 06 §7.4), one per map: the Grid tab's
   strip, right of its title (map-strip), and the Perform tab's ZONE MAP row,
   under the faders' meters (map-pad-row). Both show while the show draws
   into a zone anywhere (Z4-Q1 A).

   A press (mouse or touch) switches to the pad's map: at once without a
   running clock, else on the next beat, or the bar with Shift or the pad's
   Switch on the bar (:zone-map/pointer, events/handlers/zone_maps.clj).
   The manual map's pad is lit blue while no Map cycle runs (the Manual
   mark, subs/manual-map-marker-id); one a switch waits for is amber, and
   blinks at 4 Hz from the show clock's newest tick (redraw-blink!), steady
   without a clock. Right-click: Switch on the bar, learn or clear its
   control, Edit maps…. A pad never takes the keyboard focus, so Space or
   Enter can't press it.

   After the maps, CYCLE (zones plan Z5, 07 §7.4): lit while a Map cycle
   cell picks the map, paused once a map pad's press lands, dim with no
   cycle cell on. Its press carries the cycle on, on the beat like any
   pad's. While it runs no map pad is lit as the manual map, and the map
   it shows now is marked ↻ (the :cycling pseudo-class), from the newest
   tick."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.subs :as subs]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.switch-pad :as switch-pad]
            [laser-show.views.components.trigger-bank :as trigger-bank])
  (:import [javafx.css PseudoClass]
           [javafx.scene Node]
           [javafx.scene.control Labeled]))

(def ^:private cycling-class (PseudoClass/getPseudoClass "cycling"))

(def ^:private blink-half-ns
  125000000)

(defn- set-mark!
  [^Labeled l base mark?]
  (when (string? base)
    (let [text (if mark? (str "↻ " base) base)]
      (clock-view/set-text! l text))))

(defn redraw-blink!
  "A pad a switch waits for blinks at 4 Hz from the newest tick's time; with
   no tick, or a stale one (no clock), it stays lit. Its user data: pending?,
   or {:pending? :map-id :text :name-text} for a map pad, which is :cycling,
   its text (a chip's) or its name's (a large pad's) marked ↻, while the
   tick's Map cycle shows its map (zones plan Z5)."
  [^Node node snapshot data]
  (let [{:keys [pending? map-id text name-text]} (if (map? data) data {:pending? data})
        tick (clock-view/fresh-tick snapshot)
        {cycle-map :map paused? :paused?} (when tick (get-in tick [:routing :cycle]))
        cycling? (boolean (and map-id (= map-id cycle-map) (not paused?)))]
    (clock-view/blink! node (and pending? tick (odd? (quot (long (:at-ns tick)) blink-half-ns))))
    (when map-id
      (.pseudoClassStateChanged node cycling-class cycling?)
      (when text (set-mark! node text cycling?))
      (when-let [name-label (when name-text (.lookup node ".zone-map-pad-name"))]
        (set-mark! name-label name-text cycling?)))))

(defn- keys-text [bindings]
  (trigger-bank/bindings-text bindings "Right-click to learn a control"))

(defn- keys-label
  [node-id bindings]
  {:fx/type :label
   :id (str node-id "-keys")
   :text (keys-text bindings)
   :style-class ["label" "zone-map-pad-keys"]})

(def ^:private large-widths [110 160])

(defn chip-tooltip
  "A map pad's tooltip: whether its map is the one in use, switches next,
   or switches on the next beat or bar when pressed, then its controls."
  [{:keys [name active? pending bar? bindings]}]
  (str (cond
         active? (str name ": the manual map")
         pending (str name ": switching on the next " (if (= :bar pending) "bar" "beat"))
         :else (str "Switch to " name " on the next " (if bar? "bar" "beat (Shift: the bar)")))
       (when (seq bindings) (str " · " (keys-text bindings)))))

(defn- map-menu-items
  [context node-id map-id {:keys [bar? bindings]}]
  (into [(switch-pad/bar-item node-id [:zone-map-pad map-id :bar?] bar?
                               (fn [on?] {:event/type :zone-map/set-pad-bar :map map-id :bar? on?}))
         {:fx/type :separator-menu-item}]
        (trigger-bank/learn-menu-items
         context
         {:id-prefix node-id
          :noun "Control"
          :target {:type :zone-map :target map-id}
          :bindings bindings
          :clear {:event/type :zone-map/clear-control :map map-id}})))

(defn- pad-menu
  [context node-id pad]
  {:fx/type :context-menu
   :items (conj (map-menu-items context node-id (:id pad) pad)
                {:fx/type :separator-menu-item}
                {:fx/type :menu-item
                 :id (str node-id "-edit")
                 :text "Edit maps…"
                 :on-action {:event/type :ui/set-active-tab :tab-id :zones}})})

(defn map-pad
  "The pad of the map map-id (props :map-id :size): :large on Perform (its
   name, now / next beat / next bar, its control), :small in the Grid tab's
   strip (\"● Left / Right\" the manual map, \"Odd / Even ◌\" waiting). Its
   children don't take the mouse, so a press reaches the pad itself."
  [{:keys [fx/context map-id size]}]
  (let [{:keys [name active? pending learning? bindings] :as pad} (fx/sub-ctx context subs/map-pad map-id)
        large? (= :large size)
        node-id (str (if large? "zone-map-pad-" "zone-map-chip-") (clojure.core/name map-id))
        small-text (switch-pad/small-text pad)
        name-text (str/upper-case (or name ""))
        common (assoc (switch-pad/shell {:id node-id
                                         :classes (cond-> ["zone-map-pad" (if large? "zone-map-pad-large" "zone-map-pad-small")]
                                                    active? (conj "zone-map-pad-active")
                                                    pending (conj "zone-map-pad-pending")
                                                    learning? (conj "zone-map-pad-learning"))
                                         :pointer {:event/type :zone-map/pointer :map map-id}
                                         :menu (pad-menu context node-id pad)})
                      :user-data (if large?
                                   {:pending? (some? pending) :map-id map-id :name-text name-text}
                                   {:pending? (some? pending) :map-id map-id :text small-text}))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-blink!
     :every-ms 40
     :desc (if large?
             (switch-pad/large common large-widths
                               [{:fx/type :label
                                 :id (str node-id "-name")
                                 :text name-text
                                 :style-class ["label" "zone-map-pad-name"]}
                                {:fx/type :label
                                 :id (str node-id "-state")
                                 :text (switch-pad/state-text pad)
                                 :style-class ["label" "zone-map-pad-state"]}
                                (keys-label node-id bindings)])
             (assoc (switch-pad/small common small-text)
                    :tooltip {:fx/type :tooltip :text (chip-tooltip pad)}))}))

(defn- cycle-state-text
  [{:keys [on? running? pending]}]
  (cond
    pending (switch-pad/pending-text pending)
    running? "cycling"
    on? "paused"
    :else "off"))

(defn cycle-tooltip
  "The CYCLE pad's tooltip: off (no Map cycle cell on), carrying on next,
   running (the cycle's description), or paused, then its controls."
  [{:keys [on? running? pending bar? bindings description]}]
  (str (cond
         (not on?) "Switch on a Map cycle cell on the Effects grid"
         pending (str "Carrying the Map cycle on, on the next " (if (= :bar pending) "bar" "beat"))
         running? description
         :else (str "Paused: a map pad's press holds its map. Press to carry the Map cycle on, on the next "
                    (if bar? "bar" "beat (Shift: the bar)")))
       (when (seq bindings) (str " · " (keys-text bindings)))))

(defn- cycle-menu
  [context node-id state]
  {:fx/type :context-menu
   :items (map-menu-items context node-id :cycle state)})

(defn cycle-pad
  "CYCLE (props :size): ↻ CYCLE, lit while a Map cycle picks the map,
   \"paused\" once a map pad's press landed, dim without a cycle cell on;
   a press carries the cycle on (:zone-map/pointer :map :cycle)."
  [{:keys [fx/context size]}]
  (let [{:keys [on? running? paused? pending learning? bindings] :as state} (fx/sub-ctx context subs/map-cycle-state)
        large? (= :large size)
        node-id (if large? "zone-map-pad-cycle" "zone-map-chip-cycle")
        common (assoc (switch-pad/shell {:id node-id
                                         :classes (cond-> ["zone-map-pad" "zone-map-cycle-pad" (if large? "zone-map-pad-large" "zone-map-pad-small")]
                                                    running? (conj "zone-map-pad-active")
                                                    pending (conj "zone-map-pad-pending")
                                                    learning? (conj "zone-map-pad-learning")
                                                    (not on?) (conj "zone-map-pad-dim"))
                                         :pointer {:event/type :zone-map/pointer :map :cycle}
                                         :menu (cycle-menu context node-id state)})
                      :user-data (some? pending)
                      :tooltip {:fx/type :tooltip :text (cycle-tooltip state)})]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-blink!
     :every-ms 40
     :desc (if large?
             (switch-pad/large common large-widths
                               [{:fx/type :label
                                 :text "↻ CYCLE"
                                 :style-class ["label" "zone-map-pad-name"]}
                                {:fx/type :label
                                 :id (str node-id "-state")
                                 :text (cycle-state-text state)
                                 :style-class ["label" "zone-map-pad-state"]}
                                (keys-label node-id bindings)])
             (switch-pad/small common (cond pending "↻ CYCLE ◌" paused? "↻ CYCLE · paused" :else "↻ CYCLE")))}))

(defn- pads
  [context size]
  (conj (mapv (fn [id] {:fx/type map-pad :fx/key id :map-id id :size size})
              (fx/sub-ctx context subs/map-pad-ids))
        {:fx/type cycle-pad :fx/key :cycle :size size}))

(defn map-strip
  "The Grid tab's strip, right of its title: \"Zone map:\", a small pad
   per map, then CYCLE, while the show draws into a zone anywhere (Z4-Q1
   A), or has a zone pattern or a Map cycle (zones plan Z5)."
  [{:keys [fx/context]}]
  (let [shown? (fx/sub-ctx context subs/zone-map-pads-shown?)]
    (switch-pad/strip {:id "zone-map-strip"
                       :label "Zone map:"
                       :shown? shown?
                       :pads (when shown? (pads context :small))})))

(defn map-pad-row
  "The Perform tab's ZONE MAP row, under the faders' meters: a pad per map
   and CYCLE, sharing the width, while the map pads show (map-strip's
   rule)."
  [{:keys [fx/context]}]
  (let [shown? (fx/sub-ctx context subs/zone-map-pads-shown?)]
    (switch-pad/row {:id "zone-map-row"
                     :title "ZONE MAP"
                     :shown? shown?
                     :spacing 12
                     :pads (when shown? (pads context :large))})))
