(ns laser-show.subs.input-test
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects.calibration]
   [laser-show.animation.effects.color]
   [laser-show.animation.effects.intensity]
   [laser-show.animation.effects.points]
   [laser-show.animation.effects.shape]
   [laser-show.animation.effects.zone]
   [laser-show.output.driver]
   [laser-show.input.djlink-fixtures :as djlink-fixtures]
   [laser-show.input.status :as input-status]
   [laser-show.state.domains :as domains]
   [laser-show.subs.input :as input-subs]
   [laser-show.test-support.grid :as tg]
   [laser-show.test-support.subs :refer [base-state context waiting-to-learn comparison-context grid-cells counting]]
   [laser-show.timeline.shows :as shows]))

(def ^:private key-h {:source :keyboard :id :h})

(def ^:private note-60 {:source :midi :channel 0 :note 60})

(def ^:private cue-a2 {:type :trigger-cue :target (tg/ck 1 0)})

(def ^:private fx-a2 {:type :trigger-effect :target (tg/fk 1 0)})

(def ^:private vibe-hit {:type :vibe :role :hit})

(defn- cells-with-trigger
  [ctx]
  (set (for [type [:trigger-cue :trigger-effect]
             [col row] grid-cells
             :when (fx/sub-ctx ctx input-subs/cell-has-trigger? type col row)]
         [type [col row]])))

(deftest cell-trigger-index-is-shared-by-both-grids-test
  (counting
   {#'input-subs/cell-trigger-targets :index}
   (fn [counts]
     (let [walks #(get @counts [:index []] 0)
           asked (fn [ctx] (let [n (walks) cells (cells-with-trigger ctx)] [cells (- (walks) n)]))
           bindings (fn [m] #(assoc-in % [:config :input :trigger-map] m))
           ctx (comparison-context (tg/with-fx base-state [1 0] {:items [] :active? false}))]
       (testing "the 64 cells' first look walks the bindings once"
         (is (= [#{} 1] (asked ctx))))
       (let [last-ctx
             (reduce
              (fn [ctx [label f expected]]
                (let [ctx' (fx/swap-context ctx f)]
                  (testing label
                    (is (= expected (asked ctx')) "[the cells with ⚡, walks of the bindings]"))
                  ctx'))
              ctx
              [["a key for a Vibe role: one walk, no cell" (bindings {key-h vibe-hit}) [#{} 1]]
               ["two keys for cue A2" (bindings {key-h cue-a2 note-60 cue-a2}) [#{[:trigger-cue [1 0]]} 1]]
               ["one of them gone: it still has one" (bindings {note-60 cue-a2}) [#{[:trigger-cue [1 0]]} 1]]
               ["its last key on the effects cell at the same place" (bindings {note-60 fx-a2})
                [#{[:trigger-effect [1 0]]} 1]]
               ["and on a Vibe role" (bindings {note-60 vibe-hit}) [#{} 1]]
               ["two keys for an empty cell" (bindings {key-h fx-a2 note-60 fx-a2}) [#{[:trigger-effect [1 0]]} 1]]
               ["both kinds at one place" (bindings {key-h fx-a2 note-60 cue-a2})
                [#{[:trigger-cue [1 0]] [:trigger-effect [1 0]]} 1]]
               ["the last key gone" (bindings {}) [#{} 1]]
               ["a key that follows the cue's mode" (bindings {note-60 (assoc cue-a2 :behavior :follow)})
                [#{[:trigger-cue [1 0]]} 1]]
               ["its behavior alone: a walk, the same cells" (bindings {note-60 (assoc cue-a2 :behavior :momentary)})
                [#{[:trigger-cue [1 0]]} 1]]
               ["a selection: no walk" #(assoc-in % [:grid :selected-cell] [1 0]) [#{[:trigger-cue [1 0]]} 0]]
               ["a learn starting: no walk" #(waiting-to-learn % fx-a2)
                [#{[:trigger-cue [1 0]]} 0]]
               ["and ending: none" #(assoc-in % [:ui :input-learn :active] nil) [#{[:trigger-cue [1 0]]} 0]]
               ["a key for the cue that plays, as for any" (bindings {key-h {:type :trigger-cue :target (tg/ck 0 0)}
                                                                      note-60 (assoc cue-a2 :behavior :momentary)})
                [#{[:trigger-cue [0 0]] [:trigger-cue [1 0]]} 1]]
               ["that cue stopping: no walk" #(update-in % [:playback :active-cues] dissoc (tg/ck 0 0))
                [#{[:trigger-cue [0 0]] [:trigger-cue [1 0]]} 0]]])]
         (is (= (assoc cue-a2 :behavior :momentary) (get (fx/sub-ctx last-ctx input-subs/input-trigger-map) note-60))
             "the bindings themselves, which the trigger editor lists, keep their behavior"))))))

(deftest learn-selectors-follow-the-active-attempt-test
  (let [cue {:type :trigger-cue :target (tg/ck 0 0)}
        doc #uuid "00000000-0000-0000-0000-0000000024c0"
        ctx (context (assoc-in (domains/build-initial-state) [:project :document-id] doc))
        waiting (fx/swap-context ctx waiting-to-learn cue)]
    (testing "a learn waiting to bind: its target, and its Cancel's identity, for that target only"
      (is (nil? (fx/sub-ctx ctx input-subs/input-learning-target)))
      (is (= cue (fx/sub-ctx waiting input-subs/input-learning-target)))
      (is (= {:learn-id #uuid "00000000-0000-0000-0000-0000000024c1" :document-id doc}
             (fx/sub-ctx waiting input-subs/learn-for-target cue)))
      (is (nil? (fx/sub-ctx waiting input-subs/learn-for-target {:type :trigger-cue :target (tg/ck 1 0)})))
      (is (nil? (fx/sub-ctx waiting input-subs/learn-for-target {:type :trigger-effect :target (tg/fk 0 0)}))))
    (testing "Settings' identify is no control's learn: it is its card's"
      (let [l #uuid "00000000-0000-0000-0000-0000000024c3"
            identify (fx/swap-context ctx assoc-in [:ui :input-learn :active] {:learn-id l :owner :settings :capture :observe :source :midi})
            shown (fx/swap-context identify #(-> %
                                                 (assoc-in [:ui :input-learn :active] nil)
                                                 (assoc-in [:ui :input-learn :settings :midi] {:status :captured :input-event {:type :note-on :source :midi :channel 1 :note 60}})
                                                 (assoc-in [:backend :input :midi :connected-devices] #{"Pad"})))]
        (is (nil? (fx/sub-ctx identify input-subs/input-learning-target)))
        (is (= {:learn-id l :result nil :available? false} (fx/sub-ctx identify input-subs/settings-learn :midi)))
        (is (nil? (:learn-id (fx/sub-ctx identify input-subs/settings-learn :osc))))
        (is (= {:learn-id nil :result {:status :captured :input-event {:type :note-on :source :midi :channel 1 :note 60}} :available? true}
               (fx/sub-ctx shown input-subs/settings-learn :midi)))))
    (testing "the trigger editor's behaviour: the waiting learn's choice, else the cell's binding's, else the editor's"
      (let [bound (fx/swap-context ctx assoc-in [:config :input :trigger-map {:source :keyboard :id :q}] (assoc cue :behavior :follow))
            chosen #(fx/swap-context % assoc-in [:ui :dialogs :trigger-editor :behavior] :momentary)]
        (is (= :follow (fx/sub-ctx ctx input-subs/trigger-editor-behavior cue)))
        (is (= :momentary (fx/sub-ctx (chosen ctx) input-subs/trigger-editor-behavior cue)))
        (is (= :follow (fx/sub-ctx (chosen bound) input-subs/trigger-editor-behavior cue)))
        (is (= :momentary (fx/sub-ctx (fx/swap-context bound waiting-to-learn (assoc cue :behavior :momentary)) input-subs/trigger-editor-behavior cue))
            "the learn waiting for the cell")))))

(deftest midi-and-osc-subs-read-where-input-status-keeps-them-test
  (let [midi {:available-devices ["B" "A"] :connected-devices #{"C" "A"}
              :clock {:state :running :bpm 128.0 :command :start :extra 1}}
        ctx (context (-> base-state
                         (assoc-in (input-status/midi-path) midi)
                         (assoc-in [:config :midi] {:enabled? false :channel-filter #{3} :devices #{"C"}})
                         (assoc-in (input-status/osc-path) {:server-running? true :listening-port 9000})
                         (assoc-in [:config :osc] {:enabled? true :port 9100 :address-mappings {}})))]
    (is (= (assoc midi :enabled? false :channel-filter #{3}) (fx/sub-ctx ctx input-subs/midi-config)))
    (is (= {:server-running? true :listening-port 9000 :enabled? true :port 9100 :address-mappings {}}
           (fx/sub-ctx ctx input-subs/osc-config)))
    (is (= #{"C" "A"} (fx/sub-ctx ctx input-subs/midi-connected-devices)))
    (is (= ["A" "B" "C"] (fx/sub-ctx ctx input-subs/midi-input-names)))
    (is (= {:state :running :bpm 128.0 :command :start}
           (:clock (fx/sub-ctx ctx input-subs/midi-clock-settings))))))

(deftest links-switch-shows-the-tempo-source-chosen-test
  (doseq [[source on?] [[:link true] [:midi-clock false] [:manual false]]]
    (is (= {:sync-enabled? on? :beat-sync? false :link-bpm 128.0}
           (-> (assoc-in base-state [:config :tempo-source] source)
               (assoc-in [:config :link] {:beat-sync? false :sync-enabled? (not on?)})
               (assoc-in [:backend :link] {:link-bpm 128.0})
               context
               (fx/sub-ctx input-subs/link-status)))
        (str source ", whatever a settings file says of :sync-enabled?"))))

(deftest djlink-decks-say-what-each-deck-gives-test
  (let [opener #uuid "00000000-0000-4000-8000-000000000001"
        unnamed {:precise? false :metadata? false :beats? false}
        rows (fn [& decks]
               (fx/sub-ctx (context (-> base-state
                                        (assoc-in [:chains :shows opener] (shows/new-show {:name "Opener"}))
                                        (assoc-in [:backend :djlink] {:driving 1 :decks (into {} (map (juxt :player identity)) decks)})))
                           input-subs/djlink-decks))
        row (fn [& kvs] (first (rows (apply djlink-fixtures/deck 1 kvs))))]
    (is (= {:player 1 :model "CDJ-3000" :track "Strobe — deadmau5" :bpm "128.0" :playing? true :master? true :on-air? true
            :quality "Exact" :show "Opener" :driving? true :warning nil}
           (row :playing? true :master? true :on-air? true :show-id opener)))
    (doseq [[why expected kvs]
            [["paused, no show for its track" {:playing? false :master? false :show "no show"} []]
             ["its show is gone" {:show "no show"} [:show-id (random-uuid)]]
             ["a track without an artist" {:track "Strobe"} [:track {:title "Strobe"}]]
             ["the tempo it plays at, to a tenth" {:bpm "117.8"} [:bpm 117.8]]
             ["beats, but no positions" {:quality "Beat-estimated"} [:caps {:precise? false :metadata? true :beats? true}]]
             ["a track it doesn't name" {:track "Not identified" :show "track not identified" :quality "—" :bpm "—"}
              [:track nil :bpm nil :caps unnamed]]
             ["nothing loaded" {:track "—" :show "—" :bpm "—"} [:loaded? false :track nil :bpm nil]]]]
      (is (= expected (select-keys (apply row kvs) (keys expected))) why))
    (let [[one two] (rows (djlink-fixtures/deck 2 :model "XDJ-RX2") (djlink-fixtures/deck 1))]
      (is (= [[1 true false] [2 false true]] (map (juxt :player :driving? (comp some? :warning)) [one two]))
          "by player, the one that drives, and a model that can't say what it plays"))))

(deftest tempo-followed-while-a-device-sets-the-tempo-test
  (doseq [[source followed?] [[:link true] [:midi-clock true] [:manual false]]
          :let [state (-> base-state (assoc-in [:backend :link :link-enabled?] true) (assoc-in [:config :tempo-source] source))]]
    (is (= followed? (fx/sub-ctx (context state) input-subs/tempo-followed?)) source)))
