;; PR-T review probe (03-takes-and-comping.md, reviewed 2026-12-03).
;; Run: clj -M:mac-arm -i plans/2026-12-02-performance-recording/probes/review-pr-t_facts.clj
;; What the code at 426648c2 does, for the review's changes (03 §1, R-1 … R-6):
;;  R-1 a duplicate of a main-lane copy keeps its :take/source; duplicated with
;;      its source, the link follows the copy (chains/deep-copy-items)
;;  R-2 an origin (start - offset) built by two trims can differ in its last
;;      bit from one trim's, so origins compare within 1e-9
;;  R-3 ⌘A's ids are every top-level item: a hidden lane's items too
;;  R-5 an undo keeps a live field as it is now: a track's lanes stay shown
;;      after the pass that showed them is undone (graft-live-item)
;;  R-6 a chord (⌘E, ⌘↓) passes the trigger filter to the canvas; a bare
;;      Enter bound to a trigger reaches the canvas only if the canvas claims it
;;  R-4 the per-tick and per-edit costs that the take rules add to: content-end
;;      and muted-track-ids (the show clock, 60 Hz), normalize-timeline-cue
;;      (the event thread), timed on this machine as it is (noisy)
(require '[laser-show.animation.chains :as chains]
         '[laser-show.input.keyboard :as keyboard]
         '[laser-show.state.history :as history]
         '[laser-show.timeline.model :as model])

(defn- id [n] (java.util.UUID. 0 n))
(def t1 (id 1))
(def k1 (id 2))
(def v1 (id 3))
(def v1c (id 4))

(def lane-v1 {:id v1 :type :preset :preset-id :circle :track-id t1 :take-id k1
              :timeline/start 1.0 :timeline/duration 1.0})
(def main-v1c {:id v1c :type :preset :preset-id :circle :track-id t1
               :take/source {:take-id k1 :item-id v1} :timeline/start 1.0 :timeline/duration 1.0})

(let [[alone] (chains/deep-copy-items [main-v1c])
      [l c] (chains/deep-copy-items [lane-v1 main-v1c])]
  (println "R-1 duplicate of a copy alone keeps its source:" (= (:take/source main-v1c) (:take/source alone))
           "| with its source, the link follows:" (= (:id l) (get-in c [:take/source :item-id]))
           "| :take-id kept:" (= k1 (:take-id l))))

(let [rnd (java.util.Random. 7)
      beat #(* 0.01 (.nextInt rnd 3200))
      triples (repeatedly 10000 (fn [] (sort [(beat) (beat) (beat)])))
      differ (filter (fn [[s a b]] (not= (+ (- a s) (- b a)) (- b s))) triples)]
  (println "R-2 of 10000 trims s → a → b (beats on a 0.01 grid), the offset by two trims differs from one trim's in"
           (count differ) "| e.g." (first differ)))

(println "R-3 ⌘A selects (mapv :id (:items cue)), timeline_editor.clj:440-443: a lane item is in it:"
         (contains? (set (mapv :id (:items {:items [main-v1c lane-v1]}))) v1))

(let [sid (id 50)
      doc (fn [track] {:chains {:shows {sid {:editor-type :timeline :tracks [track] :items []}}}})
      track {:id t1 :type :track :name "HIT"}
      restored (history/restore-document (doc (assoc track :collapsed? true :takes [{:id k1 :spans [[0.0 8.0]]}]))
                                         (history/extract-document-state (doc track)))]
  (println "R-5 an undo grafts the current live field onto the restored track (:collapsed? as the stand-in):"
           (get-in restored [:chains :shows sid :tracks 0])))

(println "R-6 the key filter (input/keyboard.clj decide): ⌘E bound to a trigger"
         (keyboard/decide {:key-id :e :phase :pressed :enabled? true :modifiers #{:meta} :bound? true})
         "| bare Enter bound, unclaimed"
         (keyboard/decide {:key-id :enter :phase :pressed :enabled? true :modifiers #{} :bound? true})
         "| claimed"
         (keyboard/decide {:key-id :enter :phase :pressed :enabled? true :modifiers #{} :bound? true :claimed? true}))

(defn- show [n]
  (let [tracks [{:id :f :type :group :items [{:id :a :type :track} {:id :b :type :track :muted? false}]}
                {:id :c :type :track} {:id :d :type :track}]
        leaves [:a :b :c :d]]
    {:editor-type :timeline
     :tracks tracks
     :items (mapv (fn [i] {:id (id (+ 100 i)) :type :preset :preset-id :circle
                           :track-id (leaves (mod i 4))
                           :timeline/start (* 0.5 i) :timeline/duration 1.0})
                  (range n))}))

(defn- ns-per-call [f n]
  (dotimes [_ (quot n 4)] (f))
  (let [t0 (System/nanoTime)]
    (dotimes [_ n] (f))
    (/ (double (- (System/nanoTime) t0)) n)))

(doseq [n [200 2000]]
  (let [cue (model/normalize-timeline-cue (show n))]
    (println (format "R-4 %4d clips: content-end %.1f µs | muted-track-ids %.2f µs | normalize-timeline-cue %.1f µs | normal already: %s"
                     n
                     (/ (ns-per-call #(model/content-end cue) 20000) 1000.0)
                     (/ (ns-per-call #(model/muted-track-ids (:tracks cue)) 20000) 1000.0)
                     (/ (ns-per-call #(model/normalize-timeline-cue cue) 2000) 1000.0)
                     (identical? cue (model/normalize-timeline-cue cue))))))

(println "R-4 machine:" (System/getProperty "os.arch") (.availableProcessors (Runtime/getRuntime)) "cores, load"
         (.getSystemLoadAverage (java.lang.management.ManagementFactory/getOperatingSystemMXBean)))

(shutdown-agents)
