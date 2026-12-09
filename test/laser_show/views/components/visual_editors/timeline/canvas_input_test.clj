(ns laser-show.views.components.visual-editors.timeline.canvas-input-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.layout :as layout]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.visual-editors.timeline.canvas-input :as input]
            [laser-show.views.components.visual-editors.timeline.gesture :as gesture])
  (:import [javafx.scene.input KeyCode MouseButton]))

(def ^:private show-id #uuid "6f1c0000-0000-4000-8000-000000000002")

(def ^:private main-clip
  {:id :m1 :type :preset :preset-id :square :enabled? true :effects [] :track-id :t1
   :timeline/start 1.0 :timeline/duration 1.0})

(def ^:private take-clip
  {:id :c2 :type :preset :preset-id :square :enabled? true :effects [] :track-id :t1 :take-id :k1
   :timeline/start 3.0 :timeline/duration 1.0})

(defn- cue-with
  [shown?]
  {:editor-type :timeline
   :tracks [(cond-> {:id :t1 :type :track :takes [{:id :k1 :name "Take 1" :spans [[0.0 8.0]]}]}
              shown? (assoc :takes-shown? true))]
   :items [main-clip take-clip]})

(defn- value-with
  [shown? extra]
  (let [cue (cue-with shown?)]
    (merge {:show-id show-id
            :cue cue
            :rows (layout/rows (:tracks cue) (:items cue))
            :view {:zoom 50.0 :scroll-beat 0.0 :scroll-y 0.0 :width 1000.0 :height 400.0}
            :selection #{}
            :cursor-beat 2.0
            :snap {:enabled? true :value 0.25}}
           extra)))

(def ^:private value (value-with true {}))

(def ^:private main-y 54.0)

(def ^:private lane-y 88.0)

(defn- x-of [beat] (* 50.0 (double beat)))

(def ^:private main-range {:track-id :t1 :take-id nil :start 0.0 :end 4.0})

(def ^:private take-range {:track-id :t1 :take-id :k1 :start 0.0 :end 4.0})

(defn- key-result
  [code {:keys [shift? shortcut? dragging?]} v]
  (input/on-key code (boolean shift?) v {:dragging? (boolean dragging?)
                                         :modifiers {:shortcut? (boolean shortcut?)}}))

(defn- ev [type & kvs] (into {:event/type type :show-id show-id} (map vec) (partition 2 kvs)))

(deftest on-key-table-test
  (let [selected (value-with true {:selection #{:m1}})
        with-main-range (value-with true {:range main-range})
        with-take-range (value-with true {:range take-range})]
    (doseq [[label code opts v expected]
            [["Space plays" KeyCode/SPACE {} value {:dispatch (ev :timeline/toggle-play) :consumed? true}]
             ["Escape clears the selection" KeyCode/ESCAPE {} value {:dispatch (ev :timeline/clear-selection) :consumed? true}]
             ["Escape mid-drag cancels it" KeyCode/ESCAPE {:dragging? true} value {:cancel-drag? true :consumed? true}]
             ["shortcut D duplicates the selection" KeyCode/D {:shortcut? true} selected
              {:dispatch (ev :timeline/apply-op :op {:op :duplicate-clips :clip-ids #{:m1}}) :consumed? true}]
             ["shortcut D with nothing selected leaves the key" KeyCode/D {:shortcut? true} value nil]
             ["bare D isn't the canvas's" KeyCode/D {} value nil]
             ["shortcut U quantizes" KeyCode/U {:shortcut? true} value {:dispatch (ev :timeline/quantize-selection) :consumed? true}]
             ["shortcut U mid-drag takes the key and does nothing" KeyCode/U {:shortcut? true :dragging? true} value {:consumed? true}]
             ["shortcut Shift U opens the settings" KeyCode/U {:shortcut? true :shift? true} value
              {:dispatch {:event/type :timeline/open-quantize-settings} :consumed? true}]
             ["shortcut Shift U opens them mid-drag too" KeyCode/U {:shortcut? true :shift? true :dragging? true} value
              {:dispatch {:event/type :timeline/open-quantize-settings} :consumed? true}]
             ["bare U isn't the canvas's" KeyCode/U {} value nil]
             ["shortcut E splits the selection at the cursor" KeyCode/E {:shortcut? true} selected
              {:dispatch (ev :timeline/apply-op :op {:op :split-clips :clip-ids #{:m1} :at 2.0 :snap? false}) :consumed? true}]
             ["shortcut E with nothing selected leaves the key" KeyCode/E {:shortcut? true} value nil]
             ["shortcut Down swaps to the next take" KeyCode/DOWN {:shortcut? true} with-take-range
              {:dispatch (ev :timeline/swap-take :direction :next) :consumed? true}]
             ["shortcut Up to the previous one" KeyCode/UP {:shortcut? true} with-main-range
              {:dispatch (ev :timeline/swap-take :direction :prev) :consumed? true}]
             ["shortcut Down with no range leaves the key" KeyCode/DOWN {:shortcut? true} value nil]
             ["bare Up isn't the canvas's" KeyCode/UP {} with-take-range nil]
             ["Enter comps a take's range" KeyCode/ENTER {} with-take-range
              {:dispatch (ev :timeline/comp-range) :consumed? true}]
             ["Enter on a main-lane range takes the key only" KeyCode/ENTER {} with-main-range {:consumed? true}]
             ["Enter with no range takes the key only" KeyCode/ENTER {} value {:consumed? true}]
             ["Delete deletes" KeyCode/DELETE {} value {:dispatch (ev :timeline/delete-selection) :consumed? true}]
             ["Backspace deletes" KeyCode/BACK_SPACE {} value {:dispatch (ev :timeline/delete-selection) :consumed? true}]
             ["Left nudges a beat" KeyCode/LEFT {} value {:dispatch (ev :timeline/nudge-selection :delta-beats -1.0) :consumed? true}]
             ["Shift Left a sixteenth" KeyCode/LEFT {:shift? true} value
              {:dispatch (ev :timeline/nudge-selection :delta-beats -0.25) :consumed? true}]
             ["Right nudges a beat" KeyCode/RIGHT {} value {:dispatch (ev :timeline/nudge-selection :delta-beats 1.0) :consumed? true}]
             ["Shift Right a sixteenth" KeyCode/RIGHT {:shift? true} value
              {:dispatch (ev :timeline/nudge-selection :delta-beats 0.25) :consumed? true}]
             ["any other key isn't the canvas's" KeyCode/Q {} value nil]]]
      (testing label
        (is (= expected (key-result code opts v)))))))

(deftest select-all-takes-only-what-is-shown-test
  (let [ids #(get-in (key-result KeyCode/A {:shortcut? true} %) [:dispatch :ids])]
    (is (= [:m1 :c2] (ids value)) "shown lanes' items are selected")
    (is (= [:m1] (ids (value-with false {}))) "hidden lanes' items aren't")
    (is (= {:dispatch (ev :timeline/select-items :ids [:m1 :c2] :mode :replace) :consumed? true}
           (key-result KeyCode/A {:shortcut? true} value)))
    (is (nil? (key-result KeyCode/A {} value)) "bare A isn't the canvas's")))

(defn- press
  ([x y] (press x y {} value))
  ([x y modifiers v] (input/on-press x y MouseButton/PRIMARY v {:modifiers modifiers})))

(deftest on-press-test
  (testing "only the primary button"
    (is (nil? (input/on-press (x-of 1.5) main-y MouseButton/SECONDARY value {:modifiers {}}))))
  (testing "an unselected clip: selected at once, and the track"
    (let [r (press (x-of 1.5) main-y)]
      (is (= [(ev :timeline/select-items :ids [:m1] :mode :replace)
              (ev :timeline/select-track :track-id :t1)]
             (:dispatch r)))
      (is (= [true :m1 :move] [(:drag-start r) (:drag-id r) (get-in r [:drag-updates :gesture :kind])]))))
  (testing "a selected clip keeps the selection for the drag"
    (is (= [(ev :timeline/select-track :track-id :t1)]
           (:dispatch (press (x-of 1.5) main-y {} (value-with true {:selection #{:m1}}))))))
  (testing "the ruler seeks"
    (is (= [(ev :timeline/seek :beat 3.0)] (:dispatch (press (x-of 3.0) 10.0)))))
  (testing "an empty main lane clears the selection, moves the cursor and selects the track"
    (is (= [(ev :timeline/clear-selection) (ev :timeline/set-cursor-beat :beat 6.0) (ev :timeline/select-track :track-id :t1)]
           (:dispatch (press (x-of 6.0) main-y)))))
  (testing "with Shift or the shortcut the selection stays"
    (is (= [(ev :timeline/set-cursor-beat :beat 6.0) (ev :timeline/select-track :track-id :t1)]
           (:dispatch (press (x-of 6.0) main-y {:shift? true} value))))
    (is (= [(ev :timeline/set-cursor-beat :beat 6.0) (ev :timeline/select-track :track-id :t1)]
           (:dispatch (press (x-of 6.0) main-y {:shortcut? true} value)))))
  (testing "below the rows: a marquee, no track"
    (let [r (press (x-of 6.0) 300.0)]
      (is (= [(ev :timeline/clear-selection) (ev :timeline/set-cursor-beat :beat 6.0)] (:dispatch r)))
      (is (= :marquee (:drag-id r)))))
  (testing "a take lane starts a range and only selects the track"
    (let [r (press (x-of 6.0) lane-y)]
      (is (= [(ev :timeline/select-track :track-id :t1)] (:dispatch r)))
      (is (= :range (:drag-id r)))))
  (testing "a take lane's clip with a main-lane range on its track keeps the selection, for the comp"
    (is (= [(ev :timeline/select-track :track-id :t1)]
           (:dispatch (press (x-of 3.5) lane-y {} (value-with true {:range main-range})))))))

(defn- click
  [x y v]
  (let [g (get-in (press x y {} v) [:drag-updates :gesture])]
    (input/on-release v {:gesture g})))

(defn- drag
  [[x0 y0] [x1 y1] v]
  (let [g0 (get-in (press x0 y0 {} v) [:drag-updates :gesture])
        g1 (get-in (input/on-drag x1 y1 v {:gesture g0 :modifiers {}}) [:drag-updates :gesture])]
    (input/on-release v {:gesture g1})))

(deftest on-release-test
  (testing "a clip dragged: one apply-op"
    (is (= [(ev :timeline/apply-op :op {:op :move-clips :clip-ids #{:m1} :anchor-id :m1 :delta 2.0 :snap? true})]
           (:dispatch (drag [(x-of 1.5) main-y] [(x-of 3.5) main-y] value)))))
  (testing "a take clip dragged to the main lane: the op, then that track selected"
    (is (= [(ev :timeline/apply-op :op {:op :move-clips :clip-ids #{:c2} :anchor-id :c2 :delta 0.0 :snap? true :to-track :t1})
            (ev :timeline/select-track :track-id :t1)]
           (:dispatch (drag [(x-of 3.5) lane-y] [(x-of 3.5) main-y] value)))))
  (testing "a range dragged on a take lane"
    (is (= [(ev :timeline/select-range :track-id :t1 :take-id :k1 :start 5.0 :end 7.0 :snap? true)]
           (:dispatch (drag [(x-of 5.0) lane-y] [(x-of 7.0) lane-y] value)))))
  (testing "a ruler scrub seeks"
    (is (= [(ev :timeline/seek :beat 4.0)] (:dispatch (drag [(x-of 2.0) 10.0] [(x-of 4.0) 10.0] value)))))
  (testing "a marquee selects what it covers"
    (is (= [(ev :timeline/select-items :ids [:m1] :mode :replace)]
           (:dispatch (drag [(x-of 0.5) 40.0] [(x-of 2.5) 60.0] value)))))
  (testing "a click on a take lane with no main-lane range moves the cursor"
    (is (= [(ev :timeline/clear-selection) (ev :timeline/set-cursor-beat :beat 6.0)]
           (:dispatch (click (x-of 6.0) lane-y value)))))
  (testing "with a main-lane range on the track it comps the lane in"
    (is (= [(ev :timeline/comp-take-into-range :track-id :t1 :take-id :k1)]
           (:dispatch (click (x-of 6.0) lane-y (value-with true {:range main-range}))))))
  (testing "a take lane's range is no main-lane range: the cursor moves"
    (is (= [(ev :timeline/clear-selection) (ev :timeline/set-cursor-beat :beat 6.0)]
           (:dispatch (click (x-of 6.0) lane-y (value-with true {:range take-range}))))))
  (testing "a click on a take's clip with a main-lane range comps it, and drops the collapse"
    (let [v (value-with true {:range main-range :selection #{:c2 :m1}})]
      (is (= [(ev :timeline/comp-take-into-range :track-id :t1 :take-id :k1)]
             (:dispatch (click (x-of 3.5) lane-y v))))))
  (testing "without one, a click on a selected take clip collapses the selection to it"
    (is (= [(ev :timeline/select-items :ids [:c2] :mode :replace)]
           (:dispatch (click (x-of 3.5) lane-y (value-with true {:selection #{:c2 :m1}}))))))
  (testing "no gesture, nothing"
    (is (= {:dispatch []} (input/on-release value {:gesture nil})))))

(deftest preview-value-test
  (let [g0 (get-in (press (x-of 1.5) main-y) [:drag-updates :gesture])
        moved (gesture/update g0 {:x (x-of 3.5) :y main-y} (:cue value) (assoc (:view value) :rows (:rows value)))
        p (input/preview-value value moved)]
    (is (= 3.0 (:timeline/start (first (:items (:cue p))))) "the dragged show, snapped")
    (is (= #{:m1} (:selection p)))
    (is (= value (input/preview-value value g0)) "not moved yet: the value as it is")))

(deftest on-hover-test
  (is (= {:hover-id :m1 :cursor "move"} (input/on-hover (x-of 1.5) main-y value nil)))
  (is (= {:hover-id nil :cursor "hand"} (input/on-hover (x-of 1.5) 10.0 value nil)))
  (is (= {:hover-id nil :cursor "default"} (input/on-hover (x-of 6.0) main-y value nil))))

(defn- item-ids [items] (mapv #(if (map? %) (:id %) %) items))

(deftest clip-menu-items-test
  (testing "a main-lane clip: no Copy to Main Lane"
    (let [items (input/clip-menu-items value (input/hit value (x-of 1.5) main-y) #{:m1})]
      (is (= [:timeline-clip-quantize :timeline-clip-quantize-settings :separator :timeline-clip-split
              :separator :timeline-clip-delete]
             (item-ids items)))
      (is (= (str "Quantize (" (shortcuts/shortcut-text :u) ")") (:text (first items))))
      (is (= (ev :timeline/apply-op :op {:op :split-clips :clip-ids #{:m1} :at 2.0 :snap? false})
             (:event (nth items 3))))
      (is (= (ev :timeline/delete-selection) (:event (peek items))))))
  (testing "a take lane's clip: Copy to Main Lane comps its extent"
    (let [items (input/clip-menu-items value (input/hit value (x-of 3.5) lane-y) [:c2])]
      (is (= [:timeline-clip-quantize :timeline-clip-quantize-settings :separator :timeline-clip-split
              :timeline-clip-copy-to-main :separator :timeline-clip-delete]
             (item-ids items)))
      (is (= (ev :timeline/apply-op :op {:op :comp :track-id :t1 :take-id :k1 :start 3.0 :end 4.0})
             (:event (nth items 4)))))))

(deftest on-context-menu-test
  (testing "on an unselected clip: selects it, then the menu acts on it"
    (let [r (input/on-context-menu (x-of 1.5) main-y value nil)]
      (is (= [(ev :timeline/select-items :ids [:m1] :mode :replace)] (:dispatch r)))
      (is (= :timeline-clip-menu (:menu-id r)))
      (is (= #{:m1} (get-in (nth (:menu r) 3) [:event :op :clip-ids])))))
  (testing "on a clip in the selection: the selection stays, and the menu acts on all of it"
    (let [r (input/on-context-menu (x-of 1.5) main-y (value-with true {:selection #{:m1 :c2}}) nil)]
      (is (= [] (:dispatch r)))
      (is (= #{:m1 :c2} (get-in (nth (:menu r) 3) [:event :op :clip-ids])))))
  (testing "off a clip: no menu"
    (is (nil? (input/on-context-menu (x-of 6.0) main-y value nil)))
    (is (nil? (input/on-context-menu (x-of 1.5) 10.0 value nil)))))
