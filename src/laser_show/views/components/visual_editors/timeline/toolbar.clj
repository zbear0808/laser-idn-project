(ns laser-show.views.components.visual-editors.timeline.toolbar
  "The timeline editor's top bar: toolbar, its controls, and the » menu
   items that stand in for the ones it tucks (laser-show.views.components.tuck-bar)."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.show-time :as show-time]
            [laser-show.subs :as subs]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.dark-controls :as dark-controls]
            [laser-show.views.components.loop-toggle :as loop-toggle]
            [laser-show.views.components.panel-buttons :as panel-buttons]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.text :as text]
            [laser-show.views.components.tuck-bar :as tuck-bar]
            [laser-show.views.components.visual-editors.timeline.loop-range :as loop-range]
            [laser-show.views.components.visual-editors.timeline.recording :as rec-view]
            [laser-show.views.components.visual-editors.timeline.viewport :as viewport])
  (:import [javafx.scene.layout HBox]))

(defn bar-beat-sub
  "beats as the readout writes them: bar.beat.sixteenth, each from 1."
  [beats]
  (let [sixteenths (long (Math/floor (* 4.0 (double (max 0.0 beats)))))
        bar (inc (quot sixteenths 16))
        beat (inc (quot (mod sixteenths 16) 4))
        sub (inc (mod sixteenths 4))]
    (str bar "." beat "." sub)))

(def ^:private bar-snap-options
  [["1 bar" 4.0] ["1/2" 2.0] ["1/4" 1.0] ["1/8" 0.5] ["1/16" 0.25] ["1/32" 0.125] ["1/64" 0.0625]])

(defn- snap-options
  [{:keys [mode bpm fps]}]
  (if (= mode :time)
    (mapv (fn [[label secs]] [label (tc/seconds->beats secs bpm)])
          [["1 frame" (/ 1.0 (double fps))] ["1/4 s" 0.25] ["1 s" 1.0] ["5 s" 5.0]])
    bar-snap-options))

(defn- snap-item
  [options value]
  (when (number? value)
    (or (some (fn [[_ v :as item]] (when (quantize/same-beats? v value) item)) options)
        [(format "%.3g" (double value)) (double value)])))

(defn- readout-texts
  [cue pos global-bpm]
  (let [{:keys [seconds approx?]} (tc/show-seconds cue pos global-bpm)]
    [(bar-beat-sub pos)
     (str (when approx? "≈") (tc/format-tc (tc/seconds->tc seconds (tc/cue-fps cue))))]))

(defn count-in-text
  "The readout's count-in \"-bar.beat\" while the tick counts in recording session
   session-id on show-id's play key; else nil."
  [snapshot show-id session-id count-in-at]
  (let [{:keys [session key global-beats] :as rec} (:recording snapshot)
        at (:count-in-at rec)]
    (when (and (some? session-id) (= session-id session) (= key (shows/play-key show-id))
               (recording/counting-in? snapshot session-id count-in-at) (number? at) (number? global-beats))
      (recording/count-in-label (- (double at) (double global-beats))))))

(defn- redraw-readout!
  [^HBox box snapshot {:keys [show-id cue cursor-beat global-bpm session-id count-in-at]}]
  (let [pos (or (show-time/cue-beats snapshot (shows/play-key show-id)) cursor-beat)
        [bbs timecode] (readout-texts cue pos global-bpm)
        bbs (or (count-in-text snapshot show-id session-id count-in-at) bbs)
        children (.getChildren box)
        bbs-label (.get children 0)
        tc-label (.get children 1)]
    (clock-view/set-text! bbs-label bbs)
    (clock-view/set-text! tc-label timecode)))

(defn- readout
  [{:keys [fx/context show-id cue cursor-beat global-bpm]}]
  (let [[bbs timecode] (readout-texts cue cursor-beat global-bpm)
        approx? (nil? (cue-timing/tempo (:timeline/tempo-bpm cue)))
        {:keys [session-id count-in-at]} (fx/sub-ctx context timeline-subs/recording-status)]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-readout!
     :desc {:fx/type :h-box
            :alignment :center-left
            :spacing 6
            :user-data {:show-id show-id :cue cue :cursor-beat cursor-beat :global-bpm global-bpm
                        :session-id session-id :count-in-at count-in-at}
            :children [{:fx/type :label
                        :id "timeline-readout"
                        :style-class "tl-readout"
                        :text bbs}
                       {:fx/type :label
                        :id "timeline-readout-tc"
                        :style-class (cond-> ["tl-readout" "tl-readout-tc"] approx? (conj "tl-readout-approx"))
                        :text timecode}]}}))

(defn- toolbar-icon [icon]
  {:fx/type fa/icon :name icon :size 12 :min-width :use-pref-size})

(defn- icon-button [{:keys [id icon tooltip on-action disable]}]
  (cond-> {:fx/type :button
           :style-class ["button" "quiet"]
           :focus-traversable false
           :min-width :use-pref-size
           :graphic (toolbar-icon icon)
           :tooltip {:fx/type :tooltip :text tooltip}
           :on-action on-action}
    id (assoc :id id)
    disable (assoc :disable true)))

(defn- toggle [{:keys [id icon tooltip selected on-action disable]}]
  {:fx/type :toggle-button
   :id id
   :style-class ["toggle-button" "quiet"]
   :focus-traversable false
   :selected (boolean selected)
   :graphic (toolbar-icon icon)
   :tooltip {:fx/type :tooltip :text (if disable tooltip (str tooltip (if selected " (on)" " (off)")))}
   :disable (boolean disable)
   :on-action on-action})

(defn- separator [] {:fx/type :region :style-class "tl-toolbar-sep"})

(defn- toolbar-group
  [id & children]
  {:fx/type :h-box
   :id id
   :style-class "tl-toolbar-group"
   :min-width :use-pref-size
   :children (filterv some? children)})

(defn- mtc-chip
  [{:keys [fx/context]}]
  (let [{:keys [state text tooltip]} (fx/sub-ctx context timeline-subs/timecode-chip)]
    {:fx/type :label
     :id "timeline-mtc-chip"
     :style-class ["label" "chip" "mono" (name state)]
     :text text
     :tooltip {:fx/type :tooltip :text tooltip}}))

(def ^:private record-quantization-choices
  (into [{:label "Off" :beats nil}]
        (remove #(#{"1 bar" "1/2"} (:label %)))
        quantize/grid-choices))

(defn- record-quantization-menu
  [prefix record]
  {:fx/type :menu
   :id (str prefix "record-quantization")
   :text "Record Quantization"
   :items (mapv (fn [{:keys [label beats]}]
                  {:fx/type :radio-menu-item
                   :id (str prefix "record-quantization-" (if beats (str/replace label "/" "-") "off"))
                   :text label
                   :toggle-group {:fx/type fx/ext-get-ref :ref ::record-group}
                   :selected (if beats
                               (quantize/same-beats? record beats)
                               (nil? record))
                   :on-action {:event/type :timeline/set-quantize :record beats}})
                record-quantization-choices)})

(defn- quantize-items
  [prefix show-id selection-count record]
  [{:fx/type :menu-item
    :id (str prefix "quantize")
    :text (str "Quantize (" (shortcuts/shortcut-text :u) ")")
    :disable (zero? selection-count)
    :on-action {:event/type :timeline/quantize-selection :show-id show-id}}
   {:fx/type :menu-item
    :id (str prefix "quantize-settings")
    :text (str "Quantize Settings… (" (shortcuts/shortcut-text-with :u {:shift? true}) ")")
    :on-action {:event/type :timeline/open-quantize-settings}}
   {:fx/type :separator-menu-item}
   (record-quantization-menu prefix record)])

(defn- quantize-menu
  [show-id selection-count record]
  {:fx/type fx/ext-let-refs
   :refs {::record-group {:fx/type :toggle-group}}
   :desc {:fx/type :menu-button
          :id "timeline-quantize-menu"
          :style-class ["menu-button" "quiet"]
          :focus-traversable false
          :graphic (toolbar-icon :grip-lines-vertical)
          :tooltip {:fx/type :tooltip :text "Quantize"}
          :items (quantize-items "timeline-" show-id selection-count record)}})

(defn- check-item
  [id text selected on-action]
  {:fx/type :check-menu-item :id id :text text :selected (boolean selected) :on-action on-action})

(defn- radio-items
  [prefix group choices selected? on-action]
  (mapv (fn [[label v]]
          {:fx/type :radio-menu-item
           :id (str prefix (str/replace label #"[^A-Za-z0-9]+" "-"))
           :text label
           :toggle-group {:fx/type fx/ext-get-ref :ref group}
           :selected (boolean (selected? v))
           :on-action (on-action v)})
        choices))

(defn- unit-id [unit] (str "timeline-toolbar-" (name unit)))

(defn- bar-children
  [units]
  (mapv (fn [{:keys [unit children give-first?] :as u}]
          (cond
            (= :separator u) (separator)
            (= :spacer u) {:fx/type :region :h-box/hgrow :always}
            (= :title unit) {:fx/type :h-box
                             :id (unit-id unit)
                             :style-class ["tl-toolbar-group" "tl-toolbar-title"]
                             :children children}
            give-first? (dissoc (apply toolbar-group (unit-id unit) children) :min-width)
            :else (apply toolbar-group (unit-id unit) children)))
        units))

(defn- tucked-with
  [unit item]
  (if (= applied-value/applied-control (:fx/type item))
    (update item :desc #(tucked-with unit %))
    (assoc item :user-data {:tucks (unit-id unit)})))

(defn- overflow-items
  [units]
  (into []
        (mapcat (fn [u]
                  (if (= :separator u)
                    [{:fx/type :separator-menu-item}]
                    (map #(tucked-with (:unit u) %) (:items u)))))
        (remove #(= :spacer %) units)))

(defn- tuck-config
  [units]
  {:tuck-order (mapv (comp unit-id :unit) (sort-by :tuck (filter :tuck units)))
   :give-first (mapv (comp unit-id :unit) (filter :give-first? units))
   :overflow-id "timeline-overflow"
   :separator-class "tl-toolbar-sep"})

(defn- overflow-button
  [units]
  {:fx/type fx/ext-let-refs
   :refs {::ruler-group {:fx/type :toggle-group}
          ::snap-group {:fx/type :toggle-group}
          ::record-group {:fx/type :toggle-group}}
   :desc {:fx/type :menu-button
          :id "timeline-overflow"
          :text "»"
          :style-class ["menu-button" "quiet" "tl-overflow-button"]
          :focus-traversable false
          :min-width :use-pref-size
          :tooltip {:fx/type :tooltip :text "The controls that don't fit"}
          :items (overflow-items units)}})

(defn- chase-tooltip
  [context cue]
  (if (playback/chases-djlink? cue)
    "Follows the CDJs"
    (fx/sub-ctx context timeline-subs/timecode-tip)))

(defn- toolbar-units
  [{:keys [fx/context show-id title viewport zoom snap loop-enabled? follow? draw-mode?
           automation-mode? cursor-beat swap-state cue global-bpm transport ruler-opts
           selection-count record-quantize]}]
  (let [log2 #(/ (Math/log (double %)) (Math/log 2.0))
        options (snap-options ruler-opts)
        locked (cue-timing/tempo (:timeline/tempo-bpm cue))
        bpm-text (format "%.1f BPM" (double (playback/cue-bpm cue global-bpm)))
        playing? (= :playing transport)
        chasing? (playback/chases? cue)
        blackout? (fx/sub-ctx context subs/blackout-on?)
        chase-tip (when chasing? (chase-tooltip context cue))
        time-ruler? (= :time (:mode ruler-opts))
        tempo-lock (fn [desc]
                     {:fx/type applied-value/applied-control
                      :property :selected
                      :address [:show show-id :tempo-lock]
                      :value (some? locked)
                      :on-change (fn [on?] {:event/type :timeline/apply-op :show-id show-id
                                            :op {:op :set-tempo :bpm (when on? global-bpm)}})
                      :desc desc})
        ruler-mode (fn [mode] {:event/type :timeline/set-ruler-mode :mode mode})
        add-track {:event/type :timeline/add-track :show-id show-id}
        add-folder {:event/type :timeline/add-folder :show-id show-id}
        import-midi {:event/type :timeline/import-midi :show-id show-id}
        snap-toggle {:event/type :timeline/set-snap :toggle? true}
        loop-event {:event/type :timeline/toggle-loop :show-id show-id}
        loop-beats (:range (fx/sub-ctx context timeline-subs/loop-state show-id))
        follow-toggle (fn [_] (swap-state update :follow? not))
        draw-toggle {:event/type :timeline/toggle-draw-mode :show-id show-id}
        auto-mode-toggle {:event/type :timeline/toggle-automation-mode :show-id show-id}
        zoom-out (fn [_] (viewport/zoom-by! viewport (/ 1.0 1.25)))
        zoom-in (fn [_] (viewport/zoom-by! viewport 1.25))
        zoom-fit (fn [_] (viewport/fit! viewport))]
    (filterv some?
             [(when title {:unit :title :children [title]})
              (when title :separator)
              {:unit :transport
               :children [(icon-button {:id "timeline-to-start" :icon :backward-step
                                        :tooltip (if chasing? chase-tip "Back to start")
                                        :disable chasing?
                                        :on-action {:event/type :timeline/seek :show-id show-id :beat 0.0}})
                          (icon-button {:id "timeline-play" :icon (if playing? :pause :play)
                                        :tooltip (cond (and chasing? blackout?) "Play what BLACKOUT holds (Space)"
                                                       chasing? chase-tip
                                                       playing? "Pause (Space)"
                                                       :else "Play from the cursor (Space)")
                                        :disable (and chasing? (not blackout?))
                                        :on-action {:event/type :timeline/toggle-play :show-id show-id}})
                          (icon-button {:id "timeline-stop" :icon :stop :tooltip (if chasing? chase-tip "Stop")
                                        :disable (or chasing? (= :stopped transport))
                                        :on-action {:event/type :timeline/stop :show-id show-id}})
                          {:fx/type rec-view/record-controls :show-id show-id}]}
              {:unit :dark
               :children [{:fx/type dark-controls/dark-controls :id-prefix "timeline-"}]}
              {:unit :position :tuck 10
               :children [{:fx/type readout :show-id show-id :cue cue :cursor-beat cursor-beat :global-bpm global-bpm}
                          (when (playback/chases-mtc? cue) {:fx/type mtc-chip})]}
              :separator
              {:unit :tempo :tuck 3
               :children [{:fx/type :label
                           :id "timeline-tempo"
                           :style-class (cond-> ["tl-readout" "tl-tempo"] (not locked) (conj "tl-readout-approx"))
                           :text bpm-text}
                          (tempo-lock
                           {:fx/type :toggle-button
                            :id "timeline-tempo-lock"
                            :style-class ["toggle-button" "quiet"]
                            :focus-traversable false
                            :graphic (toolbar-icon (if locked :lock :lock-open))
                            :tooltip {:fx/type :tooltip
                                      :text (if locked
                                              "Tempo locked: tap tempo and Link don't change this timeline. Click to follow the global BPM."
                                              "Follows the global BPM. Click to lock this timeline at the current tempo.")}})]
               :items [(tempo-lock {:fx/type :check-menu-item
                                    :id "timeline-overflow-tempo-lock"
                                    :text (str "Lock tempo (" bpm-text ")")})]}
              {:unit :ruler :tuck 2
               :children [{:fx/type :toggle-button
                           :id "timeline-ruler-bars"
                           :text "Bars"
                           :style-class ["toggle-button" "quiet" "compact"]
                           :focus-traversable false
                           :selected (not time-ruler?)
                           :on-action (ruler-mode :bars)}
                          {:fx/type :toggle-button
                           :id "timeline-ruler-time"
                           :text "Time"
                           :style-class ["toggle-button" "quiet" "compact"]
                           :focus-traversable false
                           :selected time-ruler?
                           :on-action (ruler-mode :time)}]
               :items [{:fx/type :menu
                        :id "timeline-overflow-ruler"
                        :text "Ruler"
                        :items (radio-items "timeline-overflow-ruler-" ::ruler-group [["Bars" :bars] ["Time" :time]]
                                            #(= % (if time-ruler? :time :bars)) ruler-mode)}]}
              :spacer
              :separator
              {:unit :add-track :tuck 9
               :children [{:fx/type :button
                           :id "timeline-add-track"
                           :text "+ Track"
                           :style-class ["button" "quiet"]
                           :focus-traversable false
                           :on-action add-track}]
               :items [{:fx/type :menu-item :id "timeline-overflow-add-track" :text "Add track" :on-action add-track}]}
              {:unit :add-folder :tuck 6
               :children [{:fx/type :menu-button
                           :id "timeline-add-menu"
                           :style-class ["menu-button" "quiet"]
                           :focus-traversable false
                           :graphic (toolbar-icon :folder-plus)
                           :tooltip {:fx/type :tooltip :text "Add a folder or import MIDI notes"}
                           :items [{:fx/type :menu-item
                                    :id "timeline-add-folder"
                                    :text "Folder"
                                    :on-action add-folder}
                                   {:fx/type :menu-item
                                    :id "timeline-import-midi"
                                    :text "Import MIDI Notes…"
                                    :on-action import-midi}]}]
               :items [{:fx/type :menu-item :id "timeline-overflow-add-folder" :text "Add folder" :on-action add-folder}
                       {:fx/type :menu-item :id "timeline-overflow-import-midi" :text "Import MIDI notes…" :on-action import-midi}]}
              :separator
              {:unit :snap :tuck 5
               :children [(toggle {:id "timeline-snap-toggle" :icon :magnet :tooltip "Snap to grid"
                                   :selected (:enabled? snap)
                                   :on-action snap-toggle})
                          (text/combo {:fx/type :combo-box
                                       :id "timeline-snap-value"
                                       :style-class ["combo-box" "tl-snap-combo"]
                                       :focus-traversable false
                                       :items options
                                       :value (snap-item options (:value snap))
                                       :on-value-changed {:event/type :timeline/set-snap}}
                                      first)]
               :items [{:fx/type :menu
                        :id "timeline-overflow-snap"
                        :text "Snap"
                        :items (into [(check-item "timeline-overflow-snap-toggle" "Snap to grid" (:enabled? snap)
                                                  snap-toggle)
                                      {:fx/type :separator-menu-item}]
                                     (radio-items "timeline-overflow-snap-" ::snap-group options
                                                  #(quantize/same-beats? % (:value snap))
                                                  (fn [v] {:event/type :timeline/set-snap :value v})))}]}
              {:unit :quantize :tuck 4
               :children [(quantize-menu show-id selection-count record-quantize)]
               :items [{:fx/type :menu
                        :id "timeline-overflow-quantize-menu"
                        :text "Quantize"
                        :items (quantize-items "timeline-overflow-" show-id selection-count record-quantize)}]}
              {:unit :loop :tuck 8
               :children [{:fx/type loop-toggle/loop-toggle :id "timeline-loop-toggle" :show-id show-id :blocked nil}]
               :items [(assoc (check-item "timeline-overflow-loop" "Loop" loop-enabled? loop-event)
                              :disable (nil? loop-beats))
                       {:fx/type :custom-menu-item
                        :id "timeline-overflow-loop-range"
                        :hide-on-click false
                        :content {:fx/type :h-box
                                  :spacing 8
                                  :alignment :center-left
                                  :children [{:fx/type :label :text "Loop bars"}
                                             {:fx/type loop-range/loop-range-field
                                              :id "timeline-overflow-loop-range-field"
                                              :show-id show-id}]}}]}
              {:unit :follow :tuck 7
               :children [(toggle {:id "timeline-follow-toggle" :icon :angles-right :tooltip "Follow playhead"
                                   :selected follow?
                                   :on-action follow-toggle})]
               :items [(check-item "timeline-overflow-follow" "Follow playhead" follow? follow-toggle)]}
              {:unit :automation :tuck 3.5
               :children [(toggle {:id "timeline-automation-mode" :icon :wave-square :tooltip "Automation Mode (A)"
                                   :selected automation-mode?
                                   :on-action auto-mode-toggle})
                          (toggle {:id "timeline-draw-mode" :icon :pencil :tooltip "Draw automation (B)"
                                   :selected draw-mode?
                                   :on-action draw-toggle})]
               :items [(check-item "timeline-overflow-automation-mode" "Automation Mode (A)" automation-mode? auto-mode-toggle)
                       (check-item "timeline-overflow-draw-mode" "Draw automation (B)" draw-mode? draw-toggle)]}
              :separator
              {:unit :zoom :tuck 1 :give-first? true
               :children [(icon-button {:id "timeline-zoom-out" :icon :minus :tooltip "Zoom out" :on-action zoom-out})
                          {:fx/type :slider
                           :id "timeline-zoom-slider"
                           :style-class ["slider" "tl-zoom-slider"]
                           :focus-traversable false
                           :min (log2 (:min layout/zoom-bounds))
                           :max (log2 (:max layout/zoom-bounds))
                           :value (log2 zoom)
                           :on-value-changed (fn [v]
                                               (let [z (Math/pow 2.0 (double v))]
                                                 (when (> (Math/abs (- z (double zoom))) 1e-6)
                                                   (viewport/zoom-to! viewport z))))}
                          (icon-button {:id "timeline-zoom-in" :icon :plus :tooltip "Zoom in" :on-action zoom-in})
                          (icon-button {:id "timeline-zoom-fit" :icon :arrows-left-right :tooltip "Fit the whole timeline"
                                        :on-action zoom-fit})]
               :items [{:fx/type :menu-item :id "timeline-overflow-zoom-out" :text "Zoom out" :on-action zoom-out}
                       {:fx/type :menu-item :id "timeline-overflow-zoom-in" :text "Zoom in" :on-action zoom-in}
                       {:fx/type :menu-item :id "timeline-overflow-zoom-fit" :text "Fit the whole timeline"
                        :on-action zoom-fit}]}
              :separator
              {:unit :panels
               :children (panel-buttons/buttons :timeline-cue-editor :timeline-cue-editor "timeline-panel-toggle-")}])))

(defn toolbar
  "The editor's top bar (a tuck-bar); each unit of toolbar-units names its children, its
   :tuck order (lowest first; none never tucks) and its » menu items."
  [props]
  (let [units (toolbar-units props)]
    {:fx/type tuck-bar/tuck-bar
     :id "timeline-toolbar"
     :style-class ["tl-toolbar" "tl-toolbar-tucking"]
     :user-data (tuck-config units)
     :children (conj (bar-children units) (overflow-button units))}))
