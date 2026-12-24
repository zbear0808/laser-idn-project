(ns laser-show.views.components.tabs
  "The styled tab bar (.tab-btn, .tab-btn-active) the banks and dialogs use.")

(defn- styled-tab-button
  [{:keys [tab-id label active? on-action]}]
  {:fx/type :button
   :id (str (name tab-id) "-tab")
   :text label
   :style-class (cond-> ["tab-btn"] active? (conj "tab-btn-active"))
   :focus-traversable false
   :on-action (if (map? on-action)
                (assoc on-action :tab-id tab-id)
                on-action)})

(defn styled-tab-bar
  "A flush tab bar; :on-tab-change gets :tab-id."
  [{:keys [tabs active-tab on-tab-change spacing]}]
  {:fx/type :h-box
   :style-class "tab-header"
   :spacing (or spacing 0)
   :children (vec
               (for [{:keys [id label]} tabs]
                 {:fx/type styled-tab-button
                  :tab-id id
                  :label label
                  :active? (= active-tab id)
                  :on-action on-tab-change}))})
