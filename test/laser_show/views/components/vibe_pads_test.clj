(ns laser-show.views.components.vibe-pads-test
  "A Perform pad says what its role plays by the cue's label, and renders
   again only when that label changes (follow-up R3): not when the cue is
   selected on the grid or one of its presets' parameters changes, which
   the grid cell's display data it read also held. Its menu's learn items.
   Mounted with views.harness."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.starter :as starter]
            [laser-show.views.components.vibe-pads :as vibe-pads]
            [laser-show.views.harness :as harness])
  (:import [javafx.scene.control Label MenuItem]))

(def ^:private run-id #uuid "00000000-0000-0000-0000-0000000003a1")

(deftest a-pad-renders-when-its-cues-label-changes-test
  (let [state (-> (domains/build-initial-state)
                  (starter/apply-starter-cue-chains)
                  (starter/apply-starter-vibes)
                  (assoc-in [:playback :active-cues [0 0]] {:run run-id})
                  (assoc-in [:vibe-runtime :voices :hit] {:cell [0 0] :run run-id})
                  (assoc-in [:grid :selected-cell] [0 0]))
        steps (harness/each-render state harness/lru-512 {:fx/type vibe-pads/pad :role :hit}
                                   [#(assoc-in % [:grid :selected-cell] [1 0])
                                    #(assoc-in % [:chains :cue-chains [0 0] :items 0 :params :radius] 0.8)
                                    #(assoc-in % [:chains :cue-chains [0 0] :name] "Opener")]
                                   (fn [{:keys [root] :as step}]
                                     {:runs (count (harness/ran-of step vibe-pads/pad))
                                      :now (.getText ^Label (harness/node-by-id (.getGraphic ^Label root) "vibe-pad-hit-now"))}))]
    (is (= ["circle" "circle" "circle" "Opener"] (map :now steps)))
    (is (= [1 0 0 1] (map :runs steps))
        "another cell selected, then a preset's radius: no render; the cue renamed: one")))

(deftest now-text-says-what-a-pad-plays-test
  (let [circle {:name nil :first-preset-id :circle :preset-count 1 :timeline? false :has-content? true}]
    (testing "a problem first, the watchdog's above the role's"
      (is (= "Stuck key released" (vibe-pads/now-text {:role :hit :problem :stuck-key :effects-only? true :playing [0 0]} circle)))
      (is (= "Effects only" (vibe-pads/now-text {:role :accent :problem :no-cue :effects-only? true} nil)))
      (is (= "Nothing to play" (vibe-pads/now-text {:role :hit :problem :no-cue :playing [0 0]} circle))))
    (testing "VIBE says where a tap goes, BLACKOUT whether it is on"
      (is (= "→ Warm" (vibe-pads/now-text {:role :vibe :next "Warm"} nil)))
      (is (= "–" (vibe-pads/now-text {:role :vibe} nil)))
      (is (= "ON" (vibe-pads/now-text {:role :blackout :on? true} nil)))
      (is (= "" (vibe-pads/now-text {:role :blackout} nil))))
    (testing "the others name the cue they play"
      (is (= "circle" (vibe-pads/now-text {:role :hit :playing [0 0]} circle)))
      (is (= "Opener" (vibe-pads/now-text {:role :flash :playing [0 0]} (assoc circle :name "Opener"))))
      (is (= "–" (vibe-pads/now-text {:role :hit} nil)) "playing nothing"))))

(deftest a-pads-menu-learns-with-the-shared-items-test
  (let [state (-> (domains/build-initial-state)
                  (starter/apply-starter-vibes)
                  (assoc-in [:config :input :trigger-map {:source :midi :channel 0 :note 36}] {:type :vibe :role :hit}))]
    (is (= [["vibe-pad-hit-learn" "Learn Control…" false]
            ["vibe-pad-hit-cancel-learn" "Cancel Learning" true]
            ["vibe-pad-hit-clear" "Clear Control (MIDI Ch 1 Note 36)" false]]
           (harness/mounted state harness/unbounded {:fx/type vibe-pads/pad :role :hit} []
                            (fn [{:keys [root]}]
                              (mapv (fn [^MenuItem item] [(.getId item) (.getText item) (.isDisable item)])
                                    (.getItems (.getContextMenu ^Label root)))))))))
