(ns laser-show.views.components.title-bar
  "The app's header (JavaFX's HeaderBar) with its File, Edit, Transport, View and Help
   menus: header-view."
  (:require [cljfx.api :as fx]
            [cljfx.composite :as composite]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [cljfx.fx.region :as fx.region]
            [laser-show.state.examples :as examples]
            [laser-show.state.panels :as panels]
            [laser-show.subs :as subs]
            [laser-show.views.components.panel-buttons :as panel-buttons]
            [clojure.java.io :as io])
  (:import [javafx.scene.layout HeaderBar]
           [javafx.scene.image Image]))

(def header-bar-props
  "Property map for HeaderBar component.
   
   HeaderBar extends Region, so we inherit all Region props (style, padding, etc.)
   plus HeaderBar-specific slots: left, center, right, and system padding properties."
  (merge
    fx.region/props
    (composite/props HeaderBar
      :left [:setter lifecycle/dynamic]
      :center [:setter lifecycle/dynamic]
      :right [:setter lifecycle/dynamic]
      :left-system-padding [:setter lifecycle/scalar]
      :right-system-padding [:setter lifecycle/scalar])
    {:leading (prop/make (mutator/setter (fn [^HeaderBar hb val] (.setLeft hb val)))
                         lifecycle/dynamic)
     :trailing (prop/make (mutator/setter (fn [^HeaderBar hb val] (.setRight hb val)))
                          lifecycle/dynamic)}))

(def header-bar-lifecycle
  "The cljfx lifecycle of a HeaderBar, with :left :center :right."
  (composite/describe HeaderBar
    :ctor []
    :props header-bar-props))

(defn- recent-item
  [i {:keys [file-path there?]}]
  {:fx/type :menu-item
   :id (str "menu-open-recent-" i)
   :text (.getName (io/file file-path))
   :disable (not there?)
   :on-action {:event/type :file/open-recent :file-path file-path}})

(defn- example-item
  [{:keys [id name]}]
  {:fx/type :menu-item
   :id (str "menu-open-example-" (clojure.core/name id))
   :text name
   :on-action {:event/type :file/open-example :example id}})

(defn- file-menu-items
  [context]
  (let [dirty? (fx/sub-ctx context subs/project-dirty?)
        recent (fx/sub-val context get-in [:recent :shows])]
    [{:fx/type :menu-item
      :text "New Project"
      :accelerator [:shortcut :n]
      :on-action {:event/type :file/new-project}}
     
     {:fx/type :menu-item
      :text "Open..."
      :accelerator [:shortcut :o]
      :on-action {:event/type :file/open}}

     {:fx/type :menu
      :id "menu-open-recent"
      :text "Open Recent"
      :disable (empty? recent)
      :items (into [] (map-indexed recent-item) recent)}
     
     {:fx/type :menu
      :id "menu-open-example"
      :text "Open Example"
      :items (conj (mapv example-item examples/examples)
                   {:fx/type :separator-menu-item}
                   {:fx/type :menu
                    :id "menu-open-split-example"
                    :text "Split Across Zones"
                    :items (mapv example-item examples/split-examples)})}

     {:fx/type :separator-menu-item}
     
     {:fx/type :menu-item
      :text "Save"
      :accelerator [:shortcut :s]
      :disable (not dirty?)
      :on-action {:event/type :file/save}}
     
     {:fx/type :menu-item
      :text "Save As..."
      :accelerator [:shortcut :shift :s]
      :on-action {:event/type :file/save-as}}
     
     {:fx/type :separator-menu-item}

     {:fx/type :menu-item
      :id "menu-import-rekordbox"
      :text "Import from rekordbox…"
      :on-action {:event/type :rekordbox-import/open}}

     {:fx/type :separator-menu-item}
     
     {:fx/type :menu-item
      :text "Exit"
      :on-action {:event/type :file/exit}}]))

(defn- edit-menu-items
  [context]
  (let [paste-target (case (fx/sub-ctx context subs/active-tab) :grid :cue-chain :effects :effects-cell nil)
        can-paste? (and paste-target (fx/sub-ctx context subs/can-paste? paste-target))
        can-undo? (fx/sub-ctx context subs/can-undo?)
        can-redo? (fx/sub-ctx context subs/can-redo?)
        undo-label (fx/sub-ctx context subs/undo-label)
        redo-label (fx/sub-ctx context subs/redo-label)
        undo-text (if undo-label (str "Undo " undo-label) "Undo")
        redo-text (if redo-label (str "Redo " redo-label) "Redo")]
    [{:fx/type :menu-item
      :text undo-text
      :accelerator [:shortcut :z]
      :disable (not can-undo?)
      :on-action {:event/type :edit/undo}}
     
     {:fx/type :menu-item
      :text redo-text
      :accelerator [:shortcut :shift :z]
      :disable (not can-redo?)
      :on-action {:event/type :edit/redo}}
     
     {:fx/type :separator-menu-item}
     
     {:fx/type :menu-item
      :text "Copy"
      :accelerator [:shortcut :c]
      :on-action {:event/type :edit/copy}}
     
     {:fx/type :menu-item
      :text "Paste"
      :accelerator [:shortcut :v]
      :disable (not can-paste?)
      :on-action {:event/type :edit/paste}}
     
     {:fx/type :separator-menu-item}
     
     {:fx/type :menu-item
      :text "Clear Cell"
      :accelerator [:delete]
      :on-action {:event/type :edit/clear-cell}}]))

(defn- transport-menu-items
  [context]
  (let [playing? (fx/sub-ctx context subs/playing?)
        estop? (fx/sub-ctx context subs/estop-on?)]
    [{:fx/type :menu-item
      :text (if playing? "Stop" "Play")
      :accelerator [:space]
      :on-action {:event/type (if playing? :transport/stop :transport/play)}}
     
     {:fx/type :menu-item
      :id "transport-estop-item"
      :text (if estop? "E-STOP is on" "E-STOP")
      :disable estop?
      :on-action {:event/type :vibe/estop-on}}

     {:fx/type :menu-item
      :id "transport-blackout-item"
      :text "BLACKOUT"
      :accelerator [:escape]
      :on-action {:event/type :vibe/press :role :blackout}}
     
     {:fx/type :menu-item
      :text "Retrigger"
      :accelerator [:r]
      :disable (not playing?)
      :on-action {:event/type :transport/retrigger}}]))

(defn- panel-item
  [context slot]
  (let [panel (get-in panels/places [(fx/sub-ctx context subs/active-tab) slot])
        side (case slot :left "Left Panel" :bottom "Bottom Panel" :right "Right Panel")]
    {:fx/type :check-menu-item
     :id (str "view-panel-" (name slot))
     :text (if panel (str side ": " (get-in panels/specs [panel :title])) side)
     :accelerator (case slot :left [:shortcut :b] :bottom [:shortcut :j] :right [:shortcut :alt :b])
     :disable (nil? panel)
     :selected (and (some? panel) (fx/sub-ctx context subs/panel-shown? panel))
     :on-action {:event/type :ui/toggle-panel :place :main :slot slot}}))

(defn- view-menu-items
  [context]
  (conj
   (mapv #(panel-item context %) panel-buttons/slots)
   {:fx/type :check-menu-item
    :text "Fullscreen"
    :accelerator [:f11]
    :selected (true? (fx/sub-val context get-in [:ui :fullscreen?]))
    :on-action {:event/type :view/fullscreen}}))

(defn- help-menu-items
  [context]
  (into
   [{:fx/type :menu-item
     :text "Documentation"
     :on-action {:event/type :help/documentation}}

    {:fx/type :menu-item
     :id "help-open-log-folder"
     :text "Open Log Folder"
     :on-action {:event/type :help/open-log-folder}}

    {:fx/type :separator-menu-item}

    {:fx/type :menu-item
     :id "help-laser-safety"
     :text "Laser safety…"
     :on-action {:event/type :help/laser-safety}}

    {:fx/type :menu-item
     :id "help-about"
     :text "About"
     :on-action {:event/type :help/about}}]

   (when (fx/sub-ctx context subs/dev-mode?)
     [{:fx/type :separator-menu-item}

      {:fx/type :check-menu-item
       :text "IDN Stream Logging"
       :selected (boolean (fx/sub-val context get-in [:debug :idn-stream-logging?]))
       :on-action {:event/type :help/toggle-idn-stream-logging}}

      {:fx/type :check-menu-item
       :text "Zone Routing Debug"
       :selected (boolean (fx/sub-val context get-in [:debug :zone-routing-debug?]))
       :on-action {:event/type :help/toggle-zone-routing-debug}}

      {:fx/type :menu-item
       :text "Reload Styles"
       :accelerator [:shortcut :shift :r]
       :on-action {:event/type :help/reload-styles}}

      {:fx/type :menu-item
       :text "Reload App Code"
       :accelerator [:shortcut :shift :a]
       :on-action {:event/type :help/reload-app}}

      {:fx/type :separator-menu-item}

      {:fx/type :menu-item
       :text "Save State Debug..."
       :on-action {:event/type :help/save-state-debug}}])))

(defn- file-menu
  [{:keys [fx/context]}]
  {:fx/type :menu
   :id "file-menu"
   :text ""
   :graphic {:fx/type :label
             :id "file-menu-label"
             :text "File"
             :style-class "menu-label"}
   :on-showing {:event/type :file/recent-refresh}
   :items (file-menu-items context)})

(defn- edit-menu
  [{:keys [fx/context]}]
  {:fx/type :menu
   :id "edit-menu"
   :text ""
   :graphic {:fx/type :label
             :id "edit-menu-label"
             :text "Edit"
             :style-class "menu-label"}
   :items (edit-menu-items context)})

(defn- transport-menu
  [{:keys [fx/context]}]
  {:fx/type :menu
   :id "transport-menu"
   :text ""
   :graphic {:fx/type :label
             :id "transport-menu-label"
             :text "Transport"
             :style-class "menu-label"}
   :items (transport-menu-items context)})

(defn- view-menu
  [{:keys [fx/context]}]
  {:fx/type :menu
   :id "view-menu"
   :text ""
   :graphic {:fx/type :label
             :id "view-menu-label"
             :text "View"
             :style-class "menu-label"}
   :items (view-menu-items context)})

(defn- help-menu
  [{:keys [fx/context]}]
  {:fx/type :menu
   :id "help-menu"
   :text ""
   :graphic {:fx/type :label
             :id "help-menu-label"
             :text "Help"
             :style-class "menu-label"}
   :items (help-menu-items context)})

(def app-icon
  "Lazy-loaded application icon image.
   Loads the laser warning square icon from resources."
  (-> "laser-warning-square.png"
      (io/resource)
      (.toString)
      (Image.)))

(defn- app-icon-view
  [{:keys [fx/context]}]
  {:fx/type :image-view
   :image app-icon
   :fit-width 20
   :fit-height 20
   :preserve-ratio true})

(defn- menu-bar
  [{:keys [fx/context]}]
  {:fx/type :h-box
   :alignment :center-left
   :spacing 8
   :padding {:left 13}
   :style-class "menu-container"
   :children [{:fx/type app-icon-view}
              {:fx/type :menu-bar
               :use-system-menu-bar false
               :style-class "menu-bar-transparent"
               :menus [{:fx/type file-menu}
                       {:fx/type edit-menu}
                       {:fx/type transport-menu}
                       {:fx/type view-menu}
                       {:fx/type help-menu}]}]})

(defn- window-title
  [{:keys [fx/context]}]
  (let [{:keys [title]} (fx/sub-ctx context subs/project-status)]
    {:fx/type :label
     :text title
     :style-class "window-title"}))

(defn header-view
  "The app's header: the menu bar in the window's title bar (JavaFX's HeaderBar), which
   needs the Stage's :style :extended."
  [{:keys [fx/context]}]
  {:fx/type header-bar-lifecycle
   :style-class "header-bar"
   :left {:fx/type menu-bar}
   :center {:fx/type window-title}})
