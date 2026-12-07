;; PR-R review probe (02-record.md, 02a-capture-path.md; review of 2026-12-03),
;; checked at 426648c2: what the capture path's clock side meets. Run from the
;; worktree root:
;;   clojure -M:mac-arm -e '(load-file "plans/2026-12-02-performance-recording/probes/review-pr-r_capture.clj")'
(require '[laser-show.animation.show-time :as show-time]
         '[laser-show.animation.cue-timing :as cue-timing]
         '[laser-show.events.handlers.timeline :as tl]
         '[laser-show.timeline.shows :as shows])

(defn- ms-per-call [f n]
  (dotimes [_ (quot n 10)] (f))
  (let [t0 (System/nanoTime)]
    (dotimes [_ n] (f))
    (/ (- (System/nanoTime) t0) 1e6 n)))

;; 1. due-reports keys its memory by the whole report (show_time.clj:362-375).
(let [stamps (into {} (map (fn [i] [i (* 0.01 i)])) (range 10000))
      report {:event/type :recording/pass-ended :session :rec-1 :pass 1 :span [8.0 108.0] :stamps stamps}
      [sent _] (show-time/due-reports {} [report] 0.0)]
  (println "1. due-reports with a 10 000-stamp pass report, per tick:")
  (println "   the same report object:            "
           (ms-per-call #(show-time/due-reports sent [report] 100.0) 20000) "ms")
  (println "   a new report map, the same :stamps:"
           (ms-per-call #(show-time/due-reports sent [(into {} report)] 100.0) 20000) "ms")
  (println "   :stamps rebuilt each tick:         "
           (ms-per-call #(show-time/due-reports sent [(assoc report :stamps (into {} stamps))] 100.0) 200) "ms")
  (println "   (of which the rebuild alone:       "
           (ms-per-call #(into {} stamps) 200) "ms)"))

;; 2. A vibe cue's own time is accumulated + phase-offset (cue_timing.clj:217-226),
;;    and its phase glides toward the global clock's (:260-278).
(let [run0 (cue-timing/start-timing 0.0 63.4 {})
      run (reduce (fn [r i] (cue-timing/update-cue-timing r (* i (/ 1000.0 60)) 120.0 4.0
                                                          {:enabled? false :start 0.0 :duration 4.0}))
                  run0 (range 1 241))]
  (println "2. a vibe cue started at global beat 63.4, 4 s (8 beats) later: accumulated"
           (:accumulated-beats run) "phase-offset" (:phase-offset run)
           "effective" (+ (:accumulated-beats run) (:phase-offset run))))

;; 3. A loop switched on while the show is past its end: the position goes down
;;    without crossing the loop's end (cue_timing.clj:183-187).
(let [r {:timeline? true :accumulated-beats 30.0 :accumulated-ms 0.0 :phase-offset 0.0 :last-frame-time 0.0}
      r' (cue-timing/update-cue-timing r (/ 1000.0 60) 120.0 4.0 {:enabled? true :start 16.0 :duration 8.0} {:length 64.0})]
  (println "3. a show at 30.0 when its loop [16 24) is switched on, one tick later:" (:accumulated-beats r')))

;; 4. A CDJ show's edit (a pass written into it) gives it a new chase version
;;    (events/handlers/timeline.clj:506-538), and the clock then starts a new
;;    episode at the same beat (show_time.clj:226-235, :272-295).
(let [id #uuid "00000000-0000-0000-0000-0000000000c1"
      k (shows/play-key id)
      show {:editor-type :timeline :timeline/chase :djlink :timeline/tempo-bpm 120.0 :timeline/length 64.0
            :tracks [{:id :t :type :track}]
            :items [{:id :a :type :preset :preset-id :circle :track-id :t :timeline/start 0.0 :timeline/duration 64.0}]}
      st0 {:project {:document-id :doc} :timing {:bpm 120.0}
           :chains {:shows {id show}}
           :playback {:playing? true :active-cues {} :requests {} :chase-sources {:next 1 :cells {k 0}}}}
      st1 (tl/reconcile-chase-sources
           st0 (update-in st0 [:chains :shows id :items] conj
                          {:id :v1 :type :preset :preset-id :circle :track-id :t :timeline/start 8.0 :timeline/duration 1.0}))
      inputs (fn [now-ns] {:djlink {:positions {1 {:ms 4000.0 :at-ns 0 :pitch 1.0 :playing? true}}
                                    :driving 1 :show-key k :track :trk :latency-ms 0 :now-ns now-ns}})
      tick (fn [rt st i] (:runtime (show-time/step (assoc rt :t0-ns 0) st (inputs (long (* i 1e9 (/ 1 60.0)))) (* i (/ 1000.0 60)))))
      rt1 (tick show-time/initial-runtime st0 1)
      rt2 (tick rt1 st0 2)
      rt3 (tick rt2 st1 3)]
  (println "4. a CDJ show's version after an edit:" (get-in st1 [:playback :chase-sources :cells k]))
  (doseq [[n rt] [[1 rt1] [2 rt2] [3 rt3]]]
    (println "   tick" n "chase-id" (get-in rt [:chase k :chase-id]) "beat" (get-in rt [:chase k :accumulated-beats]))))

;; 5. The examples' doubles: stamps are p + (m - m_p) * r (02a §3).
(println "5. 8.0 + 1100 x 0.002 =" (+ 8.0 (* 1100.0 0.002))
         "| 9.536 - 8.5 =" (- 9.536 8.5) "| 12.0 - 10.2 =" (- 12.0 10.2)
         "| 8.62 - 8.5 =" (- 8.62 8.5) "| 120/60000 = 0.002?" (== (/ 120.0 60000.0) 0.002))
