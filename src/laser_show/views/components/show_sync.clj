(ns laser-show.views.components.show-sync
  "What drives a show, and where its beat 0 sits in its track
   (plans/2026-11-25-rekordbox-cdj-sync@639000ae R5): the Off · TC · CDJ segments
   the Shows table's Sync column and the inspector's Follow row share, and
   the −1 beat · −10 ms · +10 ms · +1 beat nudges the inspector's
   Alignment row and the now-playing bar share."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.views.components.applied-value :as applied-value])
  (:import [javafx.scene.layout Region]))


;; Sync: Off · TC · CDJ

(def syncs
  "The three choices, in the order the segments show them."
  [nil :mtc :djlink])

(defn set-sync-event
  "The event that sets show-id's sync to sync."
  [show-id sync]
  {:event/type :shows/set-sync :show-ids #{show-id} :sync sync})

(defn sync-segments
  "Three toggle buttons, one per sync, the show's own selected. Each shows
   what applies (applied-value): a choice :shows/set-sync refuses (no
   track, no BPM, an overlap) unselects itself, and a click on the one
   already selected is no edit. Props: :show-id :sync, :ids and :texts
   {sync string}, :tooltips {sync string} (optional), :style-class (the
   buttons')."
  [{:keys [show-id sync ids texts tooltips style-class]}]
  {:fx/type :h-box
   :children (mapv (fn [s]
                     {:fx/type applied-value/applied-control
                      :property :selected
                      :address [:show show-id :sync (or s :off)]
                      :value (= s sync)
                      :on-change #(when % (set-sync-event show-id s))
                      :desc (cond-> {:fx/type :toggle-button
                                     :id (get ids s)
                                     :text (get texts s)
                                     :style-class (into ["toggle-button" "tl-toggle" "tl-segment"] style-class)
                                     :focus-traversable false}
                              (get tooltips s) (assoc :tooltip {:fx/type :tooltip :text (get tooltips s)}))})
                   syncs)})


;; Alignment

(defn anchor-text
  "Track time ms as m:ss.mmm: 120 → \"0:00.120\", 61234.5 → \"1:01.235\"."
  [ms]
  (let [total (Math/round (double (or ms 0.0)))
        m (quot total 60000)
        s (quot (mod total 60000) 1000)
        milli (mod total 1000)]
    (format "%d:%02d.%03d" m s milli)))

(defn track-text
  "\"Title — Artist\" of a :show/track, either one alone when the other is
   blank, \"Untitled track\" when both are."
  [{:keys [title artist]}]
  (let [parts (remove str/blank? [title artist])]
    (if (seq parts) (str/join " — " parts) "Untitled track")))

(defn beat-ms
  "One beat in ms at bpm, or nil without one."
  [bpm]
  (when-let [b (cue-timing/tempo bpm)] (/ 60000.0 (double b))))

(defn nudge-event
  "The edit that moves show-id's beat 0 by ms in its track."
  [show-id ms]
  {:event/type :timeline/apply-op :show-id show-id :op {:op :nudge-alignment :ms ms}})

(defn nudge-buttons
  "−1 beat · −10 ms · +10 ms · +1 beat, each one :nudge-alignment step for
   show-id, the beat at its locked bpm (disabled without one). Ids
   <prefix>-beat-back, -ms-back, -ms-fwd, -beat-fwd."
  [{:keys [id-prefix show-id bpm]}]
  (let [beat (beat-ms bpm)
        button (fn [suffix text ms tip]
                 {:fx/type :button
                  :id (str id-prefix "-" suffix)
                  :text text
                  :min-width Region/USE_PREF_SIZE
                  :style-class ["button" "tl-icon-button" "shows-nudge"]
                  :focus-traversable false
                  :disable (nil? ms)
                  :tooltip {:fx/type :tooltip :text tip}
                  :on-action (nudge-event show-id ms)})]
    {:fx/type :h-box
     :alignment :center-left
     :children [(button "beat-back" "−1 beat" (some-> beat -) "Beat 0 one beat earlier in the track")
                (button "ms-back" "−10 ms" -10.0 "Beat 0 10 ms earlier in the track")
                (button "ms-fwd" "+10 ms" 10.0 "Beat 0 10 ms later in the track")
                (button "beat-fwd" "+1 beat" beat "Beat 0 one beat later in the track")]}))
