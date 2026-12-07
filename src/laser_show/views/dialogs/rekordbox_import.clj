(ns laser-show.views.dialogs.rekordbox-import
  "File → Import from rekordbox… (plans/2026-11-25-rekordbox-cdj-sync@639000ae 02
   R2-R3): read a USB stick or an XML export, pick a playlist, a show per
   track, and how the shows sync (timecode one hour per track or back to
   back, follow the CDJs, or as they are), then Apply as one undo step.

   State: [:ui :dialogs :rekordbox-import] (events/handlers/
   rekordbox_import.clj); the subs/rekordbox-import-* selectors."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.subs :as subs]
            [laser-show.timeline.timecode :as tc]
            [laser-show.views.dialogs.common :as common]))


(defn- label
  ([id text classes] (label id text classes nil))
  ([id text classes width]
   (cond-> {:fx/type :label :text (or text "") :style-class classes :min-width :use-pref-size}
     id (assoc :id id)
     width (assoc :pref-width width :min-width width :max-width width))))

(defn- tip [desc text]
  (cond-> desc
    (seq text) (assoc :tooltip {:fx/type :tooltip :text text})))


;; Source


(defn- source-text [{:keys [source reading? library]}]
  (let [{:keys [kind path]} source
        what (case kind :usb "USB stick" :xml "rekordbox XML" nil)]
    (cond
      (and reading? path) (str "Reading " path "…")
      (and library path) (str what ": " path)
      :else "Choose a USB stick (its top folder) or a rekordbox XML export.")))

(defn- source-bar [{:keys [fx/context]}]
  (let [{:keys [reading? library error] :as d} (fx/sub-ctx context subs/rekordbox-import)
        warnings (:warnings library)]
    {:fx/type :v-box
     :spacing 4
     :children
     (cond-> [{:fx/type :h-box
               :spacing 8
               :alignment :center-left
               :children [{:fx/type :button
                           :id "rekordbox-import-choose-usb"
                           :text "Choose USB…"
                           :style-class ["button-secondary"]
                           :min-width :use-pref-size
                           :disable (boolean reading?)
                           :on-action {:event/type :rekordbox-import/choose-usb}}
                          {:fx/type :button
                           :id "rekordbox-import-choose-xml"
                           :text "Choose XML…"
                           :style-class ["button-secondary"]
                           :min-width :use-pref-size
                           :disable (boolean reading?)
                           :on-action {:event/type :rekordbox-import/choose-xml}}
                          (label "rekordbox-import-source" (source-text d)
                                 [(if library "rk-source" "rk-source-empty")])]}]
       (seq warnings) (conj (assoc (label "rekordbox-import-warnings" (str/join " " warnings) ["rk-warning"])
                                   :wrap-text true :min-height :use-pref-size))
       error (conj (assoc (label "rekordbox-import-error" error ["rk-error"])
                          :wrap-text true :min-height :use-pref-size)))}))


;; Playlists


(defn- playlist-node-id [id]
  (if (vector? id)
    (str "rekordbox-history-" (second id))
    (str "rekordbox-playlist-" id)))

(defn- playlist-entry
  "A folder's or the History heading's label, or a playlist's button,
   indented by its depth (on a box around it: the stylesheets' padding
   would win over the control's own)."
  [{:keys [id name depth folder? heading? count selected?]}]
  {:fx/type :h-box
   :padding {:left (* 14 depth)}
   :children [(if folder?
                (label (when-not heading? (str "rekordbox-folder-" id)) (str (if heading? "" "▸ ") name) ["rk-folder"])
                {:fx/type :button
                 :id (playlist-node-id id)
                 :text (str name "  (" count ")")
                 :style-class (cond-> ["rk-playlist"] selected? (conj "rk-playlist-selected"))
                 :h-box/hgrow :always
                 :max-width Double/MAX_VALUE
                 :on-action {:event/type :rekordbox-import/select-playlist :playlist-id id}})]})

(defn- playlists-pane [{:keys [fx/context]}]
  (let [entries (fx/sub-ctx context subs/rekordbox-import-playlists)]
    {:fx/type :v-box
     :spacing 4
     :pref-width 230
     :min-width 180
     :children [(label nil "PLAYLISTS" ["rk-section-label"])
                {:fx/type :scroll-pane
                 :id "rekordbox-import-playlists"
                 :style-class ["rk-pane"]
                 :fit-to-width true
                 :v-box/vgrow :always
                 :content {:fx/type :v-box
                           :spacing 1
                           :padding 4
                           :children (if (seq entries)
                                       (mapv playlist-entry entries)
                                       [(label nil "No library read yet." ["rk-placeholder"])])}}]}))


;; Rows


(def ^:private columns
  [[:number "#" 28] [:title "Title" 190] [:artist "Artist" 120] [:bpm "BPM" 58] [:length "Length" 52]
   [:show "Show" 190] [:status "Status" 124] [:sync "Sync" 104]])

(defn- header-row []
  {:fx/type :h-box
   :spacing 6
   :padding {:left 6 :right 6}
   :children (mapv (fn [[_ text w]] (label nil text ["rk-header-cell"] w)) columns)})

(defn- width-of [k] (some (fn [[c _ w]] (when (= c k) w)) columns))

(defn- row-id [index part] (str "rekordbox-row-" index "-" part))

(defn- show-cell [{:keys [index options selected tempo]}]
  {:fx/type :h-box
   :spacing 4
   :alignment :center-left
   :pref-width (width-of :show) :min-width (width-of :show) :max-width (width-of :show)
   :children (cond-> [{:fx/type :combo-box
                       :id (row-id index "show")
                       :h-box/hgrow :always
                       :max-width Double/MAX_VALUE
                       :items options
                       :value selected
                       :prompt-text "Pick a show…"
                       :button-cell (fn [o] {:text (if o (:name o) "Pick a show…")})
                       :cell-factory {:fx/cell-type :list-cell
                                      :describe (fn [o] {:text (:name o "")})}
                       :on-value-changed {:event/type :rekordbox-import/set-row :index index}}]
               tempo (conj (tip (label (row-id index "tempo") (str "⚠ " (format "%.2f" (double (:show-bpm tempo))))
                                       ["rk-tempo-flag"])
                                (str "The show is locked at " (format "%.2f" (double (:show-bpm tempo)))
                                     " BPM; the track is " (format "%.2f" (double (:track-bpm tempo)))
                                     ". The import keeps the show's tempo."))))})

(defn- status-chip [{:keys [index status]}]
  {:fx/type :h-box
   :alignment :center-left
   :pref-width (width-of :status) :min-width (width-of :status) :max-width (width-of :status)
   :children [(tip (label (row-id index "status") (:text status)
                          ["rk-chip" (str "rk-chip-" (name (:kind status)))])
                   (:tip status))]})

(defn- sync-cell [{:keys [index sync]}]
  (tip (assoc (label (row-id index "sync") (:text sync) [(if (:refused? sync) "rk-refused" "rk-tc")] (width-of :sync))
              :text-overrun :ellipsis)
       (when (:refused? sync) (:text sync))))

(defn- import-row [{:keys [index number title artist bpm length] :as r}]
  {:fx/type :h-box
   :id (str "rekordbox-row-" index)
   :spacing 6
   :alignment :center-left
   :style-class ["rk-row"]
   :children [(label nil (str number) ["rk-cell-muted"] (width-of :number))
              (tip (label (row-id index "title") title ["rk-cell"] (width-of :title)) title)
              (label (row-id index "artist") artist ["rk-cell"] (width-of :artist))
              (label (row-id index "bpm") (or bpm "—") [(if bpm "rk-cell" "rk-cell-muted")] (width-of :bpm))
              (label (row-id index "length") (or length "—") ["rk-cell"] (width-of :length))
              (show-cell r)
              (status-chip r)
              (sync-cell r)]})

(defn- rows-pane [{:keys [fx/context]}]
  (let [{:keys [playlist-id reading? library]} (fx/sub-ctx context subs/rekordbox-import)
        rows (fx/sub-ctx context subs/rekordbox-import-rows)
        placeholder (cond
                      (and reading? playlist-id) "Reading the playlist's beat grids…"
                      (nil? library) "Read a library to see its playlists."
                      (nil? playlist-id) "Pick a playlist."
                      :else "This playlist has no tracks in the library.")]
    {:fx/type :v-box
     :spacing 4
     :children [(label nil "TRACKS" ["rk-section-label"])
                {:fx/type :scroll-pane
                 :id "rekordbox-import-rows"
                 :style-class ["rk-pane"]
                 :fit-to-width true
                 :v-box/vgrow :always
                 :content {:fx/type :v-box
                           :children (into [(header-row)]
                                           (if (seq rows)
                                             ;; Keyed by playlist: a new playlist's rows are new
                                             ;; controls, so no combo carries an old row's value
                                             (map #(assoc (import-row %) :fx/key [playlist-id (:index %)]) rows)
                                             [(assoc (label "rekordbox-import-placeholder" placeholder ["rk-placeholder"])
                                                     :padding 8)]))}}]}))


;; Sync


(def ^:private scheme-texts
  [[:hour-per-track "Timecode: one hour per track"]
   [:back-to-back "Timecode: back to back"]
   [:djlink "Follow the CDJs"]
   [:none "Leave as is"]])

(def ^:private scheme-tips
  {:hour-per-track "Track n starts at n:00:00:00, as TimecodeLink and Beat Link Trigger send it."
   :back-to-back "From 01:00:00:00, each track at the next whole minute after the one before, plus the gap."
   :djlink "Each show plays when its track plays on a CDJ (Settings → CDJ network)."
   :none "The shows keep how they sync now."})

(def ^:private gaps [0 2 5 10 15 30])

(defn- sync-section [{:keys [fx/context]}]
  (let [{{:keys [scheme gap-s fps]} :timecode} (fx/sub-ctx context subs/rekordbox-import)
        {:keys [offsets?]} (fx/sub-ctx context subs/rekordbox-import-summary)
        timecode? (contains? #{:hour-per-track :back-to-back} scheme)]
    {:fx/type :v-box
     :spacing 6
     :style-class ["rk-sync"]
     :children
     [(label nil "SYNC" ["rk-section-label"])
      {:fx/type :h-box
       :spacing 14
       :alignment :center-left
       :children (mapv (fn [[s text]]
                         (tip {:fx/type :radio-button
                               :id (str "rekordbox-sync-" (name s))
                               :text text
                               :selected (= s scheme)
                               :on-action {:event/type :rekordbox-import/set-timecode :scheme s}}
                              (scheme-tips s)))
                       scheme-texts)}
      {:fx/type :h-box
       :spacing 8
       :alignment :center-left
       :children (cond-> []
                   (= :back-to-back scheme)
                   (into [(label nil "Gap" ["label-secondary"])
                          {:fx/type :combo-box
                           :id "rekordbox-sync-gap"
                           :items gaps
                           :value (or gap-s 0)
                           :button-cell (fn [g] {:text (str g " s")})
                           :cell-factory {:fx/cell-type :list-cell :describe (fn [g] {:text (str g " s")})}
                           :on-value-changed {:event/type :rekordbox-import/set-timecode :key :gap-s}}])
                   timecode?
                   (into [(label nil "Frame rate" ["label-secondary"])
                          {:fx/type :combo-box
                           :id "rekordbox-sync-fps"
                           :items tc/frame-rates
                           :value (or fps 30)
                           :button-cell (fn [f] {:text (str f " fps")})
                           :cell-factory {:fx/cell-type :list-cell :describe (fn [f] {:text (str f " fps")})}
                           :on-value-changed {:event/type :rekordbox-import/set-timecode :key :fps}}
                          (tip {:fx/type :button
                                :id "rekordbox-copy-offsets"
                                :text "Copy offset list"
                                :style-class ["button-secondary"]
                                :disable (not offsets?)
                                :on-action {:event/type :rekordbox-import/copy-offset-list}}
                               "Each track's TC start and title, to type into your timecode program.")]))}]}))


;; The dialog


(defn- footer [{:keys [fx/context]}]
  (let [{:keys [text can-apply?]} (fx/sub-ctx context subs/rekordbox-import-summary)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [(label "rekordbox-import-summary" text ["rk-summary"])
                {:fx/type :region :h-box/hgrow :always}
                {:fx/type :button
                 :id "rekordbox-import-cancel"
                 :text "Cancel"
                 :cancel-button true
                 :style-class ["button-secondary"]
                 :on-action {:event/type :rekordbox-import/close}}
                {:fx/type :button
                 :id "rekordbox-import-apply"
                 :text "Apply"
                 :default-button true
                 :disable (not can-apply?)
                 :style-class ["button-primary"]
                 :on-action {:event/type :rekordbox-import/apply}}]}))

(defn- content [_]
  {:fx/type :v-box
   :id "rekordbox-import-dialog"
   :spacing 10
   :padding 16
   :style-class ["container-primary" "rk-import-root"]
   :children [{:fx/type source-bar}
              {:fx/type :h-box
               :spacing 10
               :v-box/vgrow :always
               ;; A component's own :h-box/hgrow isn't its parent's to read:
               ;; the stack pane grows, and the rows fill it
               :children [{:fx/type playlists-pane}
                          {:fx/type :stack-pane
                           :h-box/hgrow :always
                           :children [{:fx/type rows-pane}]}]}
              {:fx/type sync-section}
              {:fx/type footer}]})

(defn rekordbox-import-dialog
  "The import's window. Closing it is Cancel: what was read is let go of."
  [_]
  {:fx/type common/dialog-stage
   :dialog-id :rekordbox-import
   :title "Import from rekordbox"
   :width 1200
   :height 700
   :min-width 900
   :min-height 480
   :on-close-request {:event/type :rekordbox-import/close}
   :content {:fx/type content}})
