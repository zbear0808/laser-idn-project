(ns laser-show.views.components.grid-tab-test
  "The grid's cell size and label size for the space the tab gives it, and
   which cells of both grids an edit describes again."
  (:require [cljfx.api :as fx]
            [clojure.core.cache :as cache]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.grid-cell :as grid-cell]
            [laser-show.views.components.grid-tab :as grid-tab]))

(deftest cell-size-test
  (testing "before the area is laid out: 80×60"
    (is (= [80 60] (grid-tab/cell-size 8 4 nil nil))))
  (testing "the columns share the width; a cell is never taller than wide"
    (is (= [70 70] (grid-tab/cell-size 8 4 633 472)) "1024×700")
    (is (= [123 123] (grid-tab/cell-size 8 4 1056 772)) "1680×1000"))
  (testing "a short, wide area: the rows share its height"
    (is (= [166 62] (grid-tab/cell-size 8 4 1400 300))))
  (testing "never under 64×48"
    (is (= [64 48] (grid-tab/cell-size 8 4 400 200)))
    (is (= [64 48] (grid-tab/cell-size 8 4 0 0))))
  (testing "more than 4 rows: sized as 4 rows are, the rest scroll, and the scroll bar takes its width"
    (is (= [69 69] (grid-tab/cell-size 8 5 633 472)))
    (is (= [69 69] (grid-tab/cell-size 8 26 633 472)))
    (is (= [165 62] (grid-tab/cell-size 8 10 1400 300)))
    (is (= [64 48] (grid-tab/cell-size 8 26 400 200)))))

(deftest label-size-test
  (testing "12 px at the smallest cell, 16 px at most"
    (is (= 12 (grid-tab/label-size 64 48)))
    (is (= 12 (grid-tab/label-size 70 70)))
    (is (= 14 (grid-tab/label-size 84 84)))
    (is (= 16 (grid-tab/label-size 123 123))))
  (testing "a wide, short cell's size follows its height"
    (is (= 14 (grid-tab/label-size 166 62)))
    (is (= 12 (grid-tab/label-size 166 48)))))

(def ^:private described
  (atom []))

(defn- cue-cell
  [context col row]
  (swap! described conj [:trigger-cue [col row]])
  (grid-cell/grid-cell {:fx/context context :col col :row row :size [80 60] :font-size 12}))

(defn- effects-cell
  [context col row]
  (swap! described conj [:trigger-effect [col row]])
  (grid-cell/effects-cell {:fx/context context :col col :row row :size [80 60] :font-size 12}))

(defn- grids
  [ctx]
  (reset! described [])
  (let [descs (into {} (for [[type cell] [[:trigger-cue cue-cell] [:trigger-effect effects-cell]]
                             row (range 4)
                             col (range 8)]
                         [[type [col row]] (fx/sub-ctx ctx cell col row)]))]
    [descs (set @described)]))

(def ^:private doc
  #uuid "00000000-0000-0000-0000-0000000035d1")

(def ^:private plain-grids
  (-> (domains/build-initial-state)
      (tg/set-cues {[1 0] {:items []}})
      (tg/set-fxs {[1 0] {:items [] :active? false}})
      (assoc-in [:config :input :trigger-map] {})
      (assoc-in [:grid :selected-cell] [0 0])
      (assoc-in [:effects :selected-cell] [0 0])
      (assoc-in [:project :document-id] doc)))

(def ^:private key-h {:source :keyboard :id :h})
(def ^:private note-60 {:source :midi :channel 0 :note 60})
(def ^:private cue-a2 {:type :trigger-cue :target (tg/ck 1 0)})
(def ^:private fx-a2 {:type :trigger-effect :target (tg/fk 1 0)})
(def ^:private vibe-hit {:type :vibe :role :hit})
(def ^:private l1 #uuid "00000000-0000-0000-0000-0000000035a1")
(def ^:private l2 #uuid "00000000-0000-0000-0000-0000000035a2")

(defn- bindings [m] #(assoc-in % [:config :input :trigger-map] m))

(defn- learning
  ([target] (learning target l1))
  ([target id]
   #(assoc-in % [:ui :input-learn :active]
              (when target
                {:learn-id id :owner :binding :capture :press :document-id doc :target-action target}))))

(defn- showing
  [descs k]
  (set (keep (fn [[cell desc]] (when (get-in desc [:display-data k]) cell)) descs)))

(defn- learn-items
  [desc]
  (filterv #(re-find #"-(learn|cancel-learn|clear)$" (str (:id %))) (:context-menu-items desc)))

(defn- trigger-items
  [desc]
  (into {} (keep (fn [{:keys [text disable on-action]}] (when-not disable [text on-action]))) (learn-items desc)))

(defn- walk
  [ctx observe steps]
  (reduce (fn [ctx [label f ran seen]]
            (let [ctx' (fx/swap-context ctx f)
                  [descs described] (grids ctx')]
              (testing label
                (is (= ran described) "the cells described again")
                (is (= seen (observe descs))))
              ctx'))
          ctx
          steps))

(deftest cell-wrappers-rerun-only-for-changed-indicators-test
  (let [C [:trigger-cue [1 0]]
        E [:trigger-effect [1 0]]
        ctx (fx/create-context plain-grids #(cache/lru-cache-factory % :threshold 4096))
        [base warm] (grids ctx)]
    (is (= 64 (count warm)) "warm: each cell of both grids described once")
    (is (= #{} (showing base :has-trigger?) (showing base :learning?)))
    (testing "every cell's menu has Learn, Cancel Learning and Clear, ids after the cell's"
      (is (= [["grid-cell-1-0-learn" "Learn Control…"] ["grid-cell-1-0-cancel-learn" "Cancel Learning"]
              ["grid-cell-1-0-clear" "Clear Control"]]
             (mapv (juxt :id :text) (learn-items (base C)))))
      (is (= ["effects-cell-1-0-learn" "effects-cell-1-0-cancel-learn" "effects-cell-1-0-clear"]
             (mapv :id (learn-items (base E)))))
      (is (every? (fn [desc] (= [{:event/type :ui/open-dialog :dialog-id :trigger-editor}]
                                (keep (fn [{:keys [text on-action]}]
                                        (when (= "Configure Controls…" text) (dissoc on-action :data)))
                                      (:context-menu-items desc))))
                  [(base C) (base E)])
          "Configure Controls… opens the cell's controls")
      (is (every? #(= {"Learn Control…" {:event/type :input/start-learn
                                         :target-action {:type (first (key %))
                                                         :target (condp = (key %) C (tg/ck 1 0) E (tg/fk 1 0) (second (key %)))}
                                         :document-id doc}}
                      (trigger-items (val %)))
                  base)
          "Cancel and Clear disabled: no learn waits, nothing is bound; A2's cue and effect cell are learned by their keys, an empty slot by itself"))
    (testing "a selection: the old cell and the new"
      (walk ctx #(showing % :selected?)
            [["cue A1 to A2" #(assoc-in % [:grid :selected-cell] [1 0]) #{[:trigger-cue [0 0]] C}
              #{C [:trigger-effect [0 0]]}]]))
    (testing "a key for a Vibe role: no cell described, none gains ⚡ or Clear"
      (let [[descs ran] (grids (fx/swap-context ctx (bindings {key-h vibe-hit})))]
        (is (= #{} ran))
        (is (= #{} (showing descs :has-trigger?)))
        (is (every? #(= ["Learn Control…"] (keys (trigger-items %))) (vals descs)))))
    (testing "keys for a cell: the cells whose ⚡ changes, no other"
      (walk ctx (fn [descs] (mapv #(get-in descs [% :display-data :has-trigger?]) [C E]))
            [["two keys for cue A2" (bindings {key-h cue-a2 note-60 cue-a2}) #{C} [true false]]
             ["one of them gone: it still has one, its Clear names it" (bindings {note-60 cue-a2}) #{C} [true false]]
             ["its last key on the effects cell at the same place" (bindings {note-60 fx-a2}) #{C E} [false true]]
             ["and on a Vibe role" (bindings {note-60 vibe-hit}) #{E} [false false]]
             ["a key that follows the cue's mode" (bindings {note-60 (assoc cue-a2 :behavior :follow)}) #{C}
              [true false]]
             ["its behavior alone" (bindings {note-60 (assoc cue-a2 :behavior :momentary)}) #{} [true false]]])
      (let [[descs] (grids (fx/swap-context ctx (bindings {key-h cue-a2})))]
        (is (= {"Learn Control…" {:event/type :input/start-learn :target-action cue-a2 :document-id doc}
                "Clear Control (Key H)" {:event/type :input/clear-cell-triggers :target-action cue-a2}}
               (trigger-items (descs C))))
        (is (= {"Learn Control…" {:event/type :input/start-learn :target-action fx-a2 :document-id doc}}
               (trigger-items (descs E)))))
      (let [[descs] (grids (fx/swap-context ctx (bindings {key-h cue-a2 note-60 cue-a2})))]
        (is (= {:event/type :input/clear-cell-triggers :target-action cue-a2}
               (get (trigger-items (descs C)) "Clear Controls (Key H, MIDI Ch 1 Note 60)"))
            "two controls: Clear names both")))
    (testing "learns: the cells whose LEARN changes, no other"
      (walk ctx #(showing % :learning?)
            [["a Vibe role's" (learning vibe-hit) #{} #{}]
             ["cue A2's" (learning cue-a2) #{C} #{C}]
             ["the effects cell's at the same place" (learning fx-a2) #{C E} #{E}]
             ["none" (learning nil) #{E} #{}]
             ["cue A2's again" (learning cue-a2) #{C} #{C}]
             ["a Vibe role's while cue A2's waits: its LEARN goes" (learning vibe-hit) #{C} #{}]]))
    (testing "Learn restarted on the same cell, a new attempt: only that cell's Cancel changes"
      (let [waiting (fx/swap-context ctx (learning cue-a2 l1))
            [descs] (grids waiting)]
        (is (= {:event/type :input/cancel-learn :learn-id l1 :document-id doc}
               (get (trigger-items (descs C)) "Cancel Learning")))
        (walk waiting #(get (trigger-items (% C)) "Cancel Learning")
              [["restarted" (learning cue-a2 l2) #{C}
                {:event/type :input/cancel-learn :learn-id l2 :document-id doc}]])))
    (testing "a capture at the effects cell: LEARN and Cancel go, ⚡ and Clear come, in one state"
      (let [waiting (fx/swap-context ctx (learning fx-a2))
            [descs] (grids waiting)
            momentary (assoc fx-a2 :behavior :momentary)
            captured (fx/swap-context waiting (comp (bindings {key-h momentary}) (learning nil)))
            [descs' ran] (grids captured)]
        (is (= [true false] ((juxt :learning? :has-trigger?) (:display-data (descs E)))))
        (is (= {"Learn Control…" {:event/type :input/start-learn :target-action fx-a2 :document-id doc}
                "Cancel Learning" {:event/type :input/cancel-learn :learn-id l1 :document-id doc}}
               (trigger-items (descs E)))
            "Cancel names the attempt it shows")
        (is (= #{E} ran))
        (is (= [false true] ((juxt :learning? :has-trigger?) (:display-data (descs' E)))))
        (is (= {"Learn Control…" {:event/type :input/start-learn :target-action fx-a2 :document-id doc}
                "Clear Control (Key H)" {:event/type :input/clear-cell-triggers :target-action fx-a2}}
               (trigger-items (descs' E))))
        (is (= momentary (fx/sub-val captured get-in [:config :input :trigger-map key-h]))
            "the binding keeps its behavior")))
    (testing "a cell with content, renamed: it is described again, with its new name"
      (let [labels (fn [descs] [(cue-chains/label (:display-data (descs [:trigger-cue [3 2]])))
                                (grid-cell/effects-label (:display-data (descs [:trigger-effect [3 2]])))])
            both #{[:trigger-cue [3 2]] [:trigger-effect [3 2]]}]
        (walk ctx labels
              [["filled" #(-> %
                              (tg/with-cue [3 2] {:name "Intro" :items [{:type :preset :preset-id :circle}]})
                              (tg/with-fx [3 2] {:name "Wobble" :items [{:type :effect :effect-id :scale}]}))
                both ["Intro" "Wobble"]]
               ["renamed" #(-> %
                               (tg/assoc-cue-in [3 2] [:name] "Outro")
                               (tg/assoc-fx-in [3 2] [:name] "Wiggle"))
                both ["Outro" "Wiggle"]]])))))

(deftest cell-label-says-an-ilda-file-test
  (is (= "GHOST.ild" (cue-chains/label {:first-preset-id :ilda :first-label "GHOST.ild" :preset-count 1})))
  (is (= "GHOST.ild +1" (cue-chains/label {:first-preset-id :ilda :first-label "GHOST.ild" :preset-count 2})))
  (is (= "ILDA file" (cue-chains/label {:first-preset-id :ilda :preset-count 1})))
  (is (= "Layered Waves" (cue-chains/label {:first-preset-id :abstraction :preset-count 1})))
  (is (= "spiral wave" (cue-chains/label {:first-preset-id :spiral-wave :preset-count 1})) "a preset this build doesn't have: its id"))

(deftest cell-label-says-a-texts-words-test
  (is (= "“DROP”" (cue-chains/label {:first-preset-id :text :first-label "“DROP”" :preset-count 1})))
  (is (= "“DROP” +1" (cue-chains/label {:first-preset-id :text :first-label "“DROP”" :preset-count 2}))))
