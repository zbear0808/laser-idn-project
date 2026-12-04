(ns laser-show.state.history-walk-test
  "Undo and Redo as a round trip (agent practices 08 §5.2): rounds of k
   random undoable edits through the real pipeline, each with a payload
   made from the state it lands on (cue cells, effect cells, projectors and
   their groups, the rig, zone groups and labels, zone maps, shows and
   their timelines, vibes, and a press's gesture of slider edits), then k
   undos and k redos. The world has a rig file and a group only the rig's
   copy defines, that a projector and a virtual projector are in.
   - After the k undos the document (history/extract-document-state) and
     the rig's group copy ([:rig-file :group-copy]) are as before the
     edits, and so is the undo stack; after the k redos, as after the
     edits, and the redo stack is empty.
   - An edit that changes undoable content is one undo step and empties
     the redo stack; one that changes none (a value it already has) is
     none. A gesture is one step.
   - An event that isn't undoable leaves the undo and redo stacks alone:
     ones that change nothing of the document go between the edits and
     between the undos, ones that change its live parts or prefs (the
     BPM, an effect cell's switch, a track's mute, a pref) between rounds.
   - After every step, the unsaved flag is the saved document's
     (history/persisted-changed?).
   - Every effect an event returns is one events/effects registers (run).
   Effect cells' :active? is live, so the comparisons leave it out. A
   failure prints the seed and the steps, shrunk
   (test-support.walk/shrink). UNDO_FUZZ_SEED=<seed> for one seed,
   UNDO_FUZZ_SEEDS=<n> for seeds 1 to n."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.timing :as timing]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.state.templates :as templates]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom UUID]))

(def ^:private seeds (walk/seeds "UNDO_FUZZ" [20261201 7 4242]))

(def ^:private rounds 25)

(def ^:private rig-path
  "Never written: the effects are only looked at."
  (str (System/getProperty "java.io.tmpdir") "/history-walk-test/rig.edn"))

(def ^:private balcony
  "A group only the rig's copy defines (reactivity plan 23)."
  {:id :group-balcony :name "Balcony" :description "House" :color "#2468AC"})


;; Running events

(defn- run
  "state after event at t through the real pipeline, and each event it
   dispatches inline. Other effects (the rig writer, the OS clipboard, the
   wake-ups) aren't run, but each must be one events/effects registers: in
   the app cljfx's wrap-effects throws for any other, and so does this, so
   the walk fails on it with its steps (improvement review 2026-12-03, 02
   Q3)."
  [state event t]
  (let [effects (events/handle-event-pipeline (assoc event :state state :time t))
        s (or (:state effects) state)]
    (when-let [k (first (remove #(contains? events/effects %) (keys effects)))]
      (throw (ex-info (str (:event/type event) " returned " k ", an effect events/effects doesn't register") {:effect k})))
    (reduce #(run %1 %2 t) s (concat (some-> (:dispatch effects) vector) (:dispatch-n effects)))))

(defn- world-state []
  (let [s (-> (domains/build-initial-state)
              (templates/apply-starter-cue-chains)
              (templates/apply-starter-vibes)
              (assoc-in [:timing :bpm] 120.0)
              (assoc-in [:project :document-id] #uuid "00000000-0000-0000-0000-0000000fa11d")
              (assoc :projectors {:p1 {:name "Laser L" :host "10.0.0.1" :port 7255 :enabled? true
                                       :zone-groups [:graphics :group-balcony] :stable-id [:host "10.0.0.1" 0]}
                                  :p2 {:name "Laser R" :host "10.0.0.2" :port 7255 :enabled? true
                                       :zone-groups [] :stable-id [:host "10.0.0.2" 0]}
                                  :p3 {:name "Crowd" :host "10.0.0.3" :port 7255 :enabled? false
                                       :zone-groups [:crowd] :tags #{:crowd-scanning} :stable-id [:host "10.0.0.3" 0]}})
              (assoc :virtual-projectors {:vp1 {:name "Balcony VP" :parent-projector-id :p1 :zone-groups [:group-balcony]}})
              (assoc-in [:chains :effect-chains] {[0 3] {:items [{:effect-id :scale}] :active? false}
                                                  [1 3] {:items [{:effect-id :hue-shift}] :active? false}})
              (update :rig-file assoc :path rig-path :group-copy {:group-balcony balcony})
              ;; The copy as the pipeline keeps it: every listed group's
              ;; definition, the show's over the rig's
              (rig-file/with-group-copy))
        s (reduce (fn [s [e t]] (run s e t))
                  s
                  [[{:event/type :shows/create :title "Opener"} 1]
                   [{:event/type :shows/create :title "Closer"} 2]])]
    (-> s
        (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})
        (history/mark-clean))))

(deftest every-effect-key-is-registered-test
  ;; run checks it for every event of every step of the walk below; here,
  ;; that it does
  (let [handle timing/handle]
    (with-redefs [timing/handle (fn [event]
                                  (cond-> (handle event)
                                    (= :timing/set-bpm (:event/type event)) (assoc :a-walk/unregistered true)))]
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #":timing/set-bpm returned :a-walk/unregistered"
                            (run (world-state) {:event/type :timing/set-bpm :bpm 99.0} 1)))))
  (is (= 99.0 (get-in (run (world-state) {:event/type :timing/set-bpm :bpm 99.0} 1) [:timing :bpm]))
      "the registered ones pass"))


;; What the state offers to edit

(defn- one-of [^SplittableRandom rng xs] (when (seq xs) (nth (vec xs) (.nextInt rng (count xs)))))

(defn- cue-cells [state] (sort (keys (get-in state [:chains :cue-chains]))))
(defn- effect-cells [state] (sort (keys (get-in state [:chains :effect-chains]))))
(defn- projector-ids [state] (sort (keys (:projectors state))))
(defn- show-ids [state] (sort (keys (get-in state [:chains :shows]))))
(defn- vibe-ids [state] (get-in state [:config :vibes :order]))
(defn- custom-maps [state] (sort (keys (:zone-maps state))))

(defn- group-ids
  "The custom groups a projector can be in: the show's and the rig-only one."
  [state]
  (sort (into #{:group-balcony} (keys (:zone-groups state)))))

(defn- any-cell [^SplittableRandom rng] [(.nextInt rng 8) (.nextInt rng 4)])

(defn- preset-item
  "[cell index item] of a preset in a cue cell, or nil."
  [rng state]
  (one-of rng (for [cell (cue-cells state)
                    [i item] (map-indexed vector (get-in state [:chains :cue-chains cell :items]))
                    :when (= :preset (:type item))]
                [cell i item])))

(defn- edit-events
  "Undoable edits, each (fn [rng state] event), nil when the state has
   nothing for it."
  []
  (let [cell-event (fn [type] (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))]
                                                {:event/type type :col c :row r})))
        target #(one-of % [:all :left :right :graphics :crowd :zone/a [:graphics :zone/b] :inherit nil])]
    [;; The grid
     (cell-event :grid/clear-cell)
     (fn [rng state] (when-let [[fc fr] (one-of rng (cue-cells state))]
                       (let [[tc tr] (any-cell rng)]
                         {:event/type :grid/move-cell :from-col fc :from-row fr :to-col tc :to-row tr})))
     (fn [^SplittableRandom rng _] {:event/type :grid/set-column-target :col (.nextInt rng 8) :target (target rng)})
     (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))]
                       {:event/type :cue-chain/set-name :col c :row r :name (one-of rng ["Intro" "Drop" ""])}))
     (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))]
                       {:event/type :cue-chain/set-target :col c :row r :target (target rng)}))
     (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))]
                       {:event/type :cue-chain/add-preset :col c :row r :item-id (one-of rng [:circle :square :wave])}))
     (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))]
                       {:event/type :cue-chain/set-trigger-mode :col c :row r :fx/event {:id (one-of rng [:toggle :retrigger])}}))
     (fn [^SplittableRandom rng state] (when-let [[[c r] i] (preset-item rng state)]
                                         {:event/type :chain/update-param :domain :cue-chains :entity-key [c r]
                                          :effect-path [i] :param-key :red :value (one-of rng [0.0 0.5 1.0])}))
     ;; The effects grid
     (fn [rng state] (when-let [[c r] (one-of rng (effect-cells state))] {:event/type :effects/clear-cell :col c :row r}))
     (fn [rng state] (when-let [[fc fr] (one-of rng (effect-cells state))]
                       (let [[tc tr] (any-cell rng)]
                         {:event/type :effects/move-cell :from-col fc :from-row fr :to-col tc :to-row tr})))
     (fn [rng _] (let [[c r] (any-cell rng)]
                   {:event/type :effect-chain/add-effect-from-bank :col c :row r
                    :item-id (one-of rng [:scale :rotation :hue-shift :intensity])}))
     ;; Projectors, virtual projectors and their groups: the rig
     (fn [^SplittableRandom rng state] (when-let [p (one-of rng (projector-ids state))]
                                         {:event/type :projectors/set-enabled :projector-id p :enabled? (.nextBoolean rng)}))
     (fn [rng state] (when-let [p (one-of rng (projector-ids state))]
                       {:event/type :projectors/toggle-zone-group :projector-id p :zone-group-id (one-of rng (group-ids state))}))
     (fn [rng state] (when-let [vp (one-of rng (keys (:virtual-projectors state)))]
                       {:event/type :projectors/vp-toggle-zone-group :vp-id vp :zone-group-id (one-of rng (group-ids state))}))
     (fn [rng state] (when-let [p (one-of rng (projector-ids state))] {:event/type :projectors/remove :projector-id p}))
     (fn [^SplittableRandom rng state] (when-let [p (one-of rng (projector-ids state))]
                                         {:event/type :projectors/set-tag :projector-id p :tag (one-of rng [:graphics :crowd-scanning])
                                          :on? (.nextBoolean rng)}))
     (fn [^SplittableRandom rng state] (when-let [p (one-of rng (projector-ids state))]
                                         {:event/type :projectors/set-exclude-from-all :projector-id p :exclude? (.nextBoolean rng)}))
     (fn [^SplittableRandom rng state] (when-let [p (one-of rng (projector-ids state))]
                                         {:event/type :projectors/set-safety-coordinate :projector-id p
                                          :path [:limit (.nextInt rng 4)] :value (one-of rng [-0.8 -0.5 0.5 0.8])}))
     (fn [rng state] (when-let [p (one-of rng (projector-ids state))] {:event/type :projectors/add-blocked-area :projector-id p}))
     (fn [rng state] (when-let [p (one-of rng (projector-ids state))]
                       {:event/type :projectors/add-effect :projector-id p :effect {:effect-id (one-of rng [:rgb-curves :axis-transform])}}))
     (fn [^SplittableRandom rng _] (let [n (+ 10 (.nextInt rng 40))]
                                     {:event/type :projectors/add-manual :name (str "Laser " n) :host (str "10.0.1." n) :port 7255}))
     (fn [rng _] {:event/type :rig/set-middle :middle (one-of rng [:split :both :left :right :none])})
     (fn [rng _] {:event/type :rig/set-split-width :split-width (one-of rng [0.5 0.6 0.75 1.0])})
     (fn [rng state] (let [[a b] [(one-of rng (projector-ids state)) (one-of rng (projector-ids state))]]
                       (when (and a b) {:event/type :rig/move-projector :projector-id a :target b :side (one-of rng [:before :after])})))
     ;; Zone groups, zones, zone maps
     (fn [rng _] {:event/type :zone-groups/create-new :name (one-of rng ["Beams" "Balcony" "Floor"]) :color "#336699"})
     (fn [rng state] (when-let [g (one-of rng (keys (:zone-groups state)))]
                       {:event/type :zone-groups/save-edit :group-id g :name (one-of rng ["Gfx" "Stage" "Crowd"])
                        :description "" :color (one-of rng ["#9B59B6" "#E67E22" "#123456"])}))
     (fn [rng state] (when-let [g (one-of rng (keys (:zone-groups state)))] {:event/type :zone-groups/remove :group-id g}))
     (fn [rng _] {:event/type :zones/set-label :zone (one-of rng [:zone/a :zone/b :zone/c]) :label (one-of rng ["Beams" "Fans" ""])})
     (fn [rng _] {:event/type :zones/set-default-target :target (target rng)})
     (fn [_ _] {:event/type :zone-maps/create})
     (fn [rng state] (when-let [m (one-of rng (custom-maps state))] {:event/type :zone-maps/rename :map m :name (one-of rng ["Sides" "Wide"])}))
     (fn [rng state] (when-let [m (one-of rng (custom-maps state))] {:event/type :zone-maps/add-lane :map m}))
     (fn [rng state] (when-let [m (one-of rng (custom-maps state))] {:event/type :zone-maps/delete :map m}))
     ;; Shows and their timelines
     (fn [rng _] {:event/type :shows/create :title (one-of rng ["Encore" "Warm-up"])})
     (fn [rng state] (when-let [id (one-of rng (show-ids state))] {:event/type :shows/duplicate :show-ids [id]}))
     (fn [rng state] (when-let [id (one-of rng (show-ids state))] {:event/type :shows/delete :show-ids [id]}))
     (fn [rng state] (when-let [id (one-of rng (show-ids state))]
                       {:event/type :shows/set-info :show-id id :field (one-of rng [:name :artist]) :value (one-of rng ["Strobe" "Opus" ""])}))
     (fn [rng state] (when-let [id (one-of rng (show-ids state))] {:event/type :shows/set-bpm :show-id id :text (one-of rng ["128" "90" ""])}))
     (fn [rng state] (when-let [id (one-of rng (show-ids state))] {:event/type :timeline/add-track :show-id id}))
     (fn [rng state] (when-let [id (one-of rng (show-ids state))]
                       {:event/type :timeline/apply-op :show-id id
                        :op (one-of rng [{:op :set-length :beats 32.0} {:op :set-length :beats nil}
                                         {:op :set-tempo :bpm 140.0} {:op :set-tc-start :seconds 60.0}
                                         {:op :add-clip :preset-id :circle :start 0.0 :length 4.0}
                                         {:op :set-loop :enabled? true :start 0.0 :duration 4.0}
                                         {:op :set-chase :source :mtc} {:op :set-chase :source nil}])}))
     ;; Vibes
     (fn [_ _] {:event/type :vibe/add})
     (fn [rng state] (when-let [v (one-of rng (vibe-ids state))] {:event/type :vibe/duplicate :vibe v}))
     (fn [rng state] (when-let [v (one-of rng (vibe-ids state))] {:event/type :vibe/remove :vibe v}))
     (fn [rng state] (when-let [v (one-of rng (vibe-ids state))] {:event/type :vibe/rename :vibe v :name (one-of rng ["Calm" "Peak"])}))
     (fn [^SplittableRandom rng state] (when-let [v (one-of rng (vibe-ids state))] {:event/type :vibe/set-energy :vibe v :energy (inc (.nextInt rng 5))}))
     (fn [^SplittableRandom rng state] (when-let [v (one-of rng (vibe-ids state))] {:event/type :vibe/move :vibe v :to (.nextInt rng 4)}))
     (fn [rng state] (when-let [v (one-of rng (vibe-ids state))]
                       {:event/type :vibe/toggle-cell :vibe v :slot (one-of rng [:hit :accent :bed]) :cell (one-of rng (cue-cells state))}))]))

(defn- ui-events
  "Events that aren't undoable and change nothing of the document."
  []
  [(fn [rng _] {:event/type :ui/set-active-tab :tab-id (one-of rng [:grid :effects :projectors :shows])})
   (fn [rng _] (let [[c r] (any-cell rng)] {:event/type :grid/select-cell :col c :row r}))
   (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))] {:event/type :grid/trigger-cell :col c :row r}))
   (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))] {:event/type :grid/copy-cell :col c :row r}))
   (fn [rng _] {:event/type (one-of rng [:transport/play :transport/stop :transport/retrigger])})
   (fn [rng state] (when-let [id (one-of rng (show-ids state))] {:event/type :timeline/set-cursor-beat :show-id id :beat 2.0}))])

(defn- live-events
  "Events that aren't undoable but change the document's live parts or
   prefs."
  []
  [(fn [rng _] {:event/type :timing/set-bpm :bpm (one-of rng [100.0 128.0 140.0])})
   (fn [rng state] (when-let [[c r] (one-of rng (effect-cells state))] {:event/type :effects/toggle-cell :col c :row r}))
   (fn [rng _] {:event/type :timing/set-global-trigger-mode :fx/event {:id (one-of rng [:default :toggle :retrigger])}})
   (fn [^SplittableRandom rng state] (when-let [id (one-of rng (show-ids state))]
                                       (when-let [track (:id (first (get-in state [:chains :shows id :tracks])))]
                                         {:event/type :timeline/apply-op :show-id id
                                          :op {:op :set-track-muted :track-id track :muted? (.nextBoolean rng)}})))])

(defn- shuffle-with [^SplittableRandom rng xs]
  (let [v (java.util.ArrayList. ^java.util.Collection xs)]
    (java.util.Collections/shuffle v (java.util.Random. (.nextLong rng)))
    (vec v)))

(defn- pick
  "An event from one of fs, tried in a random order until one has one."
  [^SplittableRandom rng state fs]
  (some #(% rng state) (shuffle-with rng fs)))


;; The steps
;;
;; {:kind :edit :event e}, {:kind :gesture :id uuid :events [e …]} (a
;; press's slider edits, between its begin and its end), {:kind :ui
;; :event e}, {:kind :live :event e} (only as a round starts: replayed
;; anywhere else, it is skipped) and {:kind :round :ui e :at j}: the round
;; ends with its undos and redos, e after the jth undo.

(defn- gesture-step [^SplittableRandom rng state]
  (when-let [[[c r] i] (preset-item rng state)]
    {:kind :gesture :id (UUID. (.nextLong rng) (.nextLong rng))
     :events (vec (for [v (take (inc (.nextInt rng 3)) (shuffle-with rng [0.2 0.4 0.6 0.8]))]
                    {:event/type :chain/update-param :domain :cue-chains :entity-key [c r]
                     :effect-path [i] :param-key :green :value v}))}))

(defn- next-step
  "A random step of kind slot (:live, :step or :round) for state, or nil
   when it has nothing for it. A :step is mostly an edit, now and then a
   gesture or an event that changes nothing of the document."
  [^SplittableRandom rng state slot]
  (case slot
    :live (when-let [e (pick rng state (live-events))] {:kind :live :event e})
    :step (case (.nextInt rng 10)
            0 (gesture-step rng state)
            (1 2) (when-let [e (pick rng state (ui-events))] {:kind :ui :event e})
            (when-let [e (pick rng state (edit-events))] {:kind :edit :event e}))
    :round {:kind :round :ui (pick rng state (ui-events)) :at (.nextInt rng 8)}))


;; The checks

(defn- doc
  "The document without effect cells' :active?: it is live, so an undo
   doesn't put it back (a cell it brings back takes its on/off from the
   cell that holds its content now, else comes back off:
   history/effect-cell-sources)."
  [state]
  (update-in (history/extract-document-state state) [:chains :effect-chains]
             #(update-vals (or % {}) (fn [cell] (cond-> cell (map? cell) (dissoc :active?))))))

(defn- group-copy [state] (get-in state [:rig-file :group-copy]))
(defn- undo-stack [state] (get-in state [:history :undo-stack]))
(defn- redo-stack [state] (get-in state [:history :redo-stack]))

(defn- pushed
  "How many undo steps state' has that state hasn't (at the 50-step cap, a
   new top is one)."
  [state state']
  (let [a (undo-stack state) b (undo-stack state')]
    (cond
      (> (count b) (count a)) (- (count b) (count a))
      (and (seq b) (not (identical? (peek a) (peek b)))) 1
      :else 0)))

(defn- dirty-problem [state]
  (let [saved (get-in state [:project :saved-document])
        want (boolean (history/persisted-changed? saved (history/extract-document-state state)))]
    (when (not= want (boolean (get-in state [:project :dirty?])))
      (str "the unsaved flag is " (get-in state [:project :dirty?]) ", the saved document says " want))))

(defn- stacks-problem
  "Did event, which isn't undoable, touch the undo or redo stack?"
  [what before after]
  (cond
    (not= (undo-stack before) (undo-stack after)) (str what " changed the undo stack")
    (not= (redo-stack before) (redo-stack after)) (str what " changed the redo stack")))

(defn- edit-problem [event before after]
  (let [changed? (history/undoable-changed? (history/extract-document-state before) (history/extract-document-state after))
        n (pushed before after)]
    (cond
      (and changed? (not= 1 n)) (str (:event/type event) " changed undoable content and made " n " undo steps")
      (and changed? (seq (redo-stack after))) (str (:event/type event) " kept the redo stack")
      (and (not changed?) (pos? n)) (str (:event/type event) " changed nothing undoable and made " n " undo steps")
      (and (not changed?) (not= (redo-stack before) (redo-stack after))) (str (:event/type event) " changed nothing undoable but the redo stack"))))


;; The walk

(defn- undo-n
  "[state' problems] after n of event-type, ui-event after the jth."
  [state event-type n {:keys [ui at]} t]
  (reduce (fn [[s problems] i]
            (let [s' (run s {:event/type event-type} t)
                  problems (cond-> problems
                             (= s s') (conj (str event-type " " (inc i) " of " n " changed nothing")))]
              (if (and ui (= i (min (long at) (dec n))))
                (let [s'' (run s' ui t)]
                  [s'' (if-let [p (stacks-problem (str (:event/type ui) " between the undos") s' s'')] (conj problems p) problems)])
                [s' problems])))
          [state []]
          (range n)))

(defn- step!
  "[world' problems] after one step. world: {:state :t :round {:doc :copy
   :undo :dirty :steps :fresh?}}."
  [{:keys [state t round] :as world} {:keys [kind event] :as step}]
  (let [t (+ t 2000)
        world (assoc world :t t)]
    (case kind
      :live (if-not (:fresh? round)
              [world []]
              (let [after (run state event t)]
                [(assoc world :state after :round (assoc round :doc (doc after) :copy (group-copy after) :undo (undo-stack after)))
                 (keep identity [(stacks-problem (:event/type event) state after) (dirty-problem after)])]))
      :ui (let [after (run state event t)]
            [(assoc world :state after)
             (keep identity [(stacks-problem (:event/type event) state after)
                             (when (not= (doc state) (doc after)) (str (:event/type event) " changed the document"))
                             (dirty-problem after)])])
      :edit (let [after (run state event t)]
              [(-> world (assoc :state after) (update-in [:round :steps] + (pushed state after)) (assoc-in [:round :fresh?] false))
               (keep identity [(edit-problem event state after) (dirty-problem after)])])
      :gesture (let [id (:id step)
                     begun (run state {:event/type :history/begin-transaction :label "Adjust" :history/gesture-id id} t)
                     moved (reduce (fn [s [i e]] (run s (assoc e :history/gesture-id id) (+ t (* 100 (inc i))))) begun
                                   (map-indexed vector (:events step)))
                     after (run moved {:event/type :history/commit-transaction :history/gesture-id id} (+ t 1000))
                     changed? (history/undoable-changed? (history/extract-document-state state) (history/extract-document-state after))
                     n (pushed state after)]
                 [(-> world (assoc :state after) (update-in [:round :steps] + n) (assoc-in [:round :fresh?] false))
                  (keep identity [(when (not= (if changed? 1 0) n) (str "a gesture that " (if changed? "changed" "didn't change")
                                                                        " undoable content made " n " undo steps"))
                                  (dirty-problem after)])])
      :round (let [{:keys [steps] d0 :doc g0 :copy u0 :undo} round
                   d1 (doc state)
                   g1 (group-copy state)
                   ;; At the cap, each push let go of the oldest step
                   kept (vec (drop (max 0 (- (+ (count u0) steps) history/default-max-depth)) u0))
                   [undone p1] (undo-n state :edit/undo steps step t)
                   [redone p2] (undo-n undone :edit/redo steps nil (+ t 1000))]
               [(assoc world :state redone
                       :round {:doc (doc redone) :copy (group-copy redone) :undo (undo-stack redone) :steps 0 :fresh? true})
                (concat p1 p2
                        (keep identity
                              [(when (not= d0 (doc undone)) (str "after " steps " undos the document isn't as before the edits"))
                               (when (not= g0 (group-copy undone)) (str "after " steps " undos the rig's group copy is " (pr-str (group-copy undone))
                                                                        ", not " (pr-str g0)))
                               (when (not= kept (undo-stack undone)) (str "after " steps " undos the undo stack isn't as before the edits"))
                               (when (not= d1 (doc redone)) (str "after " steps " redos the document isn't as after the edits"))
                               (when (not= g1 (group-copy redone)) (str "after " steps " redos the rig's group copy is " (pr-str (group-copy redone))
                                                                        ", not " (pr-str g1)))
                               (when (seq (redo-stack redone)) "after the redos the redo stack isn't empty")
                               (dirty-problem undone)
                               (dirty-problem redone)]))]))))

(defn- new-world []
  (let [state (world-state)]
    {:state state :t 10000
     :round {:doc (doc state) :copy (group-copy state) :undo (undo-stack state) :steps 0 :fresh? true}}))

(defn- take-step [world step]
  (try
    (step! world step)
    (catch Throwable e
      [world [(str "exception: " (.getName (class e)) ": " (.getMessage e))]])))

(defn- replay
  "nil, or {:step :problems} for the first of steps that breaks an
   invariant or throws, on a new world."
  [steps]
  (with-redefs [random-uuid (walk/counting-uuids)]
    (loop [world (new-world) i 0 steps (seq steps)]
      (when steps
        (let [[world' problems] (take-step world (first steps))]
          (if (seq problems)
            {:step i :problems (vec problems)}
            (recur world' (inc i) (next steps))))))))

(defn- walk
  "nil, or {:seed :steps :problems} for the first step that fails: rounds
   of a few events that aren't undoable, one to eight steps and the round's
   end, each step made from the state it lands on."
  [seed]
  (let [rng (SplittableRandom. (long seed))]
    (with-redefs [random-uuid (walk/counting-uuids)]
      (loop [world (new-world) taken [] r 0]
        (when (< r rounds)
          (let [plan (concat (repeat (.nextInt rng 3) :live) (repeat (inc (.nextInt rng 8)) :step) [:round])
                result (reduce (fn [{:keys [world taken] :as acc} slot]
                                 (if-let [step (next-step rng (:state world) slot)]
                                   (let [[world' problems] (take-step world step)
                                         taken (conj taken step)]
                                     (if (seq problems)
                                       (reduced {:failure {:seed seed :steps taken :problems (vec problems)}})
                                       {:world world' :taken taken}))
                                   acc))
                               {:world world :taken taken}
                               plan)]
            (or (:failure result)
                (recur (:world result) (:taken result) (inc r)))))))))

(defn- kind
  "A problem's kind, to keep a shrink on the same failure: its words, the
   numbers in it as N, up to the data it shows."
  [problem]
  (first (str/split (str/replace (str problem) #"[0-9]+" "N") #"[{\[]")))

(deftest undo-and-redo-round-trip-for-random-edits-test
  (doseq [seed seeds]
    (let [failure (walk seed)]
      (when failure
        (let [{:keys [steps] shrunk :failure} (walk/shrink (:steps failure) replay
                                                           {:same? #(= (kind (first (:problems %1))) (kind (first (:problems %2))))})]
          (println (str "UNDO FUZZ FAILURE, seed " seed " (UNDO_FUZZ_SEED=" seed "):\n"
                        (str/join "\n" (:problems failure))
                        "\nAfter " (count (:steps failure)) " steps; shrunk to " (count steps)
                        (if shrunk (str ", failing with: " (first (:problems shrunk))) ", which didn't fail again when replayed")
                        ":\n" (pr-str steps)))))
      (is (nil? failure) (str "seed " seed ": " (first (:problems failure)))))))
