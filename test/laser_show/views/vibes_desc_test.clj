(ns laser-show.views.vibes-desc-test
  "The Vibes tab's label for a state, as descriptions (test-support.desc):
   it counts the vibes' lint errors, and the lint row names each. And the
   Grid and Effects tabs show no vibe marks on cells that are in vibes (V8
   B): no vibe style class anywhere in the window, nor a vibe word in a
   cell's labels or its menu. The tap menus' role headers and hints
   (tap-menu-section); the templates' words are vibes.reactions-test's.
   Editing vibes is laser-show.ui-test.vibes-test's."
  (:require [clojure.string :as str]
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
    (into [] (keep :text) (desc/descs (:context-menu holder)))))

(deftest grid-and-effects-tabs-show-no-vibe-marks-test
  (let [vibe-text? #(re-find #"(?i)vibe|\bHIT\b|ACCENT|FLASH|\bBED\b|Shapes|Lines" %)
        s (-> (desc/starter-state)
              (assoc-in [:chains :effect-chains [1 0]]
                        {:active? false :items [{:id (random-uuid) :type :effect :effect-id :scale :enabled? true :params {}}]})
              (assoc-in [:config :vibes :library :vibe-1 :fx] [[1 0]])
              (assoc-in [:config :vibes :library :vibe-1 :bed] [0 1]))]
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
         (into {} (map (juxt identity #(:header (vibes-tab/tap-menu-section % {})))) [:hit :accent :flash :vibe :any])))
  (testing "a hint follows the template's words, and only that entry has one"
    (let [{:keys [entries]} (vibes-tab/tap-menu-section :hit {:zone-hop "no laser yet"})]
      (is (= ["Punch: size" "Pump: brightness (35 % between hits)" "Step: colour" "Step: spin"
              "Zone hop: next zone (one zone at a time) — no laser yet"]
             (mapv :text entries)))
      (is (= [:zone-hop] (keep #(when (:hint %) (:kind %)) entries))))))
