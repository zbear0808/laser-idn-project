(ns laser-show.views.components.effect-bank
  "The effect bank for chain editors: the published effects
   (subs/effect-bank-categories) by category tab; a click sends the effect's id, and the
   handler reads its definition when it runs."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.views.components.tabbed-bank :as tabbed-bank]))

(def effect-bank-tab-definitions
  "Tab definitions for the effect bank categories."
  [{:id :shape :label "Shape"}
   {:id :color :label "Color"}
   {:id :intensity :label "Intensity"}])

(def effect-bank-tab-definitions-with-zone
  "Tab definitions including zone effects."
  [{:id :shape :label "Shape"}
   {:id :color :label "Color"}
   {:id :intensity :label "Intensity"}
   {:id :zone :label "Zone"}])

(def ^:private zone-hint
  "Zone patterns run after each cue's own pattern, cell by cell, row by row, left to right.")

(defn effect-bank
  "The tabbed effect bank. :scope :item or :global picks the effects it offers (the Zone
   tab shows while it offers one); :item-event-template gets :item-id; :drag-kind
   :effect makes the buttons drag sources."
  [{:keys [fx/context active-tab on-tab-change item-event-template scope fill? drag-kind]}]
  (let [effects-map (fx/sub-ctx context subs/effect-bank-categories scope)
        zone? (seq (:zone effects-map))
        tabs (if zone?
               effect-bank-tab-definitions-with-zone
               effect-bank-tab-definitions)]
    {:fx/type tabbed-bank/tabbed-bank
     :tab-definitions tabs
     :hint (when (and zone? (= :zone active-tab)) zone-hint)
     :hint-id "effect-bank-hint"
     :active-tab active-tab
     :on-tab-change on-tab-change
     :items-by-category effects-map
     :item-event-template item-event-template
     :empty-text "No effects"
     :hgap 4
     :vgap 4
     :padding 8
     :fill? fill?
     :drag-kind drag-kind}))
