(ns laser-show.views.components.grid-tab-test
  "The grid's cell size and label size for the space the tab gives it, and
   which cells of both grids an edit describes again."
  (:require [cljfx.api :as fx]
            [clojure.core.cache :as cache]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.vibes.faders :as faders]
            [laser-show.views.components.export-menu :as export-menu]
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
(def ^:private cue-a2 {:type :trigger-cue :target (tg/ck 1 0)})
(def ^:private fx-a2 {:type :trigger-effect :target (tg/fk 1 0)})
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
    (is (= [] (fx/sub-ctx ctx export-menu/menu-items :cue (tg/ck 1 0))) "no exporter installed: no Export submenu")
    (testing "⚡ and LEARN: the cue cell's and the effects cell's at the same place are told apart"
      (walk ctx (fn [descs] [(showing descs :has-trigger?) (showing descs :learning?)])
            [["a key for cue A2" (bindings {key-h cue-a2}) #{C} [#{C} #{}]]
             ["moved to the effects cell" (bindings {key-h fx-a2}) #{C E} [#{E} #{}]]
             ["which is learned too" (learning fx-a2) #{E} [#{E} #{E}]]]))
    (testing "a selection: the old cell and the new"
      (walk ctx #(showing % :selected?)
            [["cue A1 to A2" #(assoc-in % [:grid :selected-cell] [1 0]) #{[:trigger-cue [0 0]] C}
              #{C [:trigger-effect [0 0]]}]]))
    (testing "Learn restarted on the same cell, a new attempt: only that cell's Cancel changes"
      (let [waiting (fx/swap-context ctx (learning cue-a2 l1))
            [descs] (grids waiting)]
        (is (= {:event/type :input/cancel-learn :learn-id l1 :document-id doc}
               (get (trigger-items (descs C)) "Cancel Learning")))
        (walk waiting #(get (trigger-items (% C)) "Cancel Learning")
              [["restarted" (learning cue-a2 l2) #{C}
                {:event/type :input/cancel-learn :learn-id l2 :document-id doc}]])))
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

(deftest effects-cell-says-what-it-holds-test
  (let [effect (fn [effect-id] {:id (random-uuid) :type :effect :effect-id effect-id :enabled? true :params {}})
        said (fn [cell]
               (let [{:keys [display-data label-fn tooltip-fn]}
                     (grid-cell/effects-cell {:fx/context (fx/create-context (tg/with-fx plain-grids [0 0] cell) cache/basic-cache-factory)
                                              :col 0 :row 0 :size [80 60] :font-size 12})]
                 [(label-fn display-data) (tooltip-fn display-data)]))]
    (is (= ["scale +1" "scale\nhue shift"] (said {:items [(effect :scale) (effect :hue-shift)]})))
    (is (= ["Groups only" nil] (said {:items [{:id (random-uuid) :type :group :items []}]})))
    (testing "a Master beside another effect: both, and where to switch it off"
      (let [[_ tooltip] (said (update (faders/master-cell) :items conj (effect :scale)))]
        (is (str/starts-with? tooltip "intensity\nscale\n"))
        (is (str/includes? tooltip "Active box"))))))

(deftest cell-label-says-an-ilda-file-test
  (is (= "GHOST.ild" (cue-chains/label {:first-preset-id :ilda :first-label "GHOST.ild" :preset-count 1})))
  (is (= "GHOST.ild +1" (cue-chains/label {:first-preset-id :ilda :first-label "GHOST.ild" :preset-count 2})))
  (is (= "ILDA file" (cue-chains/label {:first-preset-id :ilda :preset-count 1})))
  (is (= "Layered Waves" (cue-chains/label {:first-preset-id :abstraction :preset-count 1})))
  (is (= "spiral wave" (cue-chains/label {:first-preset-id :spiral-wave :preset-count 1})) "a preset this build doesn't have: its id"))

(deftest cell-label-says-a-texts-words-test
  (is (= "“DROP”" (cue-chains/label {:first-preset-id :text :first-label "“DROP”" :preset-count 1})))
  (is (= "“DROP” +1" (cue-chains/label {:first-preset-id :text :first-label "“DROP”" :preset-count 2}))))
