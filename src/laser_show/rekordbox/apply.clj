(ns laser-show.rekordbox.apply
  "Apply an import's rows to the shows. Pure.
   
   Shows are a map {show-key show}; the keys are opaque, so new shows get
   theirs from the caller's :new-key-fn. Only show-level keys are written:
   a show's :items and :tracks are never changed."
  (:require [clojure.string :as str]
            [laser-show.rekordbox.match :as match]
            [laser-show.rekordbox.timecode :as rtc]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.timecode :as tc]))

(defn- present [s]
  (when (some? s)
    (let [v (str/trim (str s))]
      (when-not (str/blank? v) v))))

(defn track-bpm
  "The track's BPM, or nil when it has none."
  [track]
  (let [b (:bpm track)]
    (when (and (number? b) (pos? (double b))) (double b))))

(defn anchor-ms
  "Track time of show beat 0, in ms (RK-5, Q-3), first that applies:
   1. the show's own :show/anchor-ms (a re-import keeps it, nudges too);
   2. its :timeline/tc-start minus the whole hour, so an alignment typed
      by hand is kept (3600.12 → 120.0);
   3. the track's first downbeat, :first-beat-ms;
   4. 0.
   show is nil for a new show."
  [show track]
  (let [tc-start (:timeline/tc-start show)]
    (cond
      (number? (:show/anchor-ms show)) (double (:show/anchor-ms show))
      (number? tc-start) (/ (Math/round (* 1e6 (mod (double tc-start) 3600.0))) 1000.0)
      (number? (:first-beat-ms track)) (double (:first-beat-ms track))
      :else 0.0)))

(defn track-length-beats
  "Beats from the anchor to the end of the track at bpm, or nil."
  [track anchor bpm]
  (when-let [d (:duration-ms track)]
    (when bpm
      (let [b (tc/seconds->beats (/ (- (double d) (double anchor)) 1000.0) bpm)]
        (when (pos? b) b)))))

(defn show-info
  "{:artist :album :key :genre} from the track, trimmed, blanks left out."
  [track]
  (into {} (keep (fn [k] (when-let [v (present (get track k))] [k v]))) [:artist :album :key :genre]))

(defn tempo-difference
  "{:show-bpm :track-bpm} when the show's locked tempo and the track's BPM
   differ, for the dialog to show (RK-6); else nil."
  [show track]
  (let [s (:timeline/tempo-bpm show)
        t (track-bpm track)]
    (when (and s t (> (Math/abs (- (double s) t)) 0.005))
      {:show-bpm s :track-bpm t})))

(defn new-show
  "An empty show for a track (Q-4): its title, info, BPM, identity, the
   first downbeat as its anchor and the track's length in beats, with one
   empty track to put clips on."
  [track]
  (let [anchor (anchor-ms nil track)
        bpm (track-bpm track)
        length (track-length-beats track anchor bpm)
        info (show-info track)
        file (some-> (present (:usb-path track)) (str/split #"/") last)]
    (model/normalize-timeline-cue
     (cond-> {:name (or (present (:title track)) file "Untitled")
              :editor-type :timeline
              :items []
              :tracks [(model/create-track {:name "Track 1" :color (model/palette-color 0)})]
              :show/track (match/track-identity track)
              :show/anchor-ms anchor}
       bpm (assoc :timeline/tempo-bpm bpm)
       length (assoc :timeline/length length)
       (seq info) (assoc :show/info info)))))

(defn- same-recording?
  "The row's matcher found this show by identity, so the stored identity
   can keep fields this source lacks (an XML has no signature)."
  [row k]
  (and (= :matched (get-in row [:match :status])) (= k (get-in row [:match :show-id]))))

(defn update-show
  "An existing show chosen by row: its :show/track, :show/anchor-ms and,
   only when it has none, :timeline/tempo-bpm (RK-6)."
  [show row k]
  (let [track (:track row)
        ident (match/track-identity track)
        bpm (track-bpm track)]
    (cond-> (assoc show
                   :show/track (if (same-recording? row k) (merge (:show/track show) ident) ident)
                   :show/anchor-ms (anchor-ms show track))
      (and bpm (nil? (:timeline/tempo-bpm show))) (assoc :timeline/tempo-bpm bpm))))

(defn- apply-rows [shows rows new-key-fn]
  (reduce
   (fn [{:keys [used] :as acc} row]
     (let [choice (:choice row)
           k (:show-id choice)]
       (cond
         (and k (contains? (:shows acc) k) (not (used k)))
         (-> acc
             (update-in [:shows k] update-show row k)
             (update :used conj k)
             (update :rows conj (assoc row :choice {:show-id k}))
             (update-in [:counts :matched] inc))

         (and (= :new choice) (:track row))
         (let [nk (if new-key-fn
                    (new-key-fn (count (:created acc)))
                    (throw (ex-info "apply-import needs :new-key-fn to create shows" {:row (:index row)})))]
           (when (contains? (:shows acc) nk)
             (throw (ex-info "apply-import: :new-key-fn gave a key already in use" {:key nk})))
           (-> acc
               (assoc-in [:shows nk] (new-show (:track row)))
               (update :used conj nk)
               (update :created conj nk)
               (update :rows conj (assoc row :choice {:show-id nk}))
               (update-in [:counts :created] inc)))

         :else
         (-> acc
             (update :rows conj (assoc row :choice :skip))
             (update-in [:counts :skipped] inc)))))
   {:shows shows :used #{} :created [] :rows []
    :counts {:matched 0 :created 0 :skipped 0}}
   (sort-by :index rows)))

(defn- write-timecode [shows assignments fps]
  (reduce-kv (fn [acc k s]
               (update acc k assoc :timeline/tc-start s :timeline/chase :mtc :timeline/tc-fps fps))
             shows
             assignments))

(defn apply-import
  "Apply the dialog's rows to shows ({show-key show}). Each row's :choice:
   - {:show-id k}  update that show (update-show); a show already chosen
                   by an earlier row, or not in shows, skips the row
   - :new          add (new-show track) under (new-key-fn n), n counting
                   the shows created so far from 0
   - :skip or nil  nothing
   opts: {:new-key-fn (fn [n] key)
          :timecode {:scheme :hour-per-track|:back-to-back|:none :gap-s :fps}}.
   With a timecode scheme, the assigned shows get :timeline/tc-start,
   :timeline/chase :mtc and :timeline/tc-fps (rekordbox.timecode/assign).
   
   Returns {:shows shows' :created [key …] :counts {:matched :created :skipped}
            :rows rows-with-resolved-choices :timecode {:assignments :refused}}.
   For a preview, call it with a :new-key-fn of placeholder keys."
  [shows rows {:keys [new-key-fn timecode]}]
  (let [{:keys [shows created counts rows]} (apply-rows shows rows new-key-fn)
        tc-result (rtc/assign rows shows (or timecode {:scheme :none}))
        fps (or (some #(when (== % (double (:fps timecode 0))) (:fps timecode)) tc/frame-rates) 30)]
    {:shows (write-timecode shows (:assignments tc-result) fps)
     :created created
     :counts counts
     :rows rows
     :timecode tc-result}))
