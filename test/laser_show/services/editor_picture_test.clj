(ns laser-show.services.editor-picture-test
  "The timeline editor's picture: its show alone, out of a tick that plays more."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.routing.rig :as rig]
            [laser-show.services.editor-picture :as editor-picture]
            [laser-show.state.domains :as domains]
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

(defn- colours [points]
  (into #{} (map #(subvec % 2)) (frame/->vectors points)))

(deftest only-this-show-test
  (testing "a grid cue in the same tick stays out of every pane, a laser's too"
    (let [{:keys [cues preview]} (editor-picture/picture snapshot show-id)]
      (is (= [(shows/play-key show-id)] (map :cell cues)))
      (doseq [target [nil :all :auto.laser/p1]
              :let [lit (disj (colours (preview/cell-points preview {:target target})) [0.0 0.0 0.0])]]
        (is (= #{[1.0 0.0 0.0]} lit) (pr-str target)))))
  (testing "a show the tick doesn't play has no picture"
    (is (= {:cues [] :preview nil} (editor-picture/picture snapshot (random-uuid))))))
