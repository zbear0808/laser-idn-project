(ns laser-show.views.components.midi-clock-settings
  "Settings' MIDI Clock card: Follow MIDI
   Clock (the BPM follows the incoming clock; it and Link sync exclude each
   other), MIDI Clock transport (Start and Continue play, Stop stops) and
   MMC (Play plays, Stop and Pause stop), all off by default, and what the
   clock reads now (input-subs/midi-clock-settings)."
  (:require [laser-show.views.components.text :as text]
            [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.subs.input :as input-subs]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.settings-card :as settings-card]))

(defn- readout-text
  [{:keys [state bpm]}]
  (cond
    (and (= :running state) bpm) (format "Clock: %.1f BPM" (double bpm))
    (= :running state) "Clock: receiving…"
    :else "No clock"))

(defn- switch
  [{:keys [id text address value on-change tooltip]}]
  {:fx/type applied-value/applied-control
   :property :selected
   :address address
   :value (boolean value)
   :on-change on-change
   :desc {:fx/type :check-box
          :id id
          :text text
          :tooltip {:fx/type :tooltip :text tooltip}}})

(defn- set-switch
  [setting]
  (fn [on?] {:event/type :timing/midi-clock-sync :setting setting :enabled? on?}))

(defn- input-row
  [{:keys [fx/context clock-input]}]
  (let [names (fx/sub-ctx context input-subs/midi-input-names)
        item #(hash-map :name (if % % "Any input") :device %)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [{:fx/type :label
                 :text "Clock and MMC input:"
                 :style-class ["label" "text-secondary"]}
                {:fx/type applied-value/applied-control
                 :property :value
                 :address [:config :midi :clock-input]
                 :value (item clock-input)
                 :on-change (fn [picked] {:event/type :timing/midi-clock-input :device (:device picked)})
                 :desc (text/combo {:fx/type :combo-box
                                    :id "midi-clock-input"
                                    :pref-width 220
                                    :items (mapv item (distinct (cons nil (cond-> names (some? clock-input) (conj clock-input)))))}
                                   :name)}]}))

(defn midi-clock-settings-section
  "The MIDI Clock section of the Settings tab."
  [{:keys [fx/context]}]
  (let [{:keys [follow? switches clock]} (fx/sub-ctx context input-subs/midi-clock-settings)]
    (settings-card/card
     {:id "midi-clock-settings" :spacing 10}
     "MIDI Clock"
     [{:fx/type :label
       :id "midi-clock-readout"
       :text (readout-text clock)
       :style-class ["label" (if (= :running (:state clock)) "text-success" "text-muted")]}]
     [{:fx/type input-row :clock-input (:clock-input switches)}
      {:fx/type switch
       :id "midi-clock-follow-checkbox"
       :text "Follow MIDI Clock"
       :on-change (fn [on?] {:event/type :timing/choose-tempo-source :source :midi-clock :fx/event on?})
       :address [:config :tempo-source]
       :value follow?
       :tooltip "Set the BPM from a connected input's MIDI Clock and keep the beat on it. Joining mid-song, tap the beat first: with no Start heard, the app keeps the beat it has. Turns Link sync off; while it is on the BPM field and tap do nothing."}
      {:fx/type switch
       :id "midi-clock-transport-checkbox"
       :text "MIDI Clock transport (Start, Continue, Stop)"
       :on-change (set-switch :clock-transport?)
       :address [:config :midi :clock-transport?]
       :value (:clock-transport? switches)
       :tooltip "Start and Continue play (Start also lines up the beat) and Stop stops, as a DAW or drum machine sends them."}
      {:fx/type switch
       :id "midi-mmc-checkbox"
       :text "MIDI Machine Control (Play, Stop, Pause)"
       :on-change (set-switch :mmc?)
       :address [:config :midi :mmc?]
       :value (:mmc? switches)
       :tooltip "MMC Play and Deferred Play play, Stop and Pause stop. Locate is ignored."}
      {:fx/type :h-box
       :spacing 8
       :alignment :center-left
       :children [{:fx/type :label
                   :text "MMC device ID:"
                   :style-class ["label" "text-secondary"]}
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
                   :style-class ["label" "hint"]}]}])))
