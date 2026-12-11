;; PR-R probe (plans/2026-12-02-performance-recording/02-record.md@e842569c §1):
;; what loop-inside does to an empty show's loop, what show-time/step does to
;; a show's run (positions, a loop wrap, a :restart request, an empty show),
;; checked at 426648c2. Run from the worktree root:
;;   clojure -M:mac-arm -e '(load-file "plans/2026-12-02-performance-recording/probes/pr-r_show_time.clj")'
(require '[laser-show.timeline.model :as model]
         '[laser-show.timeline.shows :as shows]
         '[laser-show.animation.show-time :as show-time])

(defn- show [extra]
  (merge {:editor-type :timeline :tracks [{:id :t :type :track}] :items []} extra))

(println "1. loop-inside, an empty show (length 0) whose loop was just switched on:"
         (:loop (model/loop-inside (show {:loop {:enabled? false :start 0.0 :duration 8.0}})
                                   (show {:loop {:enabled? true :start 0.0 :duration 8.0}}))))
(println "2. the same with :timeline/length 16:"
         (:loop (model/loop-inside (show {:timeline/length 16.0 :loop {:enabled? false :start 0.0 :duration 8.0}})
                                   (show {:timeline/length 16.0 :loop {:enabled? true :start 0.0 :duration 8.0}}))))
(println "3. shows/new-show:" (select-keys (shows/new-show {:name "x"}) [:loop :timeline/length :items])
         "effective-length" (model/effective-length (shows/new-show {:name "x"})))

(def id #uuid "00000000-0000-0000-0000-0000000000a1")
(def k (shows/play-key id))

(defn- state-with [s intent]
  {:timing {:bpm 120.0}
   :chains {:shows {id s}}
   :playback {:playing? true :active-cues {k intent} :requests {}}})

(defn- ticks
  "runtime after n ticks of 1000/60 ms from now0, and the reports."
  [rt state n now0]
  (reduce (fn [[rt reps now] _]
            (let [now (+ now (/ 1000.0 60))
                  {:keys [runtime reports]} (show-time/step rt state nil now)]
              [runtime (into reps reports) now]))
          [rt [] now0]
          (range n)))

(let [s (show {:timeline/length 32.0 :items [{:id :a :type :preset :preset-id :circle :track-id :t
                                               :timeline/start 0.0 :timeline/duration 32.0}]})
      st (state-with s {:run :r1 :timeline? true :start-beat 4.0})
      [rt _ now] (ticks show-time/initial-runtime st 61 0.0)]
  (println "4. a show started at beat 4, 1 s of ticks at 120 BPM: positions" (show-time/positions rt))
  (let [st2 (assoc-in st [:playback :requests :restart] {:id :stop-1})
        [rt2 _ _] (ticks rt st2 1 now)]
    (println "5. then a :restart request (Stop, BLACKOUT): positions" (show-time/positions rt2))))

(let [s (show {:timeline/length 32.0 :loop {:enabled? true :start 4.0 :duration 2.0}
               :items [{:id :a :type :preset :preset-id :circle :track-id :t :timeline/start 0.0 :timeline/duration 32.0}]})
      st (state-with s {:run :r1 :timeline? true :start-beat 5.0})
      [rt _ _] (ticks show-time/initial-runtime st 46 0.0)]
  (println "6. a loop over [4 6) started at 5, 0.75 s later (1.5 beats): positions" (show-time/positions rt)))

(let [st (state-with (show {}) {:run :r1 :timeline? true :start-beat 0.0})
      [rt reps _] (ticks show-time/initial-runtime st 3 0.0)]
  (println "7. an empty show played: runs" (:runs rt) "reports" reps))
