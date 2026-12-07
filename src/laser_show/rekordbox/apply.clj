(ns laser-show.rekordbox.apply
  "Apply an import's rows to the shows. Pure.
   
   Shows are a map {show-key show}; the keys are opaque, so new shows get
   theirs from the caller's :new-key-fn (the import's handler passes
   random-uuid, the library's ids). Only show-level keys are written: a
   show's :items and :tracks are never changed."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.rekordbox.match :as match]
            [laser-show.rekordbox.timecode :as rtc]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]))

(defn- present [s]
  (when (some? s)
    (let [v (str/trim (str s))]
      (when-not (str/blank? v) v))))

(defn track-bpm
  "The track's BPM as a show's tempo (model/clamp-tempo), or nil when it has
   none: not a number, not positive, NaN or an infinity (an XML's
   AverageBpm=\"Infinity\" reads as one, rekordbox/xml.clj)."
  [track]
  (let [b (:bpm track)]
    (when (and (number? b) (pos? (double b)) (Double/isFinite (double b)))
      (model/clamp-tempo b))))

(defn anchor-ms
  "Track time of show beat 0, in ms (RK-5, Q-3), first that applies:
   1. the show's own :show/anchor-ms (a re-import keeps it, nudges too);
   2. its :timeline/tc-start minus the whole hour, so an alignment typed
      by hand is kept (3600.12 → 120.0);
   3. the track's first downbeat, :first-beat-ms;
   4. 0.
   show is nil for a new show. A value that isn't a finite number is skipped."
  [show track]
  (if-let [anchor (cue-timing/finite (:show/anchor-ms show))]
    anchor
    (if-let [tc-start (cue-timing/finite (:timeline/tc-start show))]
      (/ (Math/round (* 1e6 (mod (double tc-start) 3600.0))) 1000.0)
      (or (cue-timing/finite (:first-beat-ms track)) 0.0))))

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
  "An empty show for a track (Q-4), made as the Shows tab's New Show makes
   one (shows/new-show: a Default folder holding one track to put clips
   on), with the track's title as its name (else the file's, else
   \"Untitled\"), its info, BPM, identity, the first downbeat as its anchor
   and the track's length in beats."
  [track]
  (let [anchor (anchor-ms nil track)
        bpm (track-bpm track)
        length (track-length-beats track anchor bpm)
        info (show-info track)
        file (some-> (present (:usb-path track)) (str/split #"/") last)]
    (model/normalize-timeline-cue
     (cond-> (assoc (shows/new-show {:name (or (present (:title track)) file)})
                    :show/track (match/track-identity track)
                    :show/anchor-ms anchor)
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

(def needs-track
  "Why a show can't follow the CDJs without an identity (RK-8)."
  "Needs a track. Import it from rekordbox first.")

(defn follow-djlink
  "The shows rows chose (rows with :choice {:show-id k}, k in shows) that
   can follow the CDJs (RK-8): {:followers [k …] :refused [{:index
   :reason}]}. A show must pass the Shows library's own rule
   (shows/djlink-problem: a :show/track, a locked BPM, a length); a second
   row with the same show is refused as rtc/assign does. In row order."
  [rows shows]
  (:out (reduce (fn [{:keys [seen] :as acc} row]
                  (let [k (get-in row [:choice :show-id])
                        show (get shows k)
                        refuse #(update-in acc [:out :refused] conj {:index (:index row) :reason %})]
                    (cond
                      (or (nil? k) (nil? show)) acc
                      (seen k) (refuse "Another row has this show.")
                      :else
                      (if-let [{:keys [reason]} (shows/djlink-problem show)]
                        (refuse (case reason
                                  :no-track needs-track
                                  :no-bpm rtc/needs-bpm
                                  rtc/empty-show))
                        (-> acc
                            (update :seen conj k)
                            (update-in [:out :followers] conj k))))))
                {:seen #{} :out {:followers [] :refused []}}
                (sort-by :index rows))))

(defn- sync-result
  "What the sync choice does to the resolved rows' shows: rtc/assign for a
   timecode scheme, follow-djlink for :djlink ({:assignments {} :refused
   :followers}), nothing for :none."
  [rows shows {:keys [scheme] :as timecode}]
  (if (= :djlink scheme)
    (assoc (follow-djlink rows shows) :assignments {})
    (rtc/assign rows shows (or timecode {:scheme :none}))))
(defn apply-import
  "Apply the dialog's rows to shows ({show-key show}). Each row's :choice:
   - {:show-id k}  update that show (update-show); a show already chosen
                   by an earlier row, or not in shows, skips the row
   - :new          add (new-show track) under (new-key-fn n), n counting
                   the shows created so far from 0
   - :skip or nil  nothing
   opts: {:new-key-fn (fn [n] key)
          :timecode {:scheme :hour-per-track|:back-to-back|:djlink|:none
                     :gap-s :fps}}.
   With a timecode scheme, the assigned shows get :timeline/tc-start,
   :timeline/chase :mtc and :timeline/tc-fps (rekordbox.timecode/assign).
   With :djlink, the shows that can follow the CDJs (follow-djlink) get
   :timeline/chase :djlink, their timecode start kept.
   
   Returns {:shows shows' :created [key …] :counts {:matched :created :skipped}
            :rows rows-with-resolved-choices
            :timecode {:assignments :refused (:followers with :djlink)}}.
   For a preview, call it with a :new-key-fn of placeholder keys."
  [shows rows {:keys [new-key-fn timecode]}]
  (let [{:keys [shows created counts rows]} (apply-rows shows rows new-key-fn)
        tc-result (sync-result rows shows timecode)
        fps (or (some #(when (== % (double (:fps timecode 0))) (:fps timecode)) tc/frame-rates) 30)
        shows (reduce #(update %1 %2 model/apply-op {:op :set-chase :source :djlink})
                      shows (:followers tc-result))]
    {:shows (write-timecode shows (:assignments tc-result) fps)
     :created created
     :counts counts
     :rows rows
     :timecode tc-result}))

(defn preview
  "What applying rows would do now, for the dialog (its TC column, counts
   and offset list): apply-import with placeholder keys [::new n] for the
   shows it would create. nil rows: an empty preview."
  [shows rows timecode]
  (apply-import (or shows {}) (or rows []) {:new-key-fn (fn [n] [::new n]) :timecode timecode}))
