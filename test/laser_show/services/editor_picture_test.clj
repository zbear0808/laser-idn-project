(ns laser-show.services.editor-picture-test
  "The timeline editor's picture: its show alone, out of a tick that plays more, or the
   moment a stopped one stands at."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.events.live-edits :as live-edits]
            [laser-show.input.store :as store]
            [laser-show.routing.rig :as rig]
            [laser-show.services.editor-picture :as editor-picture]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.preview :as preview]))

(def ^:private show-id #uuid "5e000000-0000-0000-0000-000000000001")

(def ^:private show-frame
  (frame/from-vectors [[0.0 0.0 1.0 0.0 0.0] [0.5 0.0 1.0 0.0 0.0]]))

(def ^:private grid-frame
  (frame/from-vectors [[-0.5 0.0 0.0 1.0 0.0] [0.0 -0.5 0.0 1.0 0.0]]))

(def ^:private state
  (assoc (domains/build-initial-state)
         :projectors {:p1 {:name "Laser A" :host "10.0.0.1" :port 7255 :service-id 1 :enabled? true
                           :zone-groups [] :exclude-from-all? false
                           :output-config {:color-bit-depth 8 :xy-bit-depth 16}}}))

(def ^:private snapshot
  {:routing (rig/routing (rig/routing-inputs state))
   :cues [{:cell (tg/ck 0 0) :zone-frames {:all grid-frame}}
          {:cell (shows/play-key show-id) :automation {:slider-1 0.5} :zone-frames {:all show-frame}}]})

(def ^:private snapshot-of-others
  (update snapshot :cues pop))

(defn- colours [points]
  (into #{} (map #(subvec % 2)) (frame/->vectors points)))

(deftest only-this-show-test
  (testing "a grid cue in the same tick stays out of every pane, a laser's too"
    (let [{:keys [cues preview]} (editor-picture/picture state snapshot show-id nil)]
      (is (= [(shows/play-key show-id)] (map :cell cues)))
      (doseq [target [nil :all :auto.laser/p1]
              :let [lit (disj (colours (preview/cell-points preview {:target target})) [0.0 0.0 0.0])]]
        (is (= #{[1.0 0.0 0.0]} lit) (pr-str target)))))
  (testing "a paused one is the tick's too"
    (is (= [[true false] [true true]]
           (map (comp (juxt :live? :paused?) #(editor-picture/picture % snapshot show-id nil))
                [state (assoc-in state [:playback :active-cues (shows/play-key show-id)] {:paused? true})])))))

(defn- clip [id start]
  {:id id :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
   :timeline/start start :timeline/duration 4.0})

(defn- stopped
  [cursor selection]
  (-> state
      (assoc-in (shows/show-path show-id)
                {:editor-type :timeline :timeline/length 80.0 :tracks [{:id :t :type :track}]
                 :items [(clip :a 0.0) (clip :b 8.0) (clip :c 64.0)]})
      (assoc-in [:ui :timeline-editor show-id] {:cursor-beat cursor :selection selection})))

(defn- still-of [state] (editor-picture/picture state snapshot-of-others show-id nil))

(deftest moment-test
  (doseq [[selection cursor beat lit?] [[#{} 64.0 64.0 true]
                                        [#{:a} 4.0 2.0 true]
                                        [#{:a :b} 9.0 9.0 true]
                                        [#{:a :b} 5.0 2.0 true]
                                        [#{:a} 0.0 0.0 true]
                                        [#{} 6.0 6.0 false]
                                        [#{} 300.0 80.0 false]
                                        [nil nil 0.0 true]
                                        [#{:gone} ##NaN 0.0 true]]]
    (let [{:keys [live? preview message] :as still} (still-of (stopped cursor selection))]
      (is (= [nil beat nil] [live? (:beat still) message]) (pr-str selection cursor))
      (is (= lit? (frame/any-points? (:points preview))) (pr-str selection cursor))
      (is (= lit? (frame/any-points? (preview/cell-points preview {:target :auto.laser/p1}))))))
  (testing "the cursor moved since the clip was selected: the picture goes with it"
    (is (= [40.0 2.0] (map (fn [led?] (:beat (still-of (assoc-in (stopped 40.0 #{:a}) [:ui :timeline-editor show-id :cursor-led?] led?))))
                           [true false]))))
  (testing "under a Master at 0 the still says what the played show does"
    (let [faded (assoc-in (stopped 0.0 nil) (conj (shows/show-path show-id) :master) {:automation {:slider-1 [[0.0 0.0]]}})
          {:keys [cues preview]} (still-of faded)]
      (is (preview/master-dark? cues (:points preview)))))
  (testing "a show with nothing in it"
    (is (= "Nothing here" (:message (still-of (assoc-in (stopped 0.0 nil) (conj (shows/show-path show-id) :items) [])))))))

(deftest a-still-is-drawn-again-only-when-something-changed-test
  (let [s (stopped 0.0 nil)
        values (atom {})
        drawn (atom 0)
        still offline-render/still]
    (with-redefs [store/get-all-continuous-values (fn [] @values)
                  offline-render/still (fn [& args] (swap! drawn inc) (apply still args))]
      (let [first-one (editor-picture/picture s snapshot-of-others show-id nil)]
        (is (identical? first-one (editor-picture/picture s snapshot-of-others show-id first-one)))
        (is (= 1 @drawn))
        (editor-picture/picture (stopped 1.0 nil) snapshot-of-others show-id first-one)
        (is (= 2 @drawn) "the cursor moved")
        (reset! values {[:midi 0 7] 0.5})
        (editor-picture/picture s snapshot-of-others show-id first-one)
        (is (= 3 @drawn) "a fader moved")))))

(defn- width [{:keys [preview]}]
  (let [xs (map first (frame/->vectors (:points preview)))]
    (- (apply max xs) (apply min xs))))

(deftest a-still-follows-a-drag-test
  (let [press #uuid "5e000000-0000-0000-0000-0000000000e3"
        fx #uuid "5e000000-0000-0000-0000-0000000000f1"
        s (assoc-in (stopped 0.0 nil) (conj (shows/show-path show-id) :items 0 :effects)
                    [{:id fx :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0 :uniform? false}}])
        dragging (update s :history history/begin-transaction s {:label "Canvas Edit" :gesture-id press :source-id [:canvas :c1]
                                                                 :now (System/currentTimeMillis)})
        edits (atom {})
        drag! (fn [x-scale]
                (reset! edits {[:canvas :c1] {:seq 1 :document-id (get-in s [:project :document-id])
                                              :events [{:event/type :chain/update-param :domain :timeline-items :entity-key [:show show-id]
                                                        :effect-path [0 :effects 0] :owner-id :a :effect-instance-id fx
                                                        :param-key :x-scale :value x-scale :history/gesture-id press
                                                        :interaction/type :drag}]}}))
        draw (fn [state was] (editor-picture/picture state snapshot-of-others show-id was))]
    (with-redefs [live-edits/entries (fn [] @edits)]
      (let [before (draw dragging nil)
            _ (drag! 0.25)
            quarter (draw dragging before)
            _ (drag! 0.5)
            half (draw dragging quarter)]
        (is (pos? (width before)))
        (is (= [0.25 0.5] (map #(/ (Math/round (* 1000.0 (/ (width %) (width before)))) 1000.0) [quarter half]))
            "each move, before the drag is in app state")
        (is (identical? half (draw dragging half)) "held still: not drawn again")
        (is (= (width before) (width (draw s half))) "a press that is over changes nothing")))))

(deftest a-still-that-throws-says-so-test
  (with-redefs [offline-render/still (fn [& _] (throw (ex-info "bad number" {})))]
    (is (= [editor-picture/cannot-draw 2.0 "bad number"]
           ((juxt :message :beat (comp ex-message :error)) (still-of (stopped 2.0 nil)))))))
