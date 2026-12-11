;; EVIDENCE for plans/2026-12-02-performance-recording/04-replay-and-automation.md@e842569c
;; (PR-P), the review of 2026-12-03. Not part of the test suite and not on any
;; classpath.
;;
;; A PROTOTYPE of the plan's replay rules (pulses-at, the join, automation-at,
;; thin), written here only to check the plan's tables: it is not the plan's
;; implementation. It checks
;;   1. §7.3's three tables (a show's presses, continued holds, the loop seam),
;;      and its :cue rule: a recorded clip pulses at its origin, start − offset,
;;      when that lies inside it (a clip extended earlier, a split, a short one);
;;   2. the rule for a show that hasn't wrapped against the live code: the same
;;      presses stamped by pulses/stamp at their beats and read by pulses/view
;;      give the same view, over 200 seeded random shows;
;;   3. §7.4's join row;
;;   4. §7.6's automation-at table;
;;   5. §7.6's thin table, with thin measuring each sample's distance in value
;;      (vertical), and the row where classic RDP's perpendicular distance
;;      would drop a 5 % error.
;; Pure: no app, no JavaFX, nothing timed.
;;
;; Run from the repo root (macOS Apple silicon; :win, :linux or :mac elsewhere):
;;   clj -M:mac-arm plans/2026-12-02-performance-recording/probes/review-pr-p_tables.clj

(ns probes.review-pr-p-tables
  (:require [laser-show.animation.pulses :as pulses]))

(def ^:private eps 1e-9)
(def ^:private released? #{:hit :accent :flash})
(def ^:private failures (atom 0))

(defn- close? [a b]
  (cond
    (and (number? a) (number? b)) (< (Math/abs (- (double a) (double b))) 1e-6)
    (and (map? a) (map? b)) (and (= (set (keys a)) (set (keys b)))
                                 (every? #(close? (get a %) (get b %)) (keys a)))
    (and (sequential? a) (sequential? b)) (and (= (count a) (count b)) (every? true? (map close? a b)))
    :else (= a b)))

(defn- check [label expected actual]
  (if (close? expected actual)
    (println "PROBE ok  " label)
    (do (swap! failures inc)
        (println "PROBE FAIL" label "\n   expected" (pr-str expected) "\n   actual  " (pr-str actual)))))


;; PROTOTYPE: a source's view at beat from its playing presses (by start),
;; the continued holds whose press doesn't play, and the loop once wrapped

(defn- source-view
  [source presses holds beat ms-per-beat looping]
  (let [beat (double beat)
        aged (fn [p i age end-age] (assoc p :i i :age age :end-age end-age))
        cands (if-let [{:keys [ls le len]} looping]
                ;; wrapped: only presses that start inside the loop; those after
                ;; the beat are one loop length older
                (for [[i {:keys [start end] :as p}] (map-indexed vector presses)
                      :when (and (>= start ls) (< start le))]
                  (if (<= start (+ beat eps))
                    (aged p i (- beat start) (- beat end))
                    (aged p i (+ (- beat start) len) (+ (- beat end) len))))
                (for [[i {:keys [start end] :as p}] (map-indexed vector presses)
                      :when (<= start (+ beat eps))]
                  (aged p i (- beat start) (- beat end))))
        hold-cands (for [{:keys [start end] :as h} holds
                         :when (<= start (+ beat eps))]
                     (assoc h :age (- beat start) :end-age (- beat end)))
        newest-press (first (sort-by :age cands))
        newest-hold (first (sort-by :age hold-cands))
        newest (if (and newest-press newest-hold)
                 (if (<= (:age newest-hold) (:age newest-press)) newest-hold newest-press)
                 (or newest-press newest-hold))]
    (when newest
      (let [r? (released? source)
            held? (boolean (and r? (neg? (double (:end-age newest)))))]
        {:count (if newest-press (inc (long (:i newest-press))) 0)
         :beats (:age newest)
         :ms (* (double (:age newest)) ms-per-beat)
         :held? held?
         :since-release (when (and r? (not held?)) (:end-age newest))
         :recent (vec (take pulses/max-recent (sort (map :age cands))))}))))

(defn- newer [a b] (if (<= (double (:beats a)) (double (:beats b))) a b))

(defn- with-any [v]
  (let [roles (keep v [:hit :accent :flash])]
    (cond-> v
      (seq roles) (assoc :any (assoc (select-keys (reduce newer roles) [:beats :ms :held? :since-release])
                                     :count (transduce (map :count) + roles)
                                     :recent (vec (take pulses/max-recent (sort (mapcat :recent roles)))))))))

(defn- pulses-at
  "index: {source {:presses [{:start :end}] :holds [{:start :end}]}}"
  [index beat {:keys [bpm wrapped? loop]}]
  (let [ms-per-beat (/ 60000.0 (double bpm))
        looping (when (and wrapped? (:enabled? loop) (pos? (double (:duration loop))))
                  {:ls (double (:start loop)) :le (+ (double (:start loop)) (double (:duration loop)))
                   :len (double (:duration loop))})]
    (with-any
      (reduce-kv (fn [acc source {:keys [presses holds]}]
                   (if-let [s (source-view source presses holds beat ms-per-beat looping)]
                     (assoc acc source s)
                     acc))
                 {}
                 index))))

(defn- presses-of [& spans]
  (mapv (fn [[s d]] {:start (double s) :end (+ (double s) (double d))}) spans))


;; 1. §7.3's tables

(defn- cue-origins
  "PROTOTYPE: the :cue presses of clips: each recorded clip's origin, start −
   offset, when it lies inside the clip (offset <= 0, the origin before its end)."
  [clips]
  (vec (sort (for [{:keys [start dur offset recorded?]} clips
                   :let [origin (- (double start) (double (or offset 0.0)))]
                   :when (and recorded? (<= (double start) origin) (< origin (+ (double start) (double dur))))]
               origin))))

(defn- cue-table []
  (let [v2 {:start 2.5 :dur 1.5 :offset -0.5 :recorded? true}]   ; recorded at 3.0, extended to 2.5
    (check "7.3 :cue origins of S's clips: v1 1.0, v2 3.0; v3 (cut), h1 (hand-made), bd (offset) none"
           [1.0 3.0]
           (cue-origins [{:start 1.0 :dur 1.0 :recorded? true} v2
                         {:start 3.5 :dur 0.5 :offset 0.5 :recorded? true}
                         {:start 0.0 :dur 4.0}
                         {:start 0.0 :dur 8.0 :offset 37.25 :recorded? true}]))
    (check "7.3 v2 split at 2.75: only the second half holds 3.0"
           [3.0]
           (cue-origins [{:start 2.5 :dur 0.25 :offset -0.5 :recorded? true}
                         {:start 2.75 :dur 1.25 :offset -0.25 :recorded? true}]))
    (check "7.3 v2 with its end dragged back to 3.0: draws nothing, pulses nothing"
           []
           (cue-origins [(assoc v2 :dur 0.5)]))))

(defn- table-1 []
  ;; S, 120 BPM, no loop. Playing: p1 HIT [1.0 +0.25), p2 HIT [3.0 +0.5), p3 FLASH
  ;; [2.0 +2.0); c0 the first vibe at 0.0 (:pulse? false: a HIT made it current),
  ;; c1 a vibe change at 8.0; :cue from v1 at 1.0 and v2 at 3.0. Not playing or not
  ;; pulsing: m1 (muted), v3 (an offset), h1 (hand-made), c0.
  (let [index {:hit {:presses (presses-of [1.0 0.25] [3.0 0.5])}
               :flash {:presses (presses-of [2.0 2.0])}
               :vibe {:presses (presses-of [8.0 0.0625])}
               :cue {:presses (presses-of [1.0 0.0] [3.0 0.0])}}
        at #(pulses-at index % {:bpm 120.0})]
    (check "7.3 S at 0.5: nothing" {} (at 0.5))
    (check "7.3 S at 1.1 :hit" {:count 1 :beats 0.1 :ms 50.0 :held? true :since-release nil :recent [0.1]} (:hit (at 1.1)))
    (check "7.3 S at 1.1 :cue" {:count 1 :beats 0.1 :ms 50.0 :held? false :since-release nil :recent [0.1]} (:cue (at 1.1)))
    (check "7.3 S at 2.5 :hit" {:count 1 :beats 1.5 :ms 750.0 :held? false :since-release 1.25 :recent [1.5]} (:hit (at 2.5)))
    (check "7.3 S at 2.5 :flash" {:count 1 :beats 0.5 :ms 250.0 :held? true :since-release nil :recent [0.5]} (:flash (at 2.5)))
    (check "7.3 S at 2.75 :hit" {:count 1 :beats 1.75 :ms 875.0 :held? false :since-release 1.5 :recent [1.75]} (:hit (at 2.75)))
    (check "7.3 S at 2.75 :flash" {:count 1 :beats 0.75 :ms 375.0 :held? true :since-release nil :recent [0.75]} (:flash (at 2.75)))
    (check "7.3 S at 2.75 :cue (v2 extended to 2.5, its origin 3.0 not reached)" {:count 1 :beats 1.75 :ms 875.0 :held? false :since-release nil :recent [1.75]} (:cue (at 2.75)))
    (check "7.3 S at 3.2 :hit" {:count 2 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 2.2]} (:hit (at 3.2)))
    (check "7.3 S at 3.2 :flash" {:count 1 :beats 1.2 :ms 600.0 :held? true :since-release nil :recent [1.2]} (:flash (at 3.2)))
    (check "7.3 S at 3.2 :cue" {:count 2 :beats 0.2 :ms 100.0 :held? false :since-release nil :recent [0.2 2.2]} (:cue (at 3.2)))
    (check "7.3 S at 3.2 :any" {:count 3 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 1.2 2.2]} (:any (at 3.2)))
    (check "7.3 S at 4.5 :hit" {:count 2 :beats 1.5 :ms 750.0 :held? false :since-release 1.0 :recent [1.5 3.5]} (:hit (at 4.5)))
    (check "7.3 S at 4.5 :flash" {:count 1 :beats 2.5 :ms 1250.0 :held? false :since-release 0.5 :recent [2.5]} (:flash (at 4.5)))
    (check "7.3 S at 4.5 :cue (v3 isn't a start)" {:count 2 :beats 1.5 :ms 750.0 :held? false :since-release nil :recent [1.5 3.5]} (:cue (at 4.5)))
    (check "7.3 S at 9.0 :vibe (c0 pulses nothing)" {:count 1 :beats 1.0 :ms 500.0 :held? false :since-release nil :recent [1.0]} (:vibe (at 9.0)))
    (check "7.3 S at 9.0 :hit :beats" 6.0 (:beats (:hit (at 9.0))))
    (check "7.3 S at 9.0 :flash :beats" 7.0 (:beats (:flash (at 9.0))))))

(defn- table-2 []
  ;; FLASH p0 at 2.0 (0.5 long), p8 [6.0 +2.0) cut at 8.0, c8 [8.0 +1.0) continues
  ;; it: p8's hold lasts to 9.0. Without p8 on the main lane, c8 is a hold from 8.0.
  (let [with-p8 {:flash {:presses [{:start 2.0 :end 2.5} {:start 6.0 :end 9.0}]}}
        without {:flash {:presses [{:start 2.0 :end 2.5}] :holds [{:start 8.0 :end 9.0}]}}]
    (check "7.3 holds at 8.5, p8 plays" {:count 2 :beats 2.5 :ms 1250.0 :held? true :since-release nil :recent [2.5 6.5]}
           (:flash (pulses-at with-p8 8.5 {:bpm 120.0})))
    (check "7.3 holds at 9.5, p8 plays" {:count 2 :beats 3.5 :ms 1750.0 :held? false :since-release 0.5 :recent [3.5 7.5]}
           (:flash (pulses-at with-p8 9.5 {:bpm 120.0})))
    (check "7.3 holds at 8.5, p8 doesn't play" {:count 1 :beats 0.5 :ms 250.0 :held? true :since-release nil :recent [6.5]}
           (:flash (pulses-at without 8.5 {:bpm 120.0})))))

(defn- table-3 []
  ;; loop [0 4), HIT at 1.0 and 3.75, each 0.25 long
  (let [index {:hit {:presses (presses-of [1.0 0.25] [3.75 0.25])}}
        lp {:enabled? true :start 0.0 :duration 4.0}
        at (fn [b w] (:hit (pulses-at index b {:bpm 120.0 :wrapped? w :loop lp})))]
    (check "7.3 loop 3.9" {:count 2 :beats 0.15 :ms 75.0 :held? true :since-release nil :recent [0.15 2.9]} (at 3.9 false))
    (check "7.3 loop 0.5 first time" nil (at 0.5 false))
    (check "7.3 loop 0.5 wrapped" {:count 2 :beats 0.75 :ms 375.0 :held? false :since-release 0.5 :recent [0.75 3.5]} (at 0.5 true))
    (check "7.3 loop 1.5 wrapped" {:count 1 :beats 0.5 :ms 250.0 :held? false :since-release 0.25 :recent [0.5 1.75]} (at 1.5 true))
    ;; the review's added row: loop [4 8), a HIT before the loop at 3.9 doesn't
    ;; count once wrapped, so 7.8's tail from the cycle before is the newest
    (let [index {:hit {:presses (presses-of [3.9 0.5] [7.8 0.1])}}
          lp {:enabled? true :start 4.0 :duration 4.0}]
      (check "review: loop [4 8) at 4.2 wrapped, the press before the loop left out"
             {:count 2 :beats 0.4 :ms 200.0 :held? false :since-release 0.3 :recent [0.4]}
             (:hit (pulses-at index 4.2 {:bpm 120.0 :wrapped? true :loop lp})))
      (check "review: the same, first time round: the press before the loop is the newest"
             {:count 1 :beats 0.3 :ms 150.0 :held? true :since-release nil :recent [0.3]}
             (:hit (pulses-at index 4.2 {:bpm 120.0 :wrapped? false :loop lp}))))
    ;; a loop switched off after a wrap: :wrapped? is ignored
    (check "review: loop off, wrapped? ignored"
           {:count 1 :beats 0.5 :ms 250.0 :held? false :since-release 0.25 :recent [0.5]}
           (:hit (pulses-at index 1.5 {:bpm 120.0 :wrapped? true :loop (assoc lp :enabled? false)})))))


;; 2. Not wrapped: the prototype against the live stamps

(defn- rng [seed] (java.util.Random. (long seed)))

(defn- random-show [^java.util.Random r]
  (into {}
        (for [source [:hit :accent :flash :vibe :cue]
              :let [n (.nextInt r 8)
                    starts (loop [t (* 0.25 (.nextInt r 8)) acc []]
                             (if (= n (count acc)) acc
                                 (let [d (if (released? source) (* 0.0625 (inc (.nextInt r 24))) 0.0)]
                                   (recur (+ t d (* 0.0625 (inc (.nextInt r 32)))) (conj acc [t d])))))]
              :when (seq starts)]
          [source {:presses (apply presses-of starts)}])))

(defn- live-view
  "The same presses pressed live at their beats: pulses/stamp at each press and
   release, in order, then pulses/view at beat, the pulse clock at 120 BPM."
  [index beat]
  (let [events (sort-by (juxt first #(if (= :release (second %)) 0 1))
                        (for [[source {:keys [presses]}] index
                              [i {:keys [start end]}] (map-indexed vector presses)
                              ev (cond-> [[start :press source (inc i)]]
                                   (released? source) (conj [end :release source (inc i)]))
                              :when (<= (first ev) (+ beat eps))]
                          ev))
        clock (fn [b] {:accumulated-beats b :accumulated-ms (* b 500.0)})
        [stamps _] (reduce (fn [[stamps app] [b kind source id]]
                             (let [app (if (= :press kind)
                                         (assoc app source (cond-> {:id id} (released? source) (assoc :held? true)))
                                         (assoc-in app [source :held?] false))]
                               [(pulses/stamp stamps app (clock b)) app]))
                           [{} {}]
                           events)]
    (pulses/view stamps (clock beat))))

(defn- oracle-sweep []
  (let [bad (for [seed (range 1 201)
                  :let [r (rng seed)
                        index (random-show r)]
                  i (range 12)
                  :let [beat (* 0.03125 (.nextInt r 400))
                        mine (pulses-at index beat {:bpm 120.0})
                        live (live-view index beat)]
                  :when (not (close? live mine))]
              {:seed seed :beat beat :live live :mine mine})]
    (if (empty? bad)
      (println "PROBE ok   not wrapped: the prototype equals pulses/stamp + pulses/view, 200 seeds x 12 beats")
      (do (swap! failures inc)
          (println "PROBE FAIL not wrapped vs live, first:" (pr-str (first bad)))))))


;; 3. §7.4's join

(defn- join-source [a b]
  (cond
    (nil? a) b
    (nil? b) a
    :else (assoc (select-keys (newer a b) [:beats :ms :held? :since-release])
                 :count (+ (long (:count a)) (long (:count b)))
                 :recent (vec (take pulses/max-recent (sort (concat (:recent a) (:recent b))))))))

(defn- join-views [live show]
  (if (empty? show)
    live
    (with-any (reduce-kv (fn [acc source s] (assoc acc source (join-source (get acc source) s)))
                         (dissoc live :any)
                         (dissoc show :any)))))

(defn- join-table []
  (let [live {:hit {:count 40 :beats 2.0 :ms 1000.0 :held? false :since-release 1.9 :recent [2.0 2.5]}
              :vibe {:count 1 :beats 9.0 :ms 4500.0 :held? false :since-release nil :recent [9.0]}}
        show {:hit {:count 2 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 2.2]}
              :cue {:count 2 :beats 0.2 :ms 100.0 :held? false :since-release nil :recent [0.2 2.2]}}
        joined (join-views live show)]
    (check "7.4 :hit" {:count 42 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 2.0 2.2 2.5]} (:hit joined))
    (check "7.4 :vibe, live only" (:vibe live) (:vibe joined))
    (check "7.4 :cue, show only" (:cue show) (:cue joined))
    (check "7.4 empty show gives live itself" true (identical? live (join-views live {})))))


;; 4. §7.6's automation-at

(defn- value-at [points own]
  (let [own (double own)
        [b0 v0] (first points)
        [bn vn] (peek points)]
    (cond
      (<= own (double b0)) (double v0)
      (>= own (double bn)) (double vn)
      :else (let [[[ba va] [bb vb]] (first (filter (fn [[[ba] [bb]]] (and (<= ba own) (< own bb)))
                                                  (partition 2 1 points)))]
              (+ va (* (- vb va) (/ (- own ba) (- bb ba))))))))

(defn- automation-at [items beat]
  (let [beat (double beat)]
    (reduce (fn [acc slot]
              (let [playing (filter #(and (= slot (:slot %))
                                          (<= (:start %) (+ beat eps))
                                          (< beat (+ (:start %) (:duration %))))
                                    items)
                    ;; the later start wins; equal starts, the later in the show's items
                    winner (last (sort-by :start playing))]
                (cond-> acc
                  winner (assoc slot (value-at (:points winner) (+ (- beat (:start winner)) (:offset winner 0.0)))))))
            {}
            [:slider-1 :slider-2])))

(defn- automation-table []
  (let [items [{:id :a1 :slot :slider-1 :start 0.0 :duration 16.0 :points [[0 1.0] [4 0.5] [8 0.5] [12 1.0]]}
               {:id :a2 :slot :slider-2 :start 4.0 :duration 8.0 :offset 2.0 :points [[0 0.0] [4 1.0]]}
               {:id :a3 :slot :slider-1 :start 6.0 :duration 2.0 :points [[0 0.2]]}]]
    (doseq [[beat expected] [[0.0 {:slider-1 1.0}] [2.0 {:slider-1 0.75}] [5.0 {:slider-1 0.5 :slider-2 0.75}]
                             [6.5 {:slider-1 0.2 :slider-2 1.0}] [14.0 {:slider-1 1.0}] [16.0 {}]]]
      (check (str "7.6 automation at " beat) expected (automation-at items beat)))))


;; 5. thin: Ramer-Douglas-Peucker on the distance in value

(defn- thin [samples epsilon]
  (letfn [(rdp [pts]
            (let [[x0 y0] (first pts)
                  [x1 y1] (peek pts)
                  dev (fn [[x y]] (Math/abs (- (double y)
                                               (if (== x1 x0) (double y0)
                                                   (+ y0 (* (- y1 y0) (/ (- x x0) (- x1 x0))))))))
                  inner (subvec pts 1 (dec (count pts)))]
              (if (empty? inner)
                [(first pts) (peek pts)]
                (let [[i d] (apply max-key second (map-indexed (fn [i p] [i (dev p)]) inner))]
                  (if (> d epsilon)
                    (let [k (inc i)]
                      (into (pop (rdp (subvec pts 0 (inc k)))) (rdp (subvec pts k))))
                    [(first pts) (peek pts)])))))]
    (if (<= (count samples) 2) (vec samples) (rdp (vec samples)))))

(defn- perpendicular [[x0 y0] [x1 y1] [x y]]
  (/ (Math/abs (- (* (- x1 x0) (- y0 y)) (* (- x0 x) (- y1 y0))))
     (Math/hypot (- x1 x0) (- y1 y0))))

(defn- thin-table []
  (doseq [[samples expected] [[[[0 0.5] [1 0.5] [2 0.5]] [[0 0.5] [2 0.5]]]
                              [[[0 0.0] [1 0.25] [2 0.5] [3 0.75] [4 1.0]] [[0 0.0] [4 1.0]]]
                              [[[0 0.0] [1 0.0] [1.0167 1.0] [2 1.0]] [[0 0.0] [1 0.0] [1.0167 1.0] [2 1.0]]]
                              [[[0 0.5] [1 0.502] [2 0.5]] [[0 0.5] [2 0.5]]]
                              [[[0 0.5] [1 0.505] [2 0.5]] [[0 0.5] [1 0.505] [2 0.5]]]
                              [[[0 0.0] [0.0333 0.55] [0.0667 1.0]] [[0 0.0] [0.0333 0.55] [0.0667 1.0]]]
                              [[[0 0.3]] [[0 0.3]]]]]
    (check (str "7.6 thin " (pr-str samples)) expected (thin samples 0.004)))
  (println "PROBE the steep row: vertical miss"
           (format "%.4f" (Math/abs (- 0.55 (* 1.0 (/ 0.0333 0.0667)))))
           "perpendicular miss" (format "%.4f" (perpendicular [0 0.0] [0.0667 1.0] [0.0333 0.55]))
           "(classic RDP would drop it at ε 0.004)"))


(defn -main []
  (cue-table)
  (table-1)
  (table-2)
  (table-3)
  (oracle-sweep)
  (join-table)
  (automation-table)
  (thin-table)
  (println "PROBE failures:" @failures))

(-main)
(shutdown-agents)
(System/exit 0)
