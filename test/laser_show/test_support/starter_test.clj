(ns laser-show.test-support.starter-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.show-time :as show-time]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.points :as points]
            [laser-show.test-support.starter :as starter]
            [laser-show.vibes.faders :as faders]))

(def ^:private master-fader
  {:type :macro :active? true :slot :slider-1 :min 0.0 :max 1.0 :default 1.0})

(deftest starter-effects-test
  (let [fresh (starter/apply-starter-effects (domains/build-initial-state))
        master (get-in fresh (tg/fx-path fresh [0 3]))]
    (is (= {[0 3] (tg/fid 0 3)} (get-in fresh [:grid :effects])) "one cell, at [0 3]")
    (is (= ["Master" true] ((juxt :name :active?) master)) "on")
    (is (= [{:effect-id :intensity :enabled? true :params {:amount master-fader}}]
           (mapv #(dissoc % :id) (:items master))))
    (is (uuid? (get-in master [:items 0 :id])))
    (is (= (tg/fk 0 3) (faders/master-at fresh)))
    (testing "applied only while the effects grid is empty: a project's own cells stay as they are"
      (let [mine (tg/with-fx (domains/build-initial-state) [2 2] {:items []})]
        (is (identical? mine (starter/apply-starter-effects mine)))))))

(def ^:private cues
  (update-vals (starter/create-starter-cue-chains)
               (fn [cue] (update cue :items (partial mapv #(update % :params merge {:red 1.0 :green 0.4 :blue 0.1}))))))

(def ^:private ctx
  {:accumulated-beats 4.0 :effective-beats 4.0 :phase-offset 0.0 :accumulated-ms 2000.0 :time-ms 2000.0 :bpm 120.0})

(defn- render
  [cell input-values]
  (let [c (assoc ctx :input-values input-values)]
    (into {}
          (for [[pos cue] cues]
            [pos (frame-service/generate-frames-by-zone cue c {:global-effects (when cell {:effects (:items cell)})
                                                               :global-ctx c})]))))

(deftest master-cell-is-identity-until-the-fader-moves-test
  (testing "the Master on and its fader never moved: the frames as they were"
    (let [plain (render nil {})
          mastered (render (faders/master-cell) {})]
      (is (seq (mapcat vals (vals plain))) "the starter cues draw something")
      (is (< (points/max-diff plain mastered) 1e-9))
      (is (= plain mastered) "exactly: an Intensity of 1.0 multiplies by one")
      (is (= plain (render (faders/master-cell) {[:midi 0 1] 0.2 [:macro :slider-2] 0.0}))
          "nor does a control's own key, or the other fader")))
  (testing "through the render context the show clock makes from a new project's state"
    (let [base (-> (domains/build-initial-state) (starter/apply-starter-cue-chains))
          frames (fn [state]
                   (let [rctx (frame-service/render-context state {} (show-time/global-clock))]
                     [(get-in rctx [:global-effects :effects])
                      (into {} (for [[pos cue] (get-in state [:chains :cue-chains])]
                                 [pos (frame-service/generate-frames-by-zone cue ctx rctx)]))]))
          [none plain] (frames base)
          [effects mastered] (frames (starter/apply-starter-effects base))]
      (is (nil? none))
      (is (= [:intensity] (mapv :effect-id effects)) "the Master is on")
      (is (< (points/max-diff plain mastered) 1e-9)))))

(deftest master-cell-dims-with-the-fader-test
  (let [plain (render nil {})
        master (faders/master-cell)
        at (fn [v] (render master {[:macro :slider-1] v}))]
    (is (< (points/max-diff (points/scaled plain 0.25 :rgb? true) (at 0.25)) 1e-9) "a quarter of the way up: a quarter as bright")
    (is (< (points/max-diff plain (at 1.0)) 1e-9) "all the way up: full")
    (testing "at 0 the show is dark"
      (is (every? zero? (for [[_ zones] (at 0.0) [_ frame] zones [_ _ r g b] (frame/->vectors frame) v [r g b]] v))))))

(deftest morph-templates-are-neutral-until-moved-test
  (let [plain (render nil {})]
    (is (= [:size :spin :colour] (mapv :kind faders/morph-templates)))
    (testing "within 1e-9 of the frames without them: Colour's Hue Shift goes through HSV"
      (doseq [{:keys [kind]} faders/morph-templates]
        (is (< (points/max-diff plain (render (faders/morph-cell kind nil) {})) 1e-9) (name kind))))
    (testing "and they move with fader 2, not fader 1"
      (let [at (fn [kind slot v] (render (faders/morph-cell kind nil) {[:macro slot] v}))]
        (is (< (points/max-diff (points/scaled plain 1.5) (at :size :slider-2 1.0)) 1e-9) "Size: 1.5x at the top")
        (is (< (points/max-diff (points/scaled plain 0.5) (at :size :slider-2 0.0)) 1e-9) "half at the bottom")
        (is (< 0.1 (points/max-diff plain (at :spin :slider-2 0.25))) "Spin: a quarter turn")
        (is (< 0.1 (points/max-diff plain (at :colour :slider-2 1.0))) "Colour: half way round")
        (is (< (points/max-diff plain (at :size :slider-1 1.0)) 1e-9) "fader 1 is the Master's")))))
