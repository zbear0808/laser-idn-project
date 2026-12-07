(ns laser-show.views.components.title-bar
  "Application header component using javafx preview feature HeaderBar
   
   This namespace provides:
   1. HeaderBar lifecycle - JavaFX 26 component for title bar integration
   2. Menu definitions - File, Edit, Transport, View, Help menus
   3. header-view - The assembled header component for the app
   
   Usage:
   {:fx/type header/header-view}"
  (:require [cljfx.api :as fx]
            [cljfx.composite :as composite]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [cljfx.fx.region :as fx.region]
            [laser-show.subs :as subs]
            [clojure.java.io :as io])
  (:import [javafx.scene.layout HeaderBar]
           [javafx.scene.image Image]))


;; HeaderBar Lifecycle (JavaFX 28 Feature)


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
    ;; Backward-compatibility aliases for earlier drafts (:leading -> :left, :trailing -> :right)
    {:leading (prop/make (mutator/setter (fn [^HeaderBar hb val] (.setLeft hb val)))
                         lifecycle/dynamic)
     :trailing (prop/make (mutator/setter (fn [^HeaderBar hb val] (.setRight hb val)))
                          lifecycle/dynamic)}))

(def header-bar-lifecycle
  "Cljfx lifecycle for HeaderBar.
   
   Use this as the :fx/type value:
   {:fx/type header/header-bar-lifecycle
    :left {...}
    :center {...}
    :right {...}}"
  (composite/describe HeaderBar
    :ctor []
    :props header-bar-props))


;; Menu Item Definitions


(defn- file-menu-items
  "Create File menu items with dynamic state."
  [context]
  (let [dirty? (fx/sub-ctx context subs/project-dirty?)]
    [{:fx/type :menu-item
      :text "New Project"
      :accelerator [:shortcut :n]
      :on-action {:event/type :file/new-project}}
     
     {:fx/type :menu-item
      :text "Open..."
      :accelerator [:shortcut :o]
      :on-action {:event/type :file/open}}
     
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
  "Create Edit menu items."
  [context]
  (let [;; Paste pastes onto the active tab's selected cell: on when the
        ;; clipboard holds that kind of cell, or nothing yet (D13 B)
        paste-target (case (fx/sub-ctx context subs/active-tab) :grid :cue-chain :effects :effects-cell nil)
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
  "Create Transport menu items. One item plays or stops: Stop is the
   blackout (Play resumes the cues it holds)."
  [context]
  (let [playing? (fx/sub-ctx context subs/playing?)]
    [{:fx/type :menu-item
      :text (if playing? "Stop (blackout)" "Play")
      :accelerator [:space]
      :on-action {:event/type (if playing? :transport/stop :transport/play)}}
     
     ;; Not shown: Escape stops, as it did. A menu item's shortcut works while
     ;; the item is enabled, shown or not
     {:fx/type :menu-item
      :text "Stop (blackout)"
      :visible false
      :accelerator [:escape]
      :disable (not playing?)
      :on-action {:event/type :transport/stop}}
     
     {:fx/type :menu-item
      :text "Retrigger"
      :accelerator [:r]
      :disable (not playing?)
      :on-action {:event/type :transport/retrigger}}]))

(defn- view-menu-items
  "Create View menu items. Both are checked while they're on; the tabs that
   never show the preview still don't with Show Preview on."
  [context]
  [{:fx/type :check-menu-item
    :text "Show Preview"
    :accelerator [:shortcut :p]
    :selected (fx/sub-ctx context subs/preview-visible?)
    :on-action {:event/type :view/toggle-preview}}
   
   {:fx/type :check-menu-item
    :text "Fullscreen"
    :accelerator [:f11]
    :selected (true? (fx/sub-val context get-in [:ui :fullscreen?]))
    :on-action {:event/type :view/fullscreen}}])

(defn- help-menu-items
  "Create Help menu items."
  [context]
  (let [idn-logging? (boolean (fx/sub-val context get-in [:debug :idn-stream-logging?]))
        zone-routing-debug? (boolean (fx/sub-val context get-in [:debug :zone-routing-debug?]))
        dev-mode? (fx/sub-ctx context subs/dev-mode?)]
    (into
     [{:fx/type :menu-item
       :text "Documentation"
       :on-action {:event/type :help/documentation}}
      
      {:fx/type :separator-menu-item}
      
      {:fx/type :menu-item
       :id "help-about"
       :text "About"
       :on-action {:event/type :help/about}}
      
      {:fx/type :separator-menu-item}
      
      {:fx/type :check-menu-item
       :text "IDN Stream Logging"
       :selected idn-logging?
       :on-action {:event/type :help/toggle-idn-stream-logging}}
      
      {:fx/type :check-menu-item
       :text "Zone Routing Debug"
       :selected zone-routing-debug?
       :on-action {:event/type :help/toggle-zone-routing-debug}}]
     
     (concat
      ;; Dev-only: these need tools.namespace and the src/ tree
      (when dev-mode?
        [{:fx/type :menu-item
          :text "Reload Styles"
          :accelerator [:shortcut :shift :r]
          :on-action {:event/type :help/reload-styles}}
         
         {:fx/type :menu-item
          :text "Reload App Code"
          :accelerator [:shortcut :shift :a]
          :on-action {:event/type :help/reload-app}}])
      
      [{:fx/type :separator-menu-item}
       
       {:fx/type :menu-item
        :text "Save State Debug..."
        :on-action {:event/type :help/save-state-debug}}]))))


;; Menu Components


(defn- file-menu
  [{:keys [fx/context]}]
  {:fx/type :menu
   :id "file-menu"
   :text ""
   :graphic {:fx/type :label
             :id "file-menu-label"
             :text "File"
             :style-class "menu-label"}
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


;; Icon Loading


(def app-icon
  "Lazy-loaded application icon image.
   Loads the laser warning square icon from resources."
  (-> "laser-warning-square.png"
      (io/resource)
      (.toString)
      (Image.)))

(defn- app-icon-view
  "Application icon component - laser warning square."
  [{:keys [fx/context]}]
  {:fx/type :image-view
   :image app-icon
   :fit-width 20
   :fit-height 20
   :preserve-ratio true})


;; Menu Bar Component


(defn- menu-bar
  "Internal menu bar component with all application menus and icon."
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


;; Title Component


(defn- window-title
  "Window title component showing project name and dirty indicator."
  [{:keys [fx/context]}]
  (let [{:keys [title]} (fx/sub-ctx context subs/project-status)]
    {:fx/type :label
     :text title
     :style-class "window-title"}))


;; Public API


(defn header-view
  "Application header component.
   
   Uses JavaFX 28 HeaderBar to integrate the menu bar into the window title bar.
   Requires :style :extended on the Stage for proper title bar integration.
   
   Props:
   - :fx/context - cljfx context (passed automatically by renderer)"
  [{:keys [fx/context]}]
  {:fx/type header-bar-lifecycle
   :style-class "header-bar"
   :left {:fx/type menu-bar}
   :center {:fx/type window-title}})
