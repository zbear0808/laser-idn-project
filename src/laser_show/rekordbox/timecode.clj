(ns laser-show.rekordbox.timecode
  "Timecode slots for an imported set list. Pure. A chosen show gets
   tc-start = slot + anchor-ms/1000, the slots :hour-per-track (n:00:00:00),
   :back-to-back (from 01:00:00:00, gap and whole minutes) or :none. A row
   is refused, with a sentence, as timeline.shows refuses it: no locked BPM
   or length, past 24:00:00:00, or an overlap."
  (:require [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.timeline.model :as model]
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
(def bad-start "Its timecode start can't be read.")

(defn length-s
  "The show's length in seconds at its locked tempo (the span of
   shows/tc-range, whatever its own start: the import gives it a new one),
   or nil without a :timeline/tempo-bpm or with no length."
  [show]
  (when-let [{:keys [start end]} (shows/tc-range (dissoc show :timeline/tc-start))]
    (- (double end) (double start))))

(defn- ceil-minute [s]
  (* 60.0 (Math/ceil (- (/ (double s) 60.0) 1e-9))))

(defn- format-start [s fps] (tc/format-tc (tc/seconds->tc s fps)))

(defn- overlap-reason
  [{:keys [what] :as other} fps]
  (str "Overlaps " what " (" (shows/tc-range-text (assoc other :fps (or (:fps other) fps))) ")"))

(defn- own-problem
  [show]
  (case (:reason (shows/timecode-problem {::self (dissoc show :timeline/tc-start)} ::self))
    :no-bpm needs-bpm
    :empty empty-show
    nil))

(defn- chosen-key [row] (get-in row [:choice :show-id]))

(defn- candidates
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
                                                     :anchor-s (/ (model/anchor-ms show) 1000.0)
                                                     :length (length-s show)}))))))
                {:seen #{} :out []}
                (sort-by :index rows))))

(defn- following-ranges
  [shows]
  (vec (for [[k show] (sort-by (comp str key) shows)
             :when (= :mtc (:timeline/chase show))
             :let [r (shows/tc-range show)]
             :when r]
         (assoc r :key k :what (str "'" (shows/title show) "'")))))

(defn- place
  [{:keys [anchor-s length] :as c} slot past-24h]
  (let [start (+ (double slot) anchor-s)
        end (+ start length)]
    (cond
      (>= start (- day-s eps)) (assoc c :reason past-24h)
      (> end (+ day-s eps)) (assoc c :reason runs-past-24h)
      :else (assoc c :start start :end end :what (str "track " (inc (long (:index c))))))))

(defn- overlapped [c ranges]
  (u/seek #(and (not= (:key c) (:key %)) (shows/tc-overlap? c %)) ranges))

(defn- keep-first
  [cands taken]
  (reduce (fn [kept c] (if (overlapped c (concat taken kept)) kept (conj kept c))) [] cands))

(defn- ranges-after
  [moved cands following]
  (concat (remove (comp moved :key) following)
          (filter (comp moved :key) cands)))

(defn- refuse-until-settled
  [cands following]
  (let [chosen (into #{} (map :key) cands)
        outside (remove (comp chosen :key) following)]
    (loop [kept (keep-first cands outside)
           before cands]
      (let [moved (into #{} (map :key) kept)
            gone (into #{} (comp (map :key) (remove moved)) before)
            back (filterv (comp gone :key) following)]
        (if (empty? back)
          moved
          (recur (filterv #(not (overlapped % back)) kept) kept))))))

(defn- move-into-free-slots
  [moved cands following]
  (loop [moved moved]
    (let [ranges (ranges-after moved cands following)]
      (if-let [c (u/seek #(not (or (moved (:key %)) (overlapped % ranges))) cands)]
        (recur (conj moved (:key c)))
        moved))))

(defn- check-overlaps
  [placed following fps]
  (let [cands (vec (remove :reason placed))
        moved (-> (refuse-until-settled cands following)
                  (move-into-free-slots cands following))
        ranges (ranges-after moved cands following)]
    (map #(if (or (:reason %) (moved (:key %)))
            %
            (assoc % :reason (overlap-reason (overlapped % ranges) fps)))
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
  "{:assignments {show-key tc-start-seconds} :refused [{:index :reason} …]} for
   the shows rows chose, by opts {:scheme :gap-s :fps}, refusals in row order. A
   refused show that follows timecode keeps its old range, which counts as taken."
  [rows shows {:keys [scheme gap-s fps]}]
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
          following (following-ranges shows)
          checked (check-overlaps (if (= :hour-per-track scheme) (reverse placed) placed) following fps)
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
                   (str (format-start s fps) "  " (or title shows/untitled)
                        (when-not (str/blank? artist) (str " — " artist)))))))
       (str/join "\n")))
