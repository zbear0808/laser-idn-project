(ns laser-show.views.components.visual-editors.custom-param-renderers-test
  "The visual editors read a stored value that isn't a finite number as the
   param's default. Pure: the descriptions only."
  (:require [clojure.set]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.visual-editors.custom-param-renderers :as renderers]
            [laser-show.views.components.visual-editors.scale-canvas :as scale-canvas]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas]))

(defn- renderers-child-of-type
  [description fx-type]
  (some #(when (= fx-type (:fx/type %)) %) (tree-seq map? #(cond-> (vec (:children %)) (:graphic %) (conj (:graphic %))) description)))

(deftest scale-editor-reads-bad-values-as-1-test
  (doseq [bad [nil ##NaN ##Inf "2"]]
    (testing (pr-str bad)
      (let [canvas (renderers-child-of-type
                    (renderers/scale-visual-editor {:current-params {:x-scale bad :y-scale 2.0}
                                                    :param-specs (:parameters (effects/get-effect :scale))
                                                    :event-template {:event/type :x}
                                                    :on-change-event {:event/type :y}
                                                    :fx-key :k})
                    scale-canvas/scale-canvas)]
        (is (= [1.0 2.0] [(:x-scale canvas) (:y-scale canvas)]))))))

(deftest corner-pin-editor-reads-bad-values-as-the-corner-test
  (doseq [bad [nil ##NaN ##-Inf "0.5"]]
    (testing (pr-str bad)
      (let [canvas (renderers-child-of-type
                    (renderers/corner-pin-visual-editor {:current-params {:tl-x bad :tl-y 0.5 :br-y bad} :hint-text "h"
                                                         :event-template {:event/type :x}
                                                         :fx-key :k})
                    spatial-canvas/spatial-canvas)
            corners (into {} (map (juxt :id (juxt :x :y))) (:points canvas))]
        (is (= {:tl [-1.0 0.5] :tr [1.0 1.0] :bl [-1.0 -1.0] :br [1.0 -1.0]} corners))))))

(defn- readout-keys
  [description]
  (set (keep :readout-key (filter map? (tree-seq coll? seq description)))))

(deftest readouts-are-keyed-by-the-effect-s-address-test
  (testing "two editors open on effects at the same path in different cells don't share a readout key"
    (let [rotate (fn [cell]
                   (renderers/rotate-visual-editor {:current-params {:angle 10.0}
                                                    :event-template {:event/type :chain/update-param :domain :effect-chains
                                                                     :entity-key cell :effect-path [0]}
                                                    :reset-event {:event/type :y}
                                                    :fx-key [0]
                                                    :param-spec {:key :angle :type :float :min -360.0 :max 360.0 :default 0.0}}))
          a (readout-keys (rotate (tg/fid 0 0)))
          b (readout-keys (rotate (tg/fid 1 0)))]
      (is (= 1 (count a)) "the canvas and its readout share one key")
      (is (empty? (clojure.set/intersection a b)))
      (is (= #{[:effect-chains (tg/fid 0 0) [0]]} a)))))
