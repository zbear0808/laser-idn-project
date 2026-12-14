(ns laser-show.subs.rekordbox
  "The UI's reads of the rekordbox import dialog: its playlists, rows and
   summary."
  (:require [cljfx.api :as fx]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.rekordbox.apply :as rk-apply]
            [laser-show.subs :as subs]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]))

(defn rekordbox-import
  "The import dialog's state: :source :reading? :error :library
   :playlist-id :rows :timecode."
  [context]
  (fx/sub-ctx context subs/dialog-data :rekordbox-import))

(defn rekordbox-import-playlists
  "The library's playlist tree flattened, each {:id :name :depth :folder?
   :count :selected?}, then the histories under one \"History\" heading. [] before
   a library is read."
  [context]
  (let [{:keys [library playlist-id]} (fx/sub-ctx context rekordbox-import)
        entry (fn [id p depth]
                {:id id :name (or (:name p) "Untitled") :depth depth :folder? (boolean (:folder? p))
                 :count (count (:tracks p)) :selected? (= id playlist-id)})
        walk (fn walk [nodes depth]
               (mapcat (fn [p] (cons (entry (:id p) p depth)
                                     (when (:folder? p) (walk (:children p) (inc depth)))))
                       nodes))
        histories (:histories library)]
    (u/concatv (walk (:playlists library) 0)
               (when (seq histories)
                 (cons {:id ::history :name "History" :depth 0 :folder? true :heading? true}
                       (map #(entry [:history (:id %)] % 1) histories))))))

(defn- rekordbox-import-preview
  [context]
  (let [{:keys [rows timecode]} (fx/sub-ctx context rekordbox-import)]
    (rk-apply/preview (fx/sub-val context get-in [:chains :shows]) rows timecode)))

(def ^:private match-by-text
  {:signature "Matched by signature" :isrc "Matched by ISRC" :master-id "Matched by library ID"
   :name+duration "Matched by name"})

(defn- import-status
  [{:keys [match duplicate-of]}]
  (let [{:keys [status by claimed-by]} match]
    (cond
      duplicate-of {:kind :duplicate :text "Duplicate" :tip (str "Track " (inc duplicate-of) " is the same track.")}
      claimed-by {:kind :used :text "Already used" :tip (str "Track " (inc claimed-by) " has its show.")}
      (= :matched status) {:kind :matched :text (get match-by-text by "Matched") :tip "This show was made for this track."}
      (= :suggested status) {:kind :suggested :text "Suggested"
                             :tip (if (= :show-name by)
                                    "The show's name is the track's title. Pick it to use it."
                                    "Same title, different length or version. Pick it to use it.")}
      (= :ambiguous status) {:kind :ambiguous :text "Ambiguous" :tip "More than one show fits. Pick one."}
      :else {:kind :new :text "New" :tip "No show has this track yet."})))

(defn- import-options
  [row rows library]
  (let [{:keys [show-id candidates]} (:match row)
        current (get-in row [:choice :show-id])
        taken (into #{} (keep #(when (not= (:index %) (:index row)) (get-in % [:choice :show-id]))) rows)
        ks (distinct (filter #(and (some? %) (contains? library %) (not (taken %)))
                             (concat [current show-id] candidates)))]
    (conj (mapv (fn [k] {:choice {:show-id k} :name (shows/title (get library k))}) ks)
          {:choice :new :name "New show"}
          {:choice :skip :name "Skip"})))

(defn- import-bpm-text [bpm]
  (some->> (cue-timing/tempo bpm) (format "%.2f")))

(defn- import-length-text [ms]
  (when-let [ms (cue-timing/positive ms)]
    (let [s (long (Math/round (/ (double ms) 1000.0)))]
      (format "%d:%02d" (quot s 60) (rem s 60)))))

(defn- import-sync
  [prow {:keys [scheme fps]} {:keys [assignments refused followers]}]
  (let [k (get-in prow [:choice :show-id])
        reason (some #(when (= (:index prow) (:index %)) (:reason %)) refused)]
    (cond
      reason {:text reason :refused? true}
      (nil? k) {:text "—"}
      (= :djlink scheme) {:text (if (some #{k} followers) "CDJ" "—")}
      (contains? assignments k) {:text (tc/format-tc (tc/seconds->tc (get assignments k) fps))}
      :else {:text "—"})))

(defn rekordbox-import-rows
  "One row per track of the picked playlist: {:index :number :title :artist
   :bpm :length :options :selected :status :tempo :sync}. :tempo when the show's
   locked tempo isn't the track's (RK-6)."
  [context]
  (let [{:keys [rows timecode]} (fx/sub-ctx context rekordbox-import)
        library (fx/sub-val context get-in [:chains :shows])
        preview (fx/sub-ctx context rekordbox-import-preview)
        prows (u/map-into :index (:rows preview))]
    (mapv (fn [{:keys [index track choice] :as row}]
            (let [options (import-options row rows library)
                  k (when (map? choice) (:show-id choice))]
              {:index index
               :number (inc index)
               :title (or (:title track) shows/untitled)
               :artist (:artist track)
               :bpm (import-bpm-text (:bpm track))
               :length (import-length-text (:duration-ms track))
               :options options
               :selected (u/seek #(= choice (:choice %)) options)
               :status (import-status row)
               :tempo (when-let [show (get library k)] (rk-apply/tempo-difference show track))
               :sync (import-sync (get prows index) timecode (:timecode preview))}))
          rows)))

(defn rekordbox-import-summary
  "The footer's counts, \"1 matched · 2 new · 0 skipped\", and whether
   there is anything to apply (:can-apply?) and to copy (:offsets?)."
  [context]
  (let [{:keys [rows reading?]} (fx/sub-ctx context rekordbox-import)
        {{:keys [matched created skipped]} :counts tcr :timecode} (fx/sub-ctx context rekordbox-import-preview)]
    {:text (when (seq rows) (str matched " matched · " created " new · " skipped " skipped"))
     :can-apply? (and (seq rows) (not reading?))
     :offsets? (boolean (seq (:assignments tcr)))}))
