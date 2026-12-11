(ns laser-show.views.components.preset-bank
  "Preset bank component for the cue chain editor and the timeline browser.
   
   Displays available presets organized by category tabs (Geometric, Wave,
   Beam, ILDA). Each preset can be added with a single click. The ILDA tab
   imports an .ild file (:ilda/import, then the bank's own add event with
   the file as the clip's :params), adds one of the test patterns the app
   ships (:ilda/import-built-in, ilda/test-patterns) and has a button for
   each file in use (subs/ilda-files-in-use).
   
   Uses the data-driven tabbed-bank component for the UI structure."
  (:require [cljfx.api :as fx]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.presets :as presets]
            [laser-show.subs :as subs]
            [laser-show.views.components.tabbed-bank :as tabbed-bank]))

(def preset-bank-tab-definitions
  "Tab definitions for the preset bank categories."
  [{:id :geometric :label "Geometric"}
   {:id :wave :label "Wave"}
   {:id :beam :label "Beam"}
   {:id :ilda :label "ILDA"}
   {:id :text :label "Text"}])

(def ^:private presets-by-category
  (reduce (fn [acc preset-def]
            (update acc (:category preset-def) (fnil conj []) preset-def))
          {}
          (remove #(= :ilda (:category %)) presets/all-presets)))

(defn- ilda-file-items
  [files]
  (mapv (fn [file]
          {:id :ilda
           :key (:sha file)
           :name (:name file)
           :category :ilda
           :params (ilda/clip-params file)})
        files))

(defn- ilda-header-buttons
  [event-template import-disabled?]
  (into [{:fx/type :button
          :id "ilda-import"
          :text "Import ILDA file…"
          :style-class "bank-item-btn"
          :disable import-disabled?
          :on-action {:event/type :ilda/import :then event-template}}]
        (map (fn [{:keys [id resource label]}]
               {:fx/type :button
                :id id
                :text label
                :style-class "bank-item-btn"
                :disable import-disabled?
                :on-action {:event/type :ilda/import-built-in :resource resource :then event-template}}))
        ilda/test-patterns))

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
     track to add the clip to)
   The ILDA files in use are looked up only while the ILDA tab is shown."
  [{:keys [fx/context active-tab on-tab-change item-event-template fill? drag-kind import-disabled?]}]
  {:fx/type tabbed-bank/tabbed-bank
   :tab-definitions preset-bank-tab-definitions
   :active-tab active-tab
   :on-tab-change on-tab-change
   :items-by-category (cond-> presets-by-category
                        (= :ilda active-tab) (assoc :ilda (ilda-file-items (fx/sub-ctx context subs/ilda-files-in-use))))
   :headers {:ilda (ilda-header-buttons item-event-template import-disabled?)}
   :item-event-template item-event-template
   :empty-text "No presets in this category"
   :hgap 6
   :vgap 6
   :padding 10
   :fill? fill?
   :drag-kind drag-kind})
