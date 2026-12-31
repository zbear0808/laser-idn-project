(ns laser-show.state.history-walk-test
  "Undo and Redo as a round trip: rounds of k random undoable edits through
   the pipeline, then k undos (document, group copy and undo stack as before)
   and k redos (as after, redo empty). An edit is one step or none, a gesture
   one; non-undoable events leave the stacks; the unsaved flag always matches.
   UNDO_FUZZ_SEED=<seed>, UNDO_FUZZ_SEEDS=<n>."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.routing.rig :as rig]
            [laser-show.state.grid :as grid-layout]
            [laser-show.state.history :as history]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom UUID]))

(def ^:private seeds (walk/seeds "UNDO_FUZZ" [20261201 7 4242]))

(def ^:private rounds 25)

(def ^:private rig-path
  (str (System/getProperty "java.io.tmpdir") "/history-walk-test/rig.edn"))

(def ^:private balcony
  {:id :group-balcony :name "Balcony" :description "House" :color "#2468AC"})

(defn- run [state event t]
  (pipeline/run-event state event {:time t}))

(defn- world-state []
  (let [s (-> (vibe-starter/state)
              (assoc-in [:timing :bpm] 120.0)
              (assoc-in [:project :document-id] #uuid "00000000-0000-0000-0000-0000000fa11d")
              (assoc :projectors (update-vals {:p1 {:name "Laser L" :host "10.0.0.1" :port 7255 :enabled? true
                                       :zone-groups [:graphics :group-balcony] :stable-id [:host "10.0.0.1" 0]}
                                  :p2 {:name "Laser R" :host "10.0.0.2" :port 7255 :enabled? true
                                       :zone-groups [] :stable-id [:host "10.0.0.2" 0]}
                                  :p3 {:name "Crowd" :host "10.0.0.3" :port 7255 :enabled? false
                                       :zone-groups [:crowd] :tags #{:crowd-scanning} :stable-id [:host "10.0.0.3" 0]}}
                                  #(assoc % :safety {:limit [-1.0 -1.0 1.0 1.0] :blocked []})))
              (assoc :virtual-projectors {:vp1 {:name "Balcony VP" :parent-projector-id :p1 :zone-groups [:group-balcony]}})
              (tg/set-fxs {[0 3] {:items [{:effect-id :scale}] :active? false}
                                                  [1 3] {:items [{:effect-id :hue-shift}] :active? false}})
              (update :rig-file assoc :path rig-path :group-copy {:group-balcony balcony})
              (rig-file/with-group-copy))
        s (reduce (fn [s [e t]] (run s e t))
                  s
                  [[{:event/type :shows/create :title "Opener"} 1]
                   [{:event/type :shows/create :title "Closer"} 2]])]
    (-> s
        (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})
        (history/mark-clean))))

(defn- one-of [^SplittableRandom rng xs] (when (seq xs) (nth (vec xs) (.nextInt rng (count xs)))))

(defn- cue-cells [state] (sort (keys (get-in state [:grid :cues]))))
(defn- effect-cells [state] (sort (keys (get-in state [:grid :effects]))))
(defn- projector-ids [state] (sort (keys (:projectors state))))
(defn- show-ids [state] (sort (keys (get-in state [:chains :shows]))))
(defn- vibe-ids [state] (get-in state [:config :vibes :order]))
(defn- group-editor-open? [state] (get-in state [:ui :dialogs :zone-group-editor :open?]))
(def ^:private group-names #{"Beams" "Balcony" "Gfx" "Stage"})

(defn- group-ids
  [state]
  (sort (into #{:group-balcony} (keys (:zone-groups state)))))

(defn- any-cell [^SplittableRandom rng] [(.nextInt rng 8) (.nextInt rng 4)])

(defn- preset-item
  [rng state]
  (one-of rng (for [cell (cue-cells state)
                    [i item] (map-indexed vector (get-in state (tg/cue-path state cell :items)))
                    :when (= :preset (:type item))]
                [cell i item])))

(defn- lists
  [state]
  (for [[domain grid cells] [[:cue-chains :cues (cue-cells state)] [:effect-chains :effects (effect-cells state)]]
        cell cells
        :let [id (grid-layout/id-at state grid cell)
              items (filterv :id (get-in state [:chains domain id :items]))]
        :when (seq items)]
    {:list {:domain domain :entity-key id} :ids (mapv :id items)}))

(defn- selected-list
  [rng state]
  (:list (one-of rng (filter #(seq (get-in state [:list-ui (:list %) :selected-ids])) (lists state)))))

(defn- edit-events
  []
  (let [cell-event (fn [type] (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))]
                                                {:event/type type :col c :row r})))
        target #(one-of % [:all :left :right :graphics :crowd :auto/left [:graphics :auto/right] :inherit nil])]
    [(cell-event :grid/clear-cell)
     (fn [rng state] (when-let [[fc fr] (one-of rng (cue-cells state))]
                       (let [[tc tr] (any-cell rng)]
                         {:event/type :grid/move-cell :from-col fc :from-row fr :to-col tc :to-row tr})))
     (fn [^SplittableRandom rng _] {:event/type :grid/set-column-target :col (.nextInt rng 8) :target (target rng)})
     (fn [rng state] (when-let [cell (one-of rng (cue-cells state))]
                       {:event/type :cue-chain/set-name :cue-key (tg/key-at state cell) :name (one-of rng ["Intro" "Drop" ""])}))
     (fn [rng state] (when-let [cell (one-of rng (cue-cells state))]
                       {:event/type :cue-chain/set-target :cue-key (tg/key-at state cell) :target (target rng)}))
     (fn [rng state] (when-let [cell (one-of rng (cue-cells state))]
                       {:event/type :cue-chain/add-preset :cue-key (tg/key-at state cell) :item-id (one-of rng [:circle :square :wave])}))
     (fn [rng state] (when-let [cell (one-of rng (cue-cells state))]
                       {:event/type :cue-chain/set-trigger-mode :cue-key (tg/key-at state cell) :fx/event {:id (one-of rng [:toggle :retrigger])}}))
     (fn [^SplittableRandom rng state] (when-let [[[c r] i] (preset-item rng state)]
                                         {:event/type :chain/update-param :domain :cue-chains :entity-key (grid-layout/id-at state :cues [c r])
                                          :effect-path [i] :param-key :red :value (one-of rng [0.0 0.5 1.0])}))
     (fn [rng state] (when-let [[c r] (one-of rng (effect-cells state))] {:event/type :effects/clear-cell :col c :row r}))
     (fn [rng state] (when-let [[fc fr] (one-of rng (effect-cells state))]
                       (let [[tc tr] (any-cell rng)]
                         {:event/type :effects/move-cell :from-col fc :from-row fr :to-col tc :to-row tr})))
     (fn [rng state] (when-let [cell (one-of rng (effect-cells state))]
                       {:event/type :effect-chain/add-effect-from-bank :cell-key (tg/fx-key-at state cell)
                        :item-id (one-of rng [:scale :rotation :hue-shift :intensity])}))
     (fn [rng state] (when-let [address (selected-list rng state)]
                       {:event/type (one-of rng [:list/delete-selected :list/group-selected]) :list address}))
     (fn [rng state] (when-let [{:keys [list ids]} (one-of rng (lists state))]
                       {:event/type :list/perform-drop :list list :dragging-ids #{(one-of rng ids)} :target-id (one-of rng ids)
                        :drop-position (one-of rng [:before :after])}))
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
     (fn [_ state] (when-not (group-editor-open? state) {:event/type :zone-groups/add}))
     (fn [rng state] (when-let [g (one-of rng (keys (:zone-groups state)))]
                       (when-not (group-editor-open? state) {:event/type :zone-groups/edit :group-id g})))
     (fn [rng state] (when (group-editor-open? state)
                       (let [{:keys [name editing?]} (get-in state [:ui :dialogs :zone-group-editor])]
                         (if (contains? group-names name)
                           {:event/type (if editing? :zone-groups/save-edit :zone-groups/create-new)}
                           {:event/type :ui/update-dialog-data :dialog-id :zone-group-editor
                            :updates {:name (one-of rng group-names)
                                      :color (one-of rng ["#336699" "#9B59B6" "#E67E22" "#123456"])}}))))
     (fn [rng state] (when-let [g (one-of rng (keys (:zone-groups state)))] {:event/type :zone-groups/remove :group-id g}))
     (fn [rng _] {:event/type :zone-groups/set-default-target :target (target rng)})
     (fn [rng _] {:event/type :shows/create :title (one-of rng ["Encore" "Warm-up"])})
     (fn [rng state] (when-let [id (one-of rng (show-ids state))] {:event/type :shows/duplicate :show-ids [id]}))
     (fn [rng state] (when-let [id (one-of rng (show-ids state))] {:event/type :shows/delete :show-ids [id]}))
     (fn [rng state] (when-let [id (one-of rng (show-ids state))]
                       {:event/type :shows/start-edit :show-id id :column (one-of rng [:title :artist :bpm])}))
     (fn [rng state] (when-let [{:keys [show-id column]} (get-in state [:ui :shows :editing])]
                       {:event/type :shows/edit-draft :show-id show-id :column column :text (one-of rng ["Strobe" "Opus" "128" "90" ""])}))
     (fn [_ state] (when-let [{:keys [show-id column]} (get-in state [:ui :shows :editing])]
                     {:event/type :shows/commit-edit :show-id show-id :column column}))
     (fn [rng state] (when-let [id (one-of rng (show-ids state))] {:event/type :timeline/add-track :show-id id}))
     (fn [rng state] (when-let [id (one-of rng (show-ids state))]
                       {:event/type :timeline/apply-op :show-id id
                        :op (one-of rng [{:op :set-length :beats 32.0} {:op :set-length :beats nil}
                                         {:op :set-tempo :bpm 140.0} {:op :set-tc-start :seconds 60.0}
                                         {:op :add-clip :preset-id :circle :start 0.0 :length 4.0}
                                         {:op :set-loop :enabled? true :start 0.0 :duration 4.0}
                                         {:op :set-chase :source :mtc} {:op :set-chase :source nil}])}))
     (fn [_ _] {:event/type :vibe/add})
     (fn [rng state] (when-let [v (one-of rng (vibe-ids state))] {:event/type :vibe/duplicate :vibe v}))
     (fn [rng state] (when-let [v (one-of rng (vibe-ids state))] {:event/type :vibe/remove :vibe v}))
     (fn [rng state] (when-let [v (one-of rng (vibe-ids state))] {:event/type :vibe/rename :vibe v :name (one-of rng ["Calm" "Peak"])}))
     (fn [rng state] (when-let [v (one-of rng (vibe-ids state))]
                       {:event/type :vibe/set-length :vibe v :role (one-of rng [:hit :accent])
                        :mode (one-of rng [:decay :gate :sustain]) :beats (one-of rng [0.5 1.0 2.0 4.0 8.0])}))
     (fn [^SplittableRandom rng state] (when-let [v (one-of rng (vibe-ids state))] {:event/type :vibe/move :vibe v :to (.nextInt rng 4)}))
     (fn [rng state] (when-let [v (one-of rng (vibe-ids state))]
                       {:event/type :vibe/toggle-cell :vibe v :slot (one-of rng [:hit :accent :bed]) :cell (one-of rng (cue-cells state))}))]))

(defn- ui-events
  []
  [(fn [rng state] (when-let [{:keys [list ids]} (one-of rng (lists state))]
                     {:event/type :list/select-item :list list :item-id (one-of rng ids) :mode (one-of rng [:single :ctrl])}))
   (fn [rng _] {:event/type :ui/set-active-tab :tab-id (one-of rng [:grid :effects :projectors :shows])})
   (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))] {:event/type :grid/trigger-cell :col c :row r}))
   (fn [rng state] (when-let [[c r] (one-of rng (cue-cells state))] {:event/type :grid/copy-cell :col c :row r}))
   (fn [rng _] {:event/type (one-of rng [:transport/play :transport/stop :transport/retrigger])})
   (fn [rng state] (when-let [id (one-of rng (show-ids state))] {:event/type :timeline/set-cursor-beat :show-id id :beat 2.0}))])

(defn- live-events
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
  [^SplittableRandom rng state fs]
  (some #(% rng state) (shuffle-with rng fs)))

(defn- gesture-step [^SplittableRandom rng state]
  (when-let [[[c r] i] (preset-item rng state)]
    {:kind :gesture :id (UUID. (.nextLong rng) (.nextLong rng))
     :events (vec (for [v (take (inc (.nextInt rng 3)) (shuffle-with rng [0.2 0.4 0.6 0.8]))]
                    {:event/type :chain/update-param :domain :cue-chains :entity-key (grid-layout/id-at state :cues [c r])
                     :effect-path [i] :param-key :green :value v}))}))

(defn- next-step
  [^SplittableRandom rng state slot]
  (case slot
    :live (when-let [e (pick rng state (live-events))] {:kind :live :event e})
    :step (case (.nextInt rng 10)
            0 (gesture-step rng state)
            (1 2) (when-let [e (pick rng state (ui-events))] {:kind :ui :event e})
            (when-let [e (pick rng state (edit-events))] {:kind :edit :event e}))
    :round {:kind :round :ui (pick rng state (ui-events)) :at (.nextInt rng 8)}))

(defn- doc
  [state]
  (update-in (history/extract-document-state state) [:chains :effect-chains]
             #(update-vals % (fn [cell] (cond-> cell (map? cell) (dissoc :active?))))))

(defn- group-copy [state] (get-in state [:rig-file :group-copy]))
(defn- undo-stack [state] (get-in state [:history :undo-stack]))
(defn- redo-stack [state] (get-in state [:history :redo-stack]))

(defn- pushed
  [state state']
  (let [a (undo-stack state) b (undo-stack state')]
    (cond
      (> (count b) (count a)) (- (count b) (count a))
      (and (seq b) (not (identical? (peek a) (peek b)))) 1
      :else 0)))

(defn- dirty-problem [state]
  (let [saved (get-in state [:project :saved-document])
        want (history/persisted-changed? saved (history/extract-document-state state))]
    (when (not= want (boolean (get-in state [:project :dirty?])))
      (str "the unsaved flag is " (get-in state [:project :dirty?]) ", the saved document says " want))))

(defn- stacks-problem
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

(defn- sbd-switch-keys
  [output tag]
  [(contains? (set (:tags output)) tag) (boolean (some #{(rig/tag-groups tag)} (:zone-groups output)))])

(defn- sbd-split-problem
  [event before after]
  (first (for [k [:projectors :virtual-projectors]
               [id o] (get after k)
               tag (keys rig/tag-groups)
               :let [was (sbd-switch-keys (get-in before [k id]) tag)
                     now (sbd-switch-keys o tag)]
               :when (and (not= was now) (apply not= now))]
           (str (:event/type event) " left " id "'s " tag " split: " now))))

(defn- sbd-allowed
  [state t]
  (if-let [id (when (get-in state [:ui :dialogs :confirm :open?])
                (get-in state [:ui :dialogs :confirm :safety-review :id]))]
    (run state {:event/type :ui/confirm :review-id id} t)
    state))

(defn- undo-n
  [state event-type n {:keys [ui at]} t]
  (reduce (fn [[s problems] i]
            (let [s' (sbd-allowed (run s {:event/type event-type} t) t)
                  problems (cond-> problems
                             (= s s') (conj (str event-type " " (inc i) " of " n " changed nothing")))]
              (if (and ui (= i (min (long at) (dec n))))
                (let [s'' (run s' ui t)]
                  [s'' (if-let [p (stacks-problem (str (:event/type ui) " between the undos") s' s'')] (conj problems p) problems)])
                [s' problems])))
          [state []]
          (range n)))

(defn- step!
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
      :edit (let [after (sbd-allowed (run state event t) (+ t 1))]
              [(-> world (assoc :state after) (update-in [:round :steps] + (pushed state after)) (assoc-in [:round :fresh?] false))
               (keep identity [(edit-problem event state after) (dirty-problem after) (sbd-split-problem event state after)])])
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
  [steps]
  (with-redefs [random-uuid (walk/counting-uuids)]
    (loop [world (new-world) i 0 steps (seq steps)]
      (when steps
        (let [[world' problems] (take-step world (first steps))]
          (if (seq problems)
            {:step i :problems (vec problems)}
            (recur world' (inc i) (next steps))))))))

(defn- walk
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
