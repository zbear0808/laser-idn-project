(ns laser-show.views.components.timecode-settings
  "Settings' Timecode card (protocols plan P2): where a show that follows
   timecode takes it from (MIDI timecode, SMPTE LTC from an audio input,
   Art-Net once its node exists), the MIDI input MTC is taken from, the
   LTC input, channel and signal, the offset and freewheel, and what the
   timecode reads now. It shows [:config :timecode], [:backend :input :ltc]
   and [:backend :timecode] (subs/timecode-config, ltc-devices,
   timecode-status)."
  (:require [laser-show.views.components.text :as text]
            [cljfx.api :as fx]
            [laser-show.css.core :as css]
            [laser-show.input.status :as input-status]
            [laser-show.subs :as subs]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]))

(def ^:private source-names
  {:mtc "MIDI timecode (MTC)" :ltc "SMPTE LTC (audio input)" :artnet "Art-Net timecode"})

(def ^:private level-names
  {:none "No signal" :low "Signal low" :ok "Signal OK" :clip "Signal too loud" :lost "Input lost: press Refresh"})

(def ^:private state-names
  {:running "Running" :freewheel "Freewheeling" :stopped "Stopped"})

(defn- item-cell [item] {:text (str (:name item))})

(defn- combo
  [{:keys [id address value items on-change]}]
  {:fx/type applied-value/applied-control
   :property :value
   :address address
   :value value
   :on-change on-change
   :desc (text/cells {:fx/type :combo-box
                      :id id
                      :pref-width 240
                      :items items}
                     item-cell)})

(defn- row
  [label & children]
  {:fx/type :h-box
   :spacing 8
   :alignment :center-left
   :children (into [{:fx/type :label
                     :text label
                     :min-width 110
                     :style (str "-fx-text-fill: " (css/text-secondary) ";")}]
                   (remove nil?)
                   children)})

(defn- hint [text]
  {:fx/type :label
   :text text
   :style (str "-fx-text-fill: " (css/text-muted) "; -fx-font-size: 10;")})

(defn- source-item [source] {:name (source-names source) :source source})

(defn- source-row
  [{:keys [source]}]
  (row "Source:"
       {:fx/type combo
        :id "timecode-source"
        :address [:config :timecode :source]
        :value (source-item source)
        :items (mapv source-item (cond-> [:mtc :ltc] (= :artnet source) (conj :artnet)))
        :on-change (fn [item] {:event/type :timecode/set-source :source (:source item)})}))

(defn- mtc-input-row
  [{:keys [fx/context mtc-input]}]
  (let [names (fx/sub-ctx context subs/midi-input-names)
        item #(hash-map :name (if % % "Any input") :device %)]
    (row "MTC input:"
         {:fx/type combo
          :id "timecode-mtc-input"
          :address [:config :timecode :mtc-input]
          :value (item mtc-input)
          :items (mapv item (distinct (cons nil (cond-> names (some? mtc-input) (conj mtc-input)))))
          :on-change (fn [item] {:event/type :timecode/set-mtc-input :device (:device item)})})))

(defn- ltc-rows
  [{:keys [fx/context ltc]}]
  (let [{:keys [devices open error]} (fx/sub-ctx context subs/ltc-devices)
        {:keys [level]} (fx/sub-ctx context subs/timecode-status)
        {:keys [device channel]} ltc
        listed (set (map :name devices))
        device-item #(hash-map :name (cond (nil? %) "None" (contains? listed %) % :else (str % " (not found)")) :device %)
        listed-channels (some #(when (= device (:name %)) (:channels %)) devices)
        shown (if listed-channels (max (long listed-channels) (inc (long channel))) (inc (long channel)))
        channel-item #(hash-map :name (str "Channel " (inc (long %))) :channel %)]
    {:fx/type :v-box
     :spacing 8
     :children
     (filterv some?
              [(row "LTC input:"
                    {:fx/type combo
                     :id "timecode-ltc-device"
                     :address [:config :timecode :ltc :device]
                     :value (device-item device)
                     :items (mapv device-item (distinct (concat [nil] (map :name devices) (when device [device]))))
                     :on-change (fn [item] {:event/type :timecode/set-ltc-device :device (:device item)})}
                    {:fx/type :button
                     :id "timecode-ltc-refresh"
                     :text "Refresh"
                     :on-action {:event/type :timecode/refresh-ltc}})
               (row "Channel:"
                    {:fx/type combo
                     :id "timecode-ltc-channel"
                     :address [:config :timecode :ltc :channel]
                     :value (channel-item channel)
                     :items (mapv channel-item (range shown))
                     :on-change (fn [item] {:event/type :timecode/set-ltc-channel :channel (:channel item)})}
                    {:fx/type :label
                     :id "timecode-ltc-level"
                     :text (if open (level-names level (level-names :none)) "Not open")
                     :style (str "-fx-text-fill: " (case level :ok (css/green) (:clip :lost) (css/red) :low (css/orange) (css/text-muted)) ";")})
               (when error
                 {:fx/type :label
                  :id "timecode-ltc-error"
                  :text error
                  :wrap-text true
                  :style (str "-fx-text-fill: " (css/red) "; -fx-font-size: 11;")})])}))

(defn- number-row
  [{:keys [label id value event unit]}]
  (row label
       {:fx/type commit-field/commit-field
        :id id
        :text (str value)
        :pref-width 70
        :on-commit (fn [typed]
                     (when-let [v (commit-field/parse-whole typed)]
                       {:event/type event :value v}))}
       (hint unit)))

(defn- range-text [{:keys [lo hi]}] (str lo " to " hi))

(defn- readout-text
  [{:keys [source state text fps]}]
  (str (source-names source) ": " (state-names state "Stopped")
       (when text (str " · " text))
       (when (and fps (not= :stopped state)) (str " · " fps " fps"))))

(defn timecode-settings-section
  "The Timecode section of the Settings tab."
  [{:keys [fx/context]}]
  (let [{:keys [source offset-ms freewheel-ms ltc mtc-input] :as config} (fx/sub-ctx context subs/timecode-config)
        status (fx/sub-ctx context subs/timecode-status)]
    {:fx/type :v-box
     :id "timecode-settings"
     :spacing 10
     :style (str "-fx-background-color: " (css/bg-primary) "; "
                 "-fx-padding: 16; "
                 "-fx-background-radius: 8; "
                 "-fx-border-color: " (css/border) "; "
                 "-fx-border-radius: 8; "
                 "-fx-border-width: 1;")
     :children
     (filterv some?
              [{:fx/type :label
                :text "Timecode"
                :style (str "-fx-font-size: 16; -fx-font-weight: bold; "
                            "-fx-text-fill: " (css/text-primary) ";")}
               (hint "The timecode a show set to Sync: TC follows.")
               {:fx/type source-row :source (:source config)}
               (case source
                 :mtc {:fx/type mtc-input-row :mtc-input mtc-input}
                 :ltc {:fx/type ltc-rows :ltc ltc}
                 nil)
               {:fx/type number-row
                :label "Offset:"
                :id "timecode-offset-field"
                :value offset-ms
                :event :timecode/set-offset
                :unit (str "ms (positive: the show runs earlier; " (range-text input-status/timecode-offset-range) ")")}
               {:fx/type number-row
                :label "Freewheel:"
                :id "timecode-freewheel-field"
                :value freewheel-ms
                :event :timecode/set-freewheel
                :unit (str "ms a lost signal is carried on for before the show goes dark ("
                           (range-text input-status/timecode-freewheel-range) ")")}
               {:fx/type :label
                :id "timecode-readout"
                :text (readout-text status)
                :style (str "-fx-text-fill: " (if (= :stopped (:state status)) (css/text-muted) (css/green)) ";")}])}))
