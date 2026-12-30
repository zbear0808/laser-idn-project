(ns laser-show.views.components.now-playing
  "The Shows tab's now-playing bar: transport, title, times, seek bar, show timecode,
   HELD and ✎. While timecode or the CDJs drive the show, a chip stands in for ⏯ and the
   transport is off. Times and the seek thumb are drawn from the show clock's newest
   tick (redraw-now-playing!), never app state; a pressed seek bar seeks once, on
   release."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.subs.shows :as show-subs]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.components.show-sync :as show-sync]
            [laser-show.views.components.text :as text])
  (:import [javafx.application Platform]
           [javafx.event EventHandler]
           [javafx.scene.control Slider]
           [javafx.scene.input MouseButton MouseEvent]
           [javafx.scene.layout HBox Region]))

(defn clock-texts
  "The bar's elapsed and remaining time (\"loop\" for a looping show) at pos beats and
   bpm, and its timecode from tc-start at fps (≈ unless the tempo is locked); a tc-start
   that is no number counts from 0."
  [pos {:keys [length bpm approx? tc-start fps loop?]}]
  (let [elapsed-s (tc/beats->seconds pos bpm)]
    [(tc/format-clock elapsed-s)
     (if loop?
       "loop"
       (str "-" (tc/format-clock (tc/beats->seconds (max 0.0 (- (double length) pos)) bpm))))
     (str (when approx? "≈")
          (tc/format-tc (tc/seconds->tc (+ (double (or tc-start 0.0)) elapsed-s) fps)))]))

(defn- redraw-now-playing!
  [^HBox box snapshot np]
  (let [pos (double (or (show-time/cue-beats snapshot (shows/play-key (:show-id np))) 0.0))
        [elapsed remaining timecode] (clock-texts pos np)
        children (.getChildren box)
        ^Slider slider (.get children 1)]
    (clock-view/set-text! (.get children 0) elapsed)
    (clock-view/set-text! (.get children 2) remaining)
    (clock-view/set-text! (.get children 3) timecode)
    (when (and (nil? (gesture/capture slider)) (not= pos (.getValue slider)))
      (.setValue slider pos))))

(defn- primary? [^MouseEvent e] (= MouseButton/PRIMARY (.getButton e)))

(defn- seek-press!
  [^Slider slider e]
  (when (primary? e)
    (when-let [show-id (:show-id (.getUserData slider))]
      (gesture/capture! slider {:show-id show-id}
                        (fn [{:keys [address]} reason]
                          (when (= :release reason)
                            (events/dispatch! {:event/type :shows/seek
                                               :show-id (:show-id address)
                                               :beat (.getValue slider)})))))))

(defn- seek-release!
  [^Slider slider e]
  (when (primary? e)
    (when-let [{:keys [gesture-id]} (gesture/capture slider)]
      (Platform/runLater #(gesture/finish! slider gesture-id :release)))))

(defn- install-seek! [^Slider slider]
  (.addEventFilter slider MouseEvent/MOUSE_PRESSED (reify EventHandler (handle [_ e] (seek-press! slider e))))
  (.addEventFilter slider MouseEvent/MOUSE_RELEASED (reify EventHandler (handle [_ e] (seek-release! slider e)))))

(defn- seek-slider
  [{:keys [show-id length disable]}]
  (gesture/wrap-owner {:fx/type :slider
                       :id "now-playing-seek"
                       :min 0.0
                       :max (double (or length 0.0))
                       :disable (boolean disable)
                       :focus-traversable false
                       :max-width Double/MAX_VALUE
                       :user-data {:show-id show-id}}
                      {:on-created install-seek!}))

(defn- clock-box
  [{:keys [show-id length tc?] :as np}]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'redraw-now-playing!
   :h-box/hgrow :always
   :desc {:fx/type :h-box
          :alignment :center-left
          :spacing 6
          :max-width Double/MAX_VALUE
          :user-data (select-keys np [:show-id :length :bpm :approx? :tc-start :fps :loop?])
          :children [{:fx/type :label :id "now-playing-elapsed" :style-class "tl-readout"}
                     (assoc (seek-slider {:show-id show-id :length length :disable tc?})
                            :h-box/hgrow :always)
                     {:fx/type :label :id "now-playing-remaining" :style-class "tl-readout"}
                     {:fx/type :label :id "now-playing-tc" :style-class ["tl-readout" "tl-readout-tc"]}]}})

(defn- icon-button [{:keys [id icon tooltip on-action disable visible]
                     :or {visible true}}]
  {:fx/type :button
   :id id
   :style-class ["button" "quiet"]
   :focus-traversable false
   :graphic {:fx/type fa/icon :name icon :size 12}
   :tooltip {:fx/type :tooltip :text tooltip}
   :disable (boolean disable)
   :visible (boolean visible)
   :managed (boolean visible)
   :on-action on-action})

(defn- loop-toggle
  [{:keys [show-id loop? loopable?]} chase-tip]
  {:fx/type :toggle-button
   :id "now-playing-loop"
   :style-class ["toggle-button" "quiet"]
   :focus-traversable false
   :graphic {:fx/type fa/icon :name :repeat :size 12}
   :selected (boolean loop?)
   :disable (boolean (or chase-tip (not loopable?)))
   :tooltip {:fx/type :tooltip :text (cond chase-tip chase-tip
                                           (not loopable?) "Nothing to loop yet"
                                           loop? "Loop (on)"
                                           :else "Loop (off)")}
   :on-action {:event/type :timeline/toggle-loop :show-id show-id}})

(defn now-playing-bar
  "The bar (show-subs/now-playing), \"Nothing playing\" with nothing to show, when ⏯ plays
   the first selected show; a TC or CDJ n chip and the nudges while a chase drives it."
  [{:keys [fx/context]}]
  (let [{:keys [show-id title artist source state held? deck approx? bpm] :as np} (fx/sub-ctx context show-subs/now-playing)
        tc? (= :timecode source)
        cdj? (= :djlink source)
        chased? (or tc? cdj?)
        tc-tip "Timecode drives this show"
        cdj-tip "Follows the CDJs"
        chase-tip (if cdj? cdj-tip tc-tip)
        estop? (fx/sub-ctx context subs/estop-on?)
        playing? (and (= :playing state) (not held?))]
    {:fx/type :h-box
     :id "now-playing"
     :style-class "tl-toolbar"
     :alignment :center-left
     :spacing 6
     :children
     (into [(icon-button {:id "now-playing-to-start" :icon :backward-step
                          :tooltip (if chased? chase-tip "Back to start")
                          :disable (or chased? (nil? np) (= :stopped state))
                          :on-action {:event/type :shows/seek :show-id show-id :beat 0.0}})
            (icon-button {:id "now-playing-toggle" :icon (if playing? :pause :play)
                          :tooltip (if playing? "Pause" "Play")
                          :visible (not chased?)
                          :on-action {:event/type :shows/toggle-play}})
            {:fx/type :label
             :id "now-playing-tc-chip"
             :style-class ["label" "chip" "mono" "running"]
             :text "TC"
             :tooltip {:fx/type :tooltip :text tc-tip}
             :visible tc?
             :managed tc?}
            {:fx/type :label
             :id "now-playing-cdj-chip"
             :min-width Region/USE_PREF_SIZE
             :style-class ["label" "chip" "mono" "running"]
             :text (if deck (str "CDJ " deck) "CDJ")
             :tooltip {:fx/type :tooltip
                       :text (if deck (str cdj-tip ": CDJ " deck " plays this show's track") cdj-tip)}
             :visible cdj?
             :managed cdj?}
            (icon-button {:id "now-playing-stop" :icon :stop
                          :tooltip (if chased? chase-tip "Stop")
                          :disable (or chased? (nil? np) (= :stopped state))
                          :on-action {:event/type :shows/stop}})
            (icon-button {:id "now-playing-next" :icon :forward-step
                          :tooltip (if chased? chase-tip "Next show")
                          :disable chased?
                          :on-action {:event/type :shows/next}})
            (loop-toggle np (when chased? chase-tip))]
           (if (nil? np)
             [{:fx/type :label
               :id "now-playing-empty"
               :style-class "text-muted"
               :text "Nothing playing"}]
             [{:fx/type :label
               :id "now-playing-title"
               :style-class "label-primary"
               :min-width 0
               :text title}
              (text/optional-label artist {:id "now-playing-artist"
                                           :style-class "text-muted"
                                           :min-width 0})
              (clock-box (assoc np :tc? chased?))
              (assoc (show-sync/nudge-buttons {:id-prefix "now-playing-nudge" :show-id show-id
                                               :bpm (when-not approx? bpm)})
                     :id "now-playing-nudges"
                     :visible cdj?
                     :managed cdj?)
              {:fx/type :label
               :id "now-playing-held"
               :style-class ["label" "chip" "warning"]
               :text "HELD"
               :tooltip {:fx/type :tooltip
                         :text (if estop?
                                 "E-STOP holds it, and lets it go when E-STOP clears."
                                 "Stopped: Space resumes it.")}
               :visible (boolean held?)
               :managed (boolean held?)}
              (icon-button {:id "now-playing-edit" :icon :pen
                            :tooltip "Open in Editor"
                            :on-action {:event/type :shows/open-editor :show-id show-id}})]))}))
