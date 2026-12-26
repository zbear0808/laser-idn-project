(ns laser-show.views.components.vibe-picker
  "The Vibes tab's picker: the cue or effects grid for the vibe edited and its slot
   (vibe-subs/vibe-edit-target); a click puts a cell in or takes it out. A cell in is blue,
   and its marks (which take no mouse or room) say its pool place, other roles, other
   vibes and why it never plays."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.subs :as subs]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.vibes.library :as library]
            [laser-show.views.components.grid-cell :as grid-cell]
            [laser-show.views.components.grid-tab :as grid-tab]))

(def ^:private role-names
  {:hit "HIT" :accent "ACCENT" :flash-cue "FLASH" :bed "BED" :fx "FX" :flash-fx "FLASH"})

(defn- dot [color]
  {:fx/type :region
   :style-class "vibe-dot"
   :style (str "-fx-background-color: " color ";")
   :min-width 7 :min-height 7 :max-width 7 :max-height 7})

(defn- marks
  [{:keys [id pos roles others blocked]}]
  {:fx/type :v-box
   :mouse-transparent true
   :pref-width 0
   :pref-height 0
   :padding 3
   :children [{:fx/type :h-box
               :alignment :center-left
               :children [{:fx/type :label
                           :id (str id "-pos")
                           :style-class "vibe-pick-pos"
                           :text (if pos (str pos) "")}
                          {:fx/type :region :h-box/hgrow :always}
                          {:fx/type :h-box
                           :spacing 2
                           :alignment :center-right
                           :children (cond-> (mapv dot (take 3 others))
                                       (> (count others) 3) (conj {:fx/type :label
                                                                   :style-class "vibe-pick-roles"
                                                                   :text (str "+" (- (count others) 3))}))}]}
              {:fx/type :region :v-box/vgrow :always}
              {:fx/type :label
               :id (str id "-roles")
               :style-class (if blocked "vibe-pick-blocked" "vibe-pick-roles")
               :text (if blocked
                       "audience"
                       (str/join " · " (map role-names roles)))}]})

(defn- pick-cell
  [{:keys [col row size font-size id kind cell-type label-fn event label pick]}]
  {:fx/type :stack-pane
   :id id
   :style-class [kind (if (:in? pick) "vibe-pick-in" "vibe-pick-out")]
   :children [(grid-cell/generic-grid-cell {:col col
                                            :row row
                                            :size size
                                            :font-size font-size
                                            :cell-type cell-type
                                            :display-data (assoc label :active? (:in? pick))
                                            :on-click event
                                            :on-right-click event
                                            :label-fn label-fn})
              (assoc pick :fx/type marks :id id)]})

(defn- vibe-pick-cell
  [{:keys [fx/context col row size font-size]}]
  (let [{:keys [vibe slot]} (fx/sub-ctx context vibe-subs/vibe-edit-target)]
    {:fx/type pick-cell
     :col col
     :row row
     :size size
     :font-size font-size
     :id (format "vibe-pick-%d-%d" col row)
     :kind "vibe-pick"
     :cell-type :pick
     :label-fn cue-chains/label
     :event {:event/type :vibe/toggle-cell :vibe vibe :slot slot}
     :label (fx/sub-ctx context vibe-subs/vibe-pick-label col row)
     :pick (fx/sub-ctx context vibe-subs/vibe-pick-cell col row)}))

(defn- fx-pick-cell
  [{:keys [fx/context col row size font-size]}]
  (let [{:keys [vibe slot]} (fx/sub-ctx context vibe-subs/vibe-edit-target)]
    {:fx/type pick-cell
     :col col
     :row row
     :size size
     :font-size font-size
     :id (format "vibe-pick-fx-%d-%d" col row)
     :kind "vibe-pick-fx"
     :cell-type :pick-fx
     :label-fn grid-cell/effects-label
     :event {:event/type :vibe/toggle-fx :vibe vibe :slot slot}
     :label (fx/sub-ctx context vibe-subs/vibe-pick-fx-label col row)
     :pick (fx/sub-ctx context vibe-subs/vibe-pick-fx col row)}))

(def ^:private hints
  {:hit "Click cues to put them in HIT, or take them out. A press plays the next of them, never the same twice in a row."
   :accent "Click cues to put them in ACCENT, or take them out: bigger or rarer ones, layered over the hit."
   :flash-cue "Click the cue FLASH plays while it is held. One cue."
   :bed "Click the cue that plays all through this vibe, under the hits. One cue."
   :fx "Click effect cells that switch on with this vibe and off when it ends."
   :flash-fx "Click effect cells FLASH switches on while it is held."})

(def ^:private auto-hint
  "Picked from the grids at every press. To move a cue, right-click it on the Grid tab, then Group.")

(def ^:private cell-size
  [80 60])

(def ^:private label-px 12)

(defn picker
  "The picker for the slot edited: the cue grid or the effects grid, with
   the grid's row letters and column numbers. auto?: the picks are a group
   vibe's, so the hint says where they come from."
  [{:keys [fx/context auto?]}]
  (let [{:keys [slot]} (fx/sub-ctx context vibe-subs/vibe-edit-target)
        fx? (some #{slot} library/fx-slots)
        size-sub (if fx? subs/effects-grid-size subs/grid-size)]
    {:fx/type :v-box
     :id "vibe-picker"
     :spacing 4
     :children [{:fx/type :label
                 :id "vibe-picker-hint"
                 :style-class "label-secondary"
                 :wrap-text true
                 :text (if auto? auto-hint (hints slot ""))}
                {:fx/type grid-tab/grid-header
                 :size-sub size-sub
                 :size cell-size
                 :font-size label-px}
                {:fx/type grid-tab/grid-with-labels
                 :size-sub size-sub
                 :max-rows (if fx? subs/effects-grid-rows subs/max-cue-rows)
                 :cell-component (if fx? fx-pick-cell vibe-pick-cell)
                 :size cell-size
                 :font-size label-px}]}))
