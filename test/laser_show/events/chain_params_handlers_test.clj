(ns laser-show.events.chain-params-handlers-test
  "Boolean params keep false, a numeric field commits only a number, a colour
   edit takes only a plain colour for the effect it names by instance, an :int
   param stores a whole number, and calibration edits find their effect."
  (:require
   [laser-show.test-support.grid :as tg]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects.intensity]
   [laser-show.animation.effects.points]
   [laser-show.animation.effects.calibration]
   [laser-show.animation.warp :as warp]
   [laser-show.animation.chain-paths :as chain-paths]
   [laser-show.events.core :as events]
   [laser-show.events.handlers.chain.params :as params]
   [laser-show.events.handlers.keyframe :as keyframe]
   [laser-show.events.helpers :as h]
   [laser-show.state.domains :as domains]
   [laser-show.state.history :as history]
   [laser-show.test-support.pipeline :as pipeline])
  (:import [javafx.event ActionEvent]))

(def config (chain-paths/chain-config :effect-chains (tg/fid 0 0)))

(def state
  (tg/placed {:chains {:effect-chains {[0 0] {:items [{:effect-id :test
                                            :params {:invert? true :amount 0.5}
                                            :keyframe-modulator {:enabled? true
                                                                 :normalize? true
                                                                 :keyframes []}}]}}}}))

(deftest first-some-test
  (is (false? (h/first-some false nil)))
  (is (false? (h/first-some nil false)))
  (is (= 1 (h/first-some nil 1 2)))
  (is (nil? (h/first-some nil nil))))

(deftest update-param-from-text-test
  (let [commit (fn [event]
                 (get-in (params/handle-update-param-from-text
                          state config (merge {:effect-path [0] :param-key :amount :min 0.0 :max 1.0 :is-int? false} event))
                         [:chains :effect-chains (tg/fid 0 0) :items 0 :params :amount]))]
    (is (= 0.25 (commit {:text "0.25"})) "the field's text, read on the FX thread")
    (is (= 1.0 (commit {:text "4"})) "clamped")
    (doseq [text ["abc" "" "NaN" "Infinity"]]
      (is (= 0.5 (commit {:text text})) (str (pr-str text) " changes nothing")))
    (is (= 0.5 (commit {:fx/event (ActionEvent.)})) "an ActionEvent without its text changes nothing")))

(deftest update-color-param-takes-a-plain-colour-test
  (let [id #uuid "ffffffff-0000-0000-0000-0000000000b4"
        cell (tg/placed {:chains {:effect-chains {[0 0] {:items [{:id id :effect-id :set-color :params {:red 1.0 :green 1.0 :blue 1.0}}]}}}})
        rgb #(select-keys (get-in % (tg/fx-path % [0 0] :items 0 :params)) [:red :green :blue])
        commit #(params/handle-update-color-param cell config (merge {:domain :effect-chains :entity-key (tg/fid 0 0) :effect-instance-id id} %))]
    (is (= {:red 0.2 :green 0.4 :blue 0.6} (rgb (commit {:color [0.2 0.4 0.6]}))))
    (is (= {:red 1.0 :green 0.0 :blue 0.5} (rgb (commit {:color [3 -1.0 0.5]}))) "clamped to 0.0-1.0")
    (testing "anything else changes nothing"
      (doseq [payload [{:fx/event (ActionEvent.)} {:color nil} {:color [0.1 0.2]} {:color [0.1 ##NaN 0.3]}
                       {:color "#ff0000"} {:color {:red 0.1 :green 0.2 :blue 0.3}} {}]]
        (is (identical? cell (commit payload)) (pr-str payload))))
    (testing "no such effect: nothing, not a new item"
      (is (identical? cell (commit {:effect-instance-id #uuid "ffffffff-0000-0000-0000-0000000000b5" :color [0.1 0.2 0.3]})))
      (is (identical? cell (commit {:effect-instance-id nil :color [0.1 0.2 0.3]}))))))

(deftest update-color-param-follows-the-instance-test
  (let [a #uuid "aaaaaaaa-0000-0000-0000-0000000000c2"
        b #uuid "bbbbbbbb-0000-0000-0000-0000000000c2"
        p #uuid "cccccccc-0000-0000-0000-0000000000c2"
        other #uuid "dddddddd-0000-0000-0000-0000000000c2"
        white {:red 1.0 :green 1.0 :blue 1.0}
        set-color (fn [id] {:id id :effect-id :set-color :enabled? true :params white})
        pick (fn [domain & {:as more}]
               (merge {:domain domain :entity-key (if (= :cue-chains domain) (tg/cid 0 0) (tg/fid 0 0)) :effect-instance-id a :effect-path [0] :color [0.0 0.5 1.0]}
                      more))
        commit (fn [state event]
                 (params/handle-update-color-param state (chain-paths/chain-config (:domain event) (:entity-key event)) event))
        colour-of #(select-keys (get-in %1 (conj %2 :params)) [:red :green :blue])
        lands-on (fn [state event leaf]
                   (let [after (commit state event)]
                     (is (= {:red 0.0 :green 0.5 :blue 1.0} (colour-of after leaf)) (str "A, now at " leaf))
                     (is (= state (update-in after (conj leaf :params) merge white)) "nothing else")))]
    (testing "an effects cell's chain, B now where A was rendered"
      (let [cell [:chains :effect-chains (tg/fid 0 0) :items]
            event (pick :effect-chains)]
        (lands-on (assoc-in {} cell [(set-color b) (set-color a)]) event (conj cell 1))
        (lands-on (assoc-in {} cell [{:type :group :id other :items [(set-color b) (set-color a)]}]) event (conj cell 0 :items 1))
        (let [b-only (assoc-in {} cell [(set-color b)])]
          (is (identical? b-only (commit b-only event)) "A gone, B in its place: nothing"))
        (let [unnamed (assoc-in {} cell [(set-color a)])]
          (is (identical? unnamed (commit unnamed (assoc event :effect-instance-id nil))) "an instance it can't find: nothing"))))
    (testing "a cue item's effect: the owner, then the effect among its own"
      (let [root [:chains :cue-chains (tg/cid 0 0) :items]
            event (pick :cue-chains :owner-id p)
            moved (assoc-in {} root [{:id other :type :preset :preset-id :circle :effects [(set-color b)]}
                                     {:id p :type :preset :preset-id :circle :effects [(set-color b) (set-color a)]}])]
        (lands-on moved event (conj root 1 :effects 1))
        (is (identical? moved (commit moved (dissoc event :owner-id))) "no owner named: nothing")))
    (testing "one that names no instance, only a place: nothing"
      (let [root [:chains :cue-chains (tg/cid 0 0) :items]
            items (assoc-in {} root [{:id p :type :preset :preset-id :circle :params (assoc white :radius 0.5)}])]
        (is (identical? items (commit items {:domain :cue-chains :entity-key (tg/cid 0 0) :effect-path [0] :color [0.0 0.5 1.0]})))))))

(deftest update-param-rounds-an-int-param-test
  (let [cell (tg/assoc-fx-in {} [0 0] [:items] [{:id #uuid "eeeeeeee-0000-0000-0000-0000000000e1" :effect-id :decimate :enabled? true :params {:kpps 25 :fps 30}}
                        {:id #uuid "eeeeeeee-0000-0000-0000-0000000000e2" :effect-id :intensity :enabled? true :params {:amount 1.0}}])
        param #(get-in %1 (tg/fx-path %1 [0 0] :items %2 :params %3))
        commit (fn [event] (params/handle-update-param cell config (merge {:effect-path [0]} event)))]
    (testing "an effect's :int parameter"
      (is (= 26 (param (commit {:param-key :kpps :fx/event 25.6}) 0 :kpps)))
      (is (= 25 (param (commit {:param-key :kpps :fx/event 25.4}) 0 :kpps)))
      (is (instance? Long (param (commit {:param-key :kpps :fx/event 25.6}) 0 :kpps)) "a long, not 26.0")
      (is (= 30 (param (commit {:param-key :fps :value 30.25}) 0 :fps)) "from :value too")
      (is (= 40 (param (commit {:param-key :fps :fx/event 40}) 0 :fps)) "a whole number as it is"))
    (testing "a :float parameter keeps its decimals"
      (is (= 0.25 (param (commit {:effect-path [1] :param-key :amount :fx/event 0.25}) 1 :amount))))
    (testing "what isn't a finite number is stored as before"
      (is (= {:type :sine :min 1.0 :max 2.0} (param (commit {:param-key :kpps :fx/event {:type :sine :min 1.0 :max 2.0}}) 0 :kpps)))
      (is (false? (param (commit {:param-key :kpps :fx/event false}) 0 :kpps))))
    (testing "a preset's :int parameter, in a cue chain"
      (let [cue (tg/assoc-cue-in {} [0 0] [:items] [{:id #uuid "eeeeeeee-0000-0000-0000-0000000000e3" :type :preset :preset-id :star
                            :params {:spikes 5 :outer-radius 0.5}}])
            cue-config (chain-paths/chain-config :cue-chains (tg/cid 0 0))
            edited #(params/handle-update-param cue cue-config {:effect-path [0] :param-key %1 :fx/event %2})]
        (is (= 7 (get-in (edited :spikes 6.7) (tg/cue-path (edited :spikes 6.7) [0 0] :items 0 :params :spikes))))
        (is (= 0.45 (get-in (edited :outer-radius 0.45) (tg/cue-path (edited :outer-radius 0.45) [0 0] :items 0 :params :outer-radius)))
            "its :float parameter keeps its decimals")))))

(deftest update-param-unchecked-checkbox-test
  (testing "checkbox :fx/event false is stored as false"
    (let [result (params/handle-update-param state config {:effect-path [0]
                                                           :param-key :invert?
                                                           :fx/event false})]
      (is (false? (get-in result (tg/fx-path result [0 0] :items 0 :params :invert?))))))
  (testing ":value false (no :fx/event) is stored as false"
    (let [result (params/handle-update-param state config {:effect-path [0]
                                                           :param-key :invert?
                                                           :value false})]
      (is (false? (get-in result (tg/fx-path result [0 0] :items 0 :params :invert?))))))
  (testing ":fx/event still wins over :value"
    (let [result (params/handle-update-param state config {:effect-path [0]
                                                           :param-key :amount
                                                           :fx/event 0.9
                                                           :value 0.1})]
      (is (= 0.9 (get-in result (tg/fx-path result [0 0] :items 0 :params :amount)))))))

(deftest keyframe-set-normalize-false-test
  (let [result (keyframe/handle {:event/type :keyframe/set-normalize
                                 :domain :effect-chains
                                 :entity-key (tg/fid 0 0)
                                 :effect-path [0]
                                 :normalize? false
                                 :state state})]
    (is (false? (get-in (:state result) (tg/fx-path (:state result) [0 0] :items 0
                                :keyframe-modulator :normalize?))))))

(def ^:private projector-config (chain-paths/chain-config :projector-effects :p1))

(def ^:private projector-state
  {:chains {:projector-effects {:p1 {:items [{:effect-id :rgb-curves :params {}}
                                             {:effect-id :axis-transform :params {:mirror-x? false}}
                                             {:type :group :items [{:effect-id :rgb-curves :params {}}
                                                                   {:effect-id :axis-transform :params {}}]}]}}}})

(deftest projector-effect-bool-param-test
  (let [result (params/handle-update-param projector-state projector-config
                                           {:effect-path [1] :param-key :mirror-x? :fx/event true})]
    (is (true? (get-in result [:chains :projector-effects :p1 :items 1 :params :mirror-x?])))
    (is (false? (get-in (params/handle-update-param result projector-config
                                                    {:effect-path [1] :param-key :mirror-x? :fx/event false})
                        [:chains :projector-effects :p1 :items 1 :params :mirror-x?])))))

(deftest nested-projector-effect-param-test
  (let [result (params/handle-update-param projector-state projector-config
                                           {:effect-path [2 :items 1] :param-key :swap-axes? :fx/event true})]
    (is (true? (get-in result [:chains :projector-effects :p1 :items 2 :items 1 :params :swap-axes?])))
    (is (nil? (get-in result [:chains :projector-effects :p1 :items 2 :params :swap-axes?]))
        "the group itself is untouched")))

(def ^:private c1 #uuid "cccccccc-0000-0000-0000-0000000000f1")
(def ^:private c2 #uuid "cccccccc-0000-0000-0000-0000000000f2")
(def ^:private d1 #uuid "cccccccc-0000-0000-0000-0000000000f3")
(def ^:private pin #uuid "cccccccc-0000-0000-0000-0000000000f4")

(def ^:private corners
  {:tl-x -1.0 :tl-y 1.0 :tr-x 1.0 :tr-y 1.0 :bl-x -1.0 :bl-y -1.0 :br-x 1.0 :br-y -1.0})

(def ^:private corner-map
  {:tl {:x :tl-x :y :tl-y} :tr {:x :tr-x :y :tr-y} :bl {:x :bl-x :y :bl-y} :br {:x :br-x :y :br-y}})

(defn- curves [id]
  {:id id :effect-id :rgb-curves :enabled? true
   :params {:r-curve-points [[0.0 0.0] [0.5 0.5] [1.0 1.0]]
            :g-curve-points [[0.0 0.0] [1.0 1.0]]
            :b-curve-points [[0.0 0.0] [1.0 1.0]]}})

(defn- calibration
  [items]
  (-> (domains/build-initial-state)
      (assoc :projectors {:p1 {:name "P1" :host "10.0.0.1" :port 7255 :enabled? true :zone-groups []}})
      (assoc-in [:chains :projector-effects :p1 :items] items)
      (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})
      (history/mark-clean)))

(deftest calibration-edits-find-their-effect-test
  (let [[c1-fx c2-fx d-fx p-fx] [(curves c1) (curves c2)
                                 {:id d1 :effect-id :decimate :enabled? true :params {:kpps 30 :fps 60}}
                                 {:id pin :effect-id :corner-pin :enabled? true :params corners}]
        moved (calibration [d-fx p-fx c2-fx c1-fx])
        shown-at {c1 [0] d1 [2] pin [3]}
        now {c1 3 d1 0 pin 1}
        edit (fn [type id & {:as more}]
               (merge {:event/type type :domain :projector-effects :entity-key :p1
                       :effect-path (shown-at id) :effect-instance-id id}
                      more))
        chain #(get-in % [:chains :projector-effects :p1 :items])
        edits [[(edit :chain/add-curve-point c1 :channel :r :x 0.25 :y 0.1)
                #(= [[0.0 0.0] [0.25 0.1] [0.5 0.5] [1.0 1.0]] (get-in % [:params :r-curve-points]))]
               [(edit :chain/update-curve-point c1 :channel :r :point-idx 1 :x 0.6 :y 0.9)
                #(= [[0.0 0.0] [0.6 0.9] [1.0 1.0]] (get-in % [:params :r-curve-points]))]
               [(edit :chain/remove-curve-point c1 :channel :r :point-idx 1)
                #(= [[0.0 0.0] [1.0 1.0]] (get-in % [:params :r-curve-points]))]
               [(edit :chain/update-param d1 :param-key :kpps :value 40)
                #(= 40 (get-in % [:params :kpps]))]
               [(edit :chain/update-param-from-text d1 :param-key :fps :min 5 :max 120 :is-int? true :text "50")
                #(= 50 (get-in % [:params :fps]))]
               [(edit :chain/update-spatial-params pin :point-id :tl :x -0.5 :y 0.5 :param-map corner-map)
                #(= [-0.5 0.5] ((juxt :tl-x :tl-y) (:params %)))]
               [(edit :chain/reset-params pin :defaults-map (assoc corners :tl-x -0.9))
                #(= (assoc corners :tl-x -0.9) (:params %))]]]
    (testing "each lands on its own effect, where it is now, and on nothing else: one undo step"
      (doseq [[event landed?] edits]
        (let [i (now (:effect-instance-id event))
              after (pipeline/run-event moved event)]
          (is (landed? (get (chain after) i)) (str (:event/type event) ": its effect"))
          (is (= (chain moved) (assoc (chain after) i (get (chain moved) i)))
              (str (:event/type event) ": the others as they were"))
          (is (= 1 (count (get-in after [:history :undo-stack]))) (str (:event/type event) ": one undo step")))))
    (testing "the curves' channel is kept under the effect's id, so it stays with the effect"
      (is (= :g (get-in (pipeline/run-event moved (edit :chain/set-active-curve-channel c1 :tab-id :g))
                        [:ui :projector-effect-ui-state :p1 :ui-modes c1 :active-curve-channel]))))
    (testing "once its effect is gone, or its laser: nothing ({})"
      (let [no-c1 (calibration [d-fx p-fx c2-fx])
            no-laser (pipeline/run-event moved {:event/type :projectors/remove :projector-id :p1})]
        (is (nil? (get-in no-laser [:chains :projector-effects :p1])) "the laser's remove takes its chain")
        (doseq [[event] edits
                [s why] (cond-> [[no-laser "its laser removed"]]
                          (= c1 (:effect-instance-id event)) (conj [no-c1 "C1 deleted"]))]
          (is (= {} (events/handle-event-pipeline (assoc event :state s :time 1000)))
              (str (:event/type event) ": " why)))))))

(deftest ui-modes-are-kept-by-the-effects-id-test
  (let [ui-modes [:ui :dialogs :effect-chain-editor :ui-modes]
        cell (tg/assoc-fx-in (domains/build-initial-state) [0 0] [:items] [{:id :b :effect-id :scale :params {}} {:id :a :effect-id :scale :params {}}])
        set-mode #(:state (events/handle-event-pipeline (merge {:event/type :chain/set-ui-mode :domain :effect-chains
                                                                :entity-key (tg/fid 0 0) :state cell}
                                                               %)))]
    (is (= :a (chain-paths/ui-key {:effect-path [1] :effect-instance-id :a})))
    (is (= [1] (chain-paths/ui-key {:effect-path [1]})))
    (let [s (set-mode {:effect-path [0] :effect-instance-id :a :mode :numeric})]
      (is (= :numeric (get-in s (conj ui-modes :a))) "A, shown at [0], now at [1]: under its id")
      (is (nil? (get-in s (conj ui-modes [0]))) "not under the place it was shown at, B's now")
      (is (nil? (get-in s (conj ui-modes [1]))) "nor under its place now"))
    (is (= :numeric (get-in (set-mode {:effect-path [0] :mode :numeric}) (conj ui-modes [0])))
        "an event that names no effect: its place, as before")))

(deftest curve-point-by-value-test
  (let [points [[0.0 0.0] [0.3 0.3] [0.6 0.6] [1.0 1.0]]
        s (calibration [(assoc-in (curves c1) [:params :r-curve-points] points)])
        move (fn [state & {:as more}]
               (pipeline/run-event state (merge {:event/type :chain/update-curve-point :domain :projector-effects :entity-key :p1
                                  :effect-path [0] :effect-instance-id c1 :channel :r}
                                 more)))
        points-of #(get-in % [:chains :projector-effects :p1 :items 0 :params :r-curve-points])]
    (testing "the point named by its value moves past its neighbour in one event"
      (is (= [[0.0 0.0] [0.6 0.6] [0.7 0.4] [1.0 1.0]] (points-of (move s :point [0.3 0.3] :x 0.7 :y 0.4)))))
    (testing "applied twice: the second finds no point at (0.3 0.3) and changes nothing"
      (let [once (move s :point [0.3 0.3] :x 0.7 :y 0.4)]
        (is (= (points-of once) (points-of (move once :point [0.3 0.3] :x 0.7 :y 0.4))))))
    (testing "a corner, named by its value, keeps its x"
      (is (= [[0.0 0.2] [0.3 0.3] [0.6 0.6] [1.0 1.0]] (points-of (move s :point [0.0 0.0] :x 0.5 :y 0.2)))))
    (testing "without :point, the index, as before"
      (is (= [[0.0 0.0] [0.6 0.6] [0.7 0.4] [1.0 1.0]] (points-of (move s :point-idx 1 :x 0.7 :y 0.4)))))))

(def ^:private pg-warp-id #uuid "cccccccc-0000-0000-0000-0000000000f5")

(defn- pg-grid-warp-state
  [mesh]
  (calibration [(curves c1) {:id pg-warp-id :effect-id :grid-warp :enabled? true :params {:mesh mesh}}]))

(defn- pg-mesh-event
  [type & {:as more}]
  (merge {:event/type type :domain :projector-effects :entity-key :p1 :effect-path [1]
          :effect-instance-id pg-warp-id :param-key :mesh}
         more))

(defn- pg-mesh-of [s]
  (get-in s [:chains :projector-effects :p1 :items 1 :params :mesh]))

(deftest update-mesh-node-reads-finite-test
  (let [s (pg-grid-warp-state (warp/identity-mesh 3 3))
        move #(pg-mesh-of (pipeline/run-event s (pg-mesh-event :chain/update-mesh-node :point-id %1 :x %2 :y %3)))]
    (testing "node [i j] is column i of row j, from the bottom: [1 1] is the centre"
      (is (= (assoc-in (warp/identity-mesh 3 3) [:points 4] [0.2 0.0]) (move [1 1] 0.2 0.0)))
      (is (= (assoc-in (warp/identity-mesh 3 3) [:points 5] [0.9 0.1]) (move [2 1] 0.9 0.1))))
    (testing "held to -1..1"
      (is (= [1.0 -1.0] (nth (:points (move [0 0] 3.0 -7)) 0))))
    (testing "a coordinate that isn't finite, or a node not in the mesh, changes nothing"
      (doseq [[node x y] [[[1 1] ##NaN 0.0] [[1 1] 0.0 ##Inf] [[1 1] "0.2" 0.0] [[1 1] nil 0.0]
                          [[3 0] 0.0 0.0] [[0 -1] 0.0 0.0] [nil 0.0 0.0] [[1] 0.0 0.0] [[1.0 1] 0.2 0.0]]]
        (is (= (warp/identity-mesh 3 3) (move node x y)) (pr-str [node x y])))))
  (testing "a bad saved mesh is read as the identity, then moved"
    (is (= (assoc-in (warp/identity-mesh 3 3) [:points 4] [0.2 0.0])
           (pg-mesh-of (pipeline/run-event (pg-grid-warp-state {:cols 3 :rows 3 :points [[0 0]]})
                                           (pg-mesh-event :chain/update-mesh-node :point-id [1 1] :x 0.2 :y 0.0))))))
  (testing "one undo step, and undo brings the node back"
    (let [s (pg-grid-warp-state (warp/identity-mesh 3 3))
          after (pipeline/run-event s (pg-mesh-event :chain/update-mesh-node :point-id [1 1] :x 0.2 :y 0.0))]
      (is (= 1 (count (get-in after [:history :undo-stack]))))
      (is (= (warp/identity-mesh 3 3) (pg-mesh-of (pipeline/run-event after {:event/type :edit/undo})))))))

(deftest set-mesh-size-resamples-test
  (let [moved (assoc-in (warp/identity-mesh 3 3) [:points 4] [0.2 0.0])
        s (pg-grid-warp-state moved)
        resize #(pg-mesh-of (pipeline/run-event s (pg-mesh-event :chain/set-mesh-size :axis %1 :fx/event %2)))]
    (testing "5 columns: the warp kept, the node at (0.5, 0) at (0.6, 0)"
      (let [m (resize :cols 5)]
        (is (= [5 3 15] [(:cols m) (:rows m) (count (:points m))]))
        (is (= [0.6 0.0] (mapv #(/ (Math/round (* 1e9 (double %))) 1e9) (nth (:points m) (+ 5 3)))))))
    (testing "rows too, a spinner's Integer"
      (is (= [3 4] ((juxt :cols :rows) (resize :rows (Integer/valueOf 4))))))
    (testing "held to 2..9"
      (is (= [9 3] ((juxt :cols :rows) (resize :cols 40))))
      (is (= [3 2] ((juxt :cols :rows) (resize :rows 1)))))
    (testing "the same size, a size that isn't a finite number, or no axis: nothing changes"
      (doseq [[axis v] [[:cols 3] [:cols ##NaN] [:rows "4"] [:rows nil] [:depth 4] [nil 4]]]
        (is (= moved (resize axis v)) (pr-str [axis v]))))))

(deftest text-keeps-what-was-typed-test
  (let [cfg (chain-paths/chain-config :cue-chains (tg/cid 0 0))
        st {:chains {:cue-chains {(tg/cid 0 0) {:items [{:type :preset :preset-id :text :id #uuid "7e000000-0000-4000-8000-000000000001"
                                                   :params {:text "LASER" :font :simplex}}]}}}}
        set-text (fn [v] (get-in (params/handle-update-param st cfg {:effect-path [0] :param-key :text :value v})
                                 [:chains :cue-chains (tg/cid 0 0) :items 0 :params :text]))]
    (is (= "Café Москва" (set-text "Café Москва")) "kept as typed, though Simplex draws only \"Cafe \"")
    (is (= "A B" (set-text "A\tB")))
    (is (= (apply str (repeat 64 "A")) (set-text (apply str (repeat 70 "A")))))
    (is (= "LASER" (set-text 42)) "a non-string changes nothing")))
