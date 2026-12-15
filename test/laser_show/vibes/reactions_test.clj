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
            [laser-show.routing.rig :as rig]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]))

(use-fixtures :each (fn [f]
                      (try (f)
                           (finally (show-time/reset-runtime!)))))

(def ^:private ctx
  {:accumulated-beats 4.0 :effective-beats 4.0 :phase-offset 0.0 :accumulated-ms 2000.0 :time-ms 2000.0 :bpm 120.0})

(defn- zone-reaction? [t]
  (boolean (some #(= :zone-pattern (:effect-id %)) (:effects t))))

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
  (is (= [:punch-size :pump :step-colour :step-spin :zone-hop :flip :scatter :zone-swap :zone-shift
          :swell :strobe :zone-chase :fade-in :energy-size]
         (mapv :kind reactions/templates)))
  (is (= {:hit 5 :accent 4 :flash 3 :vibe 1 :any 1} (frequencies (map :role reactions/templates))))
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
  (testing "invariant 11: until its source's first press each template leaves the frames as they are, to within 1e-9
            (the point effects here; the zone reactions move frames between places: zone-reactions-at-rest-test)"
    (let [plain (render nil)]
      (doseq [{:keys [kind into] :as template} reactions/templates
              :when (and (not= :flash-fx into) (not (zone-reaction? template)))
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

(defn- pattern-cell
  [cell-name & {:as params}]
  {:name cell-name :active? false
   :items [(update (zone-patterns/preset-instance :chase :cell) :params merge params)]})

(deftest pattern-on-hit-is-a-hit-reaction-test
  (let [s (-> (vibe-starter/state)
              (assoc-in [:chains :effect-chains [2 1]] (pattern-cell "Shapes · Run" :step-on :hit))
              (update-in [:config :vibes :library :vibe-1] merge {:fx [[2 1]]}))]
    (is (= #{:hit} (reactions/listens-to (get-in s [:chains :effect-chains [2 1]]))) "its Step on, a plain parameter")
    (is (= [{:grid :effects :cell [2 1] :name "Run"}] (:hit (reactions/reactions s :vibe-1)))
        "one of HIT's tap reactions: the pad names it")
    (testing "a cue's own pattern: the cue listens"
      (is (= #{:flash} (reactions/listens-to {:items [{:type :preset :preset-id :circle}]
                                               :zone-patterns [(assoc-in (zone-patterns/preset-instance :alternate :cue)
                                                                         [:params :step-on] :flash)]}))))
    (testing "a disabled pattern listens to nothing"
      (is (= #{} (reactions/listens-to (assoc-in (pattern-cell "Run" :step-on :hit) [:items 0 :enabled?] false)))))))

(deftest pattern-restart-on-is-heard-test
  (is (= #{:flash} (reactions/listens-to (pattern-cell "Run" :step-on :clock :restart-on :flash)))
      "Restart on, while it steps on the beat")
  (is (= #{:hit} (reactions/listens-to (pattern-cell "Run" :step-on :hit :restart-on :flash)))
      "one that steps on a press never restarts: its Restart on isn't heard")
  (is (= #{:accent :flash} (reactions/listens-to (pattern-cell "Run" :restart-on :flash :rate {:type :envelope :source :accent :min 1.0 :max 2.0})))
      "and a pulse modulator on its Rate, as any effect's"))

(deftest clock-pattern-listens-to-nothing-test
  (is (= #{} (reactions/listens-to (pattern-cell "Run"))) "the beat, from its own clock"))

(deftest zone-step-is-no-roles-test
  (let [s (-> (vibe-starter/state)
              (assoc-in [:chains :effect-chains [2 1]] (pattern-cell "Run" :step-on :zone-step))
              (update-in [:config :vibes :library :vibe-1] merge {:fx [[2 1]]}))]
    (is (= #{:zone-step} (reactions/listens-to (get-in s [:chains :effect-chains [2 1]]))))
    (is (nil? (reactions/roles-of :zone-step)) "like a cue start, no role's")
    (is (= {} (reactions/reactions s :vibe-1)) "so no role's tap reaction")))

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

(def ^:private three-lasers
  {:p1 {:name "Laser 1" :host "10.0.0.1" :zone-groups [] :enabled? true}
   :p2 {:name "Laser 2" :host "10.0.0.2" :zone-groups [] :enabled? true}
   :p3 {:name "Laser 3" :host "10.0.0.3" :zone-groups [] :enabled? true}})

(defn- on-lasers [projectors] (assoc (vibe-starter/state) :projectors projectors))

(defn- scanning
  [projectors id & {:as more}]
  (update projectors id merge {:tags #{:crowd-scanning}} more))

(def ^:private all-cue
  {:items [{:id :c :type :preset :preset-id :circle :enabled? true :effects []}]})

(def ^:private zones-cue
  {:items [{:id :x :type :preset :preset-id :circle :enabled? true :effects [] :target :auto/left}
           {:id :y :type :preset :preset-id :square :enabled? true :effects [] :target :auto/right}]})

(defn- presses
  ([source n] (presses source n 0.5))
  ([source n beats]
   {source {:count n :beats beats :ms (* 500.0 beats) :held? false :since-release beats :recent [beats]}}))

(defn- staged
  [state cell cue beats pulses]
  (let [c (cond-> (assoc ctx :accumulated-beats beats :effective-beats beats) pulses (assoc :pulses pulses))]
    (frame-service/generate-frames-by-zone cue c {:zone-effects (mapv (fn [fx] {:cell [1 3] :effect fx}) (:items cell))
                                                  :global-ctx c
                                                  :zone-ctx (frame-service/zone-ctx (rig/routing (rig/routing-inputs state)) nil)})))

(deftest zone-templates-are-zone-patterns-test
  (testing "each is Z5's preset of its style for a cell, stepping on its role's press itself (07 §8.3), not a Step
            modulator on its offset"
    (doseq [[kind role menu cell-name style press] [[:zone-hop :hit "Zone hop: next zone (one zone at a time)" "Zone hop"
                                                     :chase {:step-on :hit}]
                                                    [:zone-swap :accent "Zone swap" "Zone swap" :swap {:step-on :accent}]
                                                    [:zone-shift :accent "Zone shift: next zone" "Zone shift" :shift
                                                     {:step-on :accent}]
                                                    [:zone-chase :flash "Zone chase while held" "Zone chase" :chase
                                                     {:restart-on :flash}]]
            :let [t (reactions/template kind)
                  [fx & more] (:effects t)]]
      (testing (name kind)
        (is (zone-reaction? t))
        (is (= [role menu cell-name] ((juxt :role :menu :name) t)))
        (is (nil? more) "one effect")
        (is (= :zone-pattern (:effect-id fx)))
        (is (= (merge (:params (zone-patterns/preset-instance style :cell)) press) (:params fx))
            "rate 1, offset 0, the show's beats, following the pattern pads: the rest is Z5's")
        (is (= (str "Groove · " cell-name) (:name (reactions/reaction-cell kind "Groove"))))
        (is (= #{role} (reactions/listens-to (reactions/reaction-cell kind nil))) "its role hears it (Z5 S-10)"))))
  (testing "their places (§12.3): Every laser for the moves, Left and Right for the trades"
    (is (= {:zone-hop [:lane/lasers] :zone-swap [:auto/left :auto/right] :zone-shift [:auto/left :auto/right]
            :zone-chase [:lane/lasers]}
           (into {} (for [t reactions/templates :when (zone-reaction? t)]
                      [(:kind t) (get-in t [:effects 0 :params :zones])]))))
    (is (= :clock (get-in (reactions/template :zone-chase) [:effects 0 :params :step-on])) "the chase runs on the beat")
    (is (= :flash-fx (:into (reactions/template :zone-chase))) "only on while FLASH is held")
    (is (every? #(nil? (:into (reactions/template %))) [:zone-hop :zone-swap :zone-shift]) "the others: the FX set"))
  (testing "a cell made with places has them as its lane"
    (is (= [:auto.laser/p1 :auto.laser/p3]
           (get-in (reactions/reaction-cell :zone-hop "Groove" [:auto.laser/p1 :auto.laser/p3]) [:items 0 :params :zones])))
    (is (= (reactions/reaction-cell :punch-size "Groove") (reactions/reaction-cell :punch-size "Groove" [:auto/left]))
        "a point effect has no places"))
  (is (= [:zone-hop :zone-swap :zone-shift :zone-chase] (mapv :kind (filter zone-reaction? reactions/templates)))
      "Phase 4's templates are point effects"))

(deftest zone-reactions-at-rest-test
  (let [s (on-lasers three-lasers)
        P (:all (frame-service/generate-frames-by-zone all-cue ctx {}))
        drawn (frame-service/generate-frames-by-zone zones-cue ctx {})]
    (testing "the swap and the shift: as drawn, before ACCENT's first press"
      (doseq [kind [:zone-swap :zone-shift]]
        (is (= drawn (staged s (reactions/reaction-cell kind nil) zones-cue 4.0 nil)) (name kind))))
    (testing "the hop: the All picture on the first laser until the first HIT, by design (§7)"
      (is (= {:auto.laser/p1 P} (staged s (reactions/reaction-cell :zone-hop nil) all-cue 4.0 nil)))
      (is (= {:auto/left P} (staged (on-lasers (select-keys three-lasers [:p1])) (reactions/reaction-cell :zone-hop nil)
                                    all-cue 4.0 nil))
          "one laser: its left half"))
    (testing "the chase is off: made off, in the flash FX, so it is on only while FLASH is held"
      (is (false? (:active? (reactions/reaction-cell :zone-chase nil))))
      (is (= [[0 3]] (get-in (reactions/add-to-vibe s :vibe-1 :zone-chase) [:config :vibes :library :vibe-1 :flash :fx]))))
    (testing "what they don't move stays: the hop leaves the zones, the trades leave All"
      (is (= drawn (staged s (reactions/reaction-cell :zone-hop nil) zones-cue 4.0 (presses :hit 1))))
      (is (= {:all P} (staged s (reactions/reaction-cell :zone-swap nil) all-cue 4.0 (presses :accent 1)))))))

(deftest zone-hop-moves-the-picture-on-each-hit-test
  (testing "§8: the frames after 0, 1, 2 and 3 HITs, through the engine's pulses and the show clock"
    (state/init-state! (-> (on-lasers three-lasers)
                           (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
                           (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [])))
    (show-time/reset-runtime!)
    (with-redefs [events/dispatch! (fn [_])]
      (events/event-handler {:event/type :vibe/select :vibe :vibe-1 :input-time 0})
      (events/event-handler {:event/type :vibe/add-reaction :vibe :vibe-1 :kind :zone-hop})
      (events/event-handler {:event/type :grid/trigger-cell :col 0 :row 0})
      (let [ms 1000000
            places (fn [t] (set (mapcat (comp keys :zone-frames) (:cues (show-clock/tick! (* t ms))))))
            hit! (fn [t]
                   (events/event-handler {:event/type :vibe/press :role :hit :input-time t})
                   (events/event-handler {:event/type :vibe/release :role :hit :input-time (+ t 50)}))]
        (is (= "Shapes · Zone hop" (get-in (state/get-raw-state) [:chains :effect-chains [0 3] :name])))
        (is (true? (get-in (state/get-raw-state) [:chains :effect-chains [0 3] :active?])) "Shapes plays: on at once")
        (is (= #{:auto.laser/p1} (places 16)) "no HIT yet: the first laser, by design")
        (hit! 100)
        (is (= #{:auto.laser/p2} (places 200)) "a HIT: the next laser")
        (hit! 300)
        (is (= #{:auto.laser/p3} (places 400)))
        (hit! 500)
        (is (= #{:auto.laser/p1} (places 600)) "round again")
        (is (= #{:auto.laser/p1} (places 700)) "and there until the next HIT")))))

(deftest zone-swap-and-shift-on-each-accent-test
  (let [s (on-lasers three-lasers)
        {X :auto/left Y :auto/right} (frame-service/generate-frames-by-zone zones-cue ctx {})
        at (fn [kind n] (staged s (reactions/reaction-cell kind nil (when (= :zone-shift kind) [:auto/left :auto/right :auto.laser/p1 :auto.laser/p2]))
                                zones-cue 4.0 (presses :accent n)))]
    (testing "the swap: the 1st ACCENT trades Left and Right, the 2nd trades them back"
      (is (= {:auto/left Y :auto/right X} (at :zone-swap 1)))
      (is (= {:auto/left X :auto/right Y} (at :zone-swap 2)))
      (is (= {:auto/left Y :auto/right X} (at :zone-swap 3))))
    (testing "the shift: what is in each place moves one place on, round Left, Right, Laser 1, Laser 2"
      (is (= {:auto/right X :auto.laser/p1 Y} (at :zone-shift 1)))
      (is (= {:auto.laser/p1 X :auto.laser/p2 Y} (at :zone-shift 2)))
      (is (= {:auto.laser/p2 X :auto/left Y} (at :zone-shift 3)))
      (is (= {:auto/left X :auto/right Y} (at :zone-shift 4)) "a whole turn"))
    (testing "the template's own places, Left and Right: on two places a shift trades them, as the swap does"
      (is (= {:auto/left Y :auto/right X} (staged s (reactions/reaction-cell :zone-shift nil) zones-cue 4.0 (presses :accent 1)))))
    (testing "HIT isn't ACCENT"
      (is (= {:auto/left X :auto/right Y} (staged s (reactions/reaction-cell :zone-swap nil) zones-cue 4.0 (presses :hit 1)))))))

(deftest zone-chase-restarts-on-each-flash-test
  (let [s (on-lasers three-lasers)
        chase (reactions/reaction-cell :zone-chase nil)
        P (:all (frame-service/generate-frames-by-zone all-cue ctx {}))
        at (fn [beats flash] (keys (staged s chase all-cue beats flash)))]
    (testing "a laser a beat, from the first at each FLASH (Restart on), whatever the show's beat"
      (is (= [:auto.laser/p1] (at 9.3 (presses :flash 1 0.0))) "the press: the first laser")
      (is (= [:auto.laser/p1] (at 9.8 (presses :flash 1 0.5))))
      (is (= [:auto.laser/p2] (at 10.3 (presses :flash 1 1.0))))
      (is (= [:auto.laser/p3] (at 11.3 (presses :flash 1 2.0))))
      (is (= [:auto.laser/p1] (at 12.3 (presses :flash 1 3.0))) "and round")
      (is (= [:auto.laser/p1] (at 12.6 (presses :flash 2 0.0))) "a new FLASH: from the first again"))
    (testing "it moves the All picture, and nothing else"
      (is (= {:auto.laser/p2 P} (staged s chase all-cue 10.3 (presses :flash 1 1.0)))))))

(deftest lane-leaves-a-scanner-out-test
  (let [lane (fn [projectors kind]
               (let [s (on-lasers projectors)]
                 (reactions/lane s (library/audience-groups s) kind)))]
    (testing "Every laser, left to right; zones for the swap and the shift"
      (is (= [:lane/lasers] (lane three-lasers :zone-hop)))
      (is (= [:lane/lasers] (lane three-lasers :zone-chase)))
      (is (= [:auto/left :auto/right] (lane three-lasers :zone-swap)))
      (is (= [:auto/left :auto/right] (lane three-lasers :zone-shift)) "Left and Right (zone maps removal Q1)")
      (is (nil? (lane three-lasers :punch-size)) "a point effect has no places"))
    (testing "a laser in All that scans the audience: the lasers that are on and in All and don't, left to right"
      (is (= [:auto.laser/p1 :auto.laser/p3] (lane (scanning three-lasers :p2) :zone-hop)))
      (is (= [:auto.laser/p1 :auto.laser/p3] (lane (scanning three-lasers :p2) :zone-chase)))
      (is (= [:auto.laser/p1 :auto.laser/p3] (lane (scanning three-lasers :p2 :enabled? false) :zone-hop))
          "off, it could still be turned on mid-show")
      (is (= [:auto.laser/p3] (lane (-> three-lasers (scanning :p2) (assoc-in [:p1 :enabled?] false)) :zone-hop))
          "a laser that is off isn't one of them")
      (is (= [:auto.laser/p3] (lane (-> three-lasers (scanning :p2) (assoc-in [:p1 :exclude-from-all?] true)) :zone-hop))
          "nor one out of All"))
    (testing "a scanner out of All is never in Every laser"
      (is (= [:lane/lasers] (lane (scanning three-lasers :p2 :exclude-from-all? true) :zone-hop))))
    (testing "without audience groups, Every laser"
      (is (= [:lane/lasers] (reactions/lane (on-lasers (scanning three-lasers :p2)) #{} :zone-hop))))))

(deftest zone-swap-over-left-right-leaves-a-crowd-side-out-test
  (let [lane (fn [projectors kind]
               (let [s (on-lasers projectors)]
                 (reactions/lane s (library/audience-groups s) kind)))
        hint (fn [projectors kind]
               (let [s (on-lasers projectors)]
                 (reactions/zone-hint s (library/audience-groups s) kind)))
        too-few "needs two lasers in All that don't scan the audience (Projectors tab)"]
    (testing "the left laser scans the crowd: Left reaches the audience, so the trades keep Right alone, too few to make"
      (doseq [kind [:zone-swap :zone-shift]]
        (is (= [:auto/right] (lane (scanning three-lasers :p1) kind)) (name kind))
        (is (= too-few (hint (scanning three-lasers :p1) kind)) (name kind))))
    (testing "the middle one scans it, split across both halves: neither side stays"
      (is (= [] (lane (scanning three-lasers :p2) :zone-swap)))
      (is (= too-few (hint (scanning three-lasers :p2) :zone-swap))))
    (testing "a scanner out of All is in neither side: both stay"
      (is (= [:auto/left :auto/right] (lane (scanning three-lasers :p1 :exclude-from-all? true) :zone-swap)))
      (is (nil? (hint (scanning three-lasers :p1 :exclude-from-all? true) :zone-swap))))
    (testing "without audience groups, Left and Right"
      (is (= [:auto/left :auto/right] (reactions/lane (on-lasers (scanning three-lasers :p1)) #{} :zone-swap))))))

(deftest zone-reactions-need-two-places-test
  (let [hint (fn [projectors kind]
               (let [s (on-lasers projectors)]
                 (reactions/zone-hint s (library/audience-groups s) kind)))
        no-laser "needs a laser that's on and in All (Projectors tab)"
        too-few "needs two lasers in All that don't scan the audience (Projectors tab)"]
    (testing "no laser on and in All: the hop and the chase have nowhere to go"
      (is (= no-laser (hint {} :zone-hop)))
      (is (= no-laser (hint {} :zone-chase)))
      (is (= no-laser (hint (update-vals three-lasers #(assoc % :enabled? false)) :zone-hop)) "all off")
      (is (= no-laser (hint (update-vals three-lasers #(assoc % :exclude-from-all? true)) :zone-hop)) "all out of All"))
    (testing "the swap and the shift never: Left and Right are two places on any rig"
      (is (nil? (hint {} :zone-swap)))
      (is (nil? (hint {} :zone-shift))))
    (testing "one laser on its own: its two halves"
      (is (nil? (hint (select-keys three-lasers [:p1]) :zone-hop)))
      (is (= [:auto/left :auto/right] (reactions/places (on-lasers (select-keys three-lasers [:p1])) [:lane/lasers]))))
    (testing "a scanner in All and one other laser: one place is too few"
      (is (= too-few (hint (scanning (select-keys three-lasers [:p1 :p2]) :p2) :zone-hop)))
      (is (= too-few (hint (scanning (select-keys three-lasers [:p1 :p2]) :p2) :zone-chase)))
      (is (nil? (hint (scanning (select-keys three-lasers [:p1 :p2]) :p2 :exclude-from-all? true) :zone-hop))
          "the scanner out of All: the other laser's halves")
      (is (nil? (hint (scanning three-lasers :p2) :zone-hop)) "two lasers besides it"))
    (testing "not a zone reaction, or no such kind"
      (is (nil? (hint {} :punch-size)))
      (is (nil? (hint {} :nope))))))

(deftest each-template-says-what-it-is-test
  (testing "the tap menus' words and the cells' names: a copy change edits this table"
    (is (= [[:punch-size :hit "Punch: size" "Punch size"]
            [:pump :hit "Pump: brightness (35 % between hits)" "Pump"]
            [:step-colour :hit "Step: colour" "Step colour"]
            [:step-spin :hit "Step: spin" "Step spin"]
            [:zone-hop :hit "Zone hop: next zone (one zone at a time)" "Zone hop"]
            [:flip :accent "Flip" "Flip"]
            [:scatter :accent "Scatter: position" "Scatter"]
            [:zone-swap :accent "Zone swap" "Zone swap"]
            [:zone-shift :accent "Zone shift: next zone" "Zone shift"]
            [:swell :flash "Swell while held" "Swell"]
            [:strobe :flash "Strobe while held" "Strobe"]
            [:zone-chase :flash "Zone chase while held" "Zone chase"]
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
