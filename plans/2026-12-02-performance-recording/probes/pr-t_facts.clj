;; PR-T probe (plans/2026-12-02-performance-recording/03-takes-and-comping.md@e842569c).
;; Run: clj -M:mac-arm -i plans/2026-12-02-performance-recording/probes/pr-t_facts.clj
;; What the code at 426648c2 does with the take keys of C-1/C-2 before PR-T
;; exists (the plan's §1 cites these lines as P-1 … P-9):
;;  P-1 chains/fresh-ids (a show's Duplicate) renames track, take and item
;;      ids and every reference to them, :take/source's too
;;  P-2 normalize-timeline-cue passes the new keys through, and keeps a
;;      :take-id that names no take
;;  P-3 the render plays lane items (every item plays) and draws nothing for
;;      a :press item
;;  P-4 routing.targets/cue-refs counts a :press item as drawing to its
;;      fallback
;;  P-5 routing.refs/cue-refs names a lane item's :target
;;  P-6 model/content-end ignores a take's :spans
;;  P-7 a track's :takes-shown? would be an undo step today; :collapsed? isn't
;;  P-8 layout/rows puts lane items on their track's row
;;  P-9 playback/clip-timing-ctx ignores :timeline/offset
(require '[laser-show.animation.chains :as chains]
         '[laser-show.routing.refs :as refs]
         '[laser-show.routing.targets :as targets]
         '[laser-show.services.frame-service :as fs]
         '[laser-show.state.history :as history]
         '[laser-show.timeline.layout :as layout]
         '[laser-show.timeline.model :as model]
         '[laser-show.timeline.playback :as playback])

(defn- id [n] (java.util.UUID. 0 n))
(def t1 (id 1))
(def k1 (id 2))
(def v1 (id 3))
(def v1c (id 4))
(def p1 (id 5))

(def lane-v1 {:id v1 :type :preset :preset-id :circle :enabled? true :effects []
              :track-id t1 :take-id k1 :target :zone/a :timeline/start 1.0 :timeline/duration 1.0})
(def main-v1c {:id v1c :type :preset :preset-id :circle :enabled? true :effects []
               :track-id t1 :target :zone/a :take/source {:take-id k1 :item-id v1}
               :timeline/start 1.0 :timeline/duration 1.0})
(def press-p1 {:id p1 :type :press :role :hit :track-id t1 :take-id k1
               :timeline/start 1.0 :timeline/duration 0.25})

(def tracks [{:id t1 :type :track :name "HIT" :takes [{:id k1 :name "Take 1" :spans [[0.0 16.0]]}]}])

(defn- show [& items] {:editor-type :timeline :target :zone/b :tracks tracks :items (vec items)})

(def ctx {:accumulated-beats 1.5 :effective-beats 1.5 :accumulated-ms 750.0 :time-ms 750.0
          :phase-offset 0.0 :bpm 120.0})

(defn- points [cue] (reduce + (map count (vals (fs/generate-frames-by-zone cue ctx {})))))

(let [d (chains/fresh-ids (show lane-v1 main-v1c press-p1))
      take-id (get-in d [:tracks 0 :takes 0 :id])]
  (println "P-1 fresh-ids: take renamed" (not= k1 take-id)
           "| lane item follows" (= take-id (get-in d [:items 0 :take-id]))
           "| :take/source follows" (= {:take-id take-id :item-id (get-in d [:items 0 :id])}
                                       (get-in d [:items 1 :take/source]))
           "| track follows" (= (get-in d [:tracks 0 :id]) (get-in d [:items 2 :track-id]))))

(let [s (show lane-v1 main-v1c press-p1)
      dangling (show (assoc lane-v1 :take-id (id 99)))]
  (println "P-2 normalize: a show with take keys comes back identical?" (identical? s (model/normalize-timeline-cue s))
           "| a dangling :take-id kept" (= (id 99) (get-in (model/normalize-timeline-cue dangling) [:items 0 :take-id]))))

(println "P-3 render: points main lane alone" (points (show main-v1c))
         "| main + lane item" (points (show main-v1c lane-v1))
         "| press alone" (points (show press-p1))
         "| keys of a press alone" (keys (fs/generate-frames-by-zone (show press-p1) ctx {})))

(println "P-4 targets/cue-refs of a show holding only a press:" (targets/cue-refs (show press-p1) nil nil))

(println "P-5 refs/cue-refs of a show whose only :zone/a is a lane item's:" (refs/cue-refs (show lane-v1)))

(println "P-6 content-end with a span to 16 and an item ending at 2:" (model/content-end (show lane-v1)))

(let [doc (fn [track] {:chains {:shows {(id 50) {:editor-type :timeline :tracks [track] :items []}}}})
      base {:id t1 :type :track :name "HIT"}]
  (println "P-7 undoable? :takes-shown?" (history/undoable-changed? (doc base) (doc (assoc base :takes-shown? true)))
           "| :collapsed?" (history/undoable-changed? (doc base) (doc (assoc base :collapsed? true)))))

(let [s (show lane-v1 main-v1c press-p1)]
  (println "P-8 rows:" (count (layout/rows (:tracks s) (:items s))) "row(s); clips on the track row:"
           (count (:clips (first (layout/rows (:tracks s) (:items s)))))))

(println "P-9 clip-timing-ctx at beat 3.0 of a clip starting at 2.0 with offset 2.0: local beats"
         (:effective-beats (playback/clip-timing-ctx {:effective-beats 3.0} {:timeline/start 2.0 :timeline/offset 2.0} 120.0)))

(shutdown-agents)
