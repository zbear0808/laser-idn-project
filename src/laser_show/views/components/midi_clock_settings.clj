(ns laser-show.views.components.midi-clock-settings
  "Settings' MIDI Clock card (protocols plan P2, Q-PR-0-c): Follow MIDI
   Clock (the BPM follows the incoming clock; it and Link sync exclude each
   other), MIDI Clock transport (Start and Continue play, Stop stops) and
   MMC (Play plays, Stop and Pause stop), all off by default, and what the
   clock reads now (subs/midi-clock-settings)."
  (:require [laser-show.views.components.text :as text]
            [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.css.core :as css]
            [laser-show.subs :as subs]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]))

(defn- readout-text
  [{:keys [state bpm]}]
  (cond
    (and (= :running state) bpm) (format "Clock: %.1f BPM" (double bpm))
    (= :running state) "Clock: receiving…"
    :else "No clock"))

(defn- switch
  [{:keys [id text setting value tooltip]}]
  {:fx/type applied-value/applied-control
   :property :selected
   :address [:config :midi setting]
   :value (boolean value)
   :on-change (fn [on?] {:event/type :timing/midi-clock-sync :setting setting :enabled? on?})
   :desc {:fx/type :check-box
          :id id
          :text text
          :style (str "-fx-text-fill: " (css/text-primary) ";")
          :tooltip {:fx/type :tooltip :text tooltip}}})

(defn- input-cell [item] {:text (str (:name item))})

(defn- input-row
  [{:keys [fx/context clock-input]}]
  (let [names (fx/sub-ctx context subs/midi-input-names)
        item #(hash-map :name (if % % "Any input") :device %)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [{:fx/type :label
                 :text "Clock and MMC input:"
                 :style (str "-fx-text-fill: " (css/text-secondary) ";")}
                {:fx/type applied-value/applied-control
                 :property :value
                 :address [:config :midi :clock-input]
                 :value (item clock-input)
                 :on-change (fn [picked] {:event/type :timing/midi-clock-input :device (:device picked)})
                 :desc (text/cells {:fx/type :combo-box
                                    :id "midi-clock-input"
                                    :pref-width 220
                                    :items (mapv item (distinct (cons nil (cond-> names (some? clock-input) (conj clock-input)))))}
                                   input-cell)}]}))

(defn midi-clock-settings-section
  "The MIDI Clock section of the Settings tab."
  [{:keys [fx/context]}]
  (let [{:keys [switches clock]} (fx/sub-ctx context subs/midi-clock-settings)]
    {:fx/type :v-box
     :id "midi-clock-settings"
     :spacing 10
     :style (str "-fx-background-color: " (css/bg-primary) "; "
                 "-fx-padding: 16; "
                 "-fx-background-radius: 8; "
                 "-fx-border-color: " (css/border) "; "
                 "-fx-border-radius: 8; "
                 "-fx-border-width: 1;")
     :children [{:fx/type :h-box
                 :spacing 8
                 :alignment :center-left
                 :children [{:fx/type :label
                             :text "MIDI Clock"
                             :style (str "-fx-font-size: 16; -fx-font-weight: bold; "
                                         "-fx-text-fill: " (css/text-primary) ";")}
                            {:fx/type :region :h-box/hgrow :always}
                            {:fx/type :label
                             :id "midi-clock-readout"
                             :text (readout-text clock)
                             :style (str "-fx-text-fill: " (if (= :running (:state clock)) (css/green) (css/text-muted)) ";")}]}
                {:fx/type input-row :clock-input (:clock-input switches)}
                {:fx/type switch
                 :id "midi-clock-follow-checkbox"
                 :text "Follow MIDI Clock"
                 :setting :clock-follow?
                 :value (:clock-follow? switches)
                 :tooltip "Set the BPM from a connected input's MIDI Clock. Turns Link sync off; while it is on the BPM field and tap do nothing."}
                {:fx/type switch
                 :id "midi-clock-transport-checkbox"
                 :text "MIDI Clock transport (Start, Continue, Stop)"
                 :setting :clock-transport?
                 :value (:clock-transport? switches)
                 :tooltip "Start and Continue play (Start also lines up the beat) and Stop stops, as a DAW or drum machine sends them."}
                {:fx/type switch
                 :id "midi-mmc-checkbox"
                 :text "MIDI Machine Control (Play, Stop, Pause)"
                 :setting :mmc?
                 :value (:mmc? switches)
                 :tooltip "MMC Play and Deferred Play play, Stop and Pause stop. Locate is ignored."}
                {:fx/type :h-box
                 :spacing 8
                 :alignment :center-left
                 :children [{:fx/type :label
                             :text "MMC device ID:"
                             :style (str "-fx-text-fill: " (css/text-secondary) ";")}
                            {:fx/type commit-field/commit-field
                             :id "midi-mmc-device-id-field"
                             :text (str (:mmc-device-id switches))
                             :pref-width 60
                             :on-commit (fn [typed]
                                          (if (str/blank? typed)
                                            {:event/type :timing/midi-mmc-device-id :value nil}
                                            (when-let [id (commit-field/parse-whole typed)]
                                              {:event/type :timing/midi-mmc-device-id :value id})))}
                            {:fx/type :label
                             :text "0-126; blank: only all-call (127) commands"
                             :style (str "-fx-text-fill: " (css/text-muted) "; -fx-font-size: 10;")}]}]}))
