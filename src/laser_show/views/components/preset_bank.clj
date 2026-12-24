(ns laser-show.views.components.preset-bank
  "The preset bank of the cue chain editor and the timeline browser, by category tab;
   its ILDA tab imports an .ild file, adds a built-in test pattern, and has a button per
   file in use (subs/ilda-files-in-use)."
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
   {:id :text :label "Text"}
   {:id :abstract :label "Abstract"}])

(def ^:private presets-by-category
  (group-by :category (remove #(= :ilda (:category %)) presets/all-presets)))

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
          :text "Import ILDA or SVG…"
          :style-class ["button" "compact" "bank-item-btn"]
          :disable import-disabled?
          :on-action {:event/type :ilda/import :then event-template}}]
        (map (fn [{:keys [id resource label]}]
               {:fx/type :button
                :id id
                :text label
                :style-class ["button" "compact" "bank-item-btn"]
                :disable import-disabled?
                :on-action {:event/type :ilda/import-built-in :resource resource :then event-template}}))
        ilda/test-patterns))

(defn preset-bank
  "The tabbed preset bank. A click dispatches :item-event-template with :item-id (and an
   ILDA file's :params); :drag-kind :preset makes the buttons drag sources; the files in
   use are read only while the ILDA tab shows."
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
