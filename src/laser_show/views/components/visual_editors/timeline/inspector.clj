(ns laser-show.views.components.visual-editors.timeline.inspector
  "Timeline inspector: the properties column at the left of the bottom detail
   panel. Shows the selected clip, clips, track or folder, or the timeline
   when nothing is selected; their effects sit next to it (device-chain).
   See plans/2026-11-08-timeline-rework/05-visual-design.md@779b0cf8 §3.8."
  (:require [cljfx.api :as fx]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.presets :as presets]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.events.helpers :as h]
            [laser-show.subs :as subs]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.timecode :as tc]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.views.components.show-sync :as show-sync]
            [laser-show.views.components.target-control :as target-control]))

(defn- op-event [show-id op]
  {:event/type :timeline/apply-op :show-id show-id :op op})

(defn- apply-op! [show-id op]
  (events/dispatch! (op-event show-id op)))

(defn- title [text] {:fx/type :label :id "timeline-inspector-title" :text text :style-class "tl-inspector-title"})
(defn- field-label [text] {:fx/type :label :text text :style-class "tl-field-label"})

(def ^:private field-classes
  ["text-input" "text-field"])

(defn- beats-field
  [{:keys [id value floor event-for]}]
  (let [value (double (or value 0.0))]
    {:fx/type commit-field/commit-field
     :id id
     :text (format "%.2f" value)
     :pref-width 80
     :style-class field-classes
     :on-commit (fn [typed]
                  (when-let [beats (h/parse-number-text typed floor nil false)]
                    (when (not= beats value)
                      (event-for beats))))}))

(defn- leaf-tracks [tracks]
  (filterv model/leaf-track? (tree-seq model/track-group? #(:items % []) {:type :group :items tracks})))

(defn selection-target
  "What the detail panel and the effect browser act on:
   {:kind :clip :entity clip :path p}     one selected clip (p within :items)
   {:kind k :entity item :path p}         one press, curve or blackout: k is
                                          :press, :automation or :blackout; a
                                          :param curve's has :owner, the
                                          :track target of the track or
                                          folder whose effect it drives
   {:kind :clips :ids ids}                several clips
   {:kind :track :entity track :path p}   the sidebar's track or folder (p within :tracks);
                                          for a curve track, the track or folder
                                          it automates (none for an orphan's)
   {:kind :timeline}                      nothing selected"
  [cue selection selected-track-id]
  (let [items (vec (:items cue))
        tracks (vec (:tracks cue))
        found (fn [kind coll id]
                (if-let [path (chains/find-path-by-id coll id)]
                  {:kind kind :entity (get-in coll path) :path path}
                  {:kind :timeline}))]
    (cond
      (= 1 (count selection))
      (let [{:keys [entity] :as t} (found :clip items (first selection))
            owner-id (when-let [e (get-in entity [:param :effect])]
                       (:track-id (get (model/track-effect-owners tracks) e)))]
        (cond-> t
          (and (= :clip (:kind t)) (contains? takes/no-own-light-types (:type entity))) (assoc :kind (:type entity))
          owner-id (assoc :owner (found :track tracks owner-id))))
      (> (count selection) 1) {:kind :clips :ids selection}
      selected-track-id (let [{:keys [entity] :as t} (found :track tracks selected-track-id)]
                          (if-let [{e :effect} (:curve-of entity)]
                            (if-let [owner-id (:track-id (get (model/track-effect-owners tracks) e))]
                              (found :track tracks owner-id)
                              {:kind :timeline})
                            t))
      :else {:kind :timeline})))

(defn- clip-name [clip]
  (or (:name clip) (presets/item-name clip) "Clip"))

(defn target-name
  "Short label for a selection-target."
  [{:keys [kind entity ids]}]
  (case kind
    :clip (clip-name entity)
    :press "Press"
    :automation (:name entity "Automation")
    :blackout "Blackout"
    :clips (str (count ids) " clips")
    :track (:name entity (if (model/track-group? entity) "Folder" "Track"))
    "Timeline"))

(defn- take-text
  [track clip]
  (let [ts (:takes track)]
    (if-let [k (:take-id clip)]
      (some->> (takes/take-name ts k) (str "On "))
      (some->> (get-in clip [:take/source :take-id]) (takes/take-name ts) (str "From ")))))

(defn- clip-section
  [{:keys [show-id tracks explain]} clip]
  (let [track (model/find-track tracks (:track-id clip))
        leaves (leaf-tracks tracks)
        take-label (take-text track clip)]
    [(title (if (= :fx (:type clip)) "FX" "CLIP"))
     {:fx/type :label
      :text (clip-name clip)
      :style-class "tl-inspector-name"}
     (if take-label
       {:fx/type :label :id "timeline-clip-take" :text take-label :style-class "tl-field-value"}
       {:fx/type :region :managed false})
     {:fx/type :grid-pane
      :hgap 8 :vgap 6
      :children [(assoc (field-label "Start") :grid-pane/row 0 :grid-pane/column 0)
                 (assoc (beats-field {:id "timeline-clip-start"
                                      :value (model/clip-start clip)
                                      :floor 0.0
                                      :event-for (fn [v]
                                                   (op-event show-id {:op :move-clips :clip-ids #{(:id clip)}
                                                                      :anchor-id (:id clip) :start v
                                                                      :snap? false}))})
                        :grid-pane/row 0 :grid-pane/column 1)
                 (assoc (field-label "Length") :grid-pane/row 1 :grid-pane/column 0)
                 (assoc (beats-field {:id "timeline-clip-length"
                                      :value (model/clip-length clip)
                                      :floor model/min-clip-length
                                      :event-for (fn [v]
                                                   (op-event show-id {:op :trim-end :clip-id (:id clip)
                                                                      :length v
                                                                      :snap? false}))})
                        :grid-pane/row 1 :grid-pane/column 1)]}
     (field-label "Track")
     {:fx/type :combo-box
      :items leaves
      :value (or (u/seek #(= (:id %) (:id track)) leaves) track)
      :max-width Double/MAX_VALUE
      :button-cell (fn [t] {:text (:name t "Track")})
      :cell-factory {:fx/cell-type :list-cell :describe (fn [t] {:text (:name t "Track")})}
      :on-value-changed (fn [t]
                          (when (and t (not= (:id t) (:track-id clip)))
                            (apply-op! show-id {:op :set-clip-track :clip-id (:id clip) :track-id (:id t)})))}
     (if (= :fx (:type clip))
       {:fx/type :region :managed false}
       {:fx/type target-control/target-field
      :id "target-chip-clip"
      :from-id "target-from-clip"
      :scope :clip
      :own (:target clip)
      :inherited (get-in explain [:item-inherits (:id clip)])
      :on-set {:event/type :timeline/set-clip-target :show-id show-id :item-id (:id clip)}
      :tooltip "Where this clip goes"})]))

(defn- clip-params-section
  [show-id clip]
  (when-let [preset-def (when (= :preset (:type clip)) (presets/presets-by-id (:preset-id clip)))]
    (let [target {:show-id show-id :clip-id (:id clip)}]
      [(title "PARAMS")
       {:fx/type :v-box
        :spacing 6
        :children (param-controls/preset-param-rows
                   (param-controls/params-vector->map (:parameters preset-def))
                   (:params clip)
                   {:on-change-event (assoc target :event/type :timeline/update-clip-param)
                    :on-text-event (assoc target :event/type :timeline/update-clip-param)
                    :on-color-event (assoc target :event/type :timeline/update-clip-color)
                    :label-width param-controls/default-label-width})}])))

(defn- timing-grid
  [show-id item length-label]
  {:fx/type :grid-pane
   :hgap 8 :vgap 6
   :children [(assoc (field-label "Start") :grid-pane/row 0 :grid-pane/column 0)
              (assoc (beats-field {:id "timeline-clip-start"
                                   :value (model/clip-start item)
                                   :floor 0.0
                                   :event-for (fn [v]
                                                (op-event show-id {:op :move-clips :clip-ids #{(:id item)}
                                                                   :anchor-id (:id item) :start v
                                                                   :snap? false}))})
                     :grid-pane/row 0 :grid-pane/column 1)
              (assoc (field-label length-label) :grid-pane/row 1 :grid-pane/column 0)
              (assoc (beats-field {:id "timeline-clip-length"
                                   :value (model/clip-length item)
                                   :floor model/min-clip-length
                                   :event-for (fn [v]
                                                (op-event show-id {:op :trim-end :clip-id (:id item)
                                                                   :length v
                                                                   :snap? false}))})
                     :grid-pane/row 1 :grid-pane/column 1)]})

(defn- no-light-section
  [{:keys [show-id tracks]} kind item]
  (let [take-label (take-text (model/find-track tracks (:track-id item)) item)]
    (cond-> [(title (case kind :press "PRESS" :automation "AUTOMATION" "BLACKOUT"))]
      (= :press kind)
      (conj {:fx/type :label :id "timeline-press-role" :style-class "tl-inspector-name"
             :text (str "Role: " (some-> (:role item) name))})
      (and (= :automation kind) (:slot item))
      (conj {:fx/type :label :style-class "tl-inspector-name" :text (:name item "Automation")}
            {:fx/type :label :id "timeline-automation-slot" :style-class "tl-field-value"
             :text (str "Slot: " (name (:slot item)))})
      (and (= :automation kind) (:param item))
      (conj {:fx/type :label :style-class "tl-inspector-name" :text (:name item "Automation")}
            {:fx/type :label :id "timeline-automation-points" :style-class "tl-field-value"
             :text (str (count (:points item)) " points · click the line or double-click to add one, a point to remove it; drag to select time")})
      take-label
      (conj {:fx/type :label :id "timeline-clip-take" :text take-label :style-class "tl-field-value"})
      (not= :automation kind)
      (conj (timing-grid show-id item (if (= :press kind) "Held" "Length"))))))

(defn- clips-section [{:keys [show-id]} clip-ids]
  [(title "CLIPS")
   {:fx/type :label :text (str (count clip-ids) " clips selected") :style-class "tl-inspector-name"}
   {:fx/type :button
    :text "Delete"
    :style-class "button-secondary"
    :on-action {:event/type :timeline/delete-selection :show-id show-id}}])

(defn- track-section [{:keys [show-id explain]} track]
  (let [folder? (model/track-group? track)]
    (cond-> [(title (if folder? "FOLDER PROPERTIES" "TRACK PROPERTIES"))
             {:fx/type :label :text (:name track (if folder? "Folder" "Track")) :style-class "tl-inspector-name"}
             {:fx/type target-control/target-field
              :id "target-chip-track"
              :from-id "target-from-track"
              :scope :track
              :own (:target track)
              :inherited (get-in explain [:track-inherits (:id track)])
              :on-set {:event/type :timeline/set-track-target :show-id show-id :track-id (:id track)}
              :tooltip (if folder?
                         "Where this folder's clips go, unless a track or a clip in it sets its own"
                         "Where this track's clips go, unless a clip sets its own")}
             {:fx/type :check-box
              :text "Muted"
              :selected (true? (:muted? track))
              :on-selected-changed (fn [m] (apply-op! show-id {:op :set-track-muted :track-id (:id track) :muted? m}))}]
      (not folder?)
      (into [(field-label "Colour")
             {:fx/type :flow-pane
              :hgap 6 :vgap 6
              :children (mapv (fn [hex]
                                {:fx/type :button
                                 :style-class (cond-> ["tl-swatch"] (= hex (:color track)) (conj "tl-swatch-selected"))
                                 :style (str "-fx-background-color: " hex ";")
                                 :on-action (op-event show-id {:op :set-track-color :track-id (:id track) :color hex})})
                              model/track-palette)}]))))

(defn- fps-name [f] (if (tc/drop-frame? f) "29.97 DF" (str f)))

(defn- mtc-rate-warning
  [{:keys [fx/context fps]}]
  (let [incoming (:fps (fx/sub-ctx context subs/timecode-status))
        mismatch? (and incoming (not (== (double incoming) (double fps))))]
    {:fx/type :label
     :id "timeline-mtc-rate-warning"
     :style-class "tl-warning"
     :wrap-text true
     :visible (boolean mismatch?)
     :managed (boolean mismatch?)
     :text (if mismatch?
             (str "Incoming " (fps-name incoming) " fps, timeline set to " (fps-name fps) " fps")
             "")}))

(def ^:private chase-tooltips
  {:mtc (str "Follow timecode from the source picked in Settings → Timecode (MIDI timecode or LTC). "
             "Beat 0 sits at 'Starts at'; the timeline plays while timecode runs inside it.")
   :djlink (str "Follow the CDJ that plays this show's track (Settings → CDJ network). "
                "Beat 0 sits at the track time under Alignment. Needs a track and a locked tempo.")})

(defn- chase-toggle
  [show-id chase]
  (show-sync/sync-segments {:show-id show-id
                            :sync chase
                            :ids {nil "timeline-chase-off" :mtc "timeline-chase-mtc" :djlink "timeline-chase-djlink"}
                            :texts {nil "Off" :mtc "MTC" :djlink "CDJ"}
                            :tooltips chase-tooltips}))

(defn- cdj-problem-hint
  [{:keys [fx/context show-id]}]
  (let [problem (fx/sub-ctx context subs/show-cdj-problem show-id)]
    {:fx/type :label
     :id "timeline-cdj-problem"
     :style-class "tl-warning"
     :wrap-text true
     :visible (some? problem)
     :managed (some? problem)
     :text (case (:reason problem)
             :no-track "Needs a track to follow the CDJs: import it from rekordbox (File menu)."
             :no-bpm "Lock the tempo to follow the CDJs."
             "")}))

(defn- alignment-section
  [{:keys [fx/context show-id]}]
  (let [{:keys [anchor-ms track bpm]} (fx/sub-ctx context subs/show-alignment show-id)]
    {:fx/type :v-box
     :spacing 4
     :children [(field-label "Alignment")
                {:fx/type :label
                 :id "timeline-alignment-anchor"
                 :style-class "shows-anchor"
                 :text (str "Beat 0 at " (show-sync/anchor-text anchor-ms))}
                {:fx/type :label
                 :id "timeline-alignment-track"
                 :style-class (if track "shows-track" "tl-field-label")
                 :wrap-text true
                 :text (if track (show-sync/track-text track) "No track")}
                {:fx/type :label
                 :id "timeline-alignment-hint"
                 :style-class "tl-field-label"
                 :wrap-text true
                 :visible (nil? track)
                 :managed (nil? track)
                 :text "Import from rekordbox (File menu) to bind one"}
                (show-sync/nudge-buttons {:id-prefix "timeline-nudge" :show-id show-id :bpm bpm})
                {:fx/type :label
                 :id "timeline-nudge-beat-hint"
                 :style-class "tl-field-label"
                 :wrap-text true
                 :visible (nil? bpm)
                 :managed (nil? bpm)
                 :text "Lock the tempo to nudge by a beat."}]}))

(defn- tc-problem-text
  [{:keys [reason range]} with-title]
  (case reason
    :no-bpm "Lock the tempo to follow timecode."
    :bad-start "Its timecode start can't be read: set it again to follow timecode."
    :empty "Add clips or set a length to follow timecode."
    :overlap (str "Overlaps '" with-title "' (" (shows/tc-range-text range) ").")))

(defn- tc-problem-hint
  [{:keys [fx/context show-id]}]
  (let [problem (when-not (= :djlink (fx/sub-ctx context subs/show-sync show-id))
                  (fx/sub-ctx context subs/show-timecode-problem show-id))
        with-title (when-let [w (:with problem)]
                     (shows/title (fx/sub-val context get-in [:chains :shows w])))]
    {:fx/type :label
     :id "timeline-tc-problem"
     :style-class "tl-warning"
     :wrap-text true
     :visible (some? problem)
     :managed (some? problem)
     :text (if problem (tc-problem-text problem with-title) "")}))

(defn- timeline-section [{:keys [show-id cue global-bpm]}]
  (let [enabled? (:enabled? (:loop cue))
        {:keys [start duration]} (if (model/loop-brace cue) (:loop cue) model/empty-loop)
        clips (remove :take-id (:items cue))
        take-count (reduce + 0 (map count (vals (model/takes-by-track (:tracks cue)))))
        explicit (:timeline/length cue)
        length (model/effective-length cue)
        locked (cue-timing/tempo (:timeline/tempo-bpm cue))
        fps (tc/cue-fps cue)
        tc-start (or (tc/tc-start cue) 0.0)
        chase (:timeline/chase cue)
        cell (fn [r c node] (assoc node :grid-pane/row r :grid-pane/column c))]
    [(title "TIMELINE")
     {:fx/type :label
      :id "timeline-summary"
      :text (str (count clips) " clips · "
                 (when (pos? take-count) (str take-count (if (= 1 take-count) " take · " " takes · ")))
                 (if (model/loop-of cue) "loops" (str "stops at beat " (format "%.2f" (double length)))))
      :style-class "tl-field-value"}
     {:fx/type :grid-pane
      :hgap 8 :vgap 6
      :children [(cell 0 0 (field-label "Length"))
                 (cell 0 1 (beats-field {:id "timeline-length" :value length :floor model/min-clip-length
                                         :event-for #(op-event show-id {:op :set-length :beats % :snap? false})}))
                 (cell 0 2 {:fx/type :button
                            :id "timeline-length-auto"
                            :text "Auto"
                            :disable (nil? explicit)
                            :style-class ["button" "tl-icon-button"]
                            :tooltip {:fx/type :tooltip :text "End at the last clip"}
                            :on-action (op-event show-id {:op :set-length :beats nil})})
                 (cell 1 0 (field-label "Tempo"))
                 (cell 1 1 (if locked
                             (beats-field {:id "timeline-tempo-bpm" :value locked
                                           :event-for #(op-event show-id {:op :set-tempo :bpm %})})
                             {:fx/type :label :text (format "follows %.1f" (double global-bpm))
                              :style-class "tl-field-value"}))
                 (cell 1 2 {:fx/type :button
                            :text (if locked "Follow" "Lock")
                            :style-class ["button" "tl-icon-button"]
                            :on-action (op-event show-id {:op :set-tempo :bpm (when-not locked global-bpm)})})
                 (cell 2 0 (field-label "Starts at"))
                 (cell 2 1 {:fx/type commit-field/commit-field
                            :id "timeline-tc-start"
                            :text (tc/format-tc (tc/seconds->tc tc-start fps))
                            :pref-width 110
                            :style-class field-classes
                            :on-commit (fn [text]
                                         (when-let [t (tc/parse-tc text fps)]
                                           (op-event show-id {:op :set-tc-start :seconds (tc/tc->seconds t fps)})))})
                 (cell 3 0 (field-label "Frame rate"))
                 (cell 3 1 {:fx/type :combo-box
                            :id "timeline-tc-fps"
                            :items tc/frame-rates
                            :value fps
                            :button-cell (fn [f] {:text (fps-name f)})
                            :cell-factory {:fx/cell-type :list-cell
                                           :describe (fn [f] {:text (fps-name f)})}
                            :on-value-changed {:event/type :timeline/set-tc-fps :show-id show-id}})
                 (cell 4 0 (field-label "Follow"))
                 (cell 4 1 (assoc (chase-toggle show-id chase) :grid-pane/column-span 2))]}
     {:fx/type mtc-rate-warning :fps fps}
     {:fx/type tc-problem-hint :show-id show-id}
     {:fx/type cdj-problem-hint :show-id show-id}
     {:fx/type alignment-section :show-id show-id}
     {:fx/type :check-box
      :text "Loop"
      :selected (boolean enabled?)
      :on-selected-changed (fn [on] (apply-op! show-id {:op :set-loop :enabled? on}))}
     {:fx/type :grid-pane
      :hgap 8 :vgap 6
      :children [(cell 0 0 (field-label "Loop start"))
                 (cell 0 1 (beats-field {:id "timeline-loop-start" :value start :floor 0.0
                                         :event-for #(op-event show-id {:op :set-loop :start %})}))
                 (cell 1 0 (field-label "Loop length"))
                 (cell 1 1 (beats-field {:id "timeline-loop-length" :value duration :floor model/min-clip-length
                                         :event-for #(op-event show-id {:op :set-loop :duration %})}))]}
     {:fx/type :label
      :text (str "Without a loop the timeline stops at its end. Lock the tempo for pre-recorded shows "
                 "so beats map to fixed times. Click or drag the ruler to move the cursor; Space plays from it.")
      :wrap-text true
      :style-class "tl-field-label"}]))

(defn inspector
  "Props: :show-id :cue (the show) :tracks :explain (how the show's levels
   resolve: subs/target-explain) :target (selection-target) :global-bpm"
  [{:keys [target] :as props}]
  {:fx/type :scroll-pane
   :id "timeline-inspector"
   :fit-to-width true
   :hbar-policy :never
   :style "-fx-background: #161616; -fx-background-color: #161616;"
   :min-width 300 :pref-width 300 :max-width 300
   :content {:fx/type :v-box
             :style-class "tl-inspector"
             :children (case (:kind target)
                         :clip (into (clip-section props (:entity target))
                                     (clip-params-section (:show-id props) (:entity target)))
                         (:press :automation :blackout) (no-light-section props (:kind target) (:entity target))
                         :clips (clips-section props (:ids target))
                         :track (track-section props (:entity target))
                         (timeline-section props))}})
