;; T1's contact sheets (03-takes-and-comping.md §9, As built (T1)): the pin
;; show, a clip whole and split, a show with three takes and without its
;; lanes, the same with Take 2 auditioned, and a clip trimmed before its
;; content's start, into debug-output/. From the repo root:
;;   clojure -J-Dglass.platform=headless -J-Dprism.order=sw -J-Djava.awt.headless=true \
;;     -J-Djavafx.enablePreview=true -M:mac-arm:dev -i plans/2026-12-02-performance-recording/probes/t1_sheets.clj
(require '[laser-show.timeline.takes-pin-test :as pin]
         '[laser-show.test-support.contact-sheet :as sheet]
         '[laser-show.timeline.model :as model]
         '[laser-show.timeline.shows :as shows])
(def base (pin/opened))
(def beats [0 0.5 1 1.5 2 2.25 2.5 3 3.5])
(defn sheet! [file state id] (sheet/cue-sheet! (str "debug-output/" file) (shows/play-key id) {:state state :beats beats}))
(defn with-show [state id show] (assoc-in state [:chains :shows id] (model/normalize-timeline-cue show)))
(def rot [{:id :fx :effect-id :rotation :enabled? true :params {:angle {:type :sine :min 0.0 :max 180.0 :period 3.0}}}])
(def track [{:id :t :type :track :name "T"} {:id :u :type :track :name "U" :target :zone/b}])
(def whole {:editor-type :timeline :target :zone/a :tracks track
            :items [{:id :a :type :preset :preset-id :star :enabled? true :params {:num-points 5} :track-id :t
                     :timeline/start 0.0 :timeline/duration 4.0 :effects rot}]})
(def s1 #uuid "00000000-0000-4000-8000-0000000000b1")
;; 1 the pin after
(sheet/cue-sheet! "debug-output/t1-pin-after.png" (shows/play-key pin/show-id) {:state base :beats [0 1.5 2.5 4 6 7.25 9.5 12.5]})
;; 2 whole and split
(sheet! "t1-split-whole.png" (with-show base s1 whole) s1)
(sheet! "t1-split-split.png" (with-show base s1 (model/apply-op whole {:op :split-clips :clip-ids #{:a} :at 2.0 :snap? false})) s1)
;; 3, 4 takes
(def pass (fn [cue k n preset-id start]
            (model/add-take cue :t {:id k :name n :span [0.0 4.0]
                                    :items [{:id (keyword (str (name k) "-c")) :type :preset :preset-id preset-id :enabled? true
                                             :params {:num-points 6} :timeline/start start :timeline/duration 3.0 :effects rot}]})))
(def with-takes (-> (model/normalize-timeline-cue
                     (update whole :items conj {:id :b :type :preset :preset-id :circle :enabled? true :params {:num-points 10}
                                                :track-id :u :timeline/start 0.0 :timeline/duration 4.0 :effects []}))
                    (pass :k1 "Take 1" :square 0.0) (pass :k2 "Take 2" :triangle 0.5) (pass :k3 "Take 3" :circle 1.0)))
(println "takes:" (mapv :name (:takes (first (:tracks with-takes)))) "items:" (count (:items with-takes)))
(def no-lanes (-> with-takes (update :items #(filterv (comp nil? :take-id) %)) (update :tracks (fn [ts] (mapv #(dissoc % :takes) ts)))))
(sheet! "t1-takes-with.png" (with-show base s1 with-takes) s1)
(sheet! "t1-takes-without-lanes.png" (with-show base s1 no-lanes) s1)
(def k2 (some #(when (= "Take 2" (:name %)) (:id %)) (:takes (first (:tracks with-takes)))))
(sheet! "t1-takes-audition-2.png" (-> (with-show base s1 with-takes)
                                    (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id s1})
                                    (assoc-in [:ui :timeline-editor s1 :audition] {:t k2})) s1)
;; 5 trim before the content
(def later (assoc-in whole [:items 0 :timeline/start] 1.0))
(sheet! "t1-trim-original.png" (with-show base s1 later) s1)
(sheet! "t1-trim-before-content.png" (with-show base s1 (model/apply-op later {:op :trim-start :clip-id :a :to 0.0 :snap? false})) s1)
(println (get-in (model/apply-op later {:op :trim-start :clip-id :a :to 0.0 :snap? false}) [:items 0]))
(System/exit 0)
