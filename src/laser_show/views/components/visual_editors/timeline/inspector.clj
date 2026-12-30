(ns laser-show.views.components.visual-editors.timeline.inspector
  "Timeline inspector: the properties column at the left of the bottom detail
   panel. Shows the selected clip, clips, track or folder, or the timeline
   when nothing is selected; their effects sit next to it (device-chain)."
  (:require [laser-show.views.components.text :as text]
            [clj-font-awesome.core :as fa]
            [clojure.string :as str]
            [cljfx.api :as fx]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.presets :as presets]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.common.text :as phrases]
            [laser-show.subs :as subs]
            [laser-show.subs.shows :as show-subs]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.clip-settings :as clip-settings]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.timecode :as tc]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.figure-view :as figure-view]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.views.components.show-sync :as show-sync]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.components.visual-editors.timeline.notes :as notes]
            [laser-show.views.components.visual-editors.timeline.toolbar :as toolbar]
            [laser-show.views.components.visual-editors.timeline.viewport :as viewport]))

(defn- op-event [show-id op]
  {:event/type :timeline/apply-op :show-id show-id :op op})

(defn- apply-op! [show-id op]
  (events/dispatch! (op-event show-id op)))

(defn- title [text] {:fx/type :label :id "timeline-inspector-title" :text text :style-class "section-title"})
(defn- field-label [text] {:fx/type :label :text text :style-class "field-label"})

(def ^:private field-classes
  ["text-input" "text-field"])

(defn- beats-field
  [{:keys [id value mixed? floor event-for]}]
  (let [value (double (or value 0.0))]
    {:fx/type commit-field/commit-field
     :id id
     :text (if mixed? param-controls/mixed-text (format "%.2f" value))
     :pref-width 80
     :style-class field-classes
     :on-commit (fn [typed]
                  (when-let [beats (phrases/parse-number-text typed floor nil false)]
                    (when (or mixed? (not= beats value))
                      (event-for beats))))}))

(defn- leaf-tracks [tracks]
  (filterv model/leaf-track? (tree-seq model/track-group? #(:items % []) {:type :group :items tracks})))

(defn selection-target
  "What the detail panel and browser act on: {:kind :clip}, {:kind :press, :blackout or :note},
   {:kind :clips :ids}, {:kind :track} or {:kind :timeline}."
  [cue selection selected-track-id]
  (let [items (vec (:items cue))
        tracks (vec (:tracks cue))
        found (fn [kind coll id]
                (if-let [path (chains/find-path-by-id coll id)]
                  {:kind kind :entity (get-in coll path) :path path}
                  {:kind :timeline}))]
    (cond
      (= 1 (count selection))
      (let [{:keys [entity] :as t} (found :clip items (first selection))]
        (cond-> t
          (contains? takes/no-own-light-types (:type entity)) (assoc :kind (:type entity))))
      (> (count selection) 1) {:kind :clips :ids selection}
      selected-track-id (found :track tracks selected-track-id)
      :else {:kind :timeline})))

(defn- clip-name [clip]
  (or (phrases/own-name clip) (presets/item-name clip) "Clip"))

(defn target-name
  "Short label for a selection-target."
  [{:keys [kind entity ids]}]
  (case kind
    :clip (clip-name entity)
    :press "Press"
    :blackout "Blackout"
    :note "Note"
    :clips (str (count ids) " clips")
    :track (:name entity (if (model/track-group? entity) "Folder" "Track"))
    "Timeline"))

(defn- take-text
  [track clip]
  (let [ts (:takes track)]
    (if-let [k (:take-id clip)]
      (some->> (takes/take-name ts k) (str "On "))
      (some->> (get-in clip [:take/source :take-id]) (takes/take-name ts) (str "From ")))))

(defn- length-field
  [show-id id {:keys [ids beats mixed?]}]
  (beats-field {:id id
                :value beats
                :mixed? mixed?
                :floor takes/min-clip-length
                :event-for (fn [v] (op-event show-id {:op :trim-end :clip-ids ids :length v :snap? false}))}))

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
              (assoc (length-field show-id "timeline-clip-length" {:ids #{(:id item)} :beats (model/clip-length item)})
                     :grid-pane/row 1 :grid-pane/column 1)]})

(defn- track-text [track] (:name track "Track"))

(defn- track-combo
  [show-id tracks item]
  (let [leaves (leaf-tracks tracks)]
    (text/combo {:fx/type :combo-box
                 :items leaves
                 :value (or (u/seek #(= (:id %) (:track-id item)) leaves) (model/find-track tracks (:track-id item)))
                 :max-width Double/MAX_VALUE
                 :on-value-changed (fn [t]
                                     (when (and t (not= (:id t) (:track-id item)))
                                       (apply-op! show-id {:op :set-clip-track :clip-id (:id item) :track-id (:id t)})))}
                track-text)))

(defn- clip-section
  [{:keys [show-id tracks explain]} clip]
  (let [track (model/find-track tracks (:track-id clip))
        take-label (take-text track clip)]
    [(title (if (= :fx (:type clip)) "FX" "CLIP"))
     {:fx/type :label
      :text (clip-name clip)
      :style-class "tl-inspector-name"}
     (if take-label
       {:fx/type :label :id "timeline-clip-take" :text take-label :style-class "tl-field-value"}
       {:fx/type :region :managed false})
     (timing-grid show-id clip "Length")
     (field-label "Track")
     (track-combo show-id tracks clip)
     (if (= :fx (:type clip))
       {:fx/type :region :managed false}
       {:fx/type target-control/target-field
      :id "target-chip-clip"
      :from-id "target-from-clip"
      :scope :clip
      :own (:target clip)
      :inherited (get-in explain [:item-inherits (:id clip)])
      :on-set {:event/type :timeline/set-clip-target :show-id show-id :clip-ids #{(:id clip)}}
      :tooltip "Where this clip goes"})]))

(def ^:private figure-side 160)

(defn- preset-settings
  [show-id {:keys [ids preset-id values parameters mixed]}]
  (let [preset-def (presets/presets-by-id preset-id)
        target {:show-id show-id :clip-ids ids}
        look (when (and (:looks preset-def) (nil? parameters))
               [{:fx/type figure-view/looks-strip :preset-id preset-id
                 :event {:event/type :timeline/apply-clip-look :show-id show-id :clip-id (first ids)}}
                {:fx/type figure-view/figure :preset-id preset-id :params values :side figure-side}])]
    {:fx/type :v-box
     :spacing 6
     :children (into (vec look)
                     (param-controls/preset-param-sections
                      (u/assoc-some preset-def :parameters parameters)
                      values
                      {:on-change-event (assoc target :event/type :timeline/update-clip-param)
                       :on-text-event (assoc target :event/type :timeline/update-clip-param)
                       :on-color-event (assoc target :event/type :timeline/update-clip-color)
                       :mixed mixed
                       :label-width (if (:sections preset-def) 100 param-controls/default-label-width)}))}))

(defn- preset-fold
  [{:keys [fx/context show-id settings]}]
  (let [open? (fx/sub-ctx context subs/panel-shown? :timeline/preset)]
    {:fx/type :v-box
     :spacing 6
     :children (cond-> [{:fx/type :button
                         :id "timeline-preset-fold"
                         :style-class ["button" "tl-fold"]
                         :focus-traversable false
                         :graphic {:fx/type fa/icon :name (if open? :chevron-down :chevron-right) :size 10}
                         :text (str (:name (presets/presets-by-id (:preset-id settings))) " settings")
                         :on-action {:event/type (if open? :ui/hide-panel :ui/show-panel) :panel :timeline/preset}}]
                 open? (conj (preset-settings show-id settings)))}))

(defn- settings-of
  [item]
  (when (and (= :preset (:type item)) (presets/presets-by-id (:preset-id item)))
    {:ids #{(:id item)} :preset-id (:preset-id item) :values (:params item)}))

(defn- preset-section
  [show-id settings]
  (when settings
    [{:fx/type preset-fold :show-id show-id :settings settings}]))

(def ^:private rows-drawn 100)

(defn- cue-row
  [item]
  (if (chains/group? item)
    {:id (:id item) :name (clip-name item) :off? (false? (:enabled? item)) :opens? false
     :holds (phrases/count-text (count (:items item)) "cue" "cues")}
    {:id (:id item) :name (clip-name item) :off? (false? (:enabled? item)) :opens? (some? (settings-of item))}))

(defn- lit-clips
  [cue]
  (filter #(and (nil? (:take-id %)) (takes/makes-light? %)) (:items cue)))

(defn contents
  "What a selection-target holds one level down, for its list: {:kind :cues, :clips or :tracks
   :total :rows}: a group clip's items, a track's clips by start (no take lanes, no presses or
   notes), a folder's tracks and folders. Nil for any other."
  [cue {:keys [kind entity]}]
  (cond
    (and (= :clip kind) (chains/group? entity))
    {:kind :cues :total (count (:items entity)) :rows (mapv cue-row (:items entity))}

    (and (= :track kind) (model/track-group? entity))
    (let [clip-counts (frequencies (map :track-id (lit-clips cue)))]
      {:kind :tracks
       :total (count (:items entity))
       :rows (mapv (fn [{:keys [id items] :as track}]
                     {:id id
                      :name (target-name {:kind :track :entity track})
                      :holds (if (model/track-group? track)
                               (phrases/count-text (count items) "track" "tracks")
                               (phrases/count-text (get clip-counts id 0) "clip" "clips"))})
                   (:items entity))})

    (= :track kind)
    (let [clips (sort-by model/clip-start (filter #(= (:id entity) (:track-id %)) (lit-clips cue)))]
      {:kind :clips
       :total (count clips)
       :rows (mapv (fn [clip]
                     {:id (:id clip) :name (clip-name clip) :start (model/clip-start clip)
                      :at (toolbar/bar-beat-sub (model/clip-start clip)) :off? (true? (:muted? clip))})
                   clips)})))

(defn- contents-row
  [{:keys [id name at holds off?]} selected? on-action]
  {:fx/type :button
   :fx/key id
   :id (str "timeline-content-" (text/id-text id))
   :text name
   :content-display :graphic-only
   :max-width Double/MAX_VALUE
   :focus-traversable false
   :style-class (cond-> ["button" "compact" "tl-browser-item"] selected? (conj "tl-browser-item-selected"))
   :graphic {:fx/type :h-box
             :spacing 8
             :alignment :center-left
             :children (cond-> [{:fx/type :label :text name :max-width Double/MAX_VALUE :h-box/hgrow :always
                                 :style-class "tl-field-value"}]
                         off? (conj (field-label "off"))
                         (or at holds) (conj (assoc (field-label (or at holds)) :min-width :use-pref-size)))}
   :on-action on-action})

(defn- row-action
  [{:keys [show-id viewport swap-state]} kind {:keys [id start opens?]}]
  (case kind
    :clips (fn [_]
             (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [id] :mode :replace})
             (viewport/reveal-beat! viewport start))
    :tracks {:event/type :timeline/select-track :show-id show-id :track-id id}
    :cues (fn [_] (when opens? (swap-state update :open #(when (not= id %) id))))))

(defn- contents-body
  [{:keys [show-id entity held state] :as props}]
  (let [{:keys [kind total rows]} held
        opened (when (= :cues kind)
                 (u/seek #(= (:open state) (:id %)) (:items entity)))
        left (- (long total) (long rows-drawn))]
    {:fx/type :v-box
     :id "timeline-contents"
     :spacing 2
     :children (cond-> [(assoc (title (str (str/upper-case (name kind)) " · " total)) :id "timeline-contents-title")]
                 true (into (mapcat (fn [{:keys [id] :as row}]
                                      (let [open? (and opened (= id (:id opened)))]
                                        (cond-> [(contents-row row open? (row-action props kind row))]
                                          open? (conj {:fx/type :v-box
                                                       :fx/key [:settings id]
                                                       :padding {:left 12 :top 4 :bottom 6}
                                                       :children [(preset-settings show-id (settings-of opened))]})))))
                            (take rows-drawn rows))
                 (empty? rows) (conj (field-label (str "No " (name kind))))
                 (pos? left) (conj (assoc (field-label (str "and " left " more, on the track")) :id "timeline-contents-more")))}))

(defn- contents-list
  [{:keys [entity] :as props}]
  {:fx/type fx/ext-state
   :initial-state {:of (:id entity) :open nil}
   :desc (assoc (dissoc props :fx/context) :fx/type contents-body)})

(defn- contents-section
  [{:keys [show-id cue target viewport]}]
  (when-let [held (contents cue target)]
    [{:fx/type contents-list :show-id show-id :entity (:entity target) :held held :viewport viewport}]))

(defn- no-light-section
  [{:keys [show-id tracks]} kind item]
  (let [take-label (take-text (model/find-track tracks (:track-id item)) item)]
    (cond-> [(title (if (= :press kind) "PRESS" "BLACKOUT"))]
      (= :press kind)
      (conj {:fx/type :label :id "timeline-press-role" :style-class "tl-inspector-name"
             :text (str "Role: " (some-> (:role item) name))})
      take-label
      (conj {:fx/type :label :id "timeline-clip-take" :text take-label :style-class "tl-field-value"})
      true
      (conj (timing-grid show-id item (if (= :press kind) "Held" "Length"))))))

(defn- convert-controls
  [{:keys [show-id browser-selected]} n]
  (let [ready? (notes/becomes-clip? browser-selected)]
    [{:fx/type :button
      :id "timeline-convert-notes"
      :text (str "Convert " (phrases/count-text n "Note" "Notes")
                 (when ready? (str " to " (:name browser-selected))))
      :disable (not ready?)
      :style-class ["button"]
      :on-action (notes/convert-event show-id browser-selected)}
     {:fx/type :label
      :id "timeline-convert-hint"
      :style-class "field-label"
      :wrap-text true
      :text "Select a preset or grid cue in the browser, or drag one onto a note. A note makes no light until then."}]))

(defn- note-section
  [{:keys [show-id tracks] :as props} item]
  (into [(title "MIDI NOTE")
         {:fx/type :label :id "timeline-note-text" :text (notes/note-text item) :style-class "tl-inspector-name"}
         (timing-grid show-id item "Length")
         (field-label "Track")
         (track-combo show-id tracks item)]
        (convert-controls props 1)))

(defn- clips-color-row
  [show-id {:keys [ids values mixed?]} total]
  {:fx/type :h-box
   :spacing 8
   :alignment :center-left
   :children (cond-> [(field-label "Color")
                      {:fx/type param-controls/color-picker
                       :id "timeline-clips-color"
                       :current-params values
                       :mixed? mixed?
                       :event {:event/type :timeline/update-clip-color :show-id show-id :clip-ids ids}
                       :pref-width 100}]
               mixed? (conj (field-label param-controls/mixed-text))
               (< (count ids) total) (conj (assoc (field-label (str (count ids) " of " total " clips"))
                                                  :id "timeline-clips-color-count")))})

(defn- clips-section [{:keys [show-id cue explain] :as props} clip-ids]
  (let [n (count (notes/selected-notes cue clip-ids))
        {:keys [length target color params] total :count} (clip-settings/shared cue clip-ids explain)]
    (cond-> [(title "CLIPS")
             {:fx/type :label :text (str (count clip-ids) " clips selected") :style-class "tl-inspector-name"}]
      length (conj {:fx/type :h-box
                    :spacing 8
                    :alignment :center-left
                    :children [(field-label "Length") (length-field show-id "timeline-clips-length" length)]})
      target (conj {:fx/type target-control/target-field
                    :id "target-chip-clips"
                    :from-id "target-from-clips"
                    :scope :clip
                    :own (:own target)
                    :inherited (:inherited target)
                    :mixed? (:mixed? target)
                    :on-set {:event/type :timeline/set-clip-target :show-id show-id :clip-ids (:ids target)}
                    :tooltip "Where these clips go"})
      color (conj (clips-color-row show-id color total))
      params (into (preset-section show-id params))
      (pos? n) (into (convert-controls props n))
      true (conj {:fx/type :button
                  :text "Delete"
                  :style-class ["button"]
                  :on-action {:event/type :timeline/delete-selection :show-id show-id}}))))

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
                                 :style-class (cond-> ["button" "tl-swatch"] (= hex (:color track)) (conj "tl-swatch-selected"))
                                 :style (str "-fx-background-color: " hex ";")
                                 :on-action (op-event show-id {:op :set-track-color :track-id (:id track) :color hex})})
                              model/track-palette)}]))))

(defn- fps-name [f] (if (tc/drop-frame? f) "29.97 DF" (str f)))

(defn- mtc-rate-warning
  [{:keys [fx/context fps]}]
  (let [incoming (:fps (fx/sub-ctx context timeline-subs/timecode-status))
        mismatch? (and incoming (not (== (double incoming) (double fps))))]
    {:fx/type :label
     :id "timeline-mtc-rate-warning"
     :style-class "label-warning"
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
  (let [problem (fx/sub-ctx context show-subs/show-cdj-problem show-id)]
    {:fx/type :label
     :id "timeline-cdj-problem"
     :style-class "label-warning"
     :wrap-text true
     :visible (some? problem)
     :managed (some? problem)
     :text (case (:reason problem)
             :no-track "Needs a track to follow the CDJs: import it from rekordbox (File menu)."
             :no-bpm "Lock the tempo to follow the CDJs."
             "")}))

(defn- alignment-section
  [{:keys [fx/context show-id]}]
  (let [{:keys [anchor-ms track bpm]} (fx/sub-ctx context show-subs/show-alignment show-id)]
    {:fx/type :v-box
     :spacing 4
     :children [(field-label "Alignment")
                {:fx/type :label
                 :id "timeline-alignment-anchor"
                 :style-class "shows-anchor"
                 :text (str "Beat 0 at " (show-sync/anchor-text anchor-ms))}
                {:fx/type :label
                 :id "timeline-alignment-track"
                 :style-class (if track "shows-track" "field-label")
                 :wrap-text true
                 :text (if track (show-sync/track-text track) "No track")}
                {:fx/type :label
                 :id "timeline-alignment-hint"
                 :style-class "field-label"
                 :wrap-text true
                 :visible (nil? track)
                 :managed (nil? track)
                 :text "Import from rekordbox (File menu) to bind one"}
                (show-sync/nudge-buttons {:id-prefix "timeline-nudge" :show-id show-id :bpm bpm})
                {:fx/type :label
                 :id "timeline-nudge-beat-hint"
                 :style-class "field-label"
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
  (let [problem (when-not (= :djlink (fx/sub-ctx context show-subs/show-sync show-id))
                  (fx/sub-ctx context show-subs/show-timecode-problem show-id))
        with-title (when-let [w (:with problem)]
                     (shows/title (fx/sub-val context get-in [:chains :shows w])))]
    {:fx/type :label
     :id "timeline-tc-problem"
     :style-class "label-warning"
     :wrap-text true
     :visible (some? problem)
     :managed (some? problem)
     :text (if problem (tc-problem-text problem with-title) "")}))

(defn- timeline-section [{:keys [show-id cue global-bpm]}]
  (let [enabled? (:enabled? (:loop cue))
        whole (model/whole-loop cue)
        {:keys [start duration] :as loop-range} (if (model/loop-brace cue)
                                                  (select-keys (:loop cue) [:start :duration])
                                                  whole)
        loop-event (fn [edit] (op-event show-id (merge {:op :set-loop} loop-range edit)))
        loop-start-event (fn [new-start]
                           (let [room (if whole (- (double (:duration whole)) (double new-start)) 0.0)]
                             (loop-event (cond-> {:start new-start}
                                           (>= room takes/min-clip-length) (assoc :duration (min (double duration) room))))))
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
                 (cell 0 1 (beats-field {:id "timeline-length" :value length :floor takes/min-clip-length
                                         :event-for #(op-event show-id {:op :set-length :beats % :snap? false})}))
                 (cell 0 2 {:fx/type :button
                            :id "timeline-length-auto"
                            :text "Auto"
                            :disable (nil? explicit)
                            :style-class ["button" "quiet"]
                            :tooltip {:fx/type :tooltip :text "End at the last clip"}
                            :on-action (op-event show-id {:op :set-length :beats nil})})
                 (cell 1 0 (field-label "Tempo"))
                 (cell 1 1 (if locked
                             (beats-field {:id "timeline-tempo-bpm" :value locked
                                           :event-for #(op-event show-id {:op :set-tempo :bpm %})})
                             {:fx/type :label :text (format "follows %.1f" (double global-bpm))
                              :style-class "tl-field-value"}))
                 (cell 1 2 {:fx/type :button
                            :id "timeline-tempo-lock-button"
                            :text (if locked "Follow" "Lock")
                            :style-class ["button" "quiet"]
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
                 (cell 3 1 (text/combo {:fx/type :combo-box
                                        :id "timeline-tc-fps"
                                        :items tc/frame-rates
                                        :value fps
                                        :on-value-changed {:event/type :timeline/set-tc-fps :show-id show-id}}
                                       fps-name))
                 (cell 4 0 (field-label "Follow"))
                 (cell 4 1 (assoc (chase-toggle show-id chase) :grid-pane/column-span 2))]}
     {:fx/type mtc-rate-warning :fps fps}
     {:fx/type tc-problem-hint :show-id show-id}
     {:fx/type cdj-problem-hint :show-id show-id}
     {:fx/type alignment-section :show-id show-id}
     {:fx/type :check-box
      :id "timeline-loop"
      :text "Loop"
      :selected (boolean enabled?)
      :disable (nil? whole)
      :tooltip {:fx/type :tooltip :text (if whole "Loop the show" "Nothing to loop yet")}
      :on-action {:event/type :timeline/toggle-loop :show-id show-id}}
     {:fx/type :grid-pane
      :hgap 8 :vgap 6
      :children [(cell 0 0 (field-label "Loop start"))
                 (cell 0 1 (beats-field {:id "timeline-loop-start" :value start :floor 0.0
                                         :event-for loop-start-event}))
                 (cell 1 0 (field-label "Loop length"))
                 (cell 1 1 (beats-field {:id "timeline-loop-length" :value duration :floor takes/min-clip-length
                                         :event-for #(loop-event {:duration %})}))]}
     {:fx/type :label
      :text (str "Without a loop the timeline stops at its end. Lock the tempo for pre-recorded shows "
                 "so beats map to fixed times. Click or drag the ruler to move the cursor; Space plays from it.")
      :wrap-text true
      :style-class "field-label"}]))

(defn inspector
  "Props: :show-id :cue (the show) :tracks :explain (how the show's levels
   resolve: routing-subs/target-explain) :target (selection-target) :global-bpm
   :browser-selected (what a note converts to) :viewport (timeline.viewport's)"
  [{:keys [target] :as props}]
  {:fx/type :scroll-pane
   :id "timeline-inspector"
   :style-class ["scroll-pane" "scroll-pane-panel"]
   :fit-to-width true
   :hbar-policy :never
   :content {:fx/type :v-box
             :style-class ["tl-inspector"]
             :children (case (:kind target)
                         :clip (-> (clip-section props (:entity target))
                                   (into (preset-section (:show-id props) (settings-of (:entity target))))
                                   (into (contents-section props)))
                         (:press :blackout) (no-light-section props (:kind target) (:entity target))
                         :note (note-section props (:entity target))
                         :clips (clips-section props (:ids target))
                         :track (into (track-section props (:entity target)) (contents-section props))
                         (timeline-section props))}})
