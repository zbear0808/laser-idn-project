(ns laser-show.rekordbox.timecode
  "Timecode slots for an imported set list (RK-7). Pure.
   
   Each show chosen by a row gets tc-start = slot + anchor-ms/1000, so a
   timecode generator's \"track starts at the slot\" lands on beat 0 at the
   track's first downbeat:
   - :hour-per-track  track n (its set-list position, index + 1) at n:00:00:00
   - :back-to-back    the first at 01:00:00:00, each next one at the previous
                      show's end plus the gap, rounded up to a whole minute
   - :none            nothing
   A row is refused, with a sentence, when its show has no locked BPM or no
   length, when it would start or run past 24:00:00:00, or when it would
   overlap another show (timeline-shows TS-6: half-open [start, end) ranges
   in plain seconds, 1 µs tolerance, no loop, no 24 h wrap). The ranges, the
   overlap test and a show's own refusal are timeline.shows' (tc-range,
   tc-overlap?, timecode-problem), so the import and the Shows tab's TC
   column refuse the same shows."
  (:require [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]))

(def day-s 86400.0)
(def ^:private eps 1e-6)

(def past-24h-hour-per-track
  "Timecode stops at 23:59:59. Use back to back for sets over 23 tracks.")
(def past-24h-back-to-back
  "Timecode stops at 23:59:59. The set is too long to fit.")
(def runs-past-24h
  "Timecode stops at 23:59:59. This show would run past it.")
(def needs-bpm "Needs a BPM.")
(def empty-show "The show is empty.")

(defn length-s
  "The show's length in seconds at its locked tempo (the span of
   shows/tc-range), or nil without a :timeline/tempo-bpm or with no length."
  [show]
  (when-let [{:keys [start end]} (shows/tc-range show)]
    (- (double end) (double start))))

(defn- ceil-minute [s]
  (* 60.0 (Math/ceil (- (/ (double s) 60.0) 1e-9))))

(defn- format-start [s fps] (tc/format-tc (tc/seconds->tc s fps)))

(defn- overlap-reason
  "Names the other range at its own fps (an external show's), else fps, as
   the Shows tab's notices write a range (shows/tc-range-text: its end the
   first frame at or after it)."
  [{:keys [what] :as other} fps]
  (str "Overlaps " what " (" (shows/tc-range-text (assoc other :fps (or (:fps other) fps))) ")"))

(defn- own-problem
  "Why show can't follow timecode at all, on its own (shows/timecode-problem
   against no other show): needs-bpm or empty-show; nil when it can."
  [show]
  (case (:reason (shows/timecode-problem {::self show} ::self))
    :no-bpm needs-bpm
    :empty empty-show
    nil))

(defn- chosen-key [row] (get-in row [:choice :show-id]))

(defn- candidates
  "One entry per row that chose a show in shows, in row order. A second
   row with the same show is refused."
  [rows shows]
  (:out (reduce (fn [{:keys [seen] :as acc} row]
                  (let [k (chosen-key row)]
                    (cond
                      (or (nil? k) (not (contains? shows k))) acc
                      (seen k) (update acc :out conj {:index (:index row) :reason "Another row has this show."})
                      :else (-> acc
                                (update :seen conj k)
                                (update :out conj (let [show (get shows k)]
                                                    {:index (:index row) :key k :show show
                                                     :anchor-s (/ (double (or (:show/anchor-ms show) 0.0)) 1000.0)
                                                     :length (length-s show)}))))))
                {:seen #{} :out []}
                (sort-by :index rows))))

(defn- external-ranges
  "Ranges of the enabled (:timeline/chase :mtc) shows no row moves."
  [shows moved]
  (vec (for [[k show] (sort-by (comp str key) shows)
             :when (and (= :mtc (:timeline/chase show)) (not (contains? moved k)))
             :let [r (shows/tc-range show)]
             :when r]
         (assoc r :what (str "'" (shows/title show) "'")))))

(defn- place
  "The candidate at slot: its range, or a refusal."
  [{:keys [anchor-s length] :as c} slot past-24h]
  (let [start (+ (double slot) anchor-s)
        end (+ start length)]
    (cond
      (>= start (- day-s eps)) (assoc c :reason past-24h)
      (> end (+ day-s eps)) (assoc c :reason runs-past-24h)
      :else (assoc c :start start :end end :what (str "track " (inc (long (:index c))))))))

(defn- check-overlaps
  "Refuse each placed candidate that overlaps a kept range. Visited in
   order; kept starts as the external ranges and grows with each pass."
  [placed external fps]
  (:out (reduce (fn [{:keys [kept] :as acc} c]
                  (if (:reason c)
                    (update acc :out conj c)
                    (if-let [other (u/seek #(shows/tc-overlap? c %) kept)]
                      (update acc :out conj (assoc c :reason (overlap-reason other fps)))
                      (-> acc (update :kept conj c) (update :out conj c)))))
                {:kept external :out []}
                placed)))

(defn- hour-per-track [cands]
  (map #(place % (* 3600.0 (inc (long (:index %)))) past-24h-hour-per-track) cands))

(defn- back-to-back [cands gap-s]
  (:out (reduce (fn [{:keys [next-slot] :as acc} c]
                  (let [p (place c next-slot past-24h-back-to-back)]
                    (cond-> (update acc :out conj p)
                      (:end p) (assoc :next-slot (ceil-minute (+ (:end p) gap-s))))))
                {:next-slot 3600.0 :out []}
                cands)))

(defn assign
  "Timecode starts for the shows rows chose (rows with :choice
   {:show-id k}, k in shows; any other row is left out). opts:
   {:scheme :hour-per-track|:back-to-back|:none :gap-s 0 :fps 30}.
   Returns {:assignments {show-key tc-start-seconds}
            :refused [{:index :reason} …]}, refusals in row order."
  [rows shows {:keys [scheme gap-s fps] :or {gap-s 0 fps 30}}]
  (if-not (#{:hour-per-track :back-to-back} scheme)
    {:assignments {} :refused []}
    (let [cands (candidates rows shows)
          unsized (keep #(when (and (:key %) (nil? (:length %)))
                           (assoc % :reason (or (own-problem (:show %)) empty-show)))
                        cands)
          sized (filter :length cands)
          placed (if (= :hour-per-track scheme)
                   (hour-per-track sized)
                   (back-to-back sized (double gap-s)))
          moved (into #{} (keep :key) cands)
          ;; Hour per track checks later rows first, so a show too long for
          ;; its hour is the one refused, not the track after it (§7)
          checked (if (= :hour-per-track scheme)
                    (reverse (check-overlaps (reverse placed) (external-ranges shows moved) fps))
                    (check-overlaps placed (external-ranges shows moved) fps))
          refusals (concat (remove :key cands)
                           unsized
                           (filter :reason checked))]
      {:assignments (into {} (comp (remove :reason) (map (juxt :key :start))) checked)
       :refused (vec (sort-by :index (map #(select-keys % [:index :reason]) refusals)))})))

(defn offset-list
  "The assigned timecodes as text for a timecode program, one line per
   row in set-list order: \"01:00:00:03  Strobe — deadmau5\"."
  [rows assignments fps]
  (->> (sort-by :index rows)
       (keep (fn [row]
               (when-let [s (get assignments (chosen-key row))]
                 (let [{:keys [title artist]} (:track row)]
                   (str (format-start s fps) "  " (or title "Untitled")
                        (when-not (str/blank? artist) (str " — " artist)))))))
       (str/join "\n")))
