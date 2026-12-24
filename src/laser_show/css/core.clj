(ns laser-show.css.core
  "Every stylesheet's URL (all-stylesheet-urls, theme first) and an accessor fn per
   theme colour for the views: (css/bg-primary) is \"#121212\"."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]
            [laser-show.css.typography :as typography]
            [laser-show.css.components :as components]
            [laser-show.css.controls :as controls]
            [laser-show.css.forms :as forms]
            [laser-show.css.grid-cells :as grid-cells]
            [laser-show.css.layout :as layout]
            [laser-show.css.title-bar :as title-bar]
            [laser-show.css.cue-chain-editor :as cue-chain-editor]
            [laser-show.css.list :as list]
            [laser-show.css.visual-editors :as visual-editors]
            [laser-show.css.timeline :as timeline]
            [laser-show.css.vibes :as vibes]
            [laser-show.css.zones :as zones]
            [laser-show.css.shows :as shows]
            [laser-show.css.rekordbox-import :as rekordbox-import]))

(defn all-stylesheet-urls
  "Every CSS stylesheet's URL, for a scene's :stylesheets."
  []
  [(::css/url theme/theme)
   (::css/url controls/controls)
   (::css/url typography/typography)
   (::css/url components/components)
   (::css/url forms/forms)
   (::css/url grid-cells/grid-cells)
   (::css/url layout/layout)
   (::css/url title-bar/menu-theme)
   (::css/url cue-chain-editor/cue-chain-editor)
   (::css/url list/list)
   (::css/url visual-editors/visual-editors)
   (::css/url timeline/timeline)
   (::css/url vibes/vibes)
   (::css/url zones/zones)
   (::css/url shows/shows)
   (::css/url rekordbox-import/rekordbox-import)])

(defn bg-primary
  "Root/window background color. Darkest."
  [] (:bg-primary theme/semantic-colors))

(defn bg-surface
  "Panel background color."
  [] (:bg-surface theme/semantic-colors))

(defn bg-elevated
  "Elevated surfaces (cards, dialogs)."
  [] (:bg-elevated theme/semantic-colors))

(defn text-primary
  "Primary text color for main content."
  [] (:text-primary theme/semantic-colors))

(defn text-secondary
  "Secondary text color for less emphasized content."
  [] (:text-secondary theme/semantic-colors))

(defn text-muted
  "Muted text color for hints and placeholder text."
  [] (:text-muted theme/semantic-colors))

(defn border-default
  "Default border color."
  [] (:border-default theme/semantic-colors))

(defn accent-success
  "Success/positive action color (green)."
  [] (:accent-success theme/semantic-colors))

(defn accent-warning
  "Warning color (orange)."
  [] (:accent-warning theme/semantic-colors))

(defn selection-bg
  "Selected item background color."
  [] (:selection-bg theme/semantic-colors))

(defn green
  "Success/action color."
  [] (:green theme/base-colors))

(defn blue
  "Selection/active state color."
  [] (:blue theme/base-colors))

(defn border
  "Border and hover state color."
  [] (:border theme/base-colors))

(defn orange
  "Warning accent color."
  [] (:orange theme/base-colors))

(defn red
  "Danger/error color."
  [] (:red theme/base-colors))
