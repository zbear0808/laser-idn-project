(ns laser-show.views.components.visual-editors.timeline.canvas-input-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.shape]
            [laser-show.timeline.layout :as layout]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.visual-editors.timeline.canvas-input :as input]
            [laser-show.views.components.visual-editors.timeline.draw :as draw]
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

(def ^:private main-y 45.0)

(def ^:private lane-y 90.0)

(defn- x-of [beat] (* 50.0 (double beat)))

(def ^:private main-range {:track-id :t1 :take-id nil :start 0.0 :end 4.0})

(def ^:private take-range {:track-id :t1 :take-id :k1 :start 0.0 :end 4.0})

(defn- key-result
  [code {:keys [shift? shortcut? dragging?]} v]
  (input/on-key code (boolean shift?) v {:dragging? (boolean dragging?)
                                         :modifiers {:shortcut? (boolean shortcut?) :shift? (boolean shift?)}}))

(defn- ev [type & kvs] (into {:event/type type :show-id show-id} (map vec) (partition 2 kvs)))

(deftest on-key-table-test
  (let [selected (value-with true {:selection #{:m1}})
        with-main-range (value-with true {:range main-range})
        with-take-range (value-with true {:range take-range})]
    (doseq [[label code opts v expected]
            [["Space plays from cursor" KeyCode/SPACE {} value {:dispatch (ev :timeline/play-from-cursor) :consumed? true}]
             ["Shift Space continues" KeyCode/SPACE {:shift? true} value {:dispatch (ev :timeline/continue-play) :consumed? true}]
             ["Home moves cursor to start" KeyCode/HOME {} value {:dispatch (ev :timeline/set-cursor-beat :beat 0.0) :consumed? true}]
             ["S solos" KeyCode/S {} value {:dispatch (ev :timeline/toggle-solo) :consumed? true}]
             ["U folds" KeyCode/U {} value {:dispatch (ev :timeline/toggle-fold-track) :consumed? true}]
             ["shortcut 1 narrows grid" KeyCode/DIGIT1 {:shortcut? true} value {:dispatch {:event/type :timeline/set-grid :action :narrow} :consumed? true}]
             ["shortcut 2 widens grid" KeyCode/DIGIT2 {:shortcut? true} value {:dispatch {:event/type :timeline/set-grid :action :widen} :consumed? true}]
             ["shortcut 4 toggles snap" KeyCode/DIGIT4 {:shortcut? true} value {:dispatch {:event/type :timeline/set-grid :action :toggle-snap} :consumed? true}]
             ["shortcut L loops selection" KeyCode/L {:shortcut? true} value {:dispatch (ev :timeline/loop-selection) :consumed? true}]
             ["shortcut Shift L selects loop" KeyCode/L {:shortcut? true :shift? true} value {:dispatch (ev :timeline/select-loop) :consumed? true}]
             ["shortcut T inserts track" KeyCode/T {:shortcut? true} value {:dispatch (ev :timeline/add-track) :consumed? true}]
             ["shortcut G groups" KeyCode/G {:shortcut? true} value {:dispatch (ev :timeline/group-selected-tracks) :consumed? true}]
             ["shortcut Shift G ungroups" KeyCode/G {:shortcut? true :shift? true} value {:dispatch (ev :timeline/ungroup-selected-track) :consumed? true}]
             ["Escape is the window's" KeyCode/ESCAPE {} selected nil]
             ["Escape mid-drag cancels it" KeyCode/ESCAPE {:dragging? true} value {:cancel-drag? true :consumed? true}]
             ["shortcut D duplicates the selection" KeyCode/D {:shortcut? true} selected
              {:dispatch (ev :timeline/duplicate-region) :consumed? true}]
             ["shortcut D with nothing selected leaves the key" KeyCode/D {:shortcut? true} value nil]
             ["bare D isn't the canvas's" KeyCode/D {} value nil]
             ["shortcut U quantizes" KeyCode/U {:shortcut? true} value {:dispatch (ev :timeline/quantize-selection) :consumed? true}]
             ["shortcut U mid-drag takes the key and does nothing" KeyCode/U {:shortcut? true :dragging? true} value {:consumed? true}]
             ["shortcut Shift U opens the settings" KeyCode/U {:shortcut? true :shift? true} value
              {:dispatch {:event/type :timeline/open-quantize-settings} :consumed? true}]
             ["shortcut Shift U opens them mid-drag too" KeyCode/U {:shortcut? true :shift? true :dragging? true} value
              {:dispatch {:event/type :timeline/open-quantize-settings} :consumed? true}]
             ["shortcut E splits at selection or cursor" KeyCode/E {:shortcut? true} selected
              {:dispatch (ev :timeline/split-region) :consumed? true}]
             ["shortcut E with nothing selected splits at cursor" KeyCode/E {:shortcut? true} value
              {:dispatch (ev :timeline/split-region) :consumed? true}]
             ["shortcut X cuts" KeyCode/X {:shortcut? true} selected {:dispatch (ev :timeline/cut-region) :consumed? true}]
             ["shortcut C copies" KeyCode/C {:shortcut? true} selected {:dispatch (ev :timeline/copy-region) :consumed? true}]
             ["shortcut V pastes" KeyCode/V {:shortcut? true} value {:dispatch (ev :timeline/paste-region) :consumed? true}]
             ["0 deactivates" KeyCode/DIGIT0 {} value {:dispatch (ev :timeline/toggle-deactivate) :consumed? true}]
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
             ["shortcut I inserts silence" KeyCode/I {:shortcut? true} value {:dispatch (ev :timeline/insert-silence) :consumed? true}]
             ["shortcut Shift Backspace deletes time" KeyCode/BACK_SPACE {:shortcut? true :shift? true} value
              {:dispatch (ev :timeline/delete-time) :consumed? true}]
             ["Left nudges by grid" KeyCode/LEFT {} value {:dispatch (ev :timeline/nudge-selection :direction :left :extend? false) :consumed? true}]
             ["Shift Left extends selection" KeyCode/LEFT {:shift? true} value
              {:dispatch (ev :timeline/nudge-selection :direction :left :extend? true) :consumed? true}]
             ["Right nudges by grid" KeyCode/RIGHT {} value {:dispatch (ev :timeline/nudge-selection :direction :right :extend? false) :consumed? true}]
             ["Shift Right extends selection" KeyCode/RIGHT {:shift? true} value
              {:dispatch (ev :timeline/nudge-selection :direction :right :extend? true) :consumed? true}]
             ["any other key isn't the canvas's" KeyCode/Q {} value nil]]]
      (testing label
        (is (= expected (key-result code opts v)))))))

(deftest select-all-takes-only-what-is-shown-test
  (let [ids #(get-in (key-result KeyCode/A {:shortcut? true} %) [:dispatch :ids])]
    (is (= [:m1 :c2] (ids value)) "shown lanes' items are selected")
    (is (= [:m1] (ids (value-with false {}))) "hidden lanes' items aren't")
    (is (= {:dispatch (ev :timeline/select-items :ids [:m1 :c2] :mode :replace) :consumed? true}
           (key-result KeyCode/A {:shortcut? true} value)))
    (is (= {:dispatch (ev :timeline/toggle-automation-mode) :consumed? true}
           (key-result KeyCode/A {} value)) "bare A toggles Automation Mode")))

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
  (testing "an empty main lane selects the track and starts a time selection"
    (let [r (press (x-of 6.0) main-y)]
      (is (= [(ev :timeline/select-track :track-id :t1)] (:dispatch r)))
      (is (= :clip-time-select (:drag-id r)))))
  (testing "with Shift or the shortcut it still selects the track and starts a time selection"
    (is (= [(ev :timeline/select-track :track-id :t1)]
           (:dispatch (press (x-of 6.0) main-y {:shift? true} value))))
    (is (= [(ev :timeline/select-track :track-id :t1)]
           (:dispatch (press (x-of 6.0) main-y {:shortcut? true} value)))))
  (testing "below the rows: a marquee, no track"
    (let [r (press (x-of 6.0) 300.0)]
      (is (= [(ev :timeline/clear-selection) (ev :timeline/set-cursor-beat :beat 6.0)] (:dispatch r)))
      (is (= :marquee (:drag-id r)))))
  (testing "a take lane starts a time selection and only selects the track"
    (let [r (press (x-of 6.0) lane-y)]
      (is (= [(ev :timeline/select-track :track-id :t1)] (:dispatch r)))
      (is (= :clip-time-select (:drag-id r)))))
  (testing "a take lane's clip with a main-lane range on its track keeps the selection, for the comp"
    (is (= [(ev :timeline/select-track :track-id :t1)]
           (:dispatch (press (x-of 3.5) lane-y {} (value-with true {:range main-range})))))))

(defn- click
  [x y v]
  (let [g (get-in (press x y {} v) [:drag-updates :gesture])]
    (input/on-release v {:gesture g})))

(defn- drag
  [[x0 y0] [x1 y1] v]
  (let [ds (:drag-updates (press x0 y0 {} v))
        g1 (get-in (input/on-drag x1 y1 v (assoc ds :modifiers {})) [:drag-updates :gesture])]
    (input/on-release v {:gesture g1})))

(deftest on-release-test
  (testing "a clip dragged: one apply-op"
    (is (= [(ev :timeline/apply-op :op {:op :move-clips :clip-ids #{:m1} :anchor-id :m1 :delta 2.0 :snap? true})]
           (:dispatch (drag [(x-of 1.5) main-y] [(x-of 3.5) main-y] value)))))
  (testing "a take clip dragged to the main lane: the op, then that track selected"
    (is (= [(ev :timeline/apply-op :op {:op :move-clips :clip-ids #{:c2} :anchor-id :c2 :delta 0.0 :snap? true :to-track :t1})
            (ev :timeline/select-track :track-id :t1)]
           (:dispatch (drag [(x-of 3.5) lane-y] [(x-of 3.5) main-y] value)))))
  (testing "a drag on a take lane selects time"
    (is (= [(ev :timeline/select-time :from 5.0 :to 7.0 :lanes [{:track :t1 :take :k1}] :snap? true :extend? false)]
           (:dispatch (drag [(x-of 5.0) lane-y] [(x-of 7.0) lane-y] value)))))
  (testing "a ruler scrub seeks"
    (is (= [(ev :timeline/seek :beat 4.0)] (:dispatch (drag [(x-of 2.0) 10.0] [(x-of 4.0) 10.0] value)))))
  (testing "a marquee below tracks selects what it covers"
    (is (= [(ev :timeline/select-items :ids [:m1] :mode :replace)]
           (:dispatch (drag [(x-of 0.5) 200.0] [(x-of 2.5) 220.0] value)))))
  (testing "a click on a take lane with no main-lane range moves the cursor"
    (is (= [(ev :timeline/set-cursor-beat :beat 6.0 :snap? true :track-id :t1)]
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
    (is (= value (input/preview-value value g0)) "not moved yet: the value as it is")
    (testing "a dragged loop reads its bars at the end that moves"
      (let [looped (-> (assoc-in value [:cue :loop] {:enabled? true :start 4.0 :duration 4.0})
                       (assoc-in [:cue :timeline/length] 64.0))
            view (assoc (:view looped) :rows (:rows looped))
            grab (gesture/start {:type :loop :edge :right} {:x (x-of 8.0) :y 33.0} (:cue looped) view)
            dragged (gesture/update grab {:x (x-of 16.0) :y 33.0} (:cue looped) view)]
        (is (= {:x (x-of 16.0) :text "Loop bars 2–4"}
               (select-keys (:readout (input/preview-value looped dragged)) [:x :text])))))))

(deftest on-hover-test
  (is (= {:hover-id :m1 :cursor "move"} (input/on-hover (x-of 1.5) main-y value nil)))
  (is (= {:hover-id nil :cursor "hand"} (input/on-hover (x-of 1.5) 10.0 value nil)))
  (is (= {:hover-id nil :cursor "default"} (input/on-hover (x-of 6.0) main-y value nil))))

(defn- item-of [items id] (some #(when (= id (:id %)) %) items))

(defn- item-ids [items] (mapv #(if (map? %) (:id %) %) items))

(deftest clip-menu-items-test
  (testing "a main-lane clip: no Copy to Main Lane"
    (let [items (input/clip-menu-items value (input/hit value (x-of 1.5) main-y) #{:m1})]
      (is (= [:timeline-clip-replace :timeline-clip-replace-to :separator
              :timeline-clip-cut :timeline-clip-copy :timeline-clip-paste :timeline-clip-duplicate :separator
              :timeline-clip-quantize :timeline-clip-quantize-settings :separator :timeline-clip-split :timeline-clip-consolidate
              :timeline-clip-effects :timeline-clip-deactivate :timeline-clip-time :separator :timeline-clip-delete]
             (item-ids items)))
      (is (= (str "Cut (" (shortcuts/shortcut-text :x) ")") (:text (item-of items :timeline-clip-cut))))
      (is (= (ev :timeline/split-region) (:event (item-of items :timeline-clip-split))))
      (is (= (ev :timeline/consolidate) (:event (item-of items :timeline-clip-consolidate))))
      (is (= (ev :timeline/delete-selection) (:event (peek items))))))
  (testing "a take lane's clip: Copy to Main Lane comps its extent"
    (let [items (input/clip-menu-items value (input/hit value (x-of 3.5) lane-y) [:c2])]
      (is (= [:timeline-clip-replace :timeline-clip-replace-to :separator
              :timeline-clip-cut :timeline-clip-copy :timeline-clip-paste :timeline-clip-duplicate :separator
              :timeline-clip-quantize :timeline-clip-quantize-settings :separator :timeline-clip-split :timeline-clip-consolidate
              :timeline-clip-effects :timeline-clip-deactivate :timeline-clip-copy-to-main :timeline-clip-time :separator
              :timeline-clip-delete]
             (item-ids items)))
      (is (= (ev :timeline/apply-op :op {:op :comp :track-id :t1 :take-id :k1 :start 3.0 :end 4.0})
             (:event (item-of items :timeline-clip-copy-to-main)))))))

(deftest clip-menu-replaces-the-clips-it-acts-on-test
  (let [menu (fn [v selected ids] (input/clip-menu-items (assoc v :browser-selected selected) (input/hit v (x-of 1.5) main-y) ids))
        replace-by (fn [item] (ev :timeline/replace-content :clip-id :m1 :item item))
        cell #uuid "6f1c0000-0000-4000-8000-000000000003"
        triangle {:kind :preset :id :triangle :name "Triangle"}
        with-note (update-in value [:cue :items] conj {:id :n :type :note :track-id :t1 :timeline/start 6.0 :timeline/duration 1.0})
        with-press (update-in value [:cue :items] conj {:id :p :type :press :track-id :t1 :timeline/start 6.0 :timeline/duration 1.0})
        shown (juxt :text (comp boolean :disable?))]
    (is (= ["Replace with Triangle" false (replace-by {:kind :preset :id :triangle})]
           ((juxt :text :disable? :event) (first (menu value triangle #{:m1})))))
    (is (= (replace-by {:kind :grid :id cell}) (:event (first (menu value {:kind :grid :id cell :name "Drop"} #{:m1})))))
    (doseq [selected [nil {:kind :effect :id :scale :name "Scale"}]]
      (is (= ["Replace with Browser Selection" true] (shown (first (menu value selected #{:m1}))))))
    (let [presets (second (menu value nil #{:m1}))]
      (is (= ["Replace with" false] (shown presets)))
      (is (= (replace-by {:kind :preset :id :circle}) (:event (item-of (:items presets) "timeline-clip-replace-circle")))))
    (testing "several: how many, by the selection or the time selected, notes and presses not counted"
      (is (= ["Replace 2 Clips with Triangle" "Replace 2 Clips with"]
             (mapv :text (take 2 (menu value triangle #{:m1 :c2})))))
      (is (= "Replace 2 Clips with Triangle" (:text (first (menu with-press triangle #{:m1 :c2 :p})))))
      (is (= "Replace 2 Clips with Triangle"
             (:text (first (menu (assoc value :time-selection {:from 1.5 :to 3.5 :lanes [{:track :t1} {:track :t1 :take :k1}]})
                                 triangle #{}))))))
    (testing "with a note too: both"
      (is (= [:timeline-clip-replace :timeline-clip-replace-to :separator :timeline-note-convert :timeline-note-convert-to :separator]
             (take 6 (item-ids (menu with-note triangle #{:m1 :n}))))))
    (testing "no clip among them: no Replace"
      (is (nil? (item-of (input/clip-menu-items with-press {:clip {:id :p :type :press}} #{:p}) :timeline-clip-replace))))))

(deftest note-menu-converts-to-the-browsers-item-or-a-preset-test
  (let [note-value (update-in value [:cue :items] (partial mapv #(cond-> % (= :m1 (:id %)) (assoc :type :note))))
        menu (fn [selected] (input/clip-menu-items (assoc note-value :browser-selected selected)
                                                   (input/hit note-value (x-of 1.5) main-y) #{:m1}))
        convert (fn [item] (ev :timeline/convert-notes :clip-id :m1 :item item))]
    (is (= [:timeline-note-convert :timeline-note-convert-to :separator :timeline-clip-cut]
           (take 4 (item-ids (menu nil)))))
    (is (:disable? (first (menu nil))))
    (is (:disable? (first (menu {:kind :effect :id :scale :name "Scale"}))))
    (is (= ["Convert to Square" false (convert {:kind :preset :id :square})]
           ((juxt :text :disable? :event) (first (menu {:kind :preset :id :square :name "Square"})))))
    (is (= (convert {:kind :preset :id :circle})
           (:event (some #(when (= "timeline-note-convert-circle" (:id %)) %) (:items (second (menu nil)))))))))

(defn- time-items [menu] (:items (item-of menu :timeline-clip-time)))

(defn- time-over [from to] (value-with true {:time-selection {:from from :to to :lanes [{:track :t1}]}}))

(deftest on-context-menu-test
  (testing "on an unselected clip: selects it, then the menu acts on it"
    (let [r (input/on-context-menu (x-of 1.5) main-y value nil)]
      (is (= [(ev :timeline/select-items :ids [:m1] :mode :replace)] (:dispatch r)))
      (is (= :timeline-clip-menu (:menu-id r)))
      (is (= (ev :timeline/split-region) (:event (item-of (:menu r) :timeline-clip-split))))))
  (testing "on a clip in the selection: the selection stays"
    (let [r (input/on-context-menu (x-of 1.5) main-y (value-with true {:selection #{:m1 :c2}}) nil)]
      (is (= [] (:dispatch r)))
      (is (= (ev :timeline/split-region) (:event (item-of (:menu r) :timeline-clip-split))))))
  (testing "on a clip's title in the time selected: the time stays, and the menu acts on it"
    (let [r (input/on-context-menu (x-of 1.5) main-y (time-over 0.0 32.0) nil)]
      (is (= [] (:dispatch r)))
      (is (= "From bar 1 to 9 · 8 bars" (:text (first (time-items (:menu r))))))))
  (testing "on an unselected clip outside it: the clip alone, by its title or its body"
    (doseq [[label x y v ids text] [["its title" 1.5 main-y (time-over 8.0 16.0) [:m1] "From bar 1.2 to 1.3 · 1 beat"]
                                    ["its body" 1.5 (+ main-y 16.0) (value-with true {:selection #{:c2}}) [:m1]
                                     "From bar 1.2 to 1.3 · 1 beat"]
                                    ["a take's, with the time on the main lane" 3.5 lane-y (time-over 0.0 32.0) [:c2]
                                     "From bar 1.4 to 2 · 1 beat"]]]
      (testing label
        (let [r (input/on-context-menu (x-of x) y v nil)]
          (is (= [(ev :timeline/select-items :ids ids :mode :replace)] (:dispatch r)))
          (is (= text (:text (first (time-items (:menu r)))))))))))

(deftest time-menu-test
  (let [menu (fn [x y v] (input/on-context-menu (x-of x) y v nil))
        looped (fn [v] (assoc-in v [:cue :loop] {:enabled? false :start 4.0 :duration 4.0}))
        enabled (fn [r] (into [] (comp (filter map?) (remove :disable?) (map :id)) (:menu r)))]
    (testing "on the ruler, an empty lane and below the tracks"
      (doseq [[x y] [[1.5 10.0] [6.0 main-y] [6.0 lane-y] [6.0 390.0]]]
        (is (= [:timeline-time-menu []] ((juxt :menu-id :dispatch) (menu x y value))) (pr-str x y))))
    (testing "on the loop and the end marker too"
      (is (= :timeline-time-menu (:menu-id (menu 5.0 33.0 (looped value)))))
      (is (= :timeline-time-menu (:menu-id (menu 4.0 10.0 value)))))
    (testing "over a span: what it covers, then each command as its key sends it"
      (is (= [[:timeline-time-span "From bar 33 to 41 · 8 bars" nil true]
              [:timeline-time-insert (str "Insert Silence (" (shortcuts/shortcut-text :i) ")") (ev :timeline/insert-silence) false]
              [:timeline-time-duplicate (str "Duplicate Time (" (shortcuts/shortcut-text-with :d {:shift? true}) ")")
               (ev :timeline/duplicate-time) false]
              [:timeline-time-delete (str "Delete Time (" (shortcuts/shortcut-text-with :Delete {:shift? true}) ")")
               (ev :timeline/delete-time) false]
              :separator
              [:timeline-time-cut (str "Cut Time (" (shortcuts/shortcut-text-with :x {:shift? true}) ")") (ev :timeline/cut-time) false]
              [:timeline-time-copy (str "Copy Time (" (shortcuts/shortcut-text-with :c {:shift? true}) ")") (ev :timeline/copy-time) false]
              [:timeline-time-paste (str "Paste Time at Bar 5 (" (shortcuts/shortcut-text-with :v {:shift? true}) ")")
               (ev :timeline/paste-time) false]
              :separator
              [:timeline-time-loop (str "Loop Selection (" (shortcuts/shortcut-text :l) ")") (ev :timeline/loop-selection) false]
              [:timeline-time-select-loop (str "Select Loop (" (shortcuts/shortcut-text-with :l {:shift? true}) ")")
               (ev :timeline/select-loop) false]]
             (mapv #(if (map? %) [(:id %) (:text %) (:event %) (boolean (:disable? %))] %)
                   (:menu (menu 1.5 10.0 (looped (assoc (time-over 128.0 160.0) :cursor-beat 16.1))))))))
    (testing "a span of beats, and one off the beat"
      (is (= "From bar 2 to 2.3 · 2 beats" (:text (first (:menu (menu 1.5 10.0 (time-over 4.0 6.0)))))))
      (is (= "From bar 2 to 2 · 0.5 beats" (:text (first (:menu (menu 1.5 10.0 (time-over 4.0 4.5))))))))
    (testing "nothing selected: how to select time, Paste Time, and Select Loop with a loop"
      (is (= "Drag across a track to select time" (:text (first (:menu (menu 1.5 10.0 value))))))
      (is (= [:timeline-time-paste] (enabled (menu 1.5 10.0 value))))
      (is (= [:timeline-time-paste :timeline-time-select-loop] (enabled (menu 1.5 10.0 (looped value))))))))

(def ^:private env-open {:open-clips {:t1 :c1} :open-effects #{:e1}})

(def ^:private env-cue
  {:editor-type :timeline
   :tracks [{:id :t1 :type :track :name "Track 1"} {:id :t3 :type :track :name "Track 3"}]
   :items [{:id :c1 :type :preset :preset-id :circle :track-id :t1 :enabled? true
            :timeline/start 8.0 :timeline/duration 8.0
            :effects [{:id :e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}
                       :automation {:x-scale [[0.0 0.55] [4.0 0.7] [8.0 0.55]]}}]}]})

(defn- env-value
  [& {:as extra}]
  (merge {:show-id show-id
          :cue env-cue
          :rows (layout/shown-rows env-cue env-open)
          :view {:zoom 20.0 :scroll-beat 0.0 :scroll-y 0.0 :width 1000.0 :height 400.0}
          :selection #{:c1}
          :cursor-beat 0.0
          :snap {:enabled? true :value 1.0}}
         env-open
         extra))

(defn- env-y [v] (+ 107.0 (* 90.0 (- 1.0 (double v)))))

(defn- env-press [v x y] (input/on-press x y MouseButton/PRIMARY v {:modifiers {}}))

(deftest an-envelope-lanes-menu-test
  (let [lane [:envelope :c1 :e1 :x-scale]
        menu (:menu (input/on-context-menu 200 (env-y 0.3) (env-value) nil))
        event (fn [items id] (:event (item-of items id)))]
    (is (= [:timeline-auto-copy :timeline-auto-paste :separator :timeline-auto-segment-shape :separator
            :timeline-auto-shape-sine :timeline-auto-shape-triangle :timeline-auto-shape-saw :timeline-auto-shape-square
            :timeline-auto-shape-ramp-up :timeline-auto-shape-ramp-down :timeline-auto-shape-adsr :separator
            :timeline-auto-simplify :timeline-auto-clear]
           (item-ids menu)))
    (is (= [(ev :timeline/insert-shape :lane lane :shape :sine :cycles 1) (ev :timeline/simplify-automation :lane lane)
            (ev :timeline/clear-automation :lane lane)]
           (map #(event menu %) [:timeline-auto-shape-sine :timeline-auto-simplify :timeline-auto-clear])))
    (is (= (ev :timeline/shape-automation :lane lane :beat 10.0 :shape :ease-in-out)
           (event (:items (item-of menu :timeline-auto-segment-shape)) :timeline-auto-segment-ease-in-out)))))

(deftest a-clips-disclosure-and-effect-row-test
  (let [v (env-value)
        toggle [(ev :timeline/toggle-clip-effects :clip-id :c1)]]
    (testing "the ▸ on its title opens its effects, and starts no drag"
      (is (= toggle (:dispatch (env-press v 172 46))))
      (is (nil? (:drag-start (env-press v 172 46))))
      (is (= :move (get-in (env-press v 200 46) [:drag-updates :gesture :kind])) "beside it the title still drags"))
    (testing "its menu says which"
      (is (= ["Hide Effects" "Show Effects"]
             (for [v [v (dissoc v :open-clips)]]
               (some #(when (= :timeline-clip-effects (:id %)) (:text %)) (input/clip-menu-items v (input/hit v 200 46) #{:c1}))))))
    (testing "a press on an effect's bar shows its card; beside the clip, nothing"
      (is (= [(ev :timeline/reveal-effect :clip-id :c1 :node-id :e1)] (:dispatch (env-press v 200 92))))
      (is (= [] (:dispatch (env-press v 100 92)))))))

(deftest press-in-the-grey-part-is-ignored-test
  (is (nil? (env-press (env-value) 100 (env-y 0.5))) "before the clip: no event, no gesture")
  (is (nil? (env-press (env-value) 400 (env-y 0.5))) "after it"))

(def ^:private env-lane [:envelope :c1 :e1 :x-scale])

(deftest a-click-on-the-line-adds-a-point-test
  (let [v (env-value)
        p (env-press v 200 (env-y 0.625))
        released (input/on-release v (:drag-updates p))]
    (is (= [] (:dispatch p)) "the press changes nothing yet: no selection, no cursor")
    (is (:drag-start p))
    (is (= [{:event/type :timeline/apply-op :show-id show-id
             :op {:op :set-envelope :clip-id :c1 :effect-instance-id :e1 :param-key :x-scale :edit :add :point [2.0 0.625]}}
            {:event/type :timeline/select-point :show-id show-id :lane env-lane :beat 10.0}]
           (:dispatch released)))))

(deftest envelope-press-selects-no-track-test
  (is (= [] (:dispatch (env-press (env-value) 240 (env-y 0.7)))) "on a point")
  (is (not-any? #(= :timeline/select-track (:event/type %)) (:dispatch (env-press (env-value) 200 (env-y 0.2))))))

(deftest a-pose-lanes-keys-and-menu-test
  (let [cue (assoc-in env-cue [:items 0 :effects 0]
                      {:id :e1 :effect-id :scale :enabled? true :params {}
                       :keyframe-modulator {:enabled? true :driver :time :time-unit :beats :loop-mode :once :edge-behavior :clamp :period 8.0
                                            :keyframes (mapv (fn [p] {:position p :params {:x-scale 1.0}}) [0.0 0.5])}})
        v (env-value :cue cue :rows (layout/shown-rows cue env-open) :pose-picks {:e1 #{0 1}} :auto-point {:lane [:poses :c1 :e1] :picked? true})
        sent (fn [code mods] (:event/type (:dispatch (key-result code mods v))))
        items (fn [x] (into {} (comp (filter map?) (map (juxt :id identity))) (:menu (input/on-context-menu x 124.0 v nil))))]
    (is (= [:timeline/delete-poses :timeline/nudge-poses :timeline/copy-poses :timeline/paste-poses]
           [(sent KeyCode/DELETE {}) (sent KeyCode/RIGHT {}) (sent KeyCode/C {:shortcut? true}) (sent KeyCode/V {:shortcut? true})]))
    (let [on-pose (items 240)
          shape (first (:items (:timeline-pose-shape on-pose)))
          loops (:items (:timeline-pose-loop on-pose))]
      (is (= "Delete 2 Poses" (:text (:timeline-pose-delete on-pose))))
      (is (= #{0 1} (get-in shape [:event :op :idxs])))
      (is (= ["● Off" [true true false]] [(:text (first loops)) (mapv :disable? (take 3 (rest loops)))]) "no loop shorter than its last pose"))
    (is (true? (:disable? (:timeline-pose-delete (items 300)))))
    (is (= 7.0 (get-in (items 300) [:timeline-pose-add :event :op :beat])))
    (testing "the third click of a double-click's edit does nothing"
      (is (= {:dispatch [] :drag-updates {:last-press-kind nil}}
             (input/on-press 240 124.0 MouseButton/PRIMARY v {:modifiers {:click-count 3} :last-press-kind :pose-click}))))
    (testing "a drag's preview shows what its release writes, the same poses picked"
      (let [p (input/on-press 240 124.0 MouseButton/PRIMARY v {:modifiers {}})
            shown (:preview-value (input/on-drag 280 124.0 v (assoc (:drag-updates p) :modifiers {})))]
        (is (= [2.0 6.0] (mapv :beat (:marks (some #(when (= :pose (:kind %)) %) (:rows shown))))))
        (is (= #{0 1} (get-in shown [:pose-picks :e1])))))))

(deftest a-wave-lanes-press-and-menu-test
  (let [cue (assoc-in env-cue [:items 0 :effects 0]
                      {:id :e1 :effect-id :scale :enabled? true :params {:x-scale {:type :sine :active? true :min 0.5 :max 2.0 :period 2.0}}})
        v (env-value :cue cue :rows (layout/shown-rows cue env-open))
        menu (into {} (map (juxt :id :event)) (:menu (input/on-context-menu 200 124.0 v nil)))]
    (is (= [(ev :timeline/reveal-effect :clip-id :c1 :node-id :e1)] (:dispatch (env-press v 200 124.0))) "its card, where it is set")
    (is (= {:timeline-wave-card (ev :timeline/reveal-effect :clip-id :c1 :node-id :e1)
            :timeline-wave-off (ev :timeline/set-wave :clip-id :c1 :owner-id :c1 :effect-instance-id :e1 :param-key :x-scale :on? false)} menu))
    (is (= "hand" (:cursor (input/on-hover 200 124.0 v nil))))))

(deftest delete-removes-the-selected-point-test
  (let [point {:lane env-lane :beat 4.0 :index 1}
        deletes (fn [& extra] (:event/type (:dispatch (key-result KeyCode/DELETE {} (apply env-value extra)))))]
    (is (= :timeline/delete-point (deletes :auto-point point)))
    (is (= :timeline/delete-point (deletes :auto-point (assoc point :beat 5.0))) "gone already: a second Delete never takes the clip")
    (is (= :timeline/delete-selection (deletes :auto-point point :time-selection {:from 0.0 :to 2.0 :lanes [{:track :t1}]})))
    (is (= :timeline/delete-automation-selection (deletes :auto-point point :auto-selection {:lanes [env-lane] :start 9.0 :end 11.0})))))

(deftest preview-value-keeps-the-envelope-row-test
  (let [v (env-value)
        g (gesture/update (:gesture (:drag-updates (env-press v 240 (env-y 0.7)))) {:x 280 :y (- (env-y 0.7) 20)}
                          (:cue v) (assoc (:view v) :rows (:rows v) :selection (:selection v) :snap (:snap v)))
        shown (input/preview-value v g)
        env (some #(when (= :envelope (:kind %)) %) (:rows shown))]
    (is (some? env))
    (is (= 6.0 (get-in env [:points 1 0])) "the point being dragged, where it would land")
    (is (re-matches #"X Scale \d\.\d\d" (get-in shown [:readout :text])) "its readout")
    (is (= 14.0 (:guide-beat shown)) "and a guide line at its beat")))

(defn- env-drag
  [v [x0 y0] moves]
  (let [view (assoc (:view v) :rows (:rows v) :selection (:selection v) :snap (:snap v) :draw-mode? (:draw-mode? v))
        g0 (:gesture (:drag-updates (env-press v x0 y0)))
        g (reduce (fn [g [x y]] (gesture/update g {:x x :y y} (:cue v) view)) g0 moves)]
    (input/on-release v {:gesture g})))

(deftest draw-mode-drag-writes-one-thinned-op-test
  (let [line (for [beat (range 10.0 13.01 0.25)] [(* 20.0 beat) (env-y (+ 0.2 (* 0.2 (- beat 10.0))))])
        drawn (env-drag (env-value :draw-mode? true) (first line) (rest line))
        [e & more] (:dispatch drawn)
        op (:op e)]
    (is (nil? more) "one event")
    (is (= {:event/type :timeline/apply-op :show-id show-id} (dissoc e :op)))
    (is (= {:op :set-envelope :clip-id :c1 :effect-instance-id :e1 :param-key :x-scale :edit :draw}
           (dissoc op :points)))
    (is (= 2 (count (:points op))) "a straight line keeps its ends only")
    (is (every? true? (map (fn [[b v] [b' v']] (and (< (Math/abs (- b b')) 1e-6) (< (Math/abs (- v v')) 1e-6)))
                           (:points op) [[2.0 0.2] [5.0 0.8]])))
    (testing "a stroke that goes back overwrites what it crosses"
      (let [back (env-drag (env-value :draw-mode? true) [(* 20.0 10) (env-y 0.2)]
                           [[(* 20.0 11) (env-y 0.2)] [(* 20.0 12) (env-y 0.2)] [(* 20.0 10.5) (env-y 0.9)]])]
        (is (= [[2.0 0.2] [2.5 0.9] [4.0 0.2]] (mapv (fn [[b v]] [(/ (Math/round (* 100.0 (double b))) 100.0) (/ (Math/round (* 100.0 (double v))) 100.0)])
                                           (:points (:op (first (:dispatch back)))))))))
    (testing "out of draw mode a drag on the lit span's background selects time"
      (is (= [:timeline/select-automation] (mapv :event/type (:dispatch (env-drag (env-value) (first line) (rest line)))))))
    (testing "a click in draw mode still adds one point"
      (is (= :add (get-in (input/on-release (env-value :draw-mode? true)
                                            (:drag-updates (env-press (env-value :draw-mode? true) 196 (env-y 0.5))))
                          [:dispatch 0 :op :edit]))))))

(deftest b-toggles-draw-mode-test
  (is (= {:dispatch {:event/type :timeline/toggle-draw-mode :show-id show-id} :consumed? true}
         (key-result KeyCode/B {} value)))
  (is (nil? (key-result KeyCode/B {:shortcut? true} value)) "not with the shortcut key")
  (is (nil? (key-result KeyCode/B {:shift? true} value)) "nor Shift")
  (is (nil? (input/on-key KeyCode/B false value {:dragging? false :modifiers {:alt? true}})) "nor Alt"))

(deftest draw-mode-shows-a-crosshair-test
  (let [v (env-value :draw-mode? true)]
    (is (= "crosshair" (:cursor (input/on-hover 240 (env-y 0.7) v nil))) "over a point of the lit span too")
    (is (= "hand" (:cursor (input/on-hover 240 (env-y 0.7) (env-value) nil))) "out of draw mode: a point is a hand")
    (is (= "default" (:cursor (input/on-hover 100 (env-y 0.5) v nil))) "the grey part takes nothing")))

(deftest a-lanes-background-selects-time-test
  (let [v (env-value)]
    (is (= [] (:dispatch (env-press v 200 (env-y 0.1)))) "the press changes nothing yet")
    (is (= [(ev :timeline/clear-automation-selection) (ev :timeline/set-cursor-beat :beat 10.0)]
           (:dispatch (input/on-release v (:drag-updates (env-press v 200 (env-y 0.1))))))
        "a click: the time selection clears, the cursor moves, the clip selection (its envelope open) stays")
    (is (= [(ev :timeline/select-automation :lanes [env-lane] :start 9.0 :end 11.0 :snap? true)]
           (:dispatch (env-drag v [180 (env-y 0.1)] [[220 (env-y 0.1)]])))
        "a drag: a time selection")
    (let [g (:gesture (:drag-updates (env-press v 180 (env-y 0.1))))
          moved (gesture/update g {:x 220 :y (env-y 0.1)} (:cue v) (assoc (:view v) :rows (:rows v) :selection (:selection v)))]
      (is (= {:lanes [env-lane] :start 9.0 :end 11.0} (:auto-selection (input/preview-value v moved)))
          "drawn as it is dragged"))))

(deftest double-click-adds-a-point-test
  (let [v (env-value)
        p (input/on-press 200 (env-y 0.9) MouseButton/PRIMARY v {:modifiers {:click-count 2}})]
    (is (= [] (:dispatch p)))
    (is (= [(ev :timeline/apply-op :op {:op :set-envelope :clip-id :c1 :effect-instance-id :e1 :param-key :x-scale
                                        :edit :add :point [2.0 0.9]})
            (ev :timeline/select-point :lane env-lane :beat 10.0)]
           (:dispatch (input/on-release v (:drag-updates p))))
        "at the pointer, off the line"))
  (is (= [(ev :timeline/clear-automation-selection) (ev :timeline/set-cursor-beat :beat 10.0)]
         (:dispatch (input/on-release (env-value) (:drag-updates (input/on-press 200 (env-y 0.9) MouseButton/PRIMARY (env-value)
                                                                                {:modifiers {:click-count 1}})))))
      "its first click only moved the cursor"))

(deftest hover-shows-the-point-value-test
  (let [v (env-value)
        text #(get-in (input/on-hover %1 %2 v nil) [:hover-draw :readout :text])]
    (is (= "X Scale 2.00" (text 240 (env-y 0.7))) "on point 1")
    (is (= "X Scale 0.50" (text 180 (- (env-y 0.5875) 7))) "near segment 0 at beat 9: the nearest point's, point 0")
    (is (= "X Scale 2.00" (text 230 (env-y 0.68125))) "on it near beat 11.5: point 1's")
    (is (nil? (text 200 (env-y 0.1))) "the background: none")
    (is (nil? (text 100 (env-y 0.55))) "the grey part: none")
    (is (nil? (get-in (input/on-hover 240 (env-y 0.7) (env-value :draw-mode? true) nil) [:hover-draw])) "draw mode: none")
    (is (= [240.0 (env-y 0.7)] ((juxt :x :y) (get-in (input/on-hover 240 (env-y 0.7) v nil) [:hover-draw :readout]))))
    (is (= ["hand" "crosshair" "move" "default"]
           (mapv #(:cursor (input/on-hover %1 %2 v nil)) [240 200 200 200] [(env-y 0.7) (env-y 0.625) (- (env-y 0.625) 8) (env-y 0.1)]))
        "a point's cursor, the line's, near it, the background's")))

(def ^:private time-selection {:lanes [env-lane] :start 9.0 :end 11.0})

(deftest delete-clears-the-automation-selection-test
  (doseq [code [KeyCode/DELETE KeyCode/BACK_SPACE]]
    (is (= {:dispatch (ev :timeline/delete-automation-selection) :consumed? true}
           (key-result code {} (env-value :auto-selection time-selection)))
        "with a time selection: its automation, not the selected clip"))
  (is (= {:dispatch (ev :timeline/delete-selection) :consumed? true} (key-result KeyCode/DELETE {} (env-value)))
      "without one: the clips, as today"))

(deftest copy-and-paste-act-on-the-automation-selection-test
  (doseq [[code automation region] [[KeyCode/C :timeline/copy-automation :timeline/copy-region]
                                    [KeyCode/V :timeline/paste-automation :timeline/paste-region]]]
    (is (= {:dispatch (ev automation) :consumed? true}
           (key-result code {:shortcut? true} (env-value :auto-selection time-selection)))
        "with a time selection on a lane: what the lane's menu names the key for")
    (is (= {:dispatch (ev region) :consumed? true} (key-result code {:shortcut? true} (env-value))) "without one: the clips")))

(deftest escape-event-test
  (let [clear (ev :timeline/clear-selection)
        blackout {:event/type :vibe/press :role :blackout}
        none (env-value :selection #{})
        with (fn [& extra] (apply env-value :selection #{} extra))
        point {:lane env-lane :beat 0.0 :index 0}]
    (doseq [[label v expected]
            [["nothing selected" none blackout]
             ["no show" nil blackout]
             ["clips" (env-value) clear]
             ["time" (with :time-selection {:from 0.0 :to 2.0 :lanes [{:track :t1}]}) clear]
             ["a take's range" (with :range main-range) clear]
             ["automation, before the clip" (env-value :auto-selection time-selection) (ev :timeline/clear-automation-selection)]
             ["automation in a lane that is folded away" (with :auto-selection {:from 0.0 :to 4.0 :lanes [[:gone]]}) blackout]
             ["a picked point" (with :auto-point point) clear]
             ["a point that has gone" (with :auto-point (assoc point :beat 5.0)) blackout]
             ["a pose lane, a pose picked" (with :auto-point {:lane [:poses :c1 :e1] :picked? true}) clear]
             ["a pose lane, only focused" (with :auto-point {:lane [:poses :c1 :e1] :picked? false}) blackout]]]
      (is (= expected (input/escape-event show-id v nil)) label))
    (testing "a second Escape before the first one's clear has run is BLACKOUT"
      (let [v (env-value)]
        (is (= blackout (input/escape-event show-id v v)))
        (is (= blackout (input/escape-event show-id (assoc v :cursor-beat 9.0) v)) "whatever else changed")
        (is (= clear (input/escape-event show-id (assoc v :selection (into #{} [:c1])) v)) "the same clip selected anew")
        (is (= clear (input/escape-event show-id (dissoc v :auto-selection) (env-value :auto-selection time-selection)))
            "the automation cleared, the clip next")))))

(defn- drag-twice
  [v [x0 y0] [x1 y1] [x2 y2]]
  (let [ds (:drag-updates (input/on-press x0 y0 MouseButton/PRIMARY v {:modifiers {}}))
        first-move (input/on-drag x1 y1 v (assoc ds :modifiers {}))
        second-move (input/on-drag x2 y2 (:preview-value first-move) (merge ds (:drag-updates first-move) {:modifiers {}}))
        straight (input/on-drag x2 y2 v (assoc ds :modifiers {}))]
    [(:preview-value second-move) (:preview-value straight)]))

(deftest a-drag-previews-its-edit-once-test
  (let [line-y (env-y 0.625)]
    (doseq [[why v from mid to] [["a point move" (env-value) [240 (env-y 0.7)] [250 (- (env-y 0.7) 9)] [260 (- (env-y 0.7) 18)]]
                                 ["a point added and dragged" (env-value) [200 line-y] [200 (- line-y 9)] [200 (- line-y 18)]]
                                 ["a segment move" (env-value) [200 (- line-y 8)] [200 (- line-y 17)] [200 (- line-y 26)]]
                                 ["a span move" (env-value :auto-selection time-selection) [200 (- line-y 8)] [200 (- line-y 17)] [200 (- line-y 26)]]
                                 ["a clip move" value [(x-of 1.5) main-y] [(x-of 2.5) main-y] [(x-of 3.5) main-y]]]]
      (let [[twice once] (drag-twice v from mid to)]
        (is (= (:cue once) (:cue twice)) (str why ": the second move's preview is one application, from the show at the press"))
        (is (not= (:cue v) (:cue twice)) why)))))

(def ^:private curve-cue
  {:editor-type :timeline
   :tracks [{:id :t1 :type :track
             :effects [{:id :e7 :effect-id :scale :enabled? true :params {:x-scale 1.0}
                        :automation {:x-scale [[0.0 0.0] [8.0 1.0]]}}]}]
   :items []})

(defn- curve-value
  [selection]
  {:show-id show-id :cue curve-cue
   :rows (layout/with-track-automation-rows
           (layout/rows (:tracks curve-cue) (:items curve-cue))
           curve-cue {:automation-mode? true :shown-lanes {:t1 [[:e7 :x-scale]]} :folded-lanes #{}})
   :view {:zoom 20.0 :scroll-beat 0.0 :scroll-y 0.0 :width 1000.0 :height 400.0}
   :selection selection :cursor-beat 0.0 :snap {:enabled? true :value 1.0}})

(defn- curve-y [v] (+ 107.0 (* 90.0 (- 1.0 (double v)))))

(deftest a-press-on-an-inline-track-envelope-row-starts-a-gesture-test
  (doseq [[why x y] [["its point" 160 (curve-y 1.0)]
                     ["on its line" 120 (curve-y 0.75)]
                     ["its background" 400 (curve-y 0.1)]]]
    (let [r (input/on-press x y MouseButton/PRIMARY (curve-value #{}) {:modifiers {}})]
      (is (:drag-start r) why))))

(deftest the-second-click-of-an-edit-does-nothing-test
  (let [v (env-value)
        first-press (env-press v 200 (env-y 0.625))
        drawing (env-value :draw-mode? true)
        removed (assoc-in env-cue [:items 0 :effects 0 :automation :x-scale] [[0.0 0.55] [8.0 0.55]])
        refreshed (env-value :cue removed
                             :rows (layout/shown-rows removed env-open))
        second-press (fn [v kind] (input/on-press 240 (env-y 0.7) MouseButton/PRIMARY v
                                                  {:modifiers {:click-count 2} :last-press-kind kind}))]
    (is (= :add-point (get-in first-press [:drag-updates :last-press-kind])) "a press records its kind")
    (doseq [[why shown kind] [["the point just added" v :add-point]
                              ["draw mode, the point still shown" drawing :point]
                              ["draw mode, the canvas already without it" (assoc refreshed :draw-mode? true) :point]]]
      (let [r (second-press shown kind)]
        (is (= [] (:dispatch r)) why)
        (is (not (:drag-start r)) (str why ": no gesture, so nothing undone or put back"))))
    (is (= [(ev :timeline/apply-op :op {:op :set-envelope :clip-id :c1 :effect-instance-id :e1 :param-key :x-scale :edit :remove :index 1})]
           (:dispatch (input/on-release v (:drag-updates (second-press v :point)))))
        "the second click on a point selected by the first removes it")
    (is (:drag-start (second-press refreshed :time-select)) "a double-click on the background still adds")))

(deftest hovering-a-segment-highlights-it-test
  (let [v (env-value)
        near (fn [x] (get (input/on-hover x (- (+ 107.0 (* 90.0 (- 1.0 (+ 0.55 (* 0.15 (/ (- (/ x 20.0) 8.0) 4.0)))))) 8) v nil) :hover-draw))
        line (:segment (near 190))]
    (is (= [[160.0 (env-y 0.55)] [240.0 (env-y 0.7)]] (mapv (fn [p] (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) p)) line))
        "segment 0, from point 0 to point 1")
    (is (= [160.0 (env-y 0.55)] ((juxt :x :y) (:readout (near 190)))) "the readout sits at the point it names, point 0")
    (is (= (near 185) (near 190)) "the same while the pointer moves along it: nothing to redraw")))

(deftest a-stepped-segment-highlights-as-drawn-test
  (let [cue (update-in env-cue [:items 0 :effects 0 :automation :x-scale 0] conj :step)
        rows (layout/shown-rows cue env-open)
        line (get-in (input/on-hover 200 (env-y 0.55) (env-value :cue cue :rows rows) nil) [:hover-draw :segment])]
    (is (= [[160 (env-y 0.55)] [240 (env-y 0.55)] [240 (env-y 0.7)]]
           (mapv (fn [[x y]] [(Math/round (double x)) (/ (Math/round (* 1e6 (double y))) 1e6)]) line)))))

(deftest a-readout-stays-on-the-canvas-test
  (is (= [108.0 78.0] (take 2 (draw/readout-box 100 100 "X 1.00" 36 1000 400))) "above and right of its point")
  (let [[x _ w] (draw/readout-box 990 100 "X 1.00" 36 1000 400)]
    (is (<= (+ x w) 1000.0) "at the right edge: left of it"))
  (is (<= 36.0 (second (draw/readout-box 100 40 "X 1.00" 36 1000 400))) "at the top: below it, under the ruler")
  (is (<= (+ (second (draw/readout-box 100 399 "X 1.00" 36 1000 400)) 16.0) 400.0)))

(deftest a-sideways-move-of-selected-points-carries-the-selection-test
  (let [v (env-value :auto-selection {:lanes [env-lane] :start 11.0 :end 16.0})
        ds (:drag-updates (env-press v 240 (env-y 0.7)))
        g (get-in (input/on-drag 260 (env-y 0.7) v (assoc ds :modifiers {})) [:drag-updates :gesture])
        [op move] (:dispatch (input/on-release v {:gesture g}))]
    (is (= :move-span (get-in op [:op :edit])))
    (is (= (ev :timeline/move-automation-selection :by 1.0) move))))
