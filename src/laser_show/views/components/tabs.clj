(ns laser-show.views.components.tabs
  "Shared tab components for consistent tab styling across the application.
   
   Provides:
   - styled-tab-button: Individual tab button with consistent styling
   - styled-tab-bar: Horizontal bar of tab buttons
   
   Uses CSS classes from laser-show.css.buttons:
   - .tab-btn: Base tab button style
   - .tab-btn-active: Active tab button style
   
   Usage:
   {:fx/type styled-tab-bar
    :tabs [{:id :color :label \"Color\"}
           {:id :shape :label \"Shape\"}]
    :active-tab :color
    :on-tab-change {:event/type :some/event}}")

(defn styled-tab-button
  "A single styled tab button.
   
   Props:
   - :tab-id - Unique identifier for this tab
   - :label - Display text for the tab
   - :active? - Whether this tab is currently active
   - :on-action - Event map to dispatch when clicked (receives :tab-id in event)
   
   Uses CSS classes: .tab-btn, .tab-btn-active"
  [{:keys [tab-id label active? on-action]}]
  {:fx/type :button
   :id (str (name tab-id) "-tab")
   :text label
   :style-class (if active? "tab-btn-active" "tab-btn")
   :focus-traversable false
   :on-action (if (map? on-action)
                (assoc on-action :tab-id tab-id)
                on-action)})

(defn styled-tab-bar
  "A horizontal tab bar with consistent styling (VS Code style).
   
   Props:
   - :tabs - Vector of tab definitions [{:id :tab-id :label \"Label\"} ...]
   - :active-tab - The currently active tab id
   - :on-tab-change - Event map for when a tab is clicked. Will receive :tab-id key.
   - :spacing (optional) - Spacing between tabs, default 0 (flush tabs)
   
   Uses CSS class: .tab-header from layout.clj"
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
