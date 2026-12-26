(ns laser-show.views.components.addon-settings
  "Settings → Add-ons: the add-ons
   folder, what loaded from it at startup (Loaded, Failed or Skipped, with
   why, and each add-on's drivers), what Install add-on… copied in since
   (it loads at the next start), Install add-on… and Open add-ons folder.
   Add-ons load only at startup, so nothing here loads or unloads one."
  (:require [laser-show.views.components.settings-card :as settings-card]
            [cljfx.api :as fx]
            [laser-show.common.util :as u]
            [laser-show.css.core :as css]
            [laser-show.subs.projectors :as projector-subs]))

(defn- state-look
  [state]
  (case state
    :loaded {:colour (css/green) :class "text-success"}
    :skipped {:colour (css/accent-warning) :class "text-warning"}
    :pending {:colour (css/text-secondary) :class "text-secondary"}
    {:colour (css/red) :class "text-danger"}))

(defn- row-label
  [id text style-class]
  {:fx/type :label
   :id id
   :text text
   :wrap-text true
   :style-class ["label" style-class]})

(defn- addon-row
  [{:keys [id title state state-text drivers exporters file]}]
  {:fx/type :h-box
   :id id
   :spacing 10
   :alignment :top-left
   :padding {:left 8 :right 8 :top 6 :bottom 6}
   :children [{:fx/type :circle
               :radius 4
               :fill (:colour (state-look state))
               :translate-y 5}
              {:fx/type :v-box
               :spacing 2
               :h-box/hgrow :always
               :children (filterv some?
                                  [{:fx/type :h-box
                                    :spacing 8
                                    :alignment :center-left
                                    :children [(row-label (str id "-title") title
                                                          "label-bold")
                                               {:fx/type :region :h-box/hgrow :always}
                                               (row-label (str id "-file") file
                                                          "hint")]}
                                   (row-label (str id "-state") state-text
                                              (:class (state-look state)))
                                   (when drivers
                                     (row-label (str id "-drivers") (str "Drivers: " drivers)
                                                "label-secondary"))
                                   (when exporters
                                     (row-label (str id "-exporters") (str "Exporters: " exporters)
                                                "label-secondary"))])}]})

(defn addon-settings-section
  [{:keys [fx/context]}]
  (let [dir (fx/sub-ctx context projector-subs/addons-dir)
        rows (fx/sub-ctx context projector-subs/addon-rows)
        pending (fx/sub-ctx context projector-subs/pending-install-rows)]
    (settings-card/card {:id "addons-section"} "Add-ons"
     [{:fx/type :button
       :id "addons-install-button"
       :text "Install add-on…"
       :style-class ["button" "primary"]
       :on-action {:event/type :addons/pick-install}}
      {:fx/type :button
       :id "addons-open-folder-button"
       :text "Open add-ons folder"
       :style-class ["button"]
       :on-action {:event/type :addons/open-folder}}]
     [{:fx/type :v-box
       :spacing 2
       :children [{:fx/type :label
                   :text "Add-on jars in this folder load when Laser Show starts."
                   :wrap-text true
                   :style-class ["label" "text-secondary"]}
                  {:fx/type :label
                   :id "addons-folder-path"
                   :text (str dir)
                   :wrap-text true
                   :style-class ["label" "text-monospace"]}]}

      {:fx/type :v-box
       :spacing 4
       :children (if (or (seq rows) (seq pending))
                   (into (u/mapv-indexed (fn [i row]
                                             (assoc row :fx/type addon-row :fx/key [:addon i] :id (str "addon-row-" i)))
                                           rows)
                         (map-indexed (fn [i row]
                                        (assoc row :fx/type addon-row :fx/key [:pending i]
                                               :id (str "addon-pending-row-" i) :state :pending))
                                      pending))
                   [{:fx/type :label
                     :id "addons-empty"
                     :text "No add-ons yet. Install one, or put its .jar in the folder and restart Laser Show."
                     :wrap-text true
                     :style-class ["label" "hint"]
                     :padding 8}])}

      {:fx/type :label
       :id "addons-remove-hint"
       :text "To remove an add-on, quit Laser Show and delete its file from the folder."
       :wrap-text true
       :style-class ["label" "hint"]}])))
