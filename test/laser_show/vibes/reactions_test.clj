(ns laser-show.vibes.reactions-test
  "laser-show.vibes.reactions: the tap reaction templates, where a new one
   goes, and which cells react to which role
   (plans/2026-11-18-vibe-mode/04-phase4-tap-reactions.md@f4139d43 §7)."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.test-support.points :as points]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]))

(use-fixtures :each (fn [f]
                      (try (f)
                           (finally (show-time/reset-runtime!)))))

(def ^:private ctx
  {:accumulated-beats 4.0 :effective-beats 4.0 :phase-offset 0.0 :accumulated-ms 2000.0 :time-ms 2000.0 :bpm 120.0})

(defn- press [source beats]
  {source {:count 1 :beats beats :ms (* 500.0 beats) :held? false :since-release beats :recent [beats]}})

(defn- render
  ([cell] (render cell ctx))
  ([cell c]
   (into {}
         (for [[pos cue] (get-in (vibe-starter/state) [:chains :cue-chains])]
           [pos (frame-service/generate-frames-by-zone cue c {:global-effects (when cell {:effects (:items cell)})
                                                              :global-ctx c})]))))

(deftest every-template-is-valid-test
  (is (= [:punch-size :pump :step-colour :step-spin :flip :scatter :swell :strobe :fade-in :energy-size]
         (mapv :kind reactions/templates)))
  (is (= {:hit 4 :accent 2 :flash 2 :vibe 1 :any 1} (frequencies (map :role reactions/templates))))
  (doseq [{:keys [kind menu effects]} reactions/templates]
    (testing (name kind)
      (is (seq menu))
      (doseq [{:keys [effect-id params]} effects
              :let [effect (effects/get-effect effect-id)]]
        (is (some? effect) (str effect-id " is a registered effect"))
        (doseq [[k v] params
                :let [spec (first (filter #(= k (:key %)) (:parameters effect)))]]
          (is (some? spec) (str effect-id " has a param " k))
          (when (map? v)
            (is (reg/valid-modulator-type? (:type v)) (str (:type v) " is registered"))
            (doseq [bound [:min :max]]
              (is (<= (:min spec) (double (get v bound)) (:max spec))
                  (str kind " " k " " bound " within the effect's range")))
            (doseq [{pk :key lo :min hi :max ptype :type choices :choices} (reg/get-params (:type v))
                    :let [pv (get v pk)]
                    :when (and (some? pv) (not (#{:min :max} pk)))]
              (case ptype
                (:float :int) (is (<= lo (double pv) hi) (str kind " " pk " " pv " within " lo "-" hi))
                :choice (is (some #{pv} choices) (str kind " " pk " " pv " is a choice"))
                nil))))))))

(deftest templates-are-identity-at-rest-test
  (testing "invariant 11: until its source's first press each template leaves the frames as they are, to within 1e-9"
    (let [plain (render nil)]
      (doseq [{:keys [kind into]} reactions/templates
              :when (not= :flash-fx into)
              :let [r (render (reactions/reaction-cell kind nil))]]
        (if (= :pump kind)
          (is (< (points/max-diff (points/scaled plain 0.35 :rgb? true) r) 1e-9) "Pump: 35 % between hits, by design")
          (is (< (points/max-diff plain r) 1e-9) (name kind)))))
    (testing "and the Strobe is only on while FLASH is held"
      (is (= :flash-fx (:into (reactions/template :strobe)))))))

(deftest punch-scales-then-returns-test
  (let [plain (render nil)
        punch (reactions/reaction-cell :punch-size nil)
        at (fn [beats] (render punch (assoc ctx :pulses (press :hit beats))))]
    (is (< (points/max-diff (points/scaled plain 1.25) (at 0.0)) 1e-9) "a quarter bigger at the press")
    (is (< (points/max-diff (points/scaled plain 1.01896) (at 0.25)) 1e-4) "nearly back a quarter of a beat later")
    (is (< (points/max-diff plain (at 0.5)) 1e-9) "back at half a beat")
    (is (< (points/max-diff plain (render punch (assoc ctx :pulses (press :accent 0.0)))) 1e-9) "ACCENT isn't HIT")))

(deftest first-empty-effect-cell-test
  (let [s (vibe-starter/state)]
    (is (= [0 3] (reactions/first-empty-effect-cell s)) "the bottom row first, out of the way")
    (is (= [1 3] (reactions/first-empty-effect-cell (assoc-in s [:chains :effect-chains [0 3]] {:name "Master" :items []}))))
    (is (= [0 2] (reactions/first-empty-effect-cell
                  (update-in s [:chains :effect-chains] merge (into {} (for [c (range 8)] [[c 3] {:items []}]))))))
    (is (nil? (reactions/first-empty-effect-cell
               (update-in s [:chains :effect-chains] merge (into {} (for [c (range 8) r (range 4)] [[c r] {:items []}]))))))
    (is (= [0 3] (reactions/first-empty-effect-cell
                  (assoc-in s [:chains :cue-chains [0 9]] {:items []})))
        "cues far down the cue grid don't move it: the effects grid stays 8 × 4")))

(deftest reaction-cell-test
  (is (= {:name "Groove · Punch size" :active? false
          :items [{:effect-id :scale :enabled? true
                   :params {:x-scale {:type :envelope :active? true :source :hit :min 1.0 :max 1.25
                                      :attack 0.0 :release 0.5 :curve :exp :hold? false}
                            :y-scale {:type :envelope :active? true :source :hit :min 1.0 :max 1.25
                                      :attack 0.0 :release 0.5 :curve :exp :hold? false}
                            :uniform? false}}]}
         (reactions/reaction-cell :punch-size "Groove")))
  (is (= "Punch size" (:name (reactions/reaction-cell :punch-size nil))))
  (is (nil? (reactions/reaction-cell :no-such-kind "Groove"))))

(deftest strobe-goes-into-flash-fx-test
  (let [s (reactions/add-to-vibe (vibe-starter/state) :vibe-1 :strobe)]
    (is (= [[0 3]] (get-in s [:config :vibes :library :vibe-1 :flash :fx])))
    (is (= [] (get-in s [:config :vibes :library :vibe-1 :fx])))
    (is (= "Shapes · Strobe" (get-in s [:chains :effect-chains [0 3] :name])))
    (is (false? (get-in s [:chains :effect-chains [0 3] :active?])) "off until FLASH is held")))

(deftest fade-in-starts-dark-and-returns-to-full-test
  (state/init-state! (assoc-in (vibe-starter/state) [:config :vibes :settings :hit-taps-tempo?] false))
  (show-time/reset-runtime!)
  (with-redefs [events/dispatch! (fn [_])]
    (events/event-handler {:event/type :vibe/add-reaction :vibe :vibe-2 :kind :fade-in})
    (events/event-handler {:event/type :vibe/select :vibe :vibe-1 :input-time 0})
    (events/event-handler {:event/type :grid/trigger-cell :col 0 :row 0})
    (let [ms 1000000
          full (points/snapshot-brightness (last (mapv #(show-clock/tick! (* % 16 ms)) (range 3))))]
      (is (pos? full))
      (is (false? (get-in (state/get-raw-state) [:chains :effect-chains [0 3] :active?])) "vibe-2's, off in vibe-1")
      (events/event-handler {:event/type :vibe/press :role :vibe :input-time 100})
      (events/event-handler {:event/type :vibe/release :role :vibe :input-time 200})
      (is (= :vibe-2 (get-in (state/get-raw-state) [:vibe-runtime :current])))
      (is (true? (get-in (state/get-raw-state) [:chains :effect-chains [0 3] :active?])))
      (let [dip (show-clock/tick! (* 48 ms))
            half (show-clock/tick! (* 298 ms))
            back (show-clock/tick! (* 548 ms))]
        (is (< (points/snapshot-brightness dip) 1e-9) "the first frame after the switch is dark: cell and pulse in the same tick")
        (is (< (Math/abs (- (* 0.5 full) (points/snapshot-brightness half))) (* 1e-6 full)) "half a beat on: half")
        (is (< (Math/abs (- full (points/snapshot-brightness back))) (* 1e-6 full)) "a beat on: full")))))

(deftest reactions-index-test
  (let [env (fn [source] {:type :envelope :source source :min 1.0 :max 1.25})
        cell (fn [name & params] {:name name :active? false
                                  :items [{:effect-id :scale :enabled? true :params (apply hash-map params)}]})
        s (-> (vibe-starter/state)
              (assoc-in [:chains :effect-chains [0 3]] (cell "Shapes · Punch size" :x-scale (env :hit)))
              (assoc-in [:chains :effect-chains [1 3]] (cell "Shapes · Energy" :x-scale {:type :energy :min 1.0 :max 1.4}))
              (assoc-in [:chains :effect-chains [2 3]] (cell "Strobe" :x-scale {:type :square :restart-on :flash}))
              (assoc-in [:chains :effect-chains [3 3]] (assoc (cell "On the grid" :y-scale (env :accent)) :active? true))
              (assoc-in [:chains :effect-chains [4 3]] (assoc (cell "Off on the grid" :y-scale (env :accent)) :active? false))
              (assoc-in [:chains :effect-chains [5 3]] (cell "Cue start" :x-scale (env :cue)))
              (assoc-in [:chains :effect-chains [6 3]] (cell "Unplugged" :x-scale (assoc (env :hit) :active? false)))
              (update-in [:config :vibes :library :vibe-1] merge {:fx [[0 3] [1 3] [5 3] [6 3]]
                                                                  :flash {:cue [6 0] :fx [[2 3]] :solo? true}})
              (assoc-in [:chains :cue-chains [1 0] :items 0 :effects]
                        [{:effect-id :rotation :enabled? true :params {:angle {:type :step :source :hit :min 0 :max 90}}}]))
        index (reactions/reactions s :vibe-1)]
    (is (= {:hit [{:grid :effects :cell [0 3] :name "Punch size"}
                  {:grid :effects :cell [1 3] :name "Energy"}
                  {:grid :cues :cell [1 0] :name "square"}]
            :accent [{:grid :effects :cell [1 3] :name "Energy"}
                     {:grid :effects :cell [3 3] :name "On the grid"}]
            :flash [{:grid :effects :cell [1 3] :name "Energy"}
                    {:grid :effects :cell [2 3] :name "Strobe"}]}
           index)
        "its FX set (the vibe's name dropped), its flash FX, the grid's cells that are on and its pool cues; :any is
         all three roles, a cue start none, and a modulator that's off nothing")
    (is (= {:accent [{:grid :effects :cell [3 3] :name "On the grid"}]} (reactions/reactions s :vibe-2))
        "a grid cell that is on reacts whatever the vibe")
    (is (= {} (reactions/reactions s :gone)))
    (testing "listens-to: a pulse type's source, a Restart on, a keyframe's Restart on"
      (is (= #{:hit} (reactions/listens-to (get-in s [:chains :effect-chains [0 3]]))))
      (is (= #{:flash} (reactions/listens-to (get-in s [:chains :effect-chains [2 3]]))))
      (is (= #{:any} (reactions/listens-to (get-in s [:chains :effect-chains [1 3]]))) "Energy's default")
      (is (= #{} (reactions/listens-to {:items [{:effect-id :scale :enabled? false :params {:x-scale (env :hit)}}]}))
          "a disabled effect")
      (is (= #{:vibe} (reactions/listens-to {:items [{:effect-id :scale :enabled? true :params {}
                                                      :keyframe-modulator {:enabled? true :restart-on :vibe}}]})))
      (is (= #{:accent} (reactions/listens-to {:items [{:type :group :enabled? true
                                                        :items [{:effect-id :scale :params {:x-scale (env :accent)}}]}]}))
          "through a group"))))

(deftest reactions-read-every-cue-slot-test
  (let [s (-> (vibe-starter/state)
              (assoc-in [:config :vibes :library :vibe-1] (library/new-vibe :vibe-1 1 "Solo"))
              (assoc-in [:chains :cue-chains [5 0] :items 0 :effects]
                        [{:effect-id :rotation :enabled? true :params {:angle {:type :step :source :hit :min 0 :max 90}}}]))
        in-slots (fn [slots] (reduce #(update-in %1 [:config :vibes] library/toggle-cell :vibe-1 %2 [5 0]) s slots))
        hit [{:grid :cues :cell [5 0] :name "wave"}]]
    (is (= {} (reactions/reactions s :vibe-1 {:own? true})) "a vibe that names no cue")
    (doseq [slot library/cue-slots]
      (is (= {:hit hit} (reactions/reactions (in-slots [slot]) :vibe-1 {:own? true})) (str "its " slot)))
    (is (= {:hit hit} (reactions/reactions (in-slots library/cue-slots) :vibe-1 {:own? true}))
        "named by every slot: listed once")))

(defn- steps-cue
  [& {:as ts}]
  {:name "Run" :items [{:type :preset :preset-id :circle}]
   :target-steps (merge {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]]
                         :rate 1.0 :step-on :clock :restart-on :own}
                        ts)})

(deftest steps-on-hit-are-a-hit-reaction-test
  (let [s (-> (vibe-starter/state)
              (assoc-in [:config :vibes :library :vibe-1] (library/new-vibe :vibe-1 1 "Solo"))
              (assoc-in [:chains :cue-chains [5 5]] (steps-cue :step-on :hit))
              (update-in [:config :vibes] library/toggle-cell :vibe-1 :hit [5 5]))]
    (is (= #{:hit} (reactions/listens-to (get-in s [:chains :cue-chains [5 5]]))) "its Step on")
    (is (= [{:grid :cues :cell [5 5] :name "Run"}] (:hit (reactions/reactions s :vibe-1)))
        "one of HIT's tap reactions: the pad names it")))

(deftest zone-step-is-no-roles-test
  (let [s (-> (vibe-starter/state)
              (assoc-in [:config :vibes :library :vibe-1] (library/new-vibe :vibe-1 1 "Solo"))
              (assoc-in [:chains :cue-chains [5 5]] (steps-cue :step-on :zone-step))
              (update-in [:config :vibes] library/toggle-cell :vibe-1 :hit [5 5]))]
    (is (= #{:zone-step} (reactions/listens-to (get-in s [:chains :cue-chains [5 5]]))))
    (is (nil? (reactions/roles-of :zone-step)) "like a cue start, no role's")
    (is (= {} (reactions/reactions s :vibe-1 {:own? true})) "so no role's tap reaction")))

(deftest own-reactions-leave-the-grid-out-test
  (let [s (-> (vibe-starter/state)
              (reactions/add-to-vibe :vibe-1 :punch-size)
              (assoc-in [:chains :effect-chains [7 3]] (assoc (reactions/reaction-cell :flip nil) :active? true)))]
    (is (= {:hit [{:grid :effects :cell [0 3] :name "Punch size"}]
            :accent [{:grid :effects :cell [7 3] :name "Flip"}]}
           (reactions/reactions s :vibe-1))
        "while it plays, the effects grid's cells that are on move too (the Perform pads)")
    (is (= {:hit [{:grid :effects :cell [0 3] :name "Punch size"}]}
           (reactions/reactions s :vibe-1 {:own? true}))
        "its own cells only: its FX set, its flash effects and its cues (the Vibes tab and its lint)")))

(deftest each-template-says-what-it-is-test
  (testing "the tap menus' words and the cells' names: a copy change edits this table"
    (is (= [[:punch-size :hit "Punch: size" "Punch size"]
            [:pump :hit "Pump: brightness (35 % between hits)" "Pump"]
            [:step-colour :hit "Step: colour" "Step colour"]
            [:step-spin :hit "Step: spin" "Step spin"]
            [:flip :accent "Flip" "Flip"]
            [:scatter :accent "Scatter: position" "Scatter"]
            [:swell :flash "Swell while held" "Swell"]
            [:strobe :flash "Strobe while held" "Strobe"]
            [:fade-in :vibe "Fade in" "Fade in"]
            [:energy-size :any "Energy: size" "Energy size"]]
           (mapv (juxt :kind :role :menu :name) reactions/templates)))))

(deftest a-text-cue-reacts-under-its-text-test
  (let [s (-> (vibe-starter/state)
              (assoc-in [:chains :cue-chains [1 0] :items 0] {:type :preset :id :words :preset-id :text :params {:text "DROP"}
                                                             :effects [{:effect-id :rotation :enabled? true
                                                                        :params {:angle {:type :step :source :hit :min 0 :max 90}}}]}))]
    (is (some #{{:grid :cues :cell [1 0] :name "“DROP”"}} (:hit (reactions/reactions s :vibe-1))))))

(deftest target-steps-are-heard-test
  (let [cue (fn [& {:as ts}] {:items [{:type :preset :preset-id :circle}]
                              :target-steps (merge {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]]
                                                    :rate 1.0 :step-on :clock :restart-on :own}
                                                   ts)})]
    (is (= #{} (reactions/listens-to (cue))) "on the beat: nothing")
    (is (= #{:hit} (reactions/listens-to (cue :step-on :hit))) "Step on HIT")
    (is (= #{:flash} (reactions/listens-to (cue :restart-on :flash))) "Restart on FLASH, while it steps on the beat")
    (is (= #{:hit} (reactions/listens-to (cue :step-on :hit :restart-on :flash))) "one that steps on a press never restarts")
    (is (= #{:accent :hit} (reactions/listens-to (assoc-in (cue :step-on :hit) [:items 0 :effects]
                                                         [{:effect-id :scale :enabled? true :params {:x-scale {:type :envelope :source :accent}}}])))
        "and its effects' sources beside them")
    (is (= #{:hit} (reactions/listens-to {:items [] :target-steps {:step-on :hit}})) "a cue with no items still says it")))
