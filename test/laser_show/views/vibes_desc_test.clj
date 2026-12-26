(ns laser-show.views.vibes-desc-test
  "The Vibes tab's lint count and rows as descriptions; no vibe mark on the Grid or
   Effects tabs' cells; the tap menus' headers and entries."
  (:require [laser-show.test-support.grid :as tg]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.tabs.vibes :as vibes-tab]))

(deftest vibes-tab-label-counts-lint-errors-test
  (let [s0 (desc/starter-state)
        empty-hit (assoc-in s0 [:config :vibes :library :vibe-1 :hit :cells] [])]
    (is (= "Vibes" (:text (desc/by-id (desc/main-window s0 :grid) "vibes-tab"))))
    (is (= "Vibes ⚠ 1" (:text (desc/by-id (desc/main-window empty-hit :grid) "vibes-tab"))))
    (is (some #(re-find #"HIT does nothing" (str (:text %))) (desc/with-class (desc/main-window empty-hit :vibes) "vibe-lint-row"))
        "the error the badge counts")
    (is (= "Vibes" (:text (desc/by-id (desc/main-window (desc/run empty-hit {:event/type :vibe/toggle-cell :vibe :vibe-1 :slot :hit :cell [0 0]})
                                                        :grid)
                                       "vibes-tab"))))))

(defn- vibe-classes
  [tree]
  (into [] (comp (mapcat desc/classes) (filter #(str/starts-with? % "vibe"))) (desc/descs tree)))

(defn- cell-menu-texts
  [tree id]
  (let [holder (some #(when (= id (get-in % [:graphic :id])) %) (desc/descs tree))]
    (is (some? (:context-menu holder)) (str id "'s menu"))
    (into [] (keep :text) (desc/descs (update (:context-menu holder) :items (partial remove #(= "cue-group-menu" (:id %))))))))

(deftest grid-and-effects-tabs-show-no-vibe-marks-test
  (let [vibe-text? #(re-find #"(?i)vibe|\bHIT\b|ACCENT|FLASH|\bBED\b|Shapes|Lines" %)
        s (-> (desc/starter-state)
              (tg/with-fx [1 0] {:active? false :items [{:id (random-uuid) :type :effect :effect-id :scale :enabled? true :params {}}]})
              (assoc-in [:config :vibes :library :vibe-1 :fx] [[1 0]])
              (assoc-in [:config :vibes :library :vibe-1 :bed] (tg/ck 0 1)))]
    (testing "the Grid tab: cells in vibes (A1 in Shapes' HIT, A7 its FLASH cue, A5 in both vibes) look and read as any cell"
      (let [tree (desc/main-window s :grid)]
        (is (some? (desc/by-id tree "grid-cell-0-0")))
        (is (empty? (vibe-classes tree)) "no vibe class anywhere in the window")
        (doseq [cell ["grid-cell-0-0" "grid-cell-6-0" "grid-cell-4-0" "grid-cell-0-1"]]
          (is (not-any? vibe-text? (cell-menu-texts tree cell)) (str cell "'s menu"))
          (is (not-any? vibe-text? (desc/label-texts tree cell)) (str cell "'s labels")))))
    (testing "the Effects tab: an effect cell in Shapes' FX set too"
      (let [tree (desc/main-window s :effects)]
        (is (some? (desc/by-id tree "effects-cell-1-0")))
        (is (empty? (vibe-classes tree)))
        (is (not-any? vibe-text? (cell-menu-texts tree "effects-cell-1-0")))
        (is (not-any? vibe-text? (desc/label-texts tree "effects-cell-1-0")))))))

(deftest tap-menu-sections-name-their-role-test
  (is (= {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :any "HIT, ACCENT or FLASH"}
         (into {} (map (juxt identity #(:header (vibes-tab/tap-menu-section %)))) [:hit :accent :flash :vibe :any])))
  (testing "the template's words"
    (is (= ["Punch: size" "Pump: brightness (35 % between hits)" "Step: colour" "Step: spin"]
           (mapv :text (:entries (vibes-tab/tap-menu-section :hit)))))))

(deftest tab-slot-test
  (let [cue {:flash {:cue [5 0] :fx []}}
        fx-only {:flash {:cue nil :fx [[0 3]]}}
        empty-flash {:flash {:cue nil :fx []}}]
    (is (= :flash-cue (vibes-tab/tab-slot cue :flash :hit)))
    (is (= :flash-fx (vibes-tab/tab-slot fx-only :flash :hit)) "effects only: the effects")
    (is (= :flash-cue (vibes-tab/tab-slot empty-flash :flash :bed)) "nothing yet: the cue")
    (is (= :flash-fx (vibes-tab/tab-slot cue :flash :flash-fx)) "a FLASH slot stays")
    (is (= :fx (vibes-tab/tab-slot {:bed nil :fx [[1 1]]} :background :hit)))
    (is (= :bed (vibes-tab/tab-slot {:bed nil :fx []} :background :hit)))
    (is (= :fx (vibes-tab/tab-slot {:bed [0 1] :fx []} :background :fx)) "a BACKGROUND slot stays")
    (is (= :hit (vibes-tab/tab-slot cue :hit :bed)))
    (is (= :accent (vibes-tab/tab-slot cue :accent :flash-fx)))))

(deftest tab-text-test
  (let [a6 [:cue #uuid "00000000-0000-0000-0000-0000000000a6"]
        b1 [:cue #uuid "00000000-0000-0000-0000-0000000000b1"]
        fx-a [:fx #uuid "00000000-0000-0000-0000-00000000000a"]
        fx-b [:fx #uuid "00000000-0000-0000-0000-00000000000b"]
        cell-name {a6 "A6" b1 "B1"}
        text #(vibes-tab/tab-text %1 %2 cell-name)]
    (is (= "HIT 4" (text {:hit {:cells [a6 b1 fx-a fx-b]}} :hit)))
    (is (= "ACCENT 0" (text {:accent {:cells []}} :accent)))
    (is (= "FLASH A6" (text {:flash {:cue a6 :fx []}} :flash)))
    (is (= "FLASH 2 fx" (text {:flash {:cue nil :fx [fx-a fx-b]}} :flash)))
    (is (= "FLASH A6 + 1 fx" (text {:flash {:cue a6 :fx [fx-a]}} :flash)))
    (is (= "FLASH –" (text {:flash {:cue nil :fx []}} :flash)))
    (is (= "FLASH –" (text {:flash {:cue [:cue #uuid "00000000-0000-0000-0000-0000000000ff"] :fx []}} :flash))
        "a cue placed nowhere names no cell")
    (is (= "BACKGROUND –" (text {:bed nil :fx []} :background)))
    (is (= "BACKGROUND B1 + 2 fx" (text {:bed b1 :fx [fx-a fx-b]} :background)))))

(deftest length-text-test
  (is (= "for 1 beat" (vibes-tab/length-text {:mode :decay :beats 1.0})))
  (is (= "for ½ beat" (vibes-tab/length-text {:mode :decay :beats 0.5})))
  (is (= "for 2 beats" (vibes-tab/length-text {:mode :decay :beats 2.0})))
  (is (= "for 3 beats" (vibes-tab/length-text {:mode :decay :beats 3.0})))
  (is (= "for 1.5 beats" (vibes-tab/length-text {:mode :decay :beats 1.5})))
  (is (= "while held" (vibes-tab/length-text {:mode :gate :beats 1.0})))
  (is (= "until the next press" (vibes-tab/length-text {:mode :sustain}))))
