(ns laser-show.views.tabs.projectors
  "The Projectors tab, for every output driver: the rig strip (cards in rig order,
   dragged into hanging order), the selected card's inspector (its settings, test
   pattern, calibration chain, safety zone, each column scrolling), and a divider
   between them kept for the session."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape :as shape]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.warp :as warp]
            [laser-show.common.text :as phrases]
            [laser-show.common.util :as u]
            [laser-show.css.core :as css]
            [laser-show.idn.stream :as stream]
            [laser-show.output.fields :as fields]
            [laser-show.output.scan-rate :as scan-rate]
            [laser-show.routing.rig :as rig]
            [laser-show.views.components.visual-editors.custom-param-renderers :as custom-renderers]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.views.components.transform-advanced :as transform-advanced]
            [laser-show.views.components.safety-editor :as safety-editor]
            [laser-show.views.components.list :as list-view]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.driver-fields :as driver-fields]
            [laser-show.views.components.rig-file-status :as rig-file-status]
            [laser-show.views.components.rig-strip :as rig-strip]
            [laser-show.views.components.text :as text]
            [laser-show.views.keys :as keys])
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.collections MapChangeListener]
           [javafx.event Event]
           [javafx.scene Node]
           [javafx.scene.control SplitPane]
           [javafx.scene.input MouseEvent]
           [javafx.scene.layout Region]))

(defn- parse-scan-rate
  [text]
  (let [t (str/lower-case (str/trim text))]
    (if-let [[_ thousands] (re-matches #"(\d+(?:\.\d+)?)\s*k" t)]
      (Math/round (* 1000.0 (parse-double thousands)))
      (when (re-matches #"\d[\d ,]*" t)
        (parse-long (str/replace t #"[ ,]" ""))))))

(defn- idn-cells
  [row {:keys [id host port]}]
  [(driver-fields/label-cell row "Host:")
   {:fx/type commit-field/commit-field
    :fx/key :idn-host
    :grid-pane/row row
    :grid-pane/column 1
    :id "projector-host-field"
    :text (or host "")
    :pref-width 150
    :on-commit (fn [typed]
                 (let [new-host (str/trim typed)]
                   (when-not (str/blank? new-host)
                     {:event/type :projectors/update-settings
                      :projector-id id
                      :updates {:host new-host}})))}
   (assoc (driver-fields/label-cell (+ 2 row) "Port:") :id "projector-port-label")
   {:fx/type commit-field/commit-field
    :fx/key :idn-port
    :grid-pane/row (+ 2 row)
    :grid-pane/column 1
    :id "projector-port-field"
    :text (str (or port stream/IDN_PORT))
    :pref-width 60
    :on-commit (fn [typed]
                 (when-let [new-port (commit-field/parse-port typed)]
                   {:event/type :projectors/update-settings
                    :projector-id id
                    :updates {:port new-port}}))}])

(defn- humanise-key
  [k]
  (let [s (-> (text/id-text k)
              (str/replace #"\?$" "")
              (str/replace "-" " "))]
    (str/capitalize s)))

(defn- setting-value-text [v]
  (cond
    (string? v) v
    (keyword? v) (name v)
    :else (pr-str v)))

(defn- kept-settings-lines
  [config]
  (mapv (fn [[k v]] (str (humanise-key k) ": " (setting-value-text v))) config))

(defn- missing-driver-cells
  [row driver config]
  [{:fx/type :label
    :fx/key :driver-missing
    :grid-pane/row row
    :grid-pane/column 0
    :grid-pane/column-span 2
    :id "projector-driver-missing"
    :text (str "Output driver " driver " is not installed. Its settings are kept.")
    :wrap-text true
    :max-width 300
    :min-height :use-pref-size
    :style-class ["label-warning"]}
   {:fx/type :label
    :fx/key :driver-config-text
    :grid-pane/row (+ 2 row)
    :grid-pane/column 0
    :grid-pane/column-span 2
    :id "projector-driver-config-text"
    :text (str/join "\n" (kept-settings-lines config))
    :wrap-text true
    :max-width 300
    :min-height :use-pref-size
    :style-class ["label-secondary"]}])

(defn- connection-cells
  [row projector {:keys [idn? installed? driver fields config]}]
  (cond
    idn? (idn-cells row projector)
    installed? (driver-fields/grid-cells {:start-row row
                                          :key driver
                                          :fields fields
                                          :values config
                                          :mode :commit
                                          :event {:event/type :projectors/update-driver-config
                                                  :projector-id (:id projector)}})
    :else (missing-driver-cells row driver config)))

(defn- runs-at-note
  [descriptor runs-at]
  {:fx/type :label
   :id "projector-scan-rate-runs-at"
   :text (str "runs at " runs-at)
   :tooltip {:fx/type :tooltip
             :text (str "Its output driver goes up to " (scan-rate/clamp descriptor stream/MAX_SCAN_RATE)
                        " pts/s, and no projector runs outside " stream/MIN_SCAN_RATE "–" stream/MAX_SCAN_RATE
                        ", so this one runs at " runs-at ". A rate typed here is kept in the driver's range.")
             :wrap-text true
             :max-width 320}
   :style-class ["label-warning"]})

(defn- scan-rate-warning
  [row]
  {:fx/type :label
   :fx/key :scan-rate-warning
   :grid-pane/row row
   :grid-pane/column 1
   :id "projector-scan-rate-warning"
   :text "Above 40 000 pts/s most scanners overshoot: check yours are rated for it. The safety zone assumes the mirrors follow."
   :wrap-text true
   :max-width 320
   :style-class ["label-warning"]})

(defn- lead-cells
  [row id lead-ms]
  {:fx/type :h-box
   :fx/key :lead
   :grid-pane/row row
   :grid-pane/column 1
   :spacing 8
   :alignment :center-left
   :children [{:fx/type commit-field/commit-field
               :id "projector-lead-field"
               :text (str lead-ms)
               :pref-width 80
               :on-commit (fn [typed]
                            (let [lead (fields/clamp-lead-ms (parse-long (str/trim typed)))]
                              (when (and lead (not= lead lead-ms))
                                {:event/type :projectors/update-settings
                                 :projector-id id
                                 :updates {:lead-ms lead}})))}
              {:fx/type :label
               :text (str "ms of points queued (" (:min fields/lead-ms) "–" (:max fields/lead-ms) ")")
               :tooltip {:fx/type :tooltip
                         :text "How far ahead its driver keeps the queue filled. Shorter follows the beat closer; longer rides out a busy computer."
                         :wrap-text true
                         :max-width 320}
               :style-class ["label-secondary"]}]})

(defn- projector-basic-settings
  [{:keys [fx/context projector]}]
  (let [{:keys [id name scan-rate lead-ms service-id service-name]} projector
        {:keys [idn? installed? driver fields] :as info} (fx/sub-ctx context projector-subs/projector-driver id)
        descriptor (fx/sub-ctx context projector-subs/driver-descriptor driver)
        stored-rate (or scan-rate stream/DEFAULT_SCAN_RATE)
        runs-at (scan-rate/of-projector descriptor scan-rate)
        rate-row (+ 4 (if (and installed? (not idn?)) (* 2 (count fields)) 4))
        lead-row (+ 2 rate-row)
        output-row (+ 3 rate-row)]
    {:fx/type :grid-pane
     :id "projector-settings-grid"
     :hgap 8
     :vgap 4
     :children (-> [(driver-fields/label-cell 0 "Name:")
                    {:fx/type applied-value/applied-control
                     :fx/key :name
                     :grid-pane/row 0
                     :grid-pane/column 1
                     :property :text
                     :address [:projector id :name]
                     :value (or name "")
                     :on-change (fn [typed] {:event/type :projectors/update-settings
                                             :projector-id id
                                             :updates {:name typed}})
                     :desc {:fx/type :text-field
                            :id "projector-name-field"
                            :pref-width 200
                            :style-class ["text-field-dark"]}}
                    (driver-fields/label-cell 2 "Type:")
                    {:fx/type :label
                     :fx/key :type
                     :grid-pane/row 2
                     :grid-pane/column 1
                     :id "projector-driver-label"
                     :text (:name info)
                     :tooltip {:fx/type :tooltip
                               :text "Set when the projector was added. To reach it another way, add a new projector."
                               :wrap-text true
                               :max-width 320}
                     :style-class ["label-bold"]}]
                   (into (connection-cells 4 projector info))
                   (conj (driver-fields/label-cell rate-row "Scan rate:")
                         {:fx/type :h-box
                          :fx/key :scan-rate
                          :grid-pane/row rate-row
                          :grid-pane/column 1
                          :spacing 8
                          :alignment :center-left
                          :children (cond-> [{:fx/type commit-field/commit-field
                                              :id "projector-scan-rate-field"
                                              :text (str stored-rate)
                                              :pref-width 80
                                              :on-commit (fn [typed]
                                                           (let [rate (scan-rate/clamp-to-range descriptor (parse-scan-rate typed))]
                                                             (when (and rate (not= rate stored-rate))
                                                               {:event/type :projectors/update-settings
                                                                :projector-id id
                                                                :updates {:scan-rate rate}})))}
                                             {:fx/type :label
                                              :text "pts/s"
                                              :style-class ["label-secondary"]}]
                                      (and installed? (not (and (number? stored-rate) (== runs-at stored-rate))))
                                      (conj (runs-at-note descriptor runs-at)))})
                   (cond-> (scan-rate/too-fast? runs-at)
                     (conj (scan-rate-warning (inc rate-row))))
                   (cond-> (and installed? (:buffered? descriptor))
                     (conj (driver-fields/label-cell lead-row "Lead:")
                           (lead-cells lead-row id lead-ms)))
                   (cond-> (and idn? service-id (pos? service-id))
                     (conj (driver-fields/label-cell output-row "Output:")
                           {:fx/type :label
                            :fx/key :service
                            :grid-pane/row output-row
                            :grid-pane/column 1
                            :text (str "Service #" service-id
                                       (when service-name (str " - " service-name)))
                            :style (str "-fx-text-fill: " (css/selection-bg) "; -fx-font-size: 11;")})))}))

(defn- identity-label
  [{:keys [projector]}]
  {:fx/type :label
   :id "projector-identity-label"
   :text (str "Identity: " (rig/identity-label projector ", so a new address makes it a new laser"))
   :wrap-text true
   :max-width 300
   :min-height :use-pref-size
   :style-class ["text-small" "label-secondary"]})

(defn- projector-rig-settings
  [{:keys [fx/context projector]}]
  (let [{:keys [id]} projector
        graphics? (some? (fx/sub-val context get-in [:zone-groups :graphics]))
        excluded? (true? (:exclude-from-all? projector))
        tag-box (fn [tag text tip]
                  {:fx/type applied-value/applied-control
                   :property :selected
                   :address [:projector id :tags tag]
                   :value (rig/switch-on? projector tag)
                   :on-change (fn [on?] {:event/type :projectors/set-tag :projector-id id :tag tag :on? on?})
                   :desc {:fx/type :check-box
                          :id (str "projector-tag-" (name tag))
                          :text text
                          :tooltip {:fx/type :tooltip :text tip :wrap-text true :max-width 320}}})]
    {:fx/type :v-box
     :spacing 6
     :children (cond-> [{:fx/type :label :text "GROUPS" :style-class ["header-section"]}
                        {:fx/type :h-box
                         :spacing 12
                         :children (cond-> []
                                     graphics? (conj (tag-box :graphics "Graphics"
                                                              "Cues sent to the Graphics group play on this laser. The same box as its Graphics row under the cards."))
                                     true (conj (tag-box :crowd-scanning "Scans the audience"
                                                         "Puts it in Crowd Scanning. Vibes treat every cue that can reach it as an audience cue, and only play it when the vibe allows the audience.")))}]
                 (and (rig/audience? projector) (not excluded?))
                 (conj {:fx/type :h-box
                        :spacing 8
                        :alignment :center-left
                        :children [{:fx/type :label
                                    :id "projector-audience-in-all"
                                    :text "This laser is in All, so that's every cue that plays on All."
                                    :wrap-text true
                                    :max-width 180
                                    :min-height :use-pref-size
                                    :style (str "-fx-text-fill: " (css/orange) "; -fx-font-size: 11;")}
                                   {:fx/type :button
                                    :id "projector-audience-exclude-button"
                                    :text "Exclude from All"
                                    :min-width :use-pref-size
                                    :style-class ["button-secondary"]
                                    :on-action {:event/type :projectors/set-exclude-from-all :projector-id id :exclude? true}}]})
                 true
                 (conj {:fx/type applied-value/applied-control
                        :property :selected
                        :address [:projector id :exclude-from-all?]
                        :value excluded?
                        :on-change (fn [exclude?] {:event/type :projectors/set-exclude-from-all
                                                   :projector-id id :exclude? exclude?})
                        :desc {:fx/type :check-box
                               :id "projector-exclude-from-all"
                               :text "Exclude from All"
                               :tooltip {:fx/type :tooltip
                                         :text "Cues that go to All won't play here, and neither will Left, Right, Center, Odd or Even. It still plays its own group and your groups."
                                         :wrap-text true
                                         :max-width 320}}}))}))

(defn- fit-number-field
  [{:keys [id projector-id fit-key stored lo hi to-value disable]}]
  {:fx/type commit-field/commit-field
   :id id
   :text (str stored)
   :pref-width 50
   :disable disable
   :on-commit (fn [typed]
                (when-let [n (commit-field/parse-whole typed)]
                  (let [n (max lo (min hi n))]
                    (when (not= n stored)
                      {:event/type :projectors/set-fit :projector-id projector-id
                       :key fit-key :value (to-value n)}))))})

(defn- fit-guard-section
  [{:keys [projector]}]
  (let [{:keys [id]} projector
        {:keys [min-fps reduce-points? point-floor dim? dim-floor]} (fit-guard/settings (:fit projector))
        percent #(Math/round (* 100.0 (double %)))
        row (fn [& children] {:fx/type :h-box :spacing 8 :alignment :center-left :children (vec children)})
        floor (fn [field-id fit-key stored lo disable]
                [{:fx/type :label :text "never below" :min-width :use-pref-size :style-class ["label-secondary"]}
                 {:fx/type fit-number-field :id field-id :projector-id id :fit-key fit-key :stored stored
                  :lo lo :hi 100 :to-value #(/ % 100.0) :disable disable}
                 {:fx/type :label :text "%" :min-width :use-pref-size :style-class ["label-secondary"]}])]
    {:fx/type :v-box
     :id "projector-fit-guard"
     :spacing 6
     :children [{:fx/type :label :text "FIT GUARD" :style-class ["header-section"]}
                (row {:fx/type :label :text "Minimum fps" :min-width :use-pref-size :style-class ["label-secondary"]}
                     {:fx/type fit-number-field :id "projector-fit-min-fps" :projector-id id :fit-key :min-fps
                      :stored (long min-fps) :lo 5 :hi 60 :to-value identity}
                     {:fx/type :label :text "5–60" :style-class ["label-hint"]})
                (apply row
                       {:fx/type :check-box
                        :id "projector-fit-reduce"
                        :text "Draw fewer points below it"
                        :min-width :use-pref-size
                        :selected reduce-points?
                        :on-selected-changed {:event/type :projectors/set-fit :projector-id id
                                              :key :reduce-points? :value :fx/event}}
                       {:fx/type :region :h-box/hgrow :always}
                       (floor "projector-fit-point-floor" :point-floor (percent point-floor) 30 (not reduce-points?)))
                (apply row
                       {:fx/type :check-box
                        :id "projector-fit-dim"
                        :text "Then dim"
                        :min-width :use-pref-size
                        :selected dim?
                        :on-selected-changed {:event/type :projectors/set-fit :projector-id id
                                              :key :dim? :value :fx/event}}
                       {:fx/type :region :h-box/hgrow :always}
                       (floor "projector-fit-dim-floor" :dim-floor (percent dim-floor) 20 (not dim?)))
                {:fx/type :label
                 :id "projector-fit-note"
                 :text "Its card shows when it draws fewer points or dims."
                 :wrap-text true
                 :max-width 300
                 :min-height :use-pref-size
                 :style-class ["label-hint"]}]}))

(defn- calibration-effect-label
  [labels item]
  (or (phrases/own-name item) (get labels (:effect-id item)) "Unknown Effect"))

(defn- projector-effect-address
  [projector-id effect-path effect]
  {:domain :projector-effects
   :entity-key projector-id
   :effect-path effect-path
   :effect-instance-id (:id effect)})

(defn- make-projector-param-events
  [address]
  {:on-change-event (assoc address :event/type :chain/update-param)
   :on-text-event (assoc address :event/type :chain/update-param-from-text)})

(defn- standard-effect-params-editor
  [{:keys [address effect-def params]}]
  (let [{:keys [on-change-event on-text-event]} (make-projector-param-events address)
        params-map (param-controls/params-vector->map (:parameters effect-def []))]
    {:fx/type param-controls/param-controls-list
     :params-map params-map
     :current-params params
     :on-change-event on-change-event
     :on-text-event on-text-event}))

(defn- effect-parameter-editor
  [{:keys [fx/context projector-id effect-path effect ui-state]}]
  (let [{:keys [effect-id params]} effect
        effect-def (when effect-id (fx/sub-ctx context subs/effect-descriptor effect-id))
        effect-name (or (phrases/own-name effect)
                        (:name effect-def)
                        (when effect-id (name effect-id))
                        "Unknown Effect")
        renderer-type (get-in effect-def [:ui-hints :renderer])
        address (projector-effect-address projector-id effect-path effect)]
    {:fx/type :v-box
     :spacing 8
     :padding 8
     :style-class ["panel-elevated"]
     :children (filterv some?
                 [{:fx/type :label
                   :text (str "Edit: " effect-name)
                   :style-class ["label-bold"]
                   :style "-fx-font-size: 11;"}
                  (cond
                   (= :rgb-curves renderer-type)
                   {:fx/type custom-renderers/rgb-curves-visual-editor
                    :current-params params
                    :event-template (assoc address :event/type :chain/update-curve-point)
                    :ui-mode (get-in ui-state [:ui-modes (chain-paths/ui-key address)])}
                  
                  (= :corner-pin-2d renderer-type)
                  {:fx/type custom-renderers/corner-pin-visual-editor
                   :current-params params
                   :event-template (assoc address :event/type :chain/update-spatial-params)
                   :reset-event (assoc address
                                       :event/type :chain/reset-params
                                       :defaults-map shape/corner-pin-identity)
                   :fx-key [:projector projector-id effect-path]
                   :hint-text "Drag corners to adjust output geometry"}

                  (= :grid-warp-2d renderer-type)
                  {:fx/type custom-renderers/grid-warp-visual-editor
                   :current-params params
                   :event-template address
                   :reset-event (assoc address
                                       :event/type :chain/reset-params
                                       :defaults-map {:mesh warp/default-mesh})
                   :fx-key [:projector projector-id effect-path]}
                  
                  effect-def
                  {:fx/type standard-effect-params-editor
                   :address address
                   :effect-def effect-def
                   :params params}
                  
                  :else
                  {:fx/type :label
                   :text "Unknown effect - no parameters available"
                   :style "-fx-text-fill: #808080; -fx-font-style: italic;"})
                 (transform-advanced/control effect-def effect address)])}))

(defn- projector-add-effect-menu
  [{:keys [fx/context projector-id]}]
  (let [calibration-effects (fx/sub-ctx context subs/calibration-effects)
        menu-items (vec (for [effect-def calibration-effects]
                          (let [effect-id (:id effect-def)
                                effect-name (:name effect-def)
                                default-params (effects/default-params effect-def)]
                            {:fx/type :menu-item
                             :id (str "projector-add-effect-" (name effect-id))
                             :text effect-name
                             :on-action {:event/type :projectors/add-effect
                                         :projector-id projector-id
                                         :effect {:effect-id effect-id
                                                  :params default-params}}})))]
    {:fx/type :menu-button
     :id "projector-add-effect-menu"
     :text "+ Add Effect"
     :min-width :use-pref-size
     :style-class ["btn-sm"]
     :items menu-items}))

(defn- projector-effects-sidebar
  [{:keys [fx/context projector-id]}]
  (let [effects (fx/sub-ctx context projector-subs/projector-effect-chain projector-id)]
    {:fx/type :v-box
     :style-class ["inspector-chain"]
     :children [{:fx/type list-view/list-editor
                 :items (or effects [])
                 :component-id [:projector-effects projector-id]
                 :items-path [:chains :projector-effects projector-id :items]
                 :get-item-label [calibration-effect-label (u/map-into :id :name (fx/sub-ctx context subs/calibration-effects))]
                 :on-change-event :chain/set-items
                 :on-change-params {:domain :projector-effects :entity-key projector-id}
                 :header-label "CALIBRATION"
                 :header-action {:fx/type projector-add-effect-menu :projector-id projector-id}
                 :empty-text "No calibration effects"}]}))

(defn- calibration-controls
  [{:keys [fx/context projector-id]}]
  (let [calibrating-id (fx/sub-ctx context projector-subs/calibrating-projector-id)
        calibrating? (= calibrating-id projector-id)
        brightness (fx/sub-ctx context projector-subs/calibration-brightness)
        projector (fx/sub-val context get-in [:projectors projector-id])
        streaming? (boolean (fx/sub-val context get-in [:backend :streaming :running?]))
        estop? (fx/sub-ctx context subs/estop-on?)
        enabled? (:enabled? projector true)
        projector-name (rig/display-name projector projector-id)
        note (fn [id text] {:fx/type :label :id id :text text :style-class ["label-hint"] :wrap-text true})
        notes (cond
                estop?
                [(note "projector-pattern-note" "E-STOP is on: the test pattern and Identify stay off until it is cleared.")]

                (and (not streaming?) calibrating?)
                [(note "projector-pattern-note" "Not streaming: turn on Stream to see it on the laser")]

                (not streaming?)
                [(note "projector-identify-note" "Turn on Stream to see it on the laser")]

                (not enabled?)
                [(note "projector-identify-note" (str projector-name " is turned off"))])]
    {:fx/type :v-box
     :spacing 6
     :children (vec
                (concat
                 [{:fx/type :label :text "TEST PATTERN" :style-class ["header-section"]}
                  {:fx/type :h-box
                   :spacing 8
                   :alignment :center-left
                   :children [{:fx/type :button
                               :id "projector-calibration-button"
                               :text (if calibrating? "Hide test pattern" "Show test pattern")
                               :min-width :use-pref-size
                               :style-class [(if calibrating? "button-danger" "button-primary")]
                               :disable (and estop? (not calibrating?))
                               :on-action {:event/type :projectors/toggle-calibration
                                           :projector-id projector-id}}
                              {:fx/type :button
                               :id "projector-identify-button"
                               :text "Identify"
                               :min-width :use-pref-size
                               :disable (or estop? (not streaming?) (not enabled?))
                               :style-class ["button-secondary"]
                               :tooltip {:fx/type :tooltip :text "Flash this projector's test pattern for 3 seconds"}
                               :on-action {:event/type :projectors/identify
                                           :projector-id projector-id}}]}]
                 notes
                 (when calibrating?
                   [{:fx/type :h-box
                     :spacing 8
                     :alignment :center-left
                     :children [{:fx/type :label
                                 :text "Brightness:"
                                 :style "-fx-text-fill: #808080; -fx-font-size: 11;"}
                                {:fx/type :slider
                                 :id "calibration-brightness-slider"
                                 :min 0.05
                                 :max 0.5
                                 :value brightness
                                 :pref-width 150
                                 :on-value-changed {:event/type :projectors/set-calibration-brightness
                                                    :brightness :fx/event}}
                                {:fx/type :label
                                 :id "calibration-brightness-label"
                                 :text (format "%.0f%%" (* brightness 100))
                                 :pref-width 40
                                 :style "-fx-text-fill: #808080; -fx-font-size: 10;"}]}])))}))

(defn- inspector-column
  [{:keys [id width spacing children]}]
  (cond-> {:fx/type :scroll-pane
           :id id
           :fit-to-width true
           :hbar-policy :never
           :vbar-policy :as-needed
           :style (str "-fx-background-color: " (css/bg-primary) "; -fx-background: " (css/bg-primary) ";")
           :content {:fx/type :v-box
                     :spacing spacing
                     :padding {:top 8 :right 12 :bottom 12 :left 12}
                     :style (str "-fx-background-color: " (css/bg-primary) ";")
                     :children children}}
    width (assoc :min-width width :pref-width width :max-width width)))

(defn- projector-config-panel
  [{:keys [fx/context]}]
  (let [projector (fx/sub-ctx context projector-subs/active-projector)
        projector-id (:id projector)
        list-component-id (when projector-id [:projector-effects projector-id])
        list-ui-state (when list-component-id
                        (fx/sub-ctx context subs/list-ui-state list-component-id))
        selected-ids (:selected-ids list-ui-state #{})
        effect-ui-state (when projector-id
                          (fx/sub-ctx context projector-subs/projector-effect-ui-state projector-id))
        effects (when projector-id
                  (fx/sub-ctx context projector-subs/projector-effect-chain projector-id))
        [selected-effect-path selected-effect] (chains/sole-selected effects selected-ids)]
    (if projector
      {:fx/type :v-box
       :min-height 80
       :style (str "-fx-background-color: " (css/bg-primary) ";")
       :children [{:fx/type :h-box
                   :spacing 12
                   :alignment :center-left
                   :padding {:top 6 :right 12 :bottom 2 :left 12}
                   :children [{:fx/type :label
                               :id "projector-config-title"
                               :text (rig/display-name projector projector-id)
                               :style-class ["header-primary"]}
                              {:fx/type :region :h-box/hgrow :always}
                              {:fx/type :button
                               :id "projector-remove-button"
                               :text "Remove..."
                               :min-width :use-pref-size
                               :style-class ["button-danger"]
                               :tooltip {:fx/type :tooltip
                                         :text "Remove this projector and its calibration"}
                               :on-action {:event/type :projectors/request-remove
                                           :projector-id projector-id}}]}
                  {:fx/type :h-box
                   :v-box/vgrow :always
                   :children [{:fx/type inspector-column
                               :id "projector-column-left"
                               :width 348
                               :spacing 6
                               :children [{:fx/type projector-basic-settings
                                           :projector projector}
                                          {:fx/type identity-label
                                           :projector projector}
                                          {:fx/type :separator}
                                          {:fx/type projector-rig-settings
                                           :projector projector}
                                          {:fx/type :separator}
                                          {:fx/type fit-guard-section
                                           :projector projector}]}
                              {:fx/type inspector-column
                               :id "projector-column-middle"
                               :width 296
                               :spacing 8
                               :children [{:fx/type calibration-controls
                                           :projector-id projector-id}
                                          {:fx/type :separator}
                                          {:fx/type projector-effects-sidebar
                                           :fx/key projector-id
                                           :projector-id projector-id}]}
                              {:fx/type inspector-column
                               :id "projector-column-right"
                               :h-box/hgrow :always
                               :spacing 16
                               :children (cond-> []
                                           selected-effect
                                           (conj {:fx/type effect-parameter-editor
                                                  :projector-id projector-id
                                                  :effect-path selected-effect-path
                                                  :effect selected-effect
                                                  :ui-state effect-ui-state})
                                           true
                                           (conj {:fx/type safety-editor/safety-section
                                                  :projector-id projector-id}))}]}]}
      {:fx/type :v-box
       :min-height 80
       :padding 16
       :style (str "-fx-background-color: " (css/bg-primary) ";")
       :children [{:fx/type :label
                   :id "projector-none-selected"
                   :text "Click a card to set it up"
                   :style-class ["chain-empty-text"]}]})))

(def ^:private inspector-room
  (+ safety-editor/canvas-size 170.0))

(defn- default-divider
  [^SplitPane split]
  (let [[^Region strip ^Region inspector] (.getItems split)
        thick (or (some-> ^Node (.lookup split ".split-pane-divider") (.prefWidth -1)) 6.0)
        insets (.getInsets split)
        size (- (.getHeight split) (.getTop insets) (.getBottom insets))
        room (if (or (:card-selected? (.getUserData split) true) (nil? inspector))
               inspector-room
               (.minHeight inspector -1.0))]
    (when (and strip (pos? size))
      (let [strip-height (max (.getMinHeight strip) (min (.getMaxHeight strip) (- size thick room)))]
        (/ (+ strip-height (/ thick 2.0)) size)))))

(defn- moved?
  [^SplitPane split]
  (true? (.get (.getProperties split) ::moved)))

(defn- follow-default-divider!
  [^SplitPane split]
  (let [follow! (fn []
                  (when-not (moved? split)
                    (when-let [position (default-divider split)]
                      (.setDividerPositions split (double-array [position])))))
        on-height (reify ChangeListener (changed [_ _ _ _] (follow!)))
        on-strip (reify ChangeListener (changed [_ _ _ _] (Platform/runLater follow!)))
        on-user-data (reify MapChangeListener (onChanged [_ _] (follow!)))]
    (.addListener (.heightProperty split) on-height)
    (.addListener (.getProperties split) on-user-data)
    (when-let [^Region strip (first (.getItems split))]
      (.addListener (.minHeightProperty strip) on-strip)
      (.addListener (.maxHeightProperty strip) on-strip))))

(defn- remember-divider
  [^Event e]
  (when (= MouseEvent/MOUSE_RELEASED (.getEventType e))
    (let [^SplitPane split (.getSource e)]
      (when (keys/on-divider? split (.getTarget e))
        (.put (.getProperties split) ::moved true)
        (events/dispatch! {:event/type :rig/set-divider
                           :position (first (.getDividerPositions split))})))))

(defn- card-selected?
  [context]
  (some? (fx/sub-ctx context projector-subs/active-projector)))

(defn projectors-tab
  "The rig strip over the inspector, its divider kept for the session at [:rig-ui
   :divider] once moved (before that, default-divider's); or, with no laser in the rig,
   rig-strip/empty-rig-panel."
  [{:keys [fx/context]}]
  (let [divider (fx/sub-val context get-in [:rig-ui :divider])
        selected? (fx/sub-ctx context card-selected?)]
    {:fx/type :v-box
     :style (str "-fx-background-color: " (css/bg-primary) ";")
     :padding 16
     :spacing 6
     :children [{:fx/type :h-box
                 :spacing 12
                 :alignment :center-left
                 :children [{:fx/type :label
                             :text "Projectors"
                             :min-width :use-pref-size
                             :style-class ["header-primary"]}
                            {:fx/type :label
                             :id "projectors-subtitle"
                             :text "Put your lasers in order, left to right. The groups follow the order."
                             :style (str "-fx-text-fill: " (css/text-muted) "; -fx-font-size: 11;")}
                            {:fx/type rig-file-status/rig-file-status
                             :h-box/hgrow :always}]}
                {:fx/type rig-strip/rig-header}
                {:fx/type rig-strip/rig-check-panel}
                (if (empty? (fx/sub-ctx context projector-subs/projectors-list))
                  {:fx/type rig-strip/empty-rig-panel
                   :fx/key :empty
                   :v-box/vgrow :always}
                  {:fx/type fx/ext-on-instance-lifecycle
                   :fx/key :rig
                   :v-box/vgrow :always
                   :on-created (fn [split] (when-not divider (follow-default-divider! split)))
                   :desc (cond-> {:fx/type :split-pane
                                  :id "projectors-split"
                                  :orientation :vertical
                                  :style (str "-fx-background-color: " (css/bg-primary) "; -fx-padding: 0;")
                                  :user-data {:card-selected? selected?}
                                  :event-filter remember-divider
                                  :items [{:fx/type rig-strip/rig-strip}
                                          {:fx/type projector-config-panel}]}
                           divider (assoc :divider-positions [divider]))})]}))
