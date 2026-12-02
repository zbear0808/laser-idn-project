(ns laser-show.views.components.visual-editors.canvas-interaction-desc-test
  "The interactive canvas's description leaves out :id and :style-class when
   its caller gives none: cljfx can't set a nil style-class list, and
   cljfx.dev's validation (the :dev alias) rejects a nil :id, which broke
   every visual editor that names no canvas id (hue shift, rotation, scale…)
   in a dev REPL."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci]))

(defn- canvas-desc [props]
  (:desc (ci/interactive-canvas (merge {:width 10 :height 10 :render! (fn [_ _ _])} props))))

(deftest canvas-desc-leaves-out-unset-id-and-style-class-test
  (testing "no :id or :style-class given: neither key is in the canvas's description"
    (let [desc (canvas-desc {})]
      (is (not (contains? desc :id)))
      (is (not (contains? desc :style-class)))))
  (testing "given, they are passed on"
    (let [desc (canvas-desc {:id "my-canvas" :style-class ["my-class"]})]
      (is (= "my-canvas" (:id desc)))
      (is (= ["my-class"] (:style-class desc))))))
