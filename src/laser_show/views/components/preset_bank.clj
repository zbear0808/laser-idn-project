(ns laser-show.views.components.preset-bank
  "Preset bank component for the cue chain editor and the timeline browser.
   
   Displays available presets organized by category tabs (Geometric, Wave,
   Beam, ILDA). Each preset can be added with a single click. The ILDA tab
   imports an .ild file (:ilda/import, then the bank's own add event with
   the file as the clip's :params) and has a button for each file the show
   already plays (subs/show-ilda-files).
   
   Uses the data-driven tabbed-bank component for the UI structure."
  (:require [cljfx.api :as fx]
            [laser-show.animation.presets :as presets]
            [laser-show.subs :as subs]
            [laser-show.views.components.tabbed-bank :as tabbed-bank]))

(def preset-bank-tab-definitions
  "Tab definitions for the preset bank categories."
  [{:id :geometric :label "Geometric"}
   {:id :wave :label "Wave"}
   {:id :beam :label "Beam"}
   {:id :ilda :label "ILDA"}])

(def ^:private presets-by-category
  (reduce (fn [acc preset-def]
            (update acc (:category preset-def) (fnil conj []) preset-def))
          {}
          presets/all-presets))

(defn- ilda-items
  [files event-template import-disabled?]
  (into [{:id :ilda-import
          :name "Import ILDA file…"
          :button-id "ilda-import"
          :disabled? import-disabled?
          :event {:event/type :ilda/import :then event-template}}]
        (map (fn [file]
               {:id :ilda
                :key (:sha file)
                :name (:name file)
                :category :ilda
                :params {:file file}}))
        files))

(defn preset-bank
  "Tabbed preset bank showing available presets by category.
   
   Uses the data-driven tabbed-bank component with pre-computed category data.
   
   Props:
   - :active-tab - Currently active category tab
   - :on-tab-change - Event map for tab changes
   - :item-event-template - The event a click dispatches, with :item-id (and
     an ILDA file's :params) added: {:event/type :cue-chain/add-preset :col
     :row} in the cue chain editor. An imported ILDA file's clip is added
     with it too.
   - :fill? - Grow with the parent (default: fixed 80 px)
   - :drag-kind - :preset to make the buttons drag sources (timeline browser)
   - :import-disabled? - Import ILDA file… can't be clicked (a show with no
     track to add the clip to)"
  [{:keys [fx/context active-tab on-tab-change item-event-template fill? drag-kind import-disabled?]}]
  (let [files (fx/sub-ctx context subs/show-ilda-files)]
    {:fx/type tabbed-bank/tabbed-bank
     :tab-definitions preset-bank-tab-definitions
     :active-tab active-tab
     :on-tab-change on-tab-change
     :items-by-category (assoc presets-by-category :ilda (ilda-items files item-event-template (boolean import-disabled?)))
     :item-event-template item-event-template
     :empty-text "No presets in this category"
     :hgap 6
     :vgap 6
     :padding 10
     :fill? fill?
     :drag-kind drag-kind}))
