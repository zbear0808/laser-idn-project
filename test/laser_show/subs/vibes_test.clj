(ns laser-show.subs.vibes-test
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects.calibration]
   [laser-show.animation.effects.color]
   [laser-show.animation.effects.intensity]
   [laser-show.animation.effects.points]
   [laser-show.animation.effects.shape]
   [laser-show.animation.effects.zone]
   [laser-show.animation.modulator-registry :as reg]
   [laser-show.output.driver]
   [laser-show.state.domains :as domains]
   [laser-show.state.grid :as grid-layout]
   [laser-show.subs.vibes :as vibe-subs]
   [laser-show.test-support.grid :as tg]
   [laser-show.test-support.starter :as starter]
   [laser-show.test-support.subs :refer [base-state context waiting-to-learn status-write hit-key vibe-state handle counted-calls edit-steps runs-per-edit published]]
   [laser-show.test-support.vibe-starter :as vibe-starter]
   [laser-show.vibes.engine :as engine]
   [laser-show.vibes.faders :as faders]
   [laser-show.vibes.library :as library]
   [laser-show.vibes.reactions :as reactions]))

(def ^:private roles [:hit :accent :flash :vibe :blackout])

(defn- press [ctx role t] (fx/swap-context ctx #(:state (engine/press % {:role role :time t}))))

(defn- release [ctx role t] (fx/swap-context ctx #(:state (engine/release % {:role role :time t}))))

(defn- in-state [ctx & ks] (get-in (fx/sub-val ctx identity) ks))

(defn- pads [ctx] (into {} (for [r roles] [r (fx/sub-ctx ctx vibe-subs/vibe-pad r)])))

(deftest vibe-pad-sub-test
  (let [ctx (context (vibe-state))]
    (is (= {:role :hit :label "HIT" :bindings [hit-key] :held? false :playing nil
            :learning? false :problem nil :dim? false :reactions [] :effects-only? false}
           (fx/sub-ctx ctx vibe-subs/vibe-pad :hit)))
    (testing "a press holds the pad and names the cell it plays"
      (let [ctx' (press ctx :hit 1000)
            cell (in-state ctx' :vibe-runtime :voices :hit :cell)]
        (is (some? cell))
        (is (= {:held? true :playing (tg/->slot cell)} (select-keys (fx/sub-ctx ctx' vibe-subs/vibe-pad :hit) [:held? :playing])))
        (testing "and a quick release lets it decay: still playing, no longer held"
          (is (= {:held? false :playing (tg/->slot cell)}
                 (select-keys (fx/sub-ctx (release ctx' :hit 1050) vibe-subs/vibe-pad :hit) [:held? :playing]))))))
    (testing "VIBE says what comes next, and whether the rotation is locked; BLACKOUT whether it is on"
      (is (= {:next "Lines" :locked? false} (select-keys (fx/sub-ctx ctx vibe-subs/vibe-pad :vibe) [:next :locked?])))
      (is (= {:next "Shapes" :locked? true}
             (select-keys (fx/sub-ctx (-> ctx (press :vibe 1000) (release :vibe 1700) (handle {:event/type :vibe/select :vibe :vibe-2 :time 1800}))
                                      vibe-subs/vibe-pad :vibe)
                          [:next :locked?])))
      (is (false? (:on? (fx/sub-ctx ctx vibe-subs/vibe-pad :blackout)))))
    (testing "the pad being learned, and only that one"
      (let [ctx' (fx/swap-context ctx waiting-to-learn {:type :vibe :role :accent})]
        (is (= {:hit false :accent true :flash false :vibe false :blackout false}
               (update-vals (pads ctx') :learning?)))))
    (testing "a press with nothing to play says so on its own pad"
      (let [ctx' (-> ctx
                     (fx/swap-context assoc-in [:config :vibes :library :vibe-1 :accent :cells] [])
                     (press :accent 1000))]
        (is (= {:hit nil :accent :empty-pool :flash nil :vibe nil :blackout nil} (update-vals (pads ctx') :problem)))))
    (testing "BLACKOUT shows it is on, and the others stay live: a press brings the light back"
      (let [ctx' (press ctx :blackout 1000)]
        (is (= {:hit false :accent false :flash false :vibe false :blackout false} (update-vals (pads ctx') :dim?)))
        (is (true? (:on? (fx/sub-ctx ctx' vibe-subs/vibe-pad :blackout))))))
    (testing "E-STOP dims all five"
      (let [ctx' (press ctx :estop 1000)]
        (is (every? true? (vals (update-vals (pads ctx') :dim?))))
        (is (false? (:on? (fx/sub-ctx ctx' vibe-subs/vibe-pad :blackout))))))
    (testing "with no vibes every pad is dim"
      (let [ctx' (fx/swap-context ctx assoc-in [:config :vibes] library/empty-library)]
        (is (every? true? (vals (update-vals (pads ctx') :dim?))))
        (is (nil? (:next (fx/sub-ctx ctx' vibe-subs/vibe-pad :vibe))))))
    (testing "the controls bound to a role, and a cell's left out"
      (let [ctx' (fx/swap-context ctx update-in [:config :input :trigger-map] assoc
                                  {:source :keyboard :id :h} {:type :vibe :role :hit}
                                  {:source :midi :channel 0 :note 40} {:type :trigger-cue :target (tg/ck 0 0)})]
        (is (= #{hit-key {:source :keyboard :id :h}} (set (:bindings (fx/sub-ctx ctx' vibe-subs/vibe-pad :hit)))))
        (is (= [] (:bindings (fx/sub-ctx ctx' vibe-subs/vibe-pad :accent))))))))

(deftest vibe-strip-sub-test
  (let [ctx (context (vibe-state))]
    (is (= [{:id :vibe-1 :name "Shapes" :color "#4A90D9" :current? true :next? false}
            {:id :vibe-2 :name "Lines" :color "#9B59B6" :current? false :next? true}]
           (fx/sub-ctx ctx vibe-subs/vibe-strip))
        "nothing pressed yet: the first vibe is current")
    (testing "a select moves both marks (next wraps)"
      (is (= [[:vibe-1 false true] [:vibe-2 true false]]
             (mapv (juxt :id :current? :next?)
                   (fx/sub-ctx (handle ctx {:event/type :vibe/select :vibe :vibe-2 :time 1000}) vibe-subs/vibe-strip)))))
    (testing "one vibe: current, and nothing next"
      (is (= [[:vibe-1 true false]]
             (mapv (juxt :id :current? :next?)
                   (fx/sub-ctx (fx/swap-context ctx update-in [:config :vibes :order] subvec 0 1) vibe-subs/vibe-strip)))))
    (testing "the header"
      (is (= {:name "Shapes" :color "#4A90D9" :rotation :active :dark? false :banner nil :learning nil :wizard nil}
             (fx/sub-ctx ctx vibe-subs/vibe-header)))
      (is (= {:role :hit} (:learning (fx/sub-ctx (fx/swap-context ctx waiting-to-learn {:type :vibe :role :hit})
                                         vibe-subs/vibe-header))))
      (is (nil? (:learning (fx/sub-ctx (fx/swap-context ctx waiting-to-learn {:type :trigger-cue :target (tg/ck 0 0)})
                                       vibe-subs/vibe-header)))
          "a cell's learn isn't a role's"))))

(deftest hit-press-leaves-the-strip-and-other-pads-alone-test
  (testing "a HIT press re-renders the HIT pad; the strip, the header and the other pads keep their values"
    (let [ctx (context (vibe-state))
          before (pads ctx)
          strip (fx/sub-ctx ctx vibe-subs/vibe-strip)
          header (fx/sub-ctx ctx vibe-subs/vibe-header)]
      (doseq [ctx' [(press ctx :hit 1000)
                    (-> ctx (press :hit 1000) (release :hit 1050) (press :hit 1500))
                    (-> ctx (press :hit 1000) (status-write))]]
        (is (identical? strip (fx/sub-ctx ctx' vibe-subs/vibe-strip)))
        (is (identical? header (fx/sub-ctx ctx' vibe-subs/vibe-header)))
        (doseq [r [:accent :flash :vibe :blackout]]
          (is (identical? (before r) (fx/sub-ctx ctx' vibe-subs/vibe-pad r)) (str r)))
        (is (not= (before :hit) (fx/sub-ctx ctx' vibe-subs/vibe-pad :hit))))))
  (testing "the ACCENT pad changes only when its text does: a HIT that restarts the cell ACCENT plays"
    (let [ctx (-> (vibe-state)
                  (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 4 0)])
                  (context)
                  (press :accent 1000))
          accent (fx/sub-ctx ctx vibe-subs/vibe-pad :accent)]
      (is (= [4 0] (:playing accent)))
      (is (nil? (:playing (fx/sub-ctx (press ctx :hit 1100) vibe-subs/vibe-pad :accent)))))))

(deftest vibe-change-leaves-the-pads-but-vibe-alone-test
  (testing "a vibe change re-renders the strip, the header and VIBE's next; nothing else"
    (let [ctx (-> (context (vibe-state)) (press :hit 1000) (release :hit 1050) (press :accent 1100) (release :accent 1150))
          before (pads ctx)
          strip (fx/sub-ctx ctx vibe-subs/vibe-strip)
          header (fx/sub-ctx ctx vibe-subs/vibe-header)]
      (doseq [ctx' [(handle ctx {:event/type :vibe/select :vibe :vibe-2 :time 2000})
                    (-> ctx (press :vibe 2000) (release :vibe 2100))]]
        (is (not= strip (fx/sub-ctx ctx' vibe-subs/vibe-strip)))
        (is (= "Lines" (:name (fx/sub-ctx ctx' vibe-subs/vibe-header))))
        (is (not= header (fx/sub-ctx ctx' vibe-subs/vibe-header)))
        (is (= "Shapes" (:next (fx/sub-ctx ctx' vibe-subs/vibe-pad :vibe))))
        (doseq [r [:hit :accent :flash :blackout]]
          (is (identical? (before r) (fx/sub-ctx ctx' vibe-subs/vibe-pad r)) (str r)))))))

(deftest playing-name-clears-when-the-run-ends-test
  (let [ctx (-> (context (vibe-state)) (press :hit 1000) (release :hit 1050))
        {:keys [cell run]} (in-state ctx :vibe-runtime :voices :hit)]
    (is (= (tg/->slot cell) (:playing (fx/sub-ctx ctx vibe-subs/vibe-pad :hit))) "a tap: its cue decays")
    (testing "the show clock ends the decayed run: the pad shows nothing, though the engine still remembers the voice"
      (let [ctx' (handle ctx {:event/type :show-clock/cue-ended :cell cell :run run :position-ids {:restart nil :seek nil}})]
        (is (some? (in-state ctx' :vibe-runtime :voices :hit)))
        (is (nil? (:playing (fx/sub-ctx ctx' vibe-subs/vibe-pad :hit))))))
    (testing "the grid starts the cell again: a run that isn't HIT's"
      (let [ctx' (handle ctx {:event/type :grid/activate-key :key cell})]
        (is (some? (in-state ctx' :playback :active-cues cell)))
        (is (nil? (:playing (fx/sub-ctx ctx' vibe-subs/vibe-pad :hit))))))))

(deftest dark-banner-is-honest-test
  (let [banner #(:banner (fx/sub-ctx % vibe-subs/vibe-header))
        lit (-> (context (vibe-state))
                (handle {:event/type :vibe/press :role :hit :time 1000})
                (handle {:event/type :grid/activate-key :key (tg/ck 7 0)}))]
    (testing "the banner counts the cues BLACKOUT holds, and says what brings them back"
      (let [dark (handle lit {:event/type :vibe/press :role :blackout :time 1100})]
        (is (true? (in-state dark :vibe-runtime :blackout?)))
        (is (= "BLACKOUT · 1 cue held · Space brings them back" (banner dark)))
        (is (= "BLACKOUT · start something to bring the light back"
               (banner (handle (context (vibe-state)) {:event/type :vibe/press :role :blackout :time 1100}))))
        (is (nil? (banner (fx/swap-context (handle dark {:event/type :transport/play}) assoc-in [:vibe-runtime :blackout?] false)))
            "BLACKOUT off, playing: no banner")))
    (testing "E-STOP: a grid cue started during it waits held, and the banner says how E-STOP clears"
      (let [dark (handle lit {:event/type :vibe/press :role :estop :time 1100})
            one (handle dark {:event/type :grid/activate-key :key (tg/ck 5 0)})]
        (is (= "E-STOP · hold E-STOP 1 s to clear it" (banner dark)))
        (is (false? (in-state one :playback :playing?)) "the room stays dark")
        (is (= "E-STOP · hold E-STOP 1 s to clear it" (banner one)))
        (is (= "BLACKOUT · start something to bring the light back"
               (banner (-> one
                           (handle {:event/type :vibe/press :role :estop :time 2000})
                           (handle {:event/type :vibe/release :role :estop :time 3000}))))
            "E-STOP cleared: dark as after BLACKOUT, every cue let go")))))

(deftest cell-vibes-ignores-other-cells-test
  (let [ctx (context (vibe-state))
        here (fx/sub-ctx ctx vibe-subs/cell-vibes :cue 0 0)
        pick (fx/sub-ctx ctx vibe-subs/vibe-pick-cell 0 0)
        label (fx/sub-ctx ctx vibe-subs/vibe-pick-label 0 0)]
    (is (= [{:vibe :vibe-1 :color "#4A90D9" :role :hit :pos 1}] here))
    (testing "another cell joins a pool; this cell's values stay identical"
      (let [ctx' (handle ctx {:event/type :vibe/toggle-cell :vibe :vibe-1 :slot :hit :col 5 :row 0})]
        (is (= [{:vibe :vibe-1 :color "#4A90D9" :role :hit :pos 5} {:vibe :vibe-2 :color "#9B59B6" :role :hit :pos 1}]
               (fx/sub-ctx ctx' vibe-subs/cell-vibes :cue 5 0)))
        (is (identical? here (fx/sub-ctx ctx' vibe-subs/cell-vibes :cue 0 0)))
        (is (identical? pick (fx/sub-ctx ctx' vibe-subs/vibe-pick-cell 0 0)))))
    (testing "nor do a press, the cue playing, the show clock's status or the grid's selection"
      (let [ctx' (-> ctx (press :hit 1000) (status-write) (fx/swap-context assoc-in [:grid :selected-cell] [0 0]))]
        (is (identical? here (fx/sub-ctx ctx' vibe-subs/cell-vibes :cue 0 0)))
        (is (identical? pick (fx/sub-ctx ctx' vibe-subs/vibe-pick-cell 0 0)))
        (is (identical? label (fx/sub-ctx ctx' vibe-subs/vibe-pick-label 0 0)))))
    (testing "its own membership does"
      (let [ctx' (handle ctx {:event/type :vibe/toggle-cell :vibe :vibe-1 :slot :hit :col 0 :row 0})]
        (is (= [] (fx/sub-ctx ctx' vibe-subs/cell-vibes :cue 0 0)))
        (is (false? (:in? (fx/sub-ctx ctx' vibe-subs/vibe-pick-cell 0 0))))))))

(deftest group-vibe-subs-follow-the-grid-test
  (let [s (-> (vibe-state)
              (tg/with-fx [0 0] {:active? false :items [{:effect-id :scale :params {:x-scale {:type :sine}}}]})
              (update-in [:config :vibes :library] assoc
                         :vibe-1 (library/new-group-vibe :vibe-1 1 :blank)
                         :vibe-2 (library/new-group-vibe :vibe-2 2 :rings)))
        ctx (context s)
        hits (fn [ctx] (mapv tg/->slot (library/slot-cells (fx/sub-ctx ctx vibe-subs/vibe-editor) :hit)))
        filed (handle ctx {:event/type :grid/set-cue-group :col 0 :row 0 :group :rings})]
    (is (= (for [col (range 8)] [col 0]) (hits ctx)))
    (is (= :blank (:from-group (fx/sub-ctx ctx vibe-subs/vibe-editor))))
    (is (= [true true] (map :auto? (fx/sub-ctx ctx vibe-subs/vibe-list))))
    (is (= (for [col (range 1 8)] [col 0]) (hits filed)) "a cue filed elsewhere leaves it")
    (is (= [:vibe-2] (map :vibe (fx/sub-ctx filed vibe-subs/cell-vibes :cue 0 0))) "and is the other's in the picker")
    (is (= [:vibe-1] (map :vibe (fx/sub-ctx ctx vibe-subs/cell-vibes :fx 0 0))))
    (is (nil? (:vibe (fx/sub-ctx ctx vibe-subs/vibe-meter :slider-2))) "Perform adds it no Morph")
    (doseq [c [ctx filed]]
      (is (= (library/lint (in-state c)) (fx/sub-ctx c vibe-subs/vibe-lint)))
      (is (= (library/checklist (in-state c)) (fx/sub-ctx c vibe-subs/vibe-checklist))))
    (testing "an effect switched on or off fills nothing again"
      (is (identical? (fx/sub-ctx ctx vibe-subs/vibe-cell-index :fx)
                      (fx/sub-ctx (fx/swap-context ctx tg/assoc-fx-in [0 0] [:active?] true) vibe-subs/vibe-cell-index :fx))))))

(deftest vibe-cell-index-follows-a-move-test
  (let [ctx (context (-> (vibe-state)
                         (tg/with-fx [0 3] {:items [{:effect-id :scale}] :active? false})
                         (assoc-in [:config :vibes :library :vibe-2 :fx] [(tg/fk 0 3)])))
        moved (handle ctx {:event/type :grid/move-cell :from-col 0 :from-row 0 :to-col 2 :to-row 3})]
    (is (= [{:vibe :vibe-1 :color "#4A90D9" :role :hit :pos 1}] (fx/sub-ctx moved vibe-subs/cell-vibes :cue 2 3))
        "the cell's place in the pool, at its new place on the grid")
    (is (= [] (fx/sub-ctx moved vibe-subs/cell-vibes :cue 0 0)))
    (is (= (set (map #(tg/ck % 0) (range 8))) (set (keys (fx/sub-ctx moved vibe-subs/vibe-cell-index :cue))))
        "the index names cues by key, so a move leaves it as it was")
    (testing "the effects grid has its own index"
      (let [moved (handle ctx {:event/type :effects/move-cell :from-col 0 :from-row 3 :to-col 1 :to-row 2})]
        (is (= [{:vibe :vibe-2 :color "#9B59B6" :role :fx}] (fx/sub-ctx moved vibe-subs/cell-vibes :fx 1 2)))
        (is (= [] (fx/sub-ctx moved vibe-subs/cell-vibes :fx 0 3)))
        (is (= [] (fx/sub-ctx moved vibe-subs/cell-vibes :cue 1 2)) "a cue cell [1 2] is another cell")))))

(deftest vibe-pick-cell-sub-test
  (let [ctx (context (-> (vibe-state)
                         (assoc-in [:config :vibes :library :vibe-1 :bed] (tg/ck 5 0))
                         (tg/assoc-cue-in [3 0] [:target] :crowd)
                         (tg/with-fx [0 3] {:items [{:effect-id :scale}] :active? false})
                         (assoc-in [:config :vibes :library :vibe-2 :fx] [(tg/fk 0 3)])))
        pick (fn [ctx col row] (fx/sub-ctx ctx vibe-subs/vibe-pick-cell col row))]
    (is (= {:in? true :pos 1 :roles [] :others [] :blocked nil} (pick ctx 0 0)) "Shapes is edited, its HIT: the first of the pool")
    (is (= {:in? false :pos nil :roles [:bed] :others ["#9B59B6"] :blocked nil} (pick ctx 5 0))
        "Shapes' bed, and in Lines")
    (is (= {:in? false :pos nil :roles [] :others [] :blocked nil} (pick ctx 0 2)) "an empty cell")
    (is (= :crowd (:blocked (pick ctx 3 0))) "Shapes never plays a cue that reaches the audience")
    (is (nil? (:blocked (pick (handle ctx {:event/type :vibe/set-option :vibe :vibe-1 :key :allow-audience? :value true}) 3 0)))
        "unless it allows them")
    (testing "another slot, another vibe"
      (let [bed (handle ctx {:event/type :vibe/set-slot :slot :bed})
            lines (handle ctx {:event/type :vibe/select-for-edit :vibe :vibe-2})]
        (is (= {:in? true :pos nil :roles [] :others ["#9B59B6"] :blocked nil} (pick bed 5 0)))
        (is (= {:in? true :pos 1 :roles [] :others ["#4A90D9"] :blocked nil} (pick lines 5 0)))
        (is (= {:vibe :vibe-2 :slot :hit} (fx/sub-ctx lines vibe-subs/vibe-edit-target)))))
    (testing "the effects grid"
      (is (= {:in? false :pos nil :roles [] :others ["#9B59B6"] :blocked nil} (fx/sub-ctx ctx vibe-subs/vibe-pick-fx 0 3)))
      (is (= {:in? true :pos nil :roles [] :others [] :blocked nil}
             (fx/sub-ctx (-> ctx
                             (handle {:event/type :vibe/select-for-edit :vibe :vibe-2})
                             (handle {:event/type :vibe/set-slot :slot :fx}))
                         vibe-subs/vibe-pick-fx 0 3))))))

(deftest vibe-editor-sub-test
  (let [ctx (context (vibe-state))]
    (is (= {:vibe :vibe-1 :slot :hit} (fx/sub-ctx ctx vibe-subs/vibe-edit-target)) "nothing selected: the first vibe, HIT")
    (is (= (assoc (get-in (vibe-state) [:config :vibes :library :vibe-1]) :slot :hit)
           (fx/sub-ctx ctx vibe-subs/vibe-editor)))
    (is (= [[:vibe-1 true] [:vibe-2 false]] (mapv (juxt :id :selected?) (fx/sub-ctx ctx vibe-subs/vibe-list))))
    (let [ctx' (handle ctx {:event/type :vibe/select-for-edit :vibe :vibe-2})]
      (is (= "Lines" (:name (fx/sub-ctx ctx' vibe-subs/vibe-editor))))
      (is (= [[:vibe-1 false] [:vibe-2 true]] (mapv (juxt :id :selected?) (fx/sub-ctx ctx' vibe-subs/vibe-list)))))
    (is (= :vibe-1 (:vibe (fx/sub-ctx (fx/swap-context ctx assoc-in [:ui :vibes :selected] :gone) vibe-subs/vibe-edit-target)))
        "a vibe that went: the first")
    (is (nil? (fx/sub-ctx (fx/swap-context ctx assoc-in [:config :vibes] library/empty-library) vibe-subs/vibe-editor)))))

(deftest vibe-checklist-test
  (let [done (fn [state] (mapv (juxt :step :done?) (fx/sub-ctx (context state) vibe-subs/vibe-checklist)))]
    (is (= [[:cues false] [:vibes false] [:hit false] [:controls false]] (done (domains/build-initial-state))))
    (is (= [[:cues true] [:vibes true] [:hit true] [:controls false]] (done (vibe-state)))
        "the starter show, with HIT's key only")
    (is (= "Learn the five controls on Perform (1 of 5)" (:text (peek (fx/sub-ctx (context (vibe-state)) vibe-subs/vibe-checklist)))))
    (is (= [[:cues true] [:vibes true] [:hit true] [:controls true]] (done (vibe-starter/learned-all (vibe-state)))))
    (is (= [:hit false] (nth (done (assoc-in (vibe-state) [:config :vibes :library :vibe-2 :hit :cells] [])) 2))
        "a vibe with no HIT cue to play")
    (is (= [:hit false] (nth (done (assoc-in (vibe-state) [:config :vibes :library :vibe-2 :hit :cells] [(tg/ck 0 3)])) 2))
        "nor with an empty cell")
    (testing "Make cues counts a cue no vibe names, and only the cue grid's"
      (let [s (tg/set-cues (vibe-state) {[3 3] {:items [{:type :preset :preset-id :circle}]}})
            ctx (context s)
            steps (fx/sub-ctx ctx vibe-subs/vibe-checklist)]
        (is (= (library/checklist s) steps))
        (is (= [[:cues true] [:vibes true] [:hit false] [:controls false]] (mapv (juxt :step :done?) steps))
            "D4 is in no vibe, and every HIT cell is empty")
        (is (= [:cues false] ((juxt :step :done?)
                              (first (fx/sub-ctx (fx/swap-context ctx grid-layout/delete :cues [3 3])
                                                 vibe-subs/vibe-checklist))))
            "gone: no cue on the grid")
        (is (identical? steps (fx/sub-ctx (fx/swap-context ctx assoc-in [:chains :effect-chains (tg/fid 0 3)]
                                                           (assoc (reactions/reaction-cell :punch-size nil) :active? true))
                                          vibe-subs/vibe-checklist))
            "an effect cell is none of its business")))))

(deftest vibe-lint-sub-test
  (let [ctx (context (vibe-state))
        lint (fx/sub-ctx ctx vibe-subs/vibe-lint)]
    (is (= [] lint) "the starter show, one control learned: nothing to fix")
    (let [one-cue (context (assoc-in (vibe-state) [:config :vibes :library :vibe-2 :hit :cells] [(tg/ck 5 0)]))
          rows (fx/sub-ctx one-cue vibe-subs/vibe-lint)]
      (is (= [{:level :warn :vibe :vibe-2 :text "Lines: one cue in HIT repeats on every press"}] rows))
      (is (identical? rows (fx/sub-ctx (-> one-cue (press :hit 1000) (status-write)) vibe-subs/vibe-lint))
          "a press and the show clock's status leave it alone"))
    (is (= [{:level :error :vibe :vibe-2 :text "Lines: HIT does nothing (no cues, no tap reactions)"}]
           (filterv #(= :error (:level %))
                    (fx/sub-ctx (-> ctx
                                    (handle {:event/type :grid/clear-cell :col 5 :row 0})
                                    (handle {:event/type :grid/clear-cell :col 7 :row 0}))
                                vibe-subs/vibe-lint)))
        "a cleared cell leaves its pools (vibes.refs): both of Lines' HIT cues cleared, it has nothing to play")
    (is (= [{:level :info :vibe :vibe-2 :text "Lines: HIT moves effects only (Punch size)"}]
           (filterv #(= :vibe-2 (:vibe %))
                    (fx/sub-ctx (-> ctx
                                    (fx/swap-context assoc-in [:config :vibes :library :vibe-2 :hit :cells] [])
                                    (fx/swap-context reactions/add-to-vibe :vibe-2 :punch-size))
                                vibe-subs/vibe-lint)))
        "the lint reads the effect cells too")))

(deftest vibe-edited-reactions-sub-test
  (let [ctx (context (-> (vibe-state)
                         (reactions/add-to-vibe :vibe-1 :punch-size)
                         (reactions/add-to-vibe :vibe-2 :flip)
                         (tg/with-fx [7 3] (assoc (reactions/reaction-cell :swell nil) :active? true))))
        playing (-> ctx (press :hit 1000) (release :hit 1050))
        moves (fx/sub-ctx playing vibe-subs/vibe-edited-reactions)]
    (is (= {:hit [{:grid :effects :cell [0 3] :name "Punch size"}]} (tg/fx-slots (in-state playing) moves))
        "the vibe edited (the first): its own cells, not one switched on on the Effects tab")
    (is (true? (:active? (tg/fx-at (in-state playing) [0 3]))) "Shapes plays, its Punch on")
    (is (= {:accent [{:grid :effects :cell [1 3] :name "Flip"}]}
           (tg/fx-slots (in-state playing) (fx/sub-ctx (handle playing {:event/type :vibe/select-for-edit :vibe :vibe-2}) vibe-subs/vibe-edited-reactions)))
        "it follows the selection")
    (is (identical? moves (fx/sub-ctx (-> playing (press :hit 2000) (status-write)) vibe-subs/vibe-edited-reactions))
        "a press and the show clock's status leave it alone")
    (testing "the vibe edited changes and the vibe that plays doesn't"
      (let [lines (handle playing {:event/type :vibe/select-for-edit :vibe :vibe-2})]
        (is (= :vibe-1 (fx/sub-ctx lines vibe-subs/vibe-current-id)) "Shapes still plays")
        (is (= {:hit ["Punch size"] :flash ["Swell"]}
               (into {} (for [role [:hit :flash]] [role (:reactions (fx/sub-ctx lines vibe-subs/vibe-pad role))])))
            "its pads name its reactions, and the cell switched on on the Effects tab")
        (is (= (reactions/reactions (in-state lines) :vibe-2 :own? true) (fx/sub-ctx lines vibe-subs/vibe-edited-reactions)))))
    (testing "the vibe that plays changes, which switches both vibes' cells, and the vibe edited doesn't: the same reactions"
      (let [lines-play (handle playing {:event/type :vibe/select :vibe :vibe-2 :time 3000})]
        (is (= :vibe-2 (fx/sub-ctx lines-play vibe-subs/vibe-current-id)))
        (is (= [false true] [(:active? (tg/fx-at (in-state lines-play) [0 3]))
                             (:active? (tg/fx-at (in-state lines-play) [1 3]))])
            "Shapes' Punch off, Lines' Flip on")
        (is (= :vibe-1 (fx/sub-ctx lines-play vibe-subs/vibe-edited-id)))
        (is (identical? moves (fx/sub-ctx lines-play vibe-subs/vibe-edited-reactions)))))))

(deftest vibe-wizard-sub-test
  (let [ctx (context (vibe-state))
        wizard {:queue [:accent :flash :vibe :blackout] :done [:hit] :refused :hit}]
    (is (nil? (fx/sub-ctx ctx vibe-subs/vibe-wizard)))
    (let [ctx' (fx/swap-context ctx assoc-in [:ui :input-learn :active]
                                {:learn-id #uuid "00000000-0000-0000-0000-0000000024c2" :owner :learn-all :capture :press
                                 :target-action {:type :vibe :role :accent} :wizard wizard})]
      (is (= {:role :accent :step 2 :of 5 :refused :hit} (fx/sub-ctx ctx' vibe-subs/vibe-wizard)))
      (is (= {:learning {:role :accent} :wizard {:role :accent :step 2 :of 5 :refused :hit}}
             (select-keys (fx/sub-ctx ctx' vibe-subs/vibe-header) [:learning :wizard]))
          "Perform's header asks for ACCENT's key, and says the step")
      (is (true? (:learning? (fx/sub-ctx ctx' vibe-subs/vibe-pad :accent))))
      (is (nil? (fx/sub-ctx (fx/swap-context ctx' assoc-in [:ui :input-learn :active :owner] :binding) vibe-subs/vibe-wizard))
          "ACCENT's own learn, not Learn all's: no wizard shows")
      (is (nil? (fx/sub-ctx (fx/swap-context ctx' assoc-in [:ui :input-learn :active] nil) vibe-subs/vibe-wizard))
          "nothing learning: no wizard shows"))))

(deftest fader-subs-test
  (let [ctx (context (-> (vibe-state)
                         (starter/apply-starter-effects)
                         (assoc-in [:config :input :macro-map] {[:midi 0 7] :slider-1})))]
    (testing "the meters: the Master wires Intensity, nothing Morph yet; what each learned, and what its menu adds"
      (is (= {:slot :slider-1 :label "Intensity" :wired? true :bindings [[:midi 0 7]] :learning? false
              :master (tg/fk 0 3) :free? true :vibe :vibe-1 :vibe-name "Shapes"}
             (fx/sub-ctx ctx vibe-subs/vibe-meter :slider-1)))
      (is (= {:slot :slider-2 :label "Morph" :wired? false :bindings [] :learning? false
              :master (tg/fk 0 3) :free? true :vibe :vibe-1 :vibe-name "Shapes"}
             (fx/sub-ctx ctx vibe-subs/vibe-meter :slider-2)))
      (let [morphed (handle ctx {:event/type :vibe/add-morph :vibe :vibe-1 :kind :size})]
        (is (true? (:wired? (fx/sub-ctx morphed vibe-subs/vibe-meter :slider-2))) "Shapes plays, and its FX set wires it")
        (is (false? (:wired? (fx/sub-ctx (handle morphed {:event/type :vibe/select :vibe :vibe-2 :time 1000}) vibe-subs/vibe-meter :slider-2)))
            "Lines doesn't")
        (is (= (fx/sub-ctx morphed vibe-subs/vibe-meter :slider-2) (fx/sub-ctx (press morphed :hit 2000) vibe-subs/vibe-meter :slider-2))
            "a press changes nothing a meter shows")))
    (testing "learning a fader: its meter waits, the other doesn't, and Perform's header asks for the fader"
      (let [learning (fx/swap-context ctx waiting-to-learn {:type :macro :slot :slider-2})]
        (is (true? (:learning? (fx/sub-ctx learning vibe-subs/vibe-meter :slider-2))))
        (is (false? (:learning? (fx/sub-ctx learning vibe-subs/vibe-meter :slider-1))))
        (is (false? (:learning? (fx/sub-ctx learning vibe-subs/vibe-pad :hit))) "a pad doesn't wait")
        (is (= {:slot :slider-2} (:learning (fx/sub-ctx learning vibe-subs/vibe-header))))))
    (testing "Add Morph goes to the vibe that plays, not the one the Vibes tab edits"
      (is (= [:vibe-1 "Shapes"] ((juxt :vibe :vibe-name) (fx/sub-ctx (handle ctx {:event/type :vibe/select-for-edit :vibe :vibe-2})
                                                                    vibe-subs/vibe-meter :slider-2))))
      (is (= [:vibe-2 "Lines"] ((juxt :vibe :vibe-name) (fx/sub-ctx (handle ctx {:event/type :vibe/select :vibe :vibe-2 :time 1000})
                                                                   vibe-subs/vibe-meter :slider-2)))))
    (testing "no Master: Add master intensity may add one"
      (is (nil? (:master (fx/sub-ctx (fx/swap-context ctx tg/without-fx [0 3]) vibe-subs/vibe-meter :slider-1)))))))

(deftest vibe-perform-status-sub-test
  (let [ctx (context (vibe-state))
        all (fn [c] (:all-learned? (fx/sub-ctx c vibe-subs/vibe-perform-status)))
        learned (fx/swap-context ctx update :config assoc-in [:input :macro-map] {[:midi 0 7] :slider-1 [:midi 0 8] :slider-2})
        every-role (reduce (fn [c [n role]] (fx/swap-context c assoc-in [:config :input :trigger-map {:source :midi :channel 0 :note n}]
                                                             {:type :vibe :role role}))
                           learned
                           (map vector (range 36 41) roles))]
    (is (false? (all ctx)) "HIT only: the hint shows")
    (is (false? (all learned)) "the faders too, but four roles have none")
    (is (true? (all every-role)) "five roles and two faders")
    (is (false? (all (fx/swap-context every-role update-in [:config :input :macro-map] dissoc [:midi 0 8]))) "Morph has none")
    (testing "the controllers connected, sorted, and whether anything is learned from MIDI"
      (is (= {:devices [] :midi-bound? true} (dissoc (fx/sub-ctx ctx vibe-subs/vibe-perform-status) :all-learned?)) "HIT's note")
      (let [keyboard (fx/swap-context ctx assoc-in [:config :input :trigger-map] {{:source :keyboard :id :h} {:type :vibe :role :hit}})]
        (is (false? (:midi-bound? (fx/sub-ctx keyboard vibe-subs/vibe-perform-status))) "a key only")
        (is (true? (:midi-bound? (fx/sub-ctx (fx/swap-context keyboard assoc-in [:config :input :macro-map] {[:midi 0 7] :slider-1})
                                             vibe-subs/vibe-perform-status)))
            "a fader's CC")
        (is (false? (:midi-bound? (fx/sub-ctx (fx/swap-context keyboard assoc-in [:config :input :macro-map] {[:osc "/f/1"] :slider-1})
                                              vibe-subs/vibe-perform-status)))
            "an OSC fader"))
      (is (= ["A" "B"] (:devices (fx/sub-ctx (fx/swap-context ctx assoc-in [:backend :input :midi :connected-devices] #{"B" "A"})
                                             vibe-subs/vibe-perform-status)))))
    (is (= [{} {:midi-bound? 1}]
           (runs-per-edit {#'vibe-subs/midi-bound? :midi-bound?} (vibe-state) #(fx/sub-ctx % vibe-subs/vibe-perform-status)
                          [#(update-in % [:backend :timecode :at-ms] (fnil inc 0))
                           #(assoc-in % [:config :input :macro-map] {[:midi 0 7] :slider-1})]))
        "a status write walks neither map; a learned fader does, once")))

(deftest pad-names-its-reactions-sub-test
  (let [ctx (context (-> (vibe-state)
                         (reactions/add-to-vibe :vibe-1 :punch-size)
                         (reactions/add-to-vibe :vibe-1 :fade-in)
                         (reactions/add-to-vibe :vibe-2 :flip)))]
    (is (= ["Punch size"] (:reactions (fx/sub-ctx ctx vibe-subs/vibe-pad :hit))) "the current vibe's, by role")
    (is (= ["Fade in"] (:reactions (fx/sub-ctx ctx vibe-subs/vibe-pad :vibe))))
    (is (= [] (:reactions (fx/sub-ctx ctx vibe-subs/vibe-pad :accent))) "vibe-2's Flip isn't vibe-1's")
    (is (= ["Flip"] (:reactions (fx/sub-ctx (handle ctx {:event/type :vibe/select :vibe :vibe-2 :time 1000})
                                            vibe-subs/vibe-pad :accent))))
    (testing "effects only: nothing to play, but reactions"
      (let [no-hits (fx/swap-context ctx assoc-in [:config :vibes :library :vibe-1 :hit :cells] [])]
        (is (false? (:effects-only? (fx/sub-ctx ctx vibe-subs/vibe-pad :hit))))
        (is (true? (:effects-only? (fx/sub-ctx no-hits vibe-subs/vibe-pad :hit))))
        (is (false? (:effects-only? (fx/sub-ctx (fx/swap-context no-hits assoc-in [:config :vibes :library :vibe-1 :accent :cells] [])
                                                vibe-subs/vibe-pad :accent)))
            "nothing to play and no reactions: not effects only")
        (testing "and its press lights the pad while held, though the engine holds nothing"
          (let [pressed (press no-hits :hit 1000)]
            (is (nil? (in-state pressed :vibe-runtime :held :hit)))
            (is (true? (:held? (fx/sub-ctx pressed vibe-subs/vibe-pad :hit))))
            (is (false? (:held? (fx/sub-ctx (release pressed :hit 1100) vibe-subs/vibe-pad :hit))))))))))

(deftest vibe-output-banner-sub-test
  (let [streaming (fn [ctx running? status]
                    (fx/swap-context ctx #(-> % (assoc-in [:backend :streaming :running?] running?)
                                              (assoc-in [:backend :streaming :status] status))))
        banner #(fx/sub-ctx % vibe-subs/vibe-output-banner)
        ctx (context (vibe-state))]
    (is (nil? (banner ctx)) "nothing played yet: the status line says it, no banner")
    (let [played (press ctx :hit 1000)]
      (is (= "NO OUTPUT: press Stream" (banner played)) "a press into nothing: the banner says why it shows nothing")
      (is (some? (get-in (fx/sub-val played identity) [:playback :active-cues (in-state played :vibe-runtime :voices :hit :cell)]))
          "the press still plays")
      (is (= "NO OUTPUT: no projectors enabled" (banner (streaming played true {:engines 0 :wanted 0 :pending? false :projectors {}})))
          "as the toolbar says (connection-status :idle)")
      (is (nil? (banner (streaming played true nil))) "starting")
      (is (nil? (banner (streaming played true {:engines 1 :wanted 1 :pending? false :projectors {:a {:state :streaming}}}))))
      (testing "an effects-only press, or a vibe chosen on the strip, has played too"
        (is (some? (banner (fx/swap-context ctx assoc-in [:playback :pulses :accent] {:id 1 :held? false}))))
        (is (some? (banner (fx/swap-context ctx assoc-in [:vibe-runtime :current] :vibe-2))))))))

(deftest vibe-show-lock-sub-test
  (let [ctx (context (vibe-state))]
    (is (= {:locked? false :notice nil} (fx/sub-ctx ctx vibe-subs/vibe-show-lock)))
    (is (= {:locked? true :notice "Move Cell refused"}
           (fx/sub-ctx (fx/swap-context ctx #(-> % (assoc-in [:ui :show-lock?] true)
                                                 (assoc-in [:ui :show-lock-notice] {:text "Move Cell refused" :event :grid/move-cell})))
                       vibe-subs/vibe-show-lock)))))

(deftest vibe-audience-subs-test
  (let [crowd {:items [{:type :preset :preset-id :circle}] :target :crowd}
        s (-> (vibe-state)
              (tg/with-cue [0 1] crowd)
              (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 0 0) (tg/ck 0 1)]))
        allowing (assoc-in s [:config :vibes :library :vibe-1 :allow-audience?] true)
        marks #(into {} (for [r roles] [r (fx/sub-ctx (context %) vibe-subs/vibe-pad-audience? r)]))]
    (is (false? (fx/sub-ctx (context s) vibe-subs/vibe-audience?)))
    (is (= {:hit false :accent false :flash false :vibe false :blackout false} (marks s))
        "an audience cell in a pool that never plays it marks nothing")
    (is (true? (fx/sub-ctx (context allowing) vibe-subs/vibe-audience?)) "the header's badge")
    (is (= {:hit true :accent false :flash false :vibe false :blackout false} (marks allowing))
        "the pad that may start it")
    (is (true? (:flash (marks (assoc-in allowing [:config :vibes :library :vibe-1 :flash :cue] (tg/ck 0 1)))))
        "FLASH's cue")
    (testing "the vibe that plays: another one's rule isn't this one's"
      (is (false? (fx/sub-ctx (context (assoc-in allowing [:vibe-runtime :current] :vibe-2)) vibe-subs/vibe-audience?))))))

(def ^:private balcony-lane [:auto.laser/main :balcony])

(def ^:private balcony-cue
  {:items [{:type :preset :preset-id :circle}]
   :target-steps {:rows balcony-lane :steps [[:auto.laser/main] [:balcony]] :rate 2.0 :offset 0.0
                  :step-on :clock :clock :cue :restart-on :own}})

(defn- audience-state
  []
  (-> (vibe-state)
      (assoc-in [:rig :order] [:main :aud])
      (assoc :projectors {:main {:enabled? true}
                          :aud {:enabled? false :exclude-from-all? true :tags #{:crowd-scanning} :zone-groups [:balcony]}})
      (assoc-in [:zone-groups :balcony] {:name "Balcony"})
      (tg/with-cue [0 0] balcony-cue)
      (tg/with-fx [2 1]
                {:active? false :items [{:id :rr :effect-id :reroute :enabled? true :params {:table {:auto.laser/main :balcony}}}]})
      (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 1 0)])
      (reactions/add-to-vibe :vibe-1 :energy-size)))

(defn- allowing [s] (assoc-in s [:config :vibes :library :vibe-1 :allow-audience?] true))

(defn- naming
  [s role cells]
  (if (= :flash role)
    (assoc-in s [:config :vibes :library :vibe-1 :flash :cue] (some-> (first cells) tg/k))
    (assoc-in s [:config :vibes :library :vibe-1 role :cells] (mapv tg/k cells))))

(def ^:private pad-cue-status @#'vibe-subs/vibe-pad-cue-status)

(defn- pad-quiet?
  [ctx role]
  (:quiet? (fx/sub-ctx ctx pad-cue-status role)))

(def ^:private cue-slot {:hit :hit :accent :accent :flash :flash-cue})

(defn- expected-pads
  [s]
  (let [id (library/current-id s)
        vibe (library/vibe s id)
        by-role (reactions/reactions s id)]
    (into {} (for [role roles
                   :let [slot (cue-slot role)
                         playable (library/playable-cells s vibe (library/slot-cells vibe slot))
                         quiet? (and (some? slot) (empty? playable))
                         names (mapv :name (get by-role role))]]
               [role {:quiet? quiet?
                      :mark? (boolean (and slot (:allow-audience? vibe) (some #(library/audience-cell? s %) playable)))
                      :reactions names
                      :effects-only? (boolean (and quiet? (seq names)))}]))))

(defn- shown-pads
  [ctx]
  (into {} (for [role roles
                 :let [pad (fx/sub-ctx ctx vibe-subs/vibe-pad role)]]
             [role {:quiet? (pad-quiet? ctx role)
                    :mark? (fx/sub-ctx ctx vibe-subs/vibe-pad-audience? role)
                    :reactions (:reactions pad)
                    :effects-only? (:effects-only? pad)}])))

(defn- edited-groups
  [s]
  (when-not (:allow-audience? (library/vibe s (library/edited-id s)))
    (library/audience-groups s)))

(defn- expected-blocked
  [s cell]
  (#{:crowd} (library/unplayable s (tg/k cell) (get-in s (tg/cue-path s cell)) (edited-groups s))))

(defn- expected-fx-blocked
  [s cell]
  (when-let [groups (edited-groups s)]
    (when (library/audience-fx? s (tg/fx-key-at s cell) groups) :crowd)))

(defn- agree
  [s ctx msg]
  (is (= (expected-pads s) (shown-pads ctx)) msg)
  (is (= (expected-blocked s [0 0]) (:blocked (fx/sub-ctx ctx vibe-subs/vibe-pick-cell 0 0))) msg)
  (is (= (expected-fx-blocked s [2 1]) (:blocked (fx/sub-ctx ctx vibe-subs/vibe-pick-fx 2 1))) msg))

(defn- display
  [ctx role]
  [(fx/sub-ctx ctx vibe-subs/vibe-pad-audience? role)
   (pad-quiet? ctx role)
   (:effects-only? (fx/sub-ctx ctx vibe-subs/vibe-pad role))
   (:blocked (fx/sub-ctx ctx vibe-subs/vibe-pick-cell 0 0))])

(defn- successors
  [s edits]
  (reductions (fn [[s ctx] f] [(f s) (fx/swap-context ctx f)]) [s (context s)] edits))

(deftest audience-indicators-match-full-state-for-each-role-test
  (let [rows [["its steps' custom group reaches the scanner" false identity [[0 0]] [] [false true true :crowd]]
              ["the vibe allows the audience" true identity [[0 0]] [[0 0]] [true false false nil]]
              ["no step lights the balcony" true #(tg/update-cue-in % [0 0] [:target-steps] assoc :rows [:auto.laser/main] :steps [[:auto.laser/main] []])
               [[0 0]] [[0 0]] [false false false nil]]
              ["a cue that reaches no crowd after it" false identity [[0 0] [1 0]] [[1 0]] [false false false :crowd]]]]
    (doseq [role [:hit :accent :flash]
            [label allow? edit cells playable shown] rows
            :when (or (not= :flash role) (= 1 (count cells)))
            :let [s (cond-> (edit (naming (audience-state) role cells)) allow? allowing)
                  ctx (context s)
                  msg (str (name role) ": " label)]]
      (is (= (mapv tg/k playable) (library/playable-cells s (library/vibe s :vibe-1) (mapv tg/k cells))) msg)
      (is (= shown (display ctx role)) msg)
      (agree s ctx msg))
    (testing "an empty cell, or FLASH without a cue: quiet and unmarked, effects only with a reaction; no mark on an empty cell"
      (doseq [[role cells] [[:hit [[0 2]]] [:accent [[0 2]]] [:flash [[0 2]]] [:flash []]]
              allow? [false true]
              :let [s (cond-> (naming (audience-state) role cells) allow? allowing)
                    ctx (context s)
                    msg (str (name role) " " cells (when allow? ", allowed"))]]
        (is (= {:quiet? true :mark? false :reactions ["Energy size"] :effects-only? true} (get (shown-pads ctx) role)) msg)
        (is (nil? (:blocked (fx/sub-ctx ctx vibe-subs/vibe-pick-cell 0 2))) msg)
        (agree s ctx msg)))
    (testing "quiet without a reaction: not effects only"
      (let [s (-> (audience-state) (naming :hit [[0 0]]) (assoc-in [:config :vibes :library :vibe-1 :fx] []))
            ctx (context s)]
        (is (= [false true false :crowd] (display ctx :hit)))
        (agree s ctx "no reaction")))
    (testing "the cue still blocked: the reaction out of the FX set, then its cell switched on on the effects grid"
      (let [s (naming (audience-state) :hit [[0 0]])
            cell (first (get-in s [:config :vibes :library :vibe-1 :fx]))
            [_ [out out-ctx] [on on-ctx]] (successors s [#(assoc-in % [:config :vibes :library :vibe-1 :fx] [])
                                                         #(tg/assoc-fx-in % cell [:active?] true)])]
        (is (= [false true false :crowd] (display out-ctx :hit)) "no reaction names it: not effects only")
        (is (= [false true true :crowd] (display on-ctx :hit)) "on, it reacts to every press: effects only, still no mark")
        (is (= ["Energy size"] (:reactions (fx/sub-ctx on-ctx vibe-subs/vibe-pad :hit))))
        (agree out out-ctx "out of the FX set")
        (agree on on-ctx "on on the effects grid")))
    (testing "VIBE and BLACKOUT never mark, nor does FLASH for effects alone that can reach the crowd"
      (doseq [flash-cue [[6 0] nil]
              :let [s (-> (audience-state)
                          (allowing)
                          (naming :hit [[0 0]])
                          (assoc-in [:config :vibes :library :vibe-1 :flash] {:cue (some-> flash-cue tg/k) :fx [(tg/fk 2 1)] :solo? true}))
                    ctx (context s)
                    msg (str "FLASH's cue " flash-cue)]]
        (is (= {:hit true :accent false :flash false :vibe false :blackout false} (update-vals (shown-pads ctx) :mark?)) msg)
        (agree s ctx msg)))
    (testing "the effect cell holding a Reroute to the balcony, off: the FX picker's own mark"
      (is (= :crowd (:blocked (fx/sub-ctx (context (audience-state)) vibe-subs/vibe-pick-fx 2 1))))
      (is (nil? (:blocked (fx/sub-ctx (context (allowing (audience-state))) vibe-subs/vibe-pick-fx 2 1)))))))

(deftest audience-indicators-follow-routing-edits-test
  (let [hit (naming (audience-state) :hit [[0 0]])
        each (fn [f steps] (mapv (fn [[_ ctx]] (f ctx)) steps))
        check (fn [label s edits {:keys [mark quiet blocked fx-blocked]}]
                (let [on (successors (allowing s) edits)
                      off (successors s edits)]
                  (is (= mark (each #(fx/sub-ctx % vibe-subs/vibe-pad-audience? :hit) on)) (str label ": HIT's mark, allowed"))
                  (is (= quiet (each #(pad-quiet? % :hit) off)) (str label ": HIT quiet, not allowed"))
                  (is (= blocked (each #(:blocked (fx/sub-ctx % vibe-subs/vibe-pick-cell 0 0)) off)) (str label ": the picker"))
                  (when fx-blocked
                    (is (= fx-blocked (each #(:blocked (fx/sub-ctx % vibe-subs/vibe-pick-fx 2 1)) off)) (str label ": the FX picker")))
                  (doseq [[s ctx] (concat on off)]
                    (agree s ctx label))))]
    (testing "the scanner's membership of the group: none, added, removed"
      (check "membership"
             (assoc-in hit [:projectors :aud :zone-groups] [])
             [#(assoc-in % [:projectors :aud :zone-groups] [:balcony]) #(assoc-in % [:projectors :aud :zone-groups] [])]
             {:mark [false true false] :quiet [false true false] :blocked [nil :crowd nil] :fx-blocked [nil :crowd nil]}))
    (testing "a group the show doesn't define still reaches its members, so steps onto it reach the audience"
      (check "definition"
             (update hit :zone-groups dissoc :balcony)
             [#(assoc-in % [:zone-groups :balcony] {:name "Balcony"}) #(update % :zone-groups dissoc :balcony)]
             {:mark [true true true] :quiet [true true true] :blocked [:crowd :crowd :crowd] :fx-blocked [:crowd :crowd :crowd]}))
    (testing "the membership on a virtual output of the scanner; that output gone; then tagged itself, on an untagged parent"
      (check "virtual"
             (-> hit
                 (assoc-in [:projectors :aud :zone-groups] [])
                 (assoc :virtual-projectors {:v1 {:name "Aud B" :parent-projector-id :aud :zone-groups [:balcony]}}))
             [#(update % :virtual-projectors dissoc :v1)
              #(-> %
                   (update-in [:projectors :aud] dissoc :tags)
                   (assoc :virtual-projectors {:v1 {:name "Aud B" :parent-projector-id :aud :zone-groups [:balcony]
                                                    :tags #{:crowd-scanning}}}))]
             {:mark [true false true] :quiet [true false true] :blocked [:crowd nil :crowd] :fx-blocked [:crowd nil :crowd]}))
    (testing "a scanner on and in All, moved from the left end to the right: a cue on Left"
      (check "order"
             (-> hit
                 (assoc :projectors {:aud {:enabled? true :tags #{:crowd-scanning}} :main {:enabled? true}})
                 (assoc-in [:rig :order] [:aud :main])
                 (tg/with-cue [0 0] {:target :auto/left :items [{:type :preset :preset-id :circle}]}))
             [#(assoc-in % [:rig :order] [:main :aud])]
             {:mark [true false] :quiet [true false] :blocked [:crowd nil]}))
    (let [inheriting (-> hit
                         (tg/with-cue [0 0] {:items [{:type :preset :preset-id :circle}]})
                         (assoc-in [:grid :column-targets 0] :auto.laser/main))]
      (testing "an inheriting cue on its column's default, then the show's"
        (check "defaults"
               inheriting
               [#(assoc-in % [:grid :column-targets 0] :balcony)
                #(-> %
                     (update-in [:grid :column-targets] dissoc 0)
                     (assoc-in [:config :default-target] :balcony))
                #(assoc-in % [:grid :column-targets 0] :auto.laser/main)]
               {:mark [false true true false] :quiet [false true true false]
                :blocked [nil :crowd :crowd nil]}))
      (testing "the show clock's status and a cue no slot of Shapes names change nothing"
        (let [s (allowing (assoc-in inheriting [:grid :column-targets 0] :balcony))
              ctx (context s)
              routing (fx/sub-ctx ctx vibe-subs/vibe-audience-routing)
              groups (fx/sub-ctx ctx vibe-subs/vibe-audience-groups)
              pad (fx/sub-ctx ctx vibe-subs/vibe-pad :hit)
              shown (shown-pads ctx)
              pick (fx/sub-ctx ctx vibe-subs/vibe-pick-cell 0 0)]
          (is (true? (get-in shown [:hit :mark?])))
          (doseq [[label f] [["the show clock's status" #(assoc-in % [:backend :timecode] {:state :running :fps 25 :text "00:00:01:00"})]
                             ["a cue no slot names, now on :crowd" #(tg/assoc-cue-in % [5 0] [:target] :crowd)]]
                  :let [ctx' (fx/swap-context ctx f)]]
            (is (= shown (shown-pads ctx')) label)
            (is (= pick (fx/sub-ctx ctx' vibe-subs/vibe-pick-cell 0 0)) label)
            (is (identical? pad (fx/sub-ctx ctx' vibe-subs/vibe-pad :hit)) label)
            (agree (f s) ctx' label))
          (let [ctx' (status-write ctx)]
            (is (identical? routing (fx/sub-ctx ctx' vibe-subs/vibe-audience-routing)) "a status-only successor keeps the routing")
            (is (identical? groups (fx/sub-ctx ctx' vibe-subs/vibe-audience-groups)))))))))

(deftest audience-indicators-distinguish-current-from-edited-test
  (let [both (fn [cue current edited]
               (-> (audience-state)
                   (tg/with-cue [0 0] cue)
                   (allowing)
                   (naming :hit [[0 0]])
                   (assoc-in [:config :vibes :library :vibe-2 :hit :cells] [(tg/ck 0 0)])
                   (assoc-in [:vibe-runtime :current] current)
                   (assoc-in [:ui :vibes :selected] edited)))
        crowd {:target :crowd :items [{:type :preset :preset-id :circle}]}
        no-balcony (assoc balcony-cue :target-steps {:rows [:auto.laser/main :auto/left] :steps [[:auto.laser/main] [:auto/left]]
                                                     :rate 2.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own})
        hit (fn [ctx] [(fx/sub-ctx ctx vibe-subs/vibe-pad-audience? :hit) (pad-quiet? ctx :hit)
                       (:blocked (fx/sub-ctx ctx vibe-subs/vibe-pick-cell 0 0))])]
    (doseq [[label cue reaches?] [["steps onto :balcony" balcony-cue true]
                                  ["a cue on :crowd" crowd true]
                                  ["steps that never light :balcony" no-balcony false]]]
      (testing label
        (let [s (both cue :vibe-1 :vibe-2)
              ctx (context s)]
          (is (= [reaches? false (when reaches? :crowd)] (hit ctx))
              "Shapes, which allows the audience, plays; Lines, which doesn't, is edited: the pad marks it, the picker blocks it")
          (agree s ctx label))
        (let [s (both cue :vibe-2 :vibe-1)
              ctx (context s)]
          (is (= [false reaches? nil] (hit ctx)) "swapped: no mark, no block, and the HIT that plays is quiet")
          (agree s ctx label))))
    (testing "only the vibe edited changes: the picker does, the pad doesn't; only the vibe that plays: the other way round"
      (let [ctx (context (both balcony-cue :vibe-1 :vibe-2))
            pad (fx/sub-ctx ctx vibe-subs/vibe-pad :hit)
            pick (fx/sub-ctx ctx vibe-subs/vibe-pick-cell 0 0)
            edited (fx/swap-context ctx assoc-in [:ui :vibes :selected] :vibe-1)
            playing (fx/swap-context ctx assoc-in [:vibe-runtime :current] :vibe-2)]
        (is (= [true false nil] (hit edited)))
        (is (identical? pad (fx/sub-ctx edited vibe-subs/vibe-pad :hit)))
        (is (= [false true :crowd] (hit playing)))
        (is (identical? pick (fx/sub-ctx playing vibe-subs/vibe-pick-cell 0 0)))))))

(deftest vibes-tab-label-sub-test
  (let [s (vibe-state)]
    (is (= "Vibes" (fx/sub-ctx (context s) vibe-subs/vibes-tab-label)) "the starter vibes: no error, warnings and info aside")
    (is (= "Vibes ⚠ 1" (fx/sub-ctx (context (assoc-in s [:config :vibes :library :vibe-1 :hit :cells] [])) vibe-subs/vibes-tab-label))
        "HIT does nothing: one error")
    (is (= "Vibes ⚠ 2" (fx/sub-ctx (context (-> s (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [])
                                                (assoc-in [:config :vibes :library :vibe-2 :hit :cells] [])))
                                   vibe-subs/vibes-tab-label)))))

(def ^:private groove
  (-> (domains/build-initial-state)
      (assoc-in [:config :vibes] {:order [:groove] :next-id 2 :library {:groove (library/new-vibe :groove 1 "Groove")}})
      (tg/set-cues {})
      (tg/set-fxs {[7 3] (reactions/reaction-cell :punch-size "Groove")})))

(deftest vibes-badge-skips-live-cell-switches-test
  (let [lint library/lint
        [lints counted] (counted-calls #'library/lint)
        switch (fn [on?] #(tg/assoc-fx-in % [7 3] [:active?] on?))
        envelope-off (fn [k] #(tg/assoc-fx-in % [7 3] [:items 0 :params k :active?] false))
        shown (fn [ctx] {:label (fx/sub-ctx ctx vibe-subs/vibes-tab-label)
                         :rows (fx/sub-ctx ctx vibe-subs/vibe-lint)
                         :lints @lints
                         :perform (:reactions (fx/sub-ctx ctx vibe-subs/vibe-pad :hit))
                         :edited (fx/sub-ctx ctx vibe-subs/vibe-edited-reactions)})
        no-hit {:level :error :vibe :groove :text "Groove: HIT does nothing (no cues, no tap reactions)"}
        moves {:level :info :vibe :groove :text "Groove: HIT moves effects only (Punch size)"}]
    (with-redefs [library/lint counted]
      (let [walk (edit-steps groove shown [(switch true)
                                           #(assoc-in % [:config :vibes :library :groove :fx] [(tg/fk 7 3)])
                                           (switch false)
                                           (switch true)
                                           (envelope-off :x-scale)
                                           (envelope-off :y-scale)])
            [start on-grid assigned off on] (map peek walk)]
        (is (= ["Vibes ⚠ 1" "Vibes ⚠ 1" "Vibes" "Vibes" "Vibes" "Vibes" "Vibes ⚠ 1"] (mapv (comp :label peek) walk))
            "switched on in no vibe, HIT still does nothing; in the FX set, on or off, it moves Punch size, until neither envelope follows HIT")
        (is (= [1 1 2 2 2 3 4] (mapv (comp :lints peek) walk))
            "one lint for the badge and the rows; none for a switch, in no vibe or in the FX set; one for each edit of what it reads")
        (doseq [[s _ {:keys [rows]}] walk]
          (is (= (lint s) rows) "the rows the lint gives the full state"))
        (is (some #{no-hit} (:rows start)))
        (is (identical? (:rows start) (:rows on-grid)) "the switch alone: the same rows")
        (is (some #{moves} (:rows off)) "in the FX set, and off: HIT moves effects only")
        (is (not-any? #{no-hit} (:rows off)))
        (is (identical? (:rows assigned) (:rows off)))
        (is (identical? (:rows assigned) (:rows on)))
        (testing "the switch alone: Perform's HIT moves the cell that is on; the Vibes tab's reactions are Groove's own cells"
          (is (= [[] ["Punch size"]] [(:perform start) (:perform on-grid)]))
          (is (= [{} {}] [(:edited start) (:edited on-grid)]))
          (let [[s] (second walk)]
            (is (= {:hit [{:grid :effects :cell (tg/fk 7 3) :name "Punch size"}]} (reactions/reactions s :groove)))
            (is (= {} (reactions/reactions s :groove :own? true))))
          (is (identical? (:edited assigned) (:edited off)) "in the FX set: switched off, the same reactions"))
        (doseq [[s _ {:keys [perform edited]}] walk]
          (is (= (mapv :name (:hit (reactions/reactions s :groove))) perform) "Perform's, as the full state's")
          (is (= (reactions/reactions s :groove :own? true) edited) "the Vibes tab's, as the full state's"))))))

(defn- lint-rig
  []
  (assoc (vibe-starter/learned-all (vibe-state))
         :projectors (into {} (for [n (range 1 5)]
                                [(keyword (str "p" n)) {:name (str "p" n) :host (str "10.0.0." n) :zone-groups [] :tags #{}}]))))

(defn- vibes-shown
  [ctx]
  {:lint (fx/sub-ctx ctx vibe-subs/vibe-lint)
   :badge (fx/sub-ctx ctx vibe-subs/vibes-tab-label)
   :checklist (fx/sub-ctx ctx vibe-subs/vibe-checklist)
   :edited (fx/sub-ctx ctx vibe-subs/vibe-edited-reactions)})

(defn- readers-agree
  [walk]
  (doseq [[s _ {:keys [lint checklist edited]}] walk]
    (is (= (library/lint s) lint (fx/sub-ctx (context s) vibe-subs/vibe-lint)))
    (is (= (library/checklist s) checklist (fx/sub-ctx (context s) vibe-subs/vibe-checklist)))
    (is (= (reactions/reactions s (library/edited-id s) :own? true) edited))))

(defn- lint-rows
  [[_ _ {:keys [lint]}]]
  (set (map (juxt :level :text) lint)))

(deftest vibe-lint-inputs-preserve-all-row-levels-test
  (testing "the column's default turned to the crowd: the last HIT goes, an error more; allowed, it is back"
    (let [walk (edit-steps (-> (lint-rig)
                               (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 0 0)])
                               (tg/with-cue [0 0] {:items [{:type :preset :preset-id :circle}]})
                               (assoc-in [:grid :column-targets 0] :auto/right))
                           vibes-shown
                           [#(assoc-in % [:grid :column-targets 0] :crowd)
                            #(assoc-in % [:config :vibes :library :vibe-1 :allow-audience?] true)])]
      (readers-agree walk)
      (is (= ["Vibes" "Vibes ⚠ 1" "Vibes"] (mapv (comp :badge peek) walk)))
      (is (some #(re-find #"^Shapes: A1 reaches the audience through " (second %)) (lint-rows (second walk))))
      (is (= :hit (:step (nth (:checklist (peek (second walk))) 2))))
      (is (false? (:done? (nth (:checklist (peek (second walk))) 2))) "the checklist: Shapes has no HIT cue to play")))
  (testing "the order and the library, cues that can't play, a virtual projector"
    (let [walk (edit-steps (lint-rig)
                           vibes-shown
                           [#(update-in % [:config :vibes :order] conj :vibe-1)
                            #(assoc-in % [:config :vibes :order] [:vibe-1])
                            #(assoc-in % [:config :vibes :order] [:vibe-1 :vibe-2 :gone])
                            #(assoc-in % [:config :vibes :order] [:vibe-1 :vibe-2])
                            #(update-in % [:chains :cue-chains] dissoc (tg/cid 2 0))
                            #(assoc % :virtual-projectors {:v1 {:name "Aud B" :parent-projector-id :p1 :zone-groups []
                                                                :tags #{:crowd-scanning}}})
                            #(-> % (update-in [:virtual-projectors :v1] dissoc :tags) (assoc-in [:projectors :p1 :tags] #{:crowd-scanning}))
                            #(-> % (update :virtual-projectors dissoc :v1) (update-in [:projectors :p1] dissoc :tags))
                            #(assoc-in % [:config :vibes :library :vibe-2 :name] "Shapes")])
          rows (mapv lint-rows walk)
          has? (fn [i row] (contains? (rows i) row))]
      (readers-agree walk)
      (doseq [i [1 2 3]]
        (is (has? i [:error "Order and library disagree"]) "a repeat, a vibe left out, an id with no vibe"))
      (is (not (has? 4 [:error "Order and library disagree"])))
      (is (has? 5 [:error "Shapes: A3 can't be played (empty)"]))
      (doseq [i [6 7]]
        (is (some #(re-find #"reaches the audience through All" (second %)) (rows i)) "the virtual projector, then its projector"))
      (is (not-any? #(re-find #"reaches the audience" (second %)) (rows 8)))
      (is (has? 9 [:warn "Two vibes are called Shapes"])))))

(deftest vibe-audience-groups-follow-the-order-test
  (let [s (-> base-state
              (starter/apply-starter-vibes)
              (tg/set-cues {[0 0] {:items [{:type :preset :preset-id :circle}]
                                  :target :auto/left}
                           [1 0] {:items [{:type :preset :preset-id :square}]
                                                      :target :auto/right}})
              (assoc :projectors {:aud {:name "Aud" :host "10.0.0.1" :zone-groups [] :tags #{:crowd-scanning}}
                                  :main {:name "Main" :host "10.0.0.2" :zone-groups []}}))
        ctx (context s)
        blocked (fn [ctx] [(fx/sub-ctx ctx vibe-subs/vibe-cell-blocked 0 0) (fx/sub-ctx ctx vibe-subs/vibe-cell-blocked 1 0)])]
    (is (= [:crowd nil] (blocked ctx)) "the scanner is the left laser: the cue on Left reaches the audience")
    (is (= [nil :crowd] (blocked (fx/swap-context ctx assoc-in [:rig :order] [:main :aud])))
        "moved to the right end, the mark moves to the cue on Right")))

(deftest vibe-meters-read-the-cues-of-the-vibe-that-plays-test
  (let [fader {:type :macro :active? true :slot :slider-2 :min 0.0 :max 1.0 :default 0.5}
        s (-> (vibe-starter/state)
              (starter/apply-starter-effects))]
    (testing "the same as faders/slot-wired? on the whole show"
      (doseq [v [s
                 (tg/assoc-cue-in s [1 0] [:effects] [{:effect-id :scale :enabled? true :params {:x-scale fader}}])
                 (tg/assoc-cue-in s [7 0] [:effects] [{:effect-id :scale :enabled? true :params {:x-scale fader}}])
                 (tg/assoc-cue-in s [6 0] [:items 0 :effects] [{:effect-id :scale :enabled? true :params {:x-scale fader}}])
                 (tg/with-fx s [2 1] {:active? false :items [{:effect-id :scale :enabled? true :params {:x-scale fader}}]})
                 (tg/with-fx s [2 1] {:active? true :items [{:effect-id :scale :enabled? true :params {:x-scale fader}}]})
                 (tg/without-fx s [0 3])
                 (assoc-in s [:vibe-runtime :current] :vibe-2)
                 (domains/build-initial-state)]
              slot faders/slots]
        (is (= (faders/slot-wired? v (library/current-id v) slot) (:wired? (fx/sub-ctx (context v) vibe-subs/vibe-meter slot)))
            (str slot))))
    (testing "a cue no slot of the vibe that plays names runs neither meter; one of its HIT cues does"
      (is (= [{} {} {:vibe-meter 2}]
             (runs-per-edit {#'vibe-subs/vibe-meter :vibe-meter}
                            s
                            (fn [ctx] (doseq [slot faders/slots] (fx/sub-ctx ctx vibe-subs/vibe-meter slot)))
                            [#(tg/assoc-cue-in % [7 0] [:items 0 :params :length] 0.9)
                             #(tg/assoc-cue-in % [7 0] [:name] "Lines end")
                             #(tg/assoc-cue-in % [1 0] [:items 0 :params :size] 0.6)]))
          "Lines' cue [7 0], twice; then Shapes' [1 0]"))))

(deftest vibe-pick-fx-blocks-audience-cells-test
  (let [s (-> (vibe-starter/state)
              (assoc :projectors {:p1 {:name "P1" :host "10.0.0.1" :zone-groups [] :enabled? true}
                                  :p5 {:name "P5" :host "10.0.0.5" :zone-groups [] :tags #{:crowd-scanning} :enabled? true}})
              (tg/with-fx [2 1] {:active? false :items [{:id :r1 :effect-id :reroute :enabled? true
                                                                                :params {:table {:auto/left :all}}}]})
              (tg/with-fx [3 1] {:active? false :items [{:id :r2 :effect-id :reroute :enabled? true
                                                                                :params {:table {:auto/right :auto.laser/p1 :all :auto/left}}}]})
              (tg/with-fx [4 1] {:active? false :items [{:effect-id :scale :params {}}]}))
        ctx (context s)
        blocked (fn [ctx col] (:blocked (fx/sub-ctx ctx vibe-subs/vibe-pick-fx col 1)))]
    (is (= :crowd (blocked ctx 2)) "All reaches the scanner")
    (is (nil? (blocked ctx 3)) "P1, and Left: not the scanner, which is on the right")
    (is (nil? (blocked ctx 4)) "a point effect")
    (is (nil? (blocked (handle ctx {:event/type :vibe/set-option :vibe :vibe-1 :key :allow-audience? :value true}) 2))
        "unless the vibe edited allows the audience")
    (testing "Perform says why a vibe left one off"
      (is (nil? (fx/sub-ctx ctx vibe-subs/vibe-refused-text)))
      (is (= "B3 (Reroute) can reach the crowd: tick Allow audience cues in this vibe"
             (fx/sub-ctx (fx/swap-context ctx assoc-in [:vibe-runtime :problem] {:why :audience-fx :cell (tg/fk 2 1)})
                         vibe-subs/vibe-refused-text))))))

(deftest picker-blocks-a-cue-that-reaches-the-crowd-test
  (let [s (-> (domains/build-initial-state)
              (assoc :projectors {:p1 {:name "P1" :host "10.0.0.1" :zone-groups []}
                                  :p5 {:name "P5" :host "10.0.0.5" :zone-groups [:crowd] :tags #{:crowd-scanning}
                                       :exclude-from-all? true}})
              (assoc-in [:zone-groups :crowd] {:id :crowd :name "Crowd Scanning"})
              (tg/with-cue [2 0] {:items [{:type :preset :preset-id :circle :target :auto.laser/p5}]})
              (tg/with-cue [3 0] {:items [{:type :preset :preset-id :circle}]}))
        ctx (context s)
        blocked (fn [ctx col] (fx/sub-ctx ctx vibe-subs/vibe-cell-blocked col 0))]
    (is (= :crowd (blocked ctx 2)) "the scanner's own group")
    (is (nil? (blocked ctx 3)))
    (testing "a column's default on the crowd, and the show's"
      (is (= :crowd (blocked (fx/swap-context ctx assoc-in [:grid :column-targets 3] :crowd) 3)))
      (is (= :crowd (blocked (fx/swap-context ctx assoc-in [:config :default-target] :crowd) 3))))))

(deftest tap-reactions-follow-published-modulators-test
  (let [envelope (reg/get-modulator :envelope)
        default-source (fn [source] (update envelope :params (fn [ps] (mapv #(cond-> % (= :source (:key %)) (assoc :default source)) ps))))
        s (-> groove
              (tg/with-fx [7 3]
                        {:name "Groove · Swell" :active? false
                         :items [{:effect-id :scale :enabled? true
                                  :params {:x-scale {:type :envelope :active? true :min 1.0 :max 1.25}}}]})
              (assoc-in [:config :vibes :library :groove :fx] [(tg/fk 7 3)]))
        shown (fn [ctx] {:pads (into {} (for [role [:hit :accent]] [role (:reactions (fx/sub-ctx ctx vibe-subs/vibe-pad role))]))
                         :edited (fx/sub-ctx ctx vibe-subs/vibe-edited-reactions)
                         :badge (fx/sub-ctx ctx vibe-subs/vibes-tab-label)
                         :lint (fx/sub-ctx ctx vibe-subs/vibe-lint)})
        swell {:grid :effects :cell (tg/fk 7 3) :name "Swell"}
        ctx (published (context s))
        before (shown ctx)]
    (is (= {:hit ["Swell"] :accent []} (:pads before)) "an envelope follows HIT, its type's default source")
    (is (= {:hit [swell]} (:edited before)))
    (is (= "Vibes" (:badge before)) "HIT moves effects: no error")
    (try
      (testing "the default source re-registered as ACCENT: Perform's pads, the Vibes tab's reactions and its lint follow, once published"
        (reg/register-modulator! (default-source :accent))
        (let [ctx' (published ctx)
              {:keys [pads edited badge lint]} (shown ctx')]
          (is (= {:hit [] :accent ["Swell"]} pads))
          (is (= {:accent [swell]} edited))
          (is (= "Vibes ⚠ 1" badge) "HIT does nothing now")
          (is (= (library/lint (in-state ctx')) lint))))
      (testing "its category re-registered as a wave's, which follows no press: no reaction at all"
        (reg/register-modulator! (assoc envelope :category :wave))
        (let [{:keys [pads edited]} (shown (published ctx))]
          (is (= {:hit [] :accent []} pads))
          (is (= {} edited))))
      (finally
        (reg/register-modulator! envelope)))
    (is (= before (shown (published ctx))) "put back, and published: as before")))
