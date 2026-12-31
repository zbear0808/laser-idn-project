(ns laser-show.vibes.engine-fuzz-test
  "A seeded walk of 2,000 random vibe events through the real handlers and the
   show clock's step, checking the engine, pulse, auto-advance, lock, watchdog
   and after-Stop invariants after every step (each check names its own).
   VIBE_FUZZ_SEED=<seed> for one seed, VIBE_FUZZ_SEEDS=<n> for 1 to n;
   failures print shrunk. engine-soak-test walks the same, longer."
  (:require [laser-show.state.grid :as grid-layout]
            [laser-show.test-support.grid :as tg] [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.state.history :as history]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.test-support.walk :as walk]
            [laser-show.triggers.shuffle-bag :as bag]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.rotation :as rotation]
            [laser-show.vibes.watchdog :as watchdog])
  (:import [java.util SplittableRandom UUID]))

(def ^:private steps 2000)

(def ^:private seeds (walk/seeds "VIBE_FUZZ" [20261118 7 4242]))

(def ^:private shape {:items [{:type :preset :preset-id :circle}] :target :center})

(def ^:private extra-cues
  {[0 1] shape
   [1 1] shape
   [2 1] (assoc shape :target :crowd)
   [5 1] (assoc shape :target nil)
   [3 1] {:items []}
   [4 1] {:editor-type :timeline :target :center
          :items [{:type :preset :preset-id :square :timeline/start 0.0 :timeline/duration 4.0}]}})

(def ^:private extra-vibes
  {:vibe-3 {:id :vibe-3 :name "Crowd" :color "#E67E22" :allow-audience? false
            :hit {:cells [(tg/ck 2 1) (tg/ck 3 1) (tg/ck 0 0) (tg/ck 5 1)] :select :shuffle :mode :decay :beats 0.5}
            :accent {:cells [(tg/ck 4 1)] :select :shuffle :mode :decay :beats 2.0}
            :flash {:cue (tg/ck 2 1) :fx [] :solo? true}
            :bed nil :fx []}
   :vibe-4 {:id :vibe-4 :name "Allowed" :color "#D94A4A" :allow-audience? true
            :hit {:cells [(tg/ck 2 1) (tg/ck 5 0) (tg/ck 5 1)] :select :shuffle :mode :gate :beats 1.0}
            :accent {:cells [(tg/ck 1 1)] :select :sequence :mode :sustain :beats 1.0}
            :flash {:cue (tg/ck 2 1) :fx [(tg/fk 2 3)] :solo? true}
            :bed (tg/ck 0 1) :fx [(tg/fk 2 3) (tg/fk 0 3)]}
   :vibe-5 (library/new-group-vibe :vibe-5 5 :blank)
   :vibe-6 {:id :vibe-6 :name "Effects only" :color "#4AD98A" :allow-audience? false
            :hit {:cells [(tg/ck 0 0) (tg/ck 6 0)] :select :shuffle :mode :gate :beats 1.0}
            :accent {:cells [(tg/ck 7 0)] :select :shuffle :mode :sustain :beats 1.0}
            :flash {:cue nil :fx [(tg/fk 1 3)] :solo? true}
            :bed (tg/ck 1 1) :fx [(tg/fk 0 3)]}})

(defn- world-state []
  (-> (vibe-starter/state)
      (assoc-in [:project :document-id] #uuid "00000000-0000-0000-0000-0000000f022d")
      (update-in [:chains :cue-chains] update-vals #(assoc % :target :center))
      (tg/with-cues extra-cues)
      (assoc-in [:projectors :crowd-beam] {:name "Crowd beam" :host "10.0.0.9" :port 7255 :enabled? false
                                           :tags #{:crowd-scanning}})
      (tg/set-fxs {[0 3] {:items [{:effect-id :scale}] :active? false}
                                          [1 3] {:items [{:effect-id :hue-shift}] :active? false}
                                          [2 3] {:items [{:effect-id :rotation}] :active? false}})
      (update-in [:config :vibes :library :vibe-1] merge {:fx [(tg/fk 0 3)] :bed (tg/ck 0 1)})
      (update-in [:config :vibes :library :vibe-2] merge
                 {:hit {:cells [(tg/ck 5 0) (tg/ck 7 0)] :select :sequence :mode :sustain :beats 1.0}
                  :accent {:cells [(tg/ck 6 0)] :select :shuffle :mode :gate :beats 2.0}
                  :flash {:cue nil :fx [(tg/fk 1 3) (tg/fk 0 3)] :solo? false}
                  :fx [(tg/fk 1 3)] :bed (tg/ck 1 1)})
      (update-in [:config :vibes :library] merge extra-vibes)
      (assoc-in [:config :vibes :order] [:vibe-1 :vibe-2 :vibe-3 :vibe-4 :vibe-5 :vibe-6])
      (assoc-in [:config :vibes :next-id] 7)
      (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
      (assoc-in [:config :vibes :settings :rotation] {:mode :auto :seconds 3 :pause-beats 2.0})
      (assoc-in [:config :vibes :settings :max-hold-secs] 10)
      (assoc-in [:grid :one-at-a-time] #{0 5})
      (history/mark-clean)))

(def ^:private cue-cells (vec (sort (keys (get-in (world-state) [:grid :cues])))))
(def ^:private fx-cells [[0 3] [1 3] [2 3]])
(def ^:private tick-ms (/ 1000.0 60))
(def ^:private rotation-ms {:seconds 3000 :gap 1000})
(def ^:private hold-limit-ms 10000)

(defn- run
  ([state event t] (run state event t nil))
  ([state event t runtime]
   (let [effects (events/handle-event-pipeline (assoc event :state state :time t))
         s (or (:state effects) state)
         {:keys [on-read chase-cell] :as read} (:show-clock/read effects)]
     (cond
       (:dispatch effects) (run s (:dispatch effects) t runtime)
       (and runtime on-read (contains? read :chase-cell))
       (run s (assoc on-read :clock {:chase-id (show-time/chase-id runtime chase-cell)}) t runtime)
       :else s))))

(defn- handled
  [state event t]
  (events/handle-event-pipeline (assoc event :state state :time t)))

(declare bad check-auto check-watchdog)

(defn- tick
  [{:keys [state rt now] :as world} k]
  (reduce (fn [{:keys [state rt now] :as w} _]
            (let [now (+ now tick-ms)
                  t (long now)
                  {:keys [runtime reports]} (show-time/step rt state nil now)
                  [vibe-sent vibe-reports] (show-time/due-reports (:vibe-sent runtime)
                                                                  (into (vec (watchdog/due state now (show-time/pulse-view runtime)))
                                                                        (keep identity [(rotation/due state now 120.0)]))
                                                                  now)
                  [state problems] (reduce (fn [[s problems] report]
                                             (let [s' (run s report t)]
                                               [s' (cond-> (into problems (if (= :watchdog (:reason report))
                                                                            (check-watchdog s report s' t)
                                                                            (check-auto s report s' t)))
                                                     (= s s')
                                                     (conj (bad "06: the clock's " (pr-str report) " changed nothing"))
                                                     (not= s' (run s' report t))
                                                     (conj (bad "06 inv 2: " (pr-str report) " again changed the state")))]))
                                           [(reduce #(run %1 %2 t runtime) state reports) []]
                                           vibe-reports)]
              (-> w
                  (assoc :rt (assoc runtime :vibe-sent vibe-sent) :now now :state state)
                  (update :tick-problems into problems)
                  (cond-> (not= (get-in (:state w) [:vibe-runtime :current]) (get-in state [:vibe-runtime :current]))
                    (update :tick-changes (fnil inc 0))))))
          (assoc world :state state :rt rt :now now :tick-changes 0)
          (range k)))

(defn- one-of [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(defn- vr [state & ks] (get-in state (into [:vibe-runtime] ks)))

(defn- quiet
  [state hold]
  (let [ticks {:kind :tick :ticks 60 :next {:kind :tick :ticks 60}}
        release (fn [role after] (cond-> {:kind :vibe :event {:event/type :vibe/release :role role}} after (assoc :next after)))
        flash-up (case hold
                   :flash (release :flash nil)
                   :flash-over-hit {:kind :vibe :event {:event/type :vibe/press :role :hit}
                                    :next (release :flash (release :hit nil))}
                   nil)
        gap (if flash-up
              {:kind :vibe :event {:event/type :vibe/press :role :flash}
               :next (assoc-in ticks [:next :next] {:kind :tick :ticks 60 :next flash-up})}
              ticks)]
    (reduce #(release %2 %1)
            gap
            (distinct (concat (keys (get-in state [:vibe-runtime :held]))
                              (filter #(get-in state [:playback :pulses % :held?]) [:hit :accent :flash]))))))

(defn- stuck
  [role src]
  {:kind :vibe :event {:event/type :vibe/press :role role :src src}
   :next {:kind :tick :ticks (long (Math/ceil (/ (+ hold-limit-ms 500.0) tick-ms)))}})

(defn- in-turn
  [events]
  (reduce #(assoc %2 :next %1) (reverse events)))

(defn- stop-under-a-key
  [rng]
  (let [vibe (fn [type role] {:kind :vibe :event {:event/type type :role role} :quick? true})
        down #(vibe :vibe/press %)
        up #(vibe :vibe/release %)
        stop {:kind :transport :event {:event/type :transport/stop}}
        play {:kind :transport :event {:event/type :transport/play}}
        dark (one-of rng [stop stop (down :blackout)])
        role (one-of rng [:hit :accent])
        effects-only {:kind :vibe :event {:event/type :vibe/select :vibe :vibe-6}}
        click {:kind :grid :event {:event/type :grid/trigger-cell :col 1 :row 1}}]
    (in-turn (one-of rng [[(down :flash) dark (up :flash) play]
                          [(down :flash) dark play (up :flash)]
                          [(down :flash) dark (down role) (up :flash) (up role)]
                          [(down :flash) dark (down :vibe) (up :vibe) (up :flash)]
                          [(down :flash) dark click (up :flash)]
                          [(down :vibe) dark (up :vibe)]
                          [dark (down :flash) (up :flash)]
                          [effects-only dark (down :flash) (down role) (up :flash) (up role)]
                          [effects-only dark (down :flash) (down :vibe) (up :vibe) (up :flash)]]))))

(defn- next-step
  [^SplittableRandom rng {:keys [state next] :as world}]
  (or next
      (let [estop? (get-in state [:vibe-runtime :estop?])
            blackout? (get-in state [:vibe-runtime :blackout?])
            role #(one-of rng [:hit :hit :accent :flash :vibe])
            cell #(one-of rng cue-cells)
            vibe #(one-of rng [:vibe-1 :vibe-2 :vibe-3 :vibe-4 :vibe-5 :vibe-6])
            voice-keys (vec (distinct (filter #(grid-layout/slot-of state %) (map :cell (vals (get-in state [:vibe-runtime :voices]))))))]
        (cond
          (< (.nextInt rng 100) (if estop? 20 1))
          (if estop?
            {:kind :vibe :event {:event/type :vibe/press :role :estop :src :pad}
             :next (if (.nextBoolean rng)
                     {:kind :tick :ticks 61 :next {:kind :vibe :event {:event/type :vibe/release :role :estop}}}
                     {:kind :vibe :event {:event/type :vibe/release :role :estop} :quick? true})}
            {:kind :vibe :event {:event/type :vibe/press :role (one-of rng [:estop :blackout :blackout])}})

          (and blackout? (not estop?) (< (.nextInt rng 100) 10))
          {:kind :vibe :event {:event/type :transport/play}}

          (< (.nextInt rng 100) 6)
          (stop-under-a-key rng)

          (and (:stopped? world) (not estop?) (< (.nextInt rng 100) 10))
          {:kind :vibe :event {:event/type :transport/play}}

          (< (.nextInt rng 100) 5)
          (let [from (if (.nextBoolean rng) (get-in state [:vibe-runtime :current]) (vibe))]
            (case (.nextInt rng 5)
              0 {:kind :vibe :event {:event/type :vibe/set-auto :auto? (.nextBoolean rng)}}
              1 {:kind :vibe :event {:event/type :vibe/arm :from from}}
              2 {:kind :vibe :event {:event/type :vibe/advance :reason (one-of rng [:gap :gap :flash nil]) :from from}}
              (quiet state (one-of rng [nil :flash :flash-over-hit]))))

          (< (.nextInt rng 100) 3)
          (case (.nextInt rng 4)
            0 {:kind :vibe :event {:event/type :vibe/set-show-lock :locked? (not (get-in state [:ui :show-lock?]))}}
            1 {:kind :undo :event {:event/type (one-of rng [:edit/undo :edit/undo :edit/redo :edit/undo :edit/redo])}}
            2 {:kind :vibe :event (cond-> {:event/type :vibe/release :role (role) :reason :watchdog}
                                    (.nextBoolean rng) (assoc :pulse (inc (.nextInt rng 8))))}
            (stuck (role) (one-of rng [:input :pad])))

          :else
          (let [r (.nextInt rng 100)]
            (cond
              (< r 30) (let [role (role)]
                         (cond-> {:kind :vibe :event {:event/type :vibe/press :role role :src (one-of rng [:input :pad])}}
                           (and (#{:hit :accent} role) (.nextBoolean rng))
                           (assoc :next {:kind :vibe :event {:event/type :vibe/release :role role} :quick? true})))
              (< r 60) {:kind :vibe :event {:event/type :vibe/release :role (role)}}
              (< r 70) {:kind :tick :ticks (inc (.nextInt rng 60))}
              (< r 75) {:kind :vibe-edit
                        :event (case (.nextInt rng 5)
                                 0 {:event/type :vibe/toggle-fx :vibe (vibe) :slot (one-of rng [:fx :fx :flash-fx]) :cell (one-of rng fx-cells)}
                                 1 {:event/type :vibe/toggle-cell :vibe (vibe) :slot :bed :cell (cell)}
                                 2 {:event/type :vibe/toggle-cell :vibe (vibe) :slot (one-of rng [:hit :accent]) :cell (cell)}
                                 3 {:event/type :vibe/set-option :vibe (vibe) :key :allow-audience? :value (.nextBoolean rng)}
                                 4 {:event/type :vibe/remove :vibe (vibe)})}
              (< r 78) {:kind :vibe :event {:event/type :vibe/select :vibe (one-of rng [:vibe-1 :vibe-2 :vibe-3 :vibe-4 :vibe-5 :vibe-6 :gone])}}
              (< r 80) {:kind :vibe :event {:event/type :vibe/release-all :only (one-of rng [nil :pad :input])}}
              (< r 84) (if (and (seq voice-keys) (.nextBoolean rng))
                         (let [k (one-of rng voice-keys)]
                           (cond-> {:kind :grid :event {:event/type :grid/activate-key :key k}}
                             (.nextBoolean rng) (assoc :next {:kind :vibe :event {:event/type :vibe/press :role :blackout}})))
                         (let [[c r] (cell)] {:kind :grid :event {:event/type :grid/trigger-cell :col c :row r}}))
              (< r 86) (let [[fc fr] (cell) [tc tr] (cell)]
                         {:kind :grid :event {:event/type :grid/move-cell :from-col fc :from-row fr :to-col tc :to-row tr}})
              (< r 87) (let [[c r] (cell)] {:kind :grid :event {:event/type :grid/clear-cell :col c :row r}})
              (< r 88) (let [[c r] (cell)] {:kind :grid :event {:event/type :grid/set-cue-group :col c :row r :group (one-of rng [nil :blank :rings])}})
              (< r 90) {:kind :edit :edit [:restore-cue (cell)]}
              (< r 91) (let [[fc fr] (one-of rng fx-cells) [tc tr] (one-of rng fx-cells)]
                         {:kind :fx :event {:event/type :effects/move-cell :from-col fc :from-row fr :to-col tc :to-row tr}})
              (< r 92) (let [[c r] (one-of rng fx-cells)] {:kind :fx :event {:event/type :effects/clear-cell :col c :row r}})
              (< r 94) {:kind :edit :edit [:restore-fx (one-of rng fx-cells)]}
              (< r 95) {:kind :edit :edit [:delete-vibe (vibe)]}
              (< r 98) {:kind :edit :edit [:restore-vibe (vibe)]}
              :else {:kind :edit :edit [:reorder-vibes (.nextLong rng)]}))))))

(def ^:private original (world-state))

(defn- edit
  [state [what arg]]
  (case what
    :restore-cue (if (grid-layout/id-at state :cues arg)
                   state
                   (let [id (java.util.UUID. 7 (hash [arg (sort-by str (keys (get-in state [:chains :cue-chains])))]))]
                     (-> state
                         (assoc-in [:chains :cue-chains id] (get-in original (tg/cue-path original arg) shape))
                         (grid-layout/place :cues arg id))))
    :restore-fx (if (grid-layout/id-at state :effects arg)
                  state
                  (let [id (java.util.UUID. 8 (hash [arg (sort-by str (keys (get-in state [:chains :effect-chains])))]))]
                    (-> state
                        (assoc-in [:chains :effect-chains id] {:items [{:effect-id :scale}] :active? false})
                        (grid-layout/place :effects arg id))))
    :delete-vibe (-> state
                     (update-in [:config :vibes :library] dissoc arg)
                     (update-in [:config :vibes :order] #(filterv (complement #{arg}) %)))
    :restore-vibe (cond-> state
                    (nil? (get-in state [:config :vibes :library arg]))
                    (-> (assoc-in [:config :vibes :library arg] (get-in original [:config :vibes :library arg]))
                        (update-in [:config :vibes :order] conj arg)))
    :reorder-vibes (update-in state [:config :vibes :order] (bag/seeded arg))))

(defn- live? [state {:keys [cell run]}]
  (and (some? run) (= run (get-in state [:playback :active-cues cell :run]))))

(defn- fx-on? [state k] (true? (:active? (grid-layout/chain state k))))

(defn- doc [state] (history/extract-document-state state))

(defn- may-play?
  [state vibe cell]
  (let [cue (grid-layout/chain state cell)]
    (boolean (and (seq (:items cue))
                  (or (:allow-audience? vibe)
                      (not (#{:crowd :all} (or (get-in cue [:target]) :all))))))))

(defn- pool-of [state vibe role]
  (filterv #(may-play? state vibe %) (distinct (get-in vibe [role :cells]))))

(defn- bad [& kvs] (apply str kvs))

(defn- pulse [state role] (get-in state [:playback :pulses role]))

(defn- let-go
  [state role]
  (cond-> state
    (:held? (pulse state role)) (update-in [:playback :pulses role] #(-> % (assoc :held? false) (dissoc :src)))))

(defn- engine-run?
  [run]
  (and (instance? UUID run) (not= 2 (.variant ^UUID run))))

(defn- check-always
  [state]
  (let [voices (filter #(live? state (val %)) (vr state :voices))
        intents (get-in state [:playback :active-cues])]
    (concat
     (for [[role {:keys [cell]}] voices
           :when (empty? (get-in state (tg/cue-path state cell :items)))]
       (bad "inv 1: the " role " voice plays " cell ", which has no content"))
     (when (not= (count voices) (count (set (map (comp :run val) voices))))
       [(bad "inv 4: two roles own one run " (pr-str voices))])
     (for [[cell {:keys [run]}] intents
           :when (and (engine-run? run) (not-any? #(= run (:run %)) (vals (vr state :voices))))]
       (bad "07 inv 7: " cell " plays an engine cue that no voice owns"))
     (for [[cell {:keys [run hold?]}] intents
           :when hold?
           :let [owner (some (fn [[role v]] (when (= run (:run v)) role)) (vr state :voices))]
           :when (not (and owner (vr state :held owner)))]
       (bad "07 inv 7: " cell " is held, so it never decays, but " (if owner (str owner " isn't") "no voice plays it")))
     (for [r [:hit :accent :flash]
           :when (and (vr state :held r) (not (:held? (pulse state r))))]
       (bad "07 inv 5: the engine holds " r ", but its pulse isn't held: no watchdog times it"))
     (when-not (nat-int? (vr state :started))
       [(bad "07 inv 7: :started is " (vr state :started))])
     (for [[source {:keys [id]}] (get-in state [:playback :pulses])
           :when (and (some? id) (not (nat-int? id)))]
       (bad "07 inv 7: " source "'s pulse id is " id))
     (for [[k {:keys [n]}] (vr state :bags)
           :when (and (some? n) (not (nat-int? n)))]
       (bad "07 inv 7: bag " k "'s :n is " n))
     (for [[k {:keys [items remaining last]}] (vr state :bags)
           :when (or (not= (count remaining) (count (set remaining)))
                     (not-every? (set items) remaining)
                     (and (some? last) (some #{last} remaining)))]
       (bad "inv 3: bag " k " is inconsistent " (pr-str (vr state :bags k))))
     (when (vr state :estop?)
       (concat
        (when (true? (get-in state [:playback :playing?]))
          [(bad "dark-means-dark inv 1: the transport plays during E-STOP, " (count (get-in state [:playback :active-cues])) " cues lit")])
        (for [k [:voices :held :duck :fx-on]
              :let [v (cond-> (vr state k) (= :held k) (dissoc :estop))]
              :when (seq v)]
          (bad "inv 6: during E-STOP " k " is " (pr-str v)))
        (for [r [:hit :accent :flash]
              :when (:held? (pulse state r))]
          (bad "04 inv 9: during E-STOP " r "'s pulse is held"))))
     (when (and (vr state :blackout?) (true? (get-in state [:playback :playing?])))
       ["estop-and-blackout inv 5: the transport plays and BLACKOUT is still on"]))))

(defn- check-press
  [before after role t]
  (let [estop? (vr before :estop?)
        vibe (library/current-vibe after)
        pool (when vibe (pool-of after vibe role))
        v0 (vr before :voices role)
        v1 (vr after :voices role)
        started? (and v1 (live? after v1) (not= (:run v0) (:run v1)))]
    (cond
      (= role :estop) nil

      estop?
      (when (not= before after) [(bad "inv 6: a " role " press during E-STOP changed the state")])

      (= role :blackout)
      (concat
       (when-not (true? (vr after :blackout?)) ["estop-and-blackout inv 1: a BLACKOUT press left it off"])
       (when (true? (get-in after [:playback :playing?])) ["estop-and-blackout inv 1: the transport plays after a BLACKOUT press"])
       (for [k [:held :duck]
             :when (seq (vr after k))]
         (bad "estop-and-blackout inv 1: after a BLACKOUT press " k " is " (pr-str (vr after k))))
       (when (seq (dissoc (vr after :voices) :bed))
         [(bad "estop-and-blackout inv 1: after a BLACKOUT press a key's voice plays on: " (pr-str (vr after :voices)))]))

      (= role :vibe) nil

      (nil? vibe)
      (when (not= {:why :no-vibes} (vr after :problem)) ["inv 9: no vibe, and no :no-vibes problem"])

      :else
      (concat
       (when (and (= :hit role) (not= t (vr after :last-hit-at)))
         [(bad "06: a HIT press at " t " left :last-hit-at " (vr after :last-hit-at))])
       (when-not (library/vibe after (vr after :current))
         [(bad "inv 9: :current " (vr after :current) " is no vibe after a press")])
       (when (#{:hit :accent} role)
         (let [k [(vr after :current) role]
               bag0 (vr before :bags k)
               bag1 (vr after :bags k)
               picked (when (not= bag0 bag1) (:last bag1))
               cells (get-in vibe [role :cells])]
           (concat
            (when (not= pool (library/playable-cells after vibe cells))
              [(bad "inv 1: playable-cells gives " (pr-str (library/playable-cells after vibe cells))
                    " for " (:id vibe) " " role ", but the cells that may play are " (pr-str pool))])
            (if (empty? pool)
              (concat (when (not= {:role role :why :empty-pool} (vr after :problem))
                        [(bad "inv 1: an empty " role " pool and no problem")])
                      (when (and (= (vr before :current) (vr after :current))
                                 (not= (cond-> (-> before
                                                   (assoc-in [:vibe-runtime :problem] (vr after :problem))
                                                   (assoc-in [:playback :pulses role] (pulse after role)))
                                         (= :hit role) (assoc-in [:vibe-runtime :last-hit-at] t))
                                       after))
                        [(bad "inv 1: an empty " role " pool changed more than :problem, its pulse and :last-hit-at")]))
              (concat
               (when (and started? (not (some #{(:cell v1)} pool)))
                 [(bad "inv 1: " role " started " (:cell v1) ", not one of the cells that may play " pool)])
               (when (and picked (not (some #{picked} pool)))
                 [(bad "inv 1: " role " picked " picked ", not one of " pool)])
               (when (and picked bag0 (>= (count pool) 2) (= picked (:last bag0)))
                 [(bad "inv 2: " role " picked " picked " twice in a row from " pool)]))))))
       (when (= :flash role)
         (let [f0 (vr before :voices :flash)
               f1 (vr after :voices :flash)]
           (when (and (:run f1) (not= (:run f0) (:run f1))
                      (not (and (= (:cell f1) (get-in vibe [:flash :cue])) (may-play? after vibe (:cell f1)))))
             [(bad "inv 1: the flash started " (:cell f1) ", not its vibe's flash cue, or one that may not play")])))))))

(defn- check-release
  [before after role t cut?]
  (let [held (vr before :held role)
        voice (vr before :voices role)
        live (and voice (live? before voice))]
    (cond
      (nil? held)
      (when (and (not cut?) (not= (let-go before role) after))
        [(bad "inv 5: releasing " role ", which isn't held, changed more than its pulse")])

      (= role :flash)
      (concat
       (when (and live (live? after voice)) ["inv 12: the flash's cue plays on after its release"])
       (for [cell (:fx-on voice)
             :when (and (fx-on? after cell) (not (some #{cell} (vr after :fx-on))))]
         (bad "inv 12: the flash's effect cell " cell " is still on"))
       (when (vr after :voices :flash) ["inv 12: the flash voice outlived its release"]))

      (and live (#{:hit :accent} role))
      (let [quick? (and (not cut?) (< (- t (:at held)) (:quick-tap-ms (library/settings before))))]
        (case (:mode voice)
          :sustain (when-not (live? after voice) [(bad "inv 12: a :sustain " role " stopped on its release")])
          :decay (if quick?
                   (when-not (and (live? after voice)
                                  (false? (get-in after [:playback :active-cues (:cell voice) :hold?])))
                     [(bad "inv 12: a " role " tap didn't let its decay run")])
                   (when (live? after voice) [(bad "inv 12: a held " role " wasn't cut on release")]))
          :gate (when (live? after voice) [(bad "inv 12: a :gate " role " plays on after its release")])
          nil))

      :else nil)))

(defn- check-watchdog
  [before {:keys [role] pulse-id :pulse} after t]
  (let [{:keys [at] :as held} (vr before :held role)
        stuck? (if (#{:hit :accent :flash} role)
                 (and (some? pulse-id) (= pulse-id (:id (pulse before role))) (true? (:held? (pulse before role))))
                 (boolean (and held (>= (- t at) hold-limit-ms))))]
    (if-not stuck?
      (when (not= before after)
        [(bad "07 inv 5: a stuck-key report for " role ", which isn't stuck, changed the state")])
      (concat
       (when (vr after :held role) [(bad "07 inv 5: " role " is still held after its stuck-key report")])
       (when (:held? (pulse after role)) [(bad "07 inv 5: " role "'s pulse is still held after its stuck-key report")])
       (when (not= {:role role :why :stuck-key} (vr after :problem))
         [(bad "07 inv 5: a stuck " role " left the problem " (pr-str (vr after :problem)))])
       (when (not= (vr before :current) (vr after :current)) [(bad "07: a stuck " role " changed the vibe")])
       (when (not= (= :locked (vr before :rotation)) (= :locked (vr after :rotation)))
         [(bad "07: a stuck " role " locked or unlocked the rotation")])
       (when (not= (dissoc (vr before :held) role) (vr after :held))
         [(bad "07 inv 5: a stuck " role " changed another role's hold")])
       (check-release before after role t true)))))

(defn- check-stuck-holds
  [state now view]
  (concat
   (for [[role {:keys [at]}] (select-keys (vr state :held) [:vibe :estop])
         :when (>= (- now at) hold-limit-ms)]
     (bad "07 inv 5: " role " is held " (- now at) " ms, past the limit, after a tick"))
   (for [r [:hit :accent :flash]
         :let [{:keys [held? ms]} (get view r)]
         :when (and (:held? (pulse state r)) held? (>= ms hold-limit-ms))]
     (bad "07 inv 5: " r "'s pulse is held " ms " ms, past the limit, after a tick"))))

(defn- locked? [state] (true? (get-in state [:ui :show-lock?])))

(defn- without-notices [state] (update state :ui assoc :notice nil :show-lock-notice nil))

(defn- requests-without-ids
  [state]
  (update-in state [:playback :requests] #(update-vals % (fn [r] (dissoc r :id)))))

(defn- check-lock
  [before {:keys [kind event]} after t]
  (when (and event (locked? before))
    (let [type (:event/type event)]
      (cond
        (contains? show-lock/blocked-events type)
        (when (not= (without-notices before) (without-notices after))
          [(bad "07 inv 1: " type " changed more than the notice while locked")])

        (= :vibe/set-show-lock type)
        (when (and (not (:locked? event))
                   (not= (update before :ui assoc :show-lock? false :show-lock-notice nil) after))
          ["07 inv 2: unlocking changed more than the switch and the notice"])

        (= :vibe kind)
        (when (not= (requests-without-ids after)
                    (requests-without-ids (assoc-in (run (assoc-in before [:ui :show-lock?] false) event t) [:ui :show-lock?] true)))
          [(bad "07 inv 8: " type " " (:role event) " did otherwise while locked")])))))

(defn- c-follow-presses
  [presses {:keys [event/type role src]} before after]
  (let [pressed (when (and (= :vibe/press type) (not (vr before :estop?))) role)]
    (into {}
          (keep (fn [r]
                  (let [{p :pulse h :hold} (if (= r pressed)
                                             {:pulse (or src :input)
                                              :hold (if (= (vr before :held r) (vr after :held r))
                                                      (get-in presses [r :hold])
                                                      (or src :input))}
                                             (get presses r))
                        record (cond-> {}
                                 (and p (:held? (pulse after r))) (assoc :pulse p)
                                 (and h (vr after :held r)) (assoc :hold h))]
                    (when (seq record) [r record]))))
          [:hit :accent :flash])))

(defn- check-pulses
  [before {:keys [event/type role only src reason]} after presses]
  (let [estop? (vr before :estop?)
        id (fn [s r] (:id (pulse s r) 0))
        vibe-change? (and (or (#{:vibe/select :vibe/advance} type) (and (= :vibe/release type) (#{:vibe :flash} role)))
                          (not= (vr before :current) (vr after :current))
                          (not estop?))]
    (concat
     (when (and (= :vibe/press type) (#{:hit :accent :flash} role) (not estop?)
                (not= {:id (inc (id before role)) :held? true :src (or src :input)} (pulse after role)))
       [(bad "04: a " role " press left its pulse " (pr-str (pulse after role)))])
     (when (and (= :vibe/press type) (#{:blackout :estop} role)
                (not= (map #(id before %) [:hit :accent :flash :vibe]) (map #(id after %) [:hit :accent :flash :vibe])))
       [(bad "04 inv 9: " role " pulsed")])
     (when (and (= :vibe/release type) (not= :watchdog reason) (:held? (pulse after role)))
       [(bad "04: " role "'s pulse is held after its release")])
     (when (= :vibe/release-all type)
       (for [r [:hit :accent :flash]
             :let [{p :pulse h :hold} (get presses r)
                   goes? (or (nil? only) (and (= only p) (contains? #{nil only} h)))]
             :when (and p (= goes? (true? (:held? (pulse after r)))))]
         (bad "04: release-all " (pr-str only) (if goes? " kept " " let go of ") r "'s pulse, " p "'s press"
              (when h (str ", with " h "'s holding " r)))))
     (when (not= (id after :vibe) (cond-> (id before :vibe) vibe-change? inc))
       [(bad "04: " type " " role " moved :vibe's pulse from " (id before :vibe) " to " (id after :vibe)
             (when vibe-change? ", for a change"))]))))

(defn- blockers
  [state]
  (let [switch (vr state :auto?)
        auto? (if (some? switch) switch (= :auto (get-in state [:config :vibes :settings :rotation :mode])))]
    (cond-> #{}
      (not auto?) (conj :auto-off)
      (= :locked (vr state :rotation)) (conj :locked)
      (vr state :estop?) (conj :estop)
      (vr state :blackout?) (conj :blackout)
      (< (count (get-in state [:config :vibes :order])) 2) (conj :one-vibe)
      (not (and (vr state :entered-at) (get-in state [:config :vibes :library (vr state :current)]))) (conj :nothing-entered)
      (or (seq (vr state :held)) (some #(:held? (pulse state %)) [:hit :accent :flash])) (conj :key-down)
      (not= :armed (vr state :rotation)) (conj :not-armed))))

(defn- next-of [state id]
  (let [order (get-in state [:config :vibes :order])]
    (or (second (drop-while #(not= id %) order)) (first order))))

(defn- check-auto
  [before {:keys [event/type reason from]} after t]
  (let [old (vr before :current)
        changed? (not= old (vr after :current))
        armed? (and (= :armed (vr after :rotation)) (not= :armed (vr before :rotation)))
        last-hit (vr before :last-hit-at)
        entered (vr before :entered-at)]
    (concat
     (when changed?
       (concat
        (when-let [why (seq (blockers before))]
          [(bad "06 inv 1: " type " " reason " changed " old " though " (vec why))])
        (when (not= from old)
          [(bad "06 inv 2: an advance from " from " changed " old)])
        (when (and (= :gap reason) last-hit (< (- t last-hit) (:gap rotation-ms)))
          [(bad "06 inv 1: a gap change " (- t last-hit) " ms after a HIT")])
        (when (not= (next-of before old) (vr after :current))
          [(bad "06: " old " changed to " (vr after :current) ", not to the next of " (get-in before [:config :vibes :order]))])
        (when (not= [t :active] [(vr after :entered-at) (vr after :rotation)])
          [(bad "06 inv 3: the new vibe is " (vr after :rotation) " from " (vr after :entered-at) ", not :active from " t)])
        (when (not= (inc (:id (pulse before :vibe) 0)) (:id (pulse after :vibe) 0))
          [(bad "06: an automatic change didn't pulse :vibe once")])))
     (when armed?
       (concat
        (when-not (= :vibe/arm type) [(bad "06: " type " armed the rotation")])
        (when-let [why (seq (disj (blockers before) :key-down :not-armed))]
          [(bad "06 inv 1: armed " old " though " (vec why))])
        (when (or (nil? entered) (< (- t entered) (:seconds rotation-ms)))
          [(bad "06: armed " old " at " t ", entered at " entered)])
        (when changed? ["06: arming changed the vibe"])))
     (when (and (= :vibe/arm type) (not armed?) (not= before after))
       ["06: an arm that didn't arm changed the state"])
     (when (and (= :vibe/advance type) (not changed?) (not= before after))
       ["06 inv 2: an advance that didn't change the vibe changed the state"])
     (when (and (= ::flash-release type) (not changed?) (empty? (blockers before)))
       ["06: FLASH was let go of while armed and nothing else was down, and the vibe stayed"]))))

(defn- check-rotation
  [before {:keys [event/type role] :as event} after t]
  (let [changed? (not= (vr before :current) (vr after :current))
        restarted (fn [what]
                    (when (or (not= t (vr after :entered-at)) (= :armed (vr after :rotation)))
                      [(bad "06 inv 3: " what " left the vibe's time from " (vr after :entered-at)
                            " (" (vr after :rotation) "), not from " t)]))]
    (concat
     (case type
       (:vibe/arm :vibe/advance) (check-auto before event after t)
       :vibe/release (cond
                       (= :watchdog (:reason event)) nil
                       (= :flash role) (when (vr before :held :flash)
                                         (check-auto (-> before (update-in [:vibe-runtime :held] dissoc :flash) (let-go :flash))
                                                     {:event/type ::flash-release :reason :flash :from (vr before :current)}
                                                     after t))
                       :else (when (and changed? (not= :vibe role))
                               [(bad "06 inv 1: releasing " role " changed the vibe")]))
       :vibe/set-auto (concat
                       (when changed? ["06: AUTO's switch changed the vibe"])
                       (when-not (history/document-roots-identical? before after)
                         ["06 inv 4: AUTO's switch changed a document root"])
                       (when (and (not (:auto? event)) (= :armed (vr after :rotation)))
                         ["06: AUTO off left the rotation armed"])
                       (when (and (:auto? event) (contains? (blockers before) :auto-off) (vr before :current))
                         (restarted "AUTO turned on")))
       :vibe/release-all (when changed? ["06 inv 1: release-all changed the vibe"])
       nil)
     (when (and changed? (vr after :current) (not (#{:vibe/arm :vibe/advance} type)) (not= [:vibe/release :flash] [type role]))
       (restarted (str type " " role "'s change of the vibe")))
     (when (and (= [:vibe/release :vibe] [type role]) (= [:locked :active] [(vr before :rotation) (vr after :rotation)]))
       (restarted "unlocking"))
     (when (and (= [:vibe/release :estop] [type role]) (vr before :estop?) (not (vr after :estop?))
                (get-in after [:config :vibes :library (vr after :current)]))
       (restarted "E-STOP clearing")))))

(defn- check-vibe-event
  [before {:keys [event/type role only] :as event} after t presses]
  (let [ours (set (keep :run (vals (vr before :voices))))
        theirs (for [[cell {:keys [run]}] (get-in before [:playback :active-cues])
                     :when (not (contains? ours run))]
                 cell)
        lets-all-go? (or (and (= [:vibe/press :estop] [type role]) (not (vr before :estop?)))
                         (and (= [:vibe/release :estop] [type role]) (vr before :estop?) (not (vr after :estop?)))
                         (and (not (true? (get-in before [:playback :playing?])))
                              (true? (get-in after [:playback :playing?]))
                              (not= :transport/play type)))]
    (concat
     (check-pulses before event after presses)
     (for [cell theirs
           :when (and (not lets-all-go?) (nil? (get-in after [:playback :active-cues cell])))]
       (bad "inv 4: " type " stopped " cell ", which the vibe layer didn't start"))
     (when (not= (get-in before [:history :undo-stack]) (get-in after [:history :undo-stack]))
       ["inv 7: a vibe event made an undo step"])
     (when (not= (get-in before [:project :dirty?]) (get-in after [:project :dirty?]))
       ["inv 7: a vibe event changed the unsaved flag"])
     (when (or (history/undoable-changed? (doc before) (doc after))
               (history/persisted-changed? (doc before) (doc after)))
       ["inv 7: a vibe event changed the document beyond effect cells' :active?"])
     (when (and (#{:hit :accent} role)
                (#{:vibe/press :vibe/release} type)
                (= (vr before :current) (vr after :current))
                (not (history/document-roots-identical? before after)))
       [(bad "inv 7: a " role " " (name type) " changed a document root")])
     (let [vibe (library/current-vibe after)]
       (for [[role {:keys [cell run]}] (vr after :voices)
             :when (and run (not (contains? ours run)) (not (may-play? after vibe cell)))]
         (bad "inv 1: " type " started " cell " for " role ", which " (:id vibe) " may not play")))
     (for [[k bag1] (vr after :bags)
           :when (not= bag1 (vr before :bags k))
           :let [run (get-in after [:playback :active-cues (:last bag1) :run])]
           :when (not (and run (not (contains? ours run)) (some #(= run (:run %)) (vals (vr after :voices)))))]
       (bad "inv 3: " type " picked " (:last bag1) " for " k ", which didn't start: it lost its turn"))
     (let [b1 (vr after :voices :bed)
           vibe (library/current-vibe after)]
       (when (and b1 (not= (vr before :current) (vr after :current)) (not= (:cell b1) (:bed vibe)))
         [(bad "inv 1: entering " (:id vibe) " started " (:cell b1) " as its bed, not " (:bed vibe))]))
     (when (not= (handled before event t) (handled before event t))
       ["inv 11: the same state, event and time gave another result"])
     (let [before (update before :recording dissoc :log :next-seq :capture-live)
           after (update after :recording dissoc :log :next-seq :capture-live)]
     (case type
       :vibe/press (check-press before after role t)
       :vibe/release (if (= :watchdog (:reason event))
                       (check-watchdog before event after t)
                       (check-release before after role t false))
       :vibe/release-all (let [roles (for [[r {:keys [src]}] (vr before :held)
                                           :when (or (nil? only) (= only src))]
                                       r)]
                           (concat (mapcat #(check-release before after % t true) roles)
                                   (when (some (set roles) (keys (vr after :held)))
                                     ["release-all kept a hold it should let go of"])))
       nil)))))

(defn- rename [from to] #(if (= from %) to %))

(defn- check-vibe-edit
  [before after]
  (let [ours (set (keep :run (vals (vr before :voices))))
        current (vr before :current)
        old (library/vibe before current)
        new (library/vibe after current)
        refreshed? (and old new (= current (vr after :current)) (not (vr before :estop?)))
        existing (fn [state cells] (set (filter #(grid-layout/chain state %) cells)))
        was (existing before (:fx old))
        now (existing after (:fx new))
        touched (into was now)
        on (fn [state] (into {} (map (fn [[id c]] [(grid-layout/fx-key id) (true? (:active? c))])) (get-in state [:chains :effect-chains])))]
    (concat
     (when (and (vr before :blackout?) (true? (get-in after [:playback :playing?])))
       ["estop-and-blackout R21: an edit lit the stage after BLACKOUT"])
     (for [[cell {:keys [run]}] (get-in before [:playback :active-cues])
           :when (and (not (contains? ours run)) (nil? (get-in after [:playback :active-cues cell])))]
       (bad "inv 4: an edit stopped " cell ", which the vibe layer didn't start"))
     (for [[role {:keys [cell run]}] (vr after :voices)
           :when (and run (not (contains? ours run))
                      (not (may-play? after (library/vibe after (vr after :current)) cell)))]
       (bad "inv 1: an edit started " cell " for " role ", which " (vr after :current) " may not play"))
     (when refreshed?
       (concat
        (for [role [:hit :accent]
              :let [voice (vr before :voices role)]
              :when (and voice (live? before voice) (not (live? after voice)) (may-play? after new (:cell voice)))]
          (bad "an edit of " current " stopped its " role " cue"))
        (for [[role {:keys [cell] :as voice}] (vr after :voices)
              :when (and (live? after voice) (may-play? before old cell) (not (may-play? after new cell)))]
          (bad "07: an edit of " current "'s audience rule left " role " playing " cell ", which it may no longer play"))
        (for [cell (remove was now) :when (not (fx-on? after cell))]
          (bad "an edit gave " current "'s FX set " cell ", which is off"))
        (for [cell (remove now was)
              :when (and (some #{cell} (vr before :fx-on))
                         (not (some #{cell} (vr after :voices :flash :fx)))
                         (fx-on? after cell))]
          (bad "an edit took " cell " out of " current "'s FX set, and it is still on"))
        (let [on-before (on before)]
          (for [[cell on?] (on after)
                :when (and (not (touched cell)) (not= on? (on-before cell false)))]
            (bad "an edit switched " cell ", which " current "'s FX set neither gained nor lost"))))))))

(defn- check-moved
  [before after {:keys [event/type from-col from-row to-col to-row col row]} grid?]
  (let [cells (if grid?
                (fn [vibe] {:hit (get-in vibe [:hit :cells]) :accent (get-in vibe [:accent :cells])
                            :flash [(get-in vibe [:flash :cue])] :bed [(:bed vibe)]})
                (fn [vibe] {:fx (:fx vibe) :flash-fx (get-in vibe [:flash :fx])}))
        layout (if grid? :cues :effects)
        move? (#{:grid/move-cell :effects/move-cell} type)
        from (if move? [from-col from-row] [col row])
        to [to-col to-row]
        gone (cond (not move?) (grid-layout/key-at before layout from)
                   (and (grid-layout/id-at before layout from) (not= from to)) (grid-layout/key-at before layout to))
        expected (fn [xs] (mapv #(when (not= gone %) %) xs))]
    (for [[id vibe] (get-in before [:config :vibes :library])
          [k xs] (cells vibe)
          :let [now (get (cells (get-in after [:config :vibes :library id])) k)
                want (if (#{:flash :bed} k) (expected xs) (vec (remove nil? (expected xs))))]
          :when (not= (vec (remove nil? now)) (vec (remove nil? want)))]
      (bad "inv 10: " type " left " id " " k " as " (pr-str now) ", not " (pr-str want)))))

(defn- check-clock
  [rt]
  (for [[id {:keys [decay-beats hold? ended? timeline? accumulated-beats]}] (:runs rt)
        :when decay-beats
        :let [problem (cond
                        (and hold? ended? (not timeline?)) "a held run ended by decay"
                        (and (not hold?) (not ended?) (>= accumulated-beats decay-beats)) "a let-go run is past its decay")]
        :when problem]
    (bad "inv 8: " problem " " id)))

(defn- track-cycles
  [cycles before after step]
  (let [{:keys [event]} step
        cycles (cond
                 (and (= :grid (:kind step)) (= :grid/move-cell (:event/type event))
                      (get-in before (tg/cue-path before [(:from-col event) (:from-row event)]))
                      (not= [(:from-col event) (:from-row event)] [(:to-col event) (:to-row event)])
                      (not= (get-in before [:chains :cue-chains]) (get-in after [:chains :cue-chains])))
                 (let [from [(:from-col event) (:from-row event)]
                       to [(:to-col event) (:to-row event)]]
                   (update-vals cycles #(update % :picked (fn [p] (set (map (rename from to) (disj p to)))))))

                 (and (= :undo (:kind step)) (not= (doc before) (doc after)))
                 (update-vals cycles #(assoc % :clean? false))

                 :else cycles)]
    (reduce-kv
     (fn [[cycles problems] k bag1]
       (let [bag0 (vr before :bags k)
             c (get cycles k)
             c (if (and c (not= (set (:items bag1)) (:items c))) (assoc c :clean? false :items (set (:items bag1))) c)]
         (if (or (= bag0 bag1) (not (#{:vibe :tick :transport} (:kind step))))
           [(assoc cycles k c) problems]
           (let [pick (:last bag1)]
             (if (or (nil? c) (nil? bag0) (> (:n bag1 0) (:n bag0 0)))
               [(assoc cycles k {:picked #{pick} :items (set (:items bag1)) :clean? true})
                (cond-> problems
                  (and c (:clean? c) (not= (:picked c) (:items c)))
                  (conj (bad "inv 3: bag " k " refilled after playing " (sort (:picked c)) " of " (sort (:items c)))))]
               [(assoc cycles k (update c :picked conj pick))
                (cond-> problems
                  (and (:clean? c) (contains? (:picked c) pick))
                  (conj (bad "inv 3: bag " k " played " pick " twice in one cycle")))])))))
     [cycles []]
     (or (vr after :bags) {}))))

(defn- playing? [state] (true? (get-in state [:playback :playing?])))

(defn- solo-down? [state] (true? (vr state :voices :flash :solo?)))

(defn- wants?
  [state role]
  (let [vibe (library/current-vibe state)]
    (case role
      :bed (may-play? state vibe (:bed vibe))
      :flash (boolean (some->> (get-in vibe [:flash :cue]) (may-play? state vibe)))
      (boolean (seq (pool-of state vibe role))))))

(defn- waits?
  [state role]
  (let [mode (get-in (library/current-vibe state) [role :mode])]
    (and (wants? state role)
         (or (= :bed role) (= :sustain mode) (and (= :gate mode) (some? (vr state :held role)))))))

(defn- asks-of
  [{:keys [vibe-asked?]} before {:keys [event/type role reason]} after]
  (let [changed? (not= (vr before :current) (vr after :current))]
    (cond
      (= :vibe/press type) (when (and (#{:hit :accent :flash} role) (wants? after role)) role)
      (or (= :vibe/select type)
          (and vibe-asked? (= [:vibe/release :vibe nil] [type role reason]))) (when (and changed? (wants? after :bed)) :bed))))

(defn- after-stop
  [{:keys [stopped? asks vibe-asked?] :as world} before {:keys [kind event] :as step} after]
  (let [{:keys [event/type role]} event
        dark? (or (= :transport/stop type) (and (= :vibe/press type) (#{:blackout :estop} role)))
        watching? (and stopped? (not dark?) (not (vr before :estop?)))
        ask (when watching? (asks-of world before event after))
        silenced? (and ask (not= :flash ask) (solo-down? before))
        flash-up? (and (seq asks) (solo-down? before) (not (vr after :voices :flash)) (not= :tick kind))
        lights (cond
                 (and ask (not silenced?)) #{ask}
                 flash-up? (into #{} (filter #(waits? after %)) asks))
        live-role? (fn [r] (and (playing? after) (live? after (vr after :voices r))))
        may-light? (or ask (seq asks) (#{:transport/play :grid/trigger-cell :grid/activate-key} type)
                       (and (= :vibe/press type) (#{:hit :accent :flash} role)))
        runs (set (map :run (vals (get-in before [:playback :active-cues]))))]
    {:world {:stopped? (boolean (and (not (playing? after)) (or stopped? dark?)))
             :asks (cond
                     (or dark? (playing? after) (not stopped?) flash-up?) #{}
                     silenced? (conj asks ask)
                     :else (if (solo-down? after) asks #{}))
             :vibe-asked? (boolean (cond
                                     (or dark? (and (= :vibe/release type) (= :vibe role))) false
                                     (and (= :vibe/press type) (= :vibe role)) true
                                     :else vibe-asked?))}
     :problems
     (when watching?
       (concat
        (when (and (playing? after) (not may-light?))
          [(bad "10: " (or type kind) " lit " (vec (keys (get-in after [:playback :active-cues]))) " after Stop, and nobody pressed for it")])
        (for [r lights :when (not (live-role? r))]
          (bad "11: a press after Stop asked for " r ", and " type " didn't light it"))
        (when (and (playing? after) (not (vr before :blackout?)) (= :vibe kind) (not= :transport/play type))
          (for [[cell {:keys [run]}] (get-in after [:playback :active-cues]) :when (contains? runs run)]
            (bad "10: " type " lit " cell ", which Stop held")))
        (when flash-up?
          (for [[r voice] (vr after :voices)
                :when (and (playing? after) (live? after voice) (not (contains? runs (:run voice))) (not (asks r)))]
            (bad "10: FLASH up lit " r ", which nobody pressed for after Stop")))
        (when (and (= :vibe/release type) (not (playing? after)) (not= :estop role))
          (for [[cell {:keys [run]}] (get-in before [:playback :active-cues])
                :when (and (not-any? #(= run (:run %)) (vals (vr before :voices)))
                           (nil? (get-in after [:playback :active-cues cell])))]
            (bad "10: a release after Stop dropped the held " cell)))))}))

(defn- step!
  [world {:keys [kind event] :as step} dt]
  (let [before (:state world)
        presses (:presses world)
        locked (locked? before)
        stopped world
        world (update world :now + dt)
        t (long (:now world))
        world (case kind
                :tick (tick world (:ticks step))
                :edit (cond-> world (not locked) (update :state edit (:edit step)))
                (assoc world :state (run before event t)))
        after (:state world)
        [cycles cycle-problems] (track-cycles (:cycles world) before after step)
        settled (after-stop stopped before step after)]
    [(assoc (merge world (:world settled)) :cycles cycles :next (:next step) :tick-problems []
            :presses (c-follow-presses presses event before after))
     (concat (check-always after)
             (:problems settled)
             cycle-problems
             (:tick-problems world)
             (check-lock before step after t)
             (case kind
               :vibe (concat (check-vibe-event before event after t presses)
                             (check-rotation before event after t))
               :tick (concat (check-clock (:rt world))
                             (check-stuck-holds after (:now world) (show-time/pulse-view (:rt world)))
                             (when (and (pos? (:tick-changes world 0)) (empty? (:tick-problems world)))
                               (let [changes (- (:id (pulse after :vibe) 0) (:id (pulse before :vibe) 0))]
                                 (when (not= (:tick-changes world) changes)
                                   [(bad "06: a tick step changed the vibe " (:tick-changes world) " times with "
                                         changes " :vibe pulses")]))))
               :vibe-edit (when-not locked (check-vibe-edit before after))
               :grid (when (and (not locked) (#{:grid/move-cell :grid/clear-cell} (:event/type event)))
                       (check-moved before after event true))
               :fx (when-not locked (check-moved before after event false))
               nil))]))

(defn new-world
  "The walk's world before its first step (for engine-soak-test): :presses
   is its record of who pressed what (c-follow-presses)."
  []
  {:state (world-state) :rt show-time/initial-runtime :now 1000.0 :cycles {} :presses {} :stopped? false :asks #{} :vibe-asked? false})

(defn random-step
  "[step dt]: the walk's next step and the ms before it (for engine-soak-test)."
  [^SplittableRandom rng world]
  (let [step (next-step rng world)]
    [step (.nextInt rng (if (:quick? step) 140 300))]))

(defn take-step
  "[world' problems] after step, as the walk takes it (for engine-soak-test)."
  [world step dt]
  (try
    (step! world step dt)
    (catch Throwable e
      [world [(bad "exception: " (.getMessage e))]])))

(defn- walk
  [seed]
  (let [rng (SplittableRandom. (long seed))]
    (loop [world (new-world)
           i 0
           prefix []]
      (when (< i steps)
        (let [[step dt] (random-step rng world)
              prefix (conj prefix (-> step (dissoc :next) (assoc :dt dt)))
              [world' problems] (take-step world step dt)]
          (if-let [problems (seq (remove nil? problems))]
            {:seed seed :step i :problems problems :prefix prefix}
            (recur world' (inc i) prefix)))))))

(defn- replay
  [recorded]
  (loop [world (new-world) i 0 recorded (seq recorded)]
    (when recorded
      (let [step (first recorded)
            [world' problems] (take-step world (dissoc step :dt) (:dt step))]
        (if-let [problems (seq (remove nil? problems))]
          {:step i :problems problems}
          (recur world' (inc i) (next recorded)))))))

(defn- problem-kind
  [problem]
  (first (str/split (str problem) #":")))

(deftest engine-invariants-hold-for-random-events-test
  (doseq [seed seeds]
    (let [failure (walk seed)]
      (when failure
        (let [{shrunk :steps again :failure} (walk/shrink (:prefix failure) replay
                                                          {:same? #(= (problem-kind (first (:problems %1)))
                                                                      (problem-kind (first (:problems %2))))})]
          (println (str "VIBE FUZZ FAILURE, seed " seed " (VIBE_FUZZ_SEED=" seed "), step " (:step failure) ":\n"
                        (str/join "\n" (:problems failure))
                        "\nShortest failing prefix (" (count (:prefix failure)) " steps):\n"
                        (pr-str (:prefix failure))
                        "\nShrunk to " (count shrunk) " steps"
                        (if again (str ", failing with: " (first (:problems again))) ", which didn't fail again when replayed")
                        ":\n" (pr-str shrunk)))))
      (is (nil? failure) (str "seed " seed ": " (first (:problems failure)))))))

(defn- c-take-steps
  [world steps]
  (reduce (fn [[w problems] step]
            (let [[w' more] (take-step w step 10)]
              [w' (into problems (remove nil?) more)]))
          [world []]
          steps))

(defn- c-two-sources
  [holder pulser]
  (let [press (fn [src] {:kind :vibe :event {:event/type :vibe/press :role :hit :src src}})
        [w problems] (c-take-steps (new-world) [(press holder)])
        [w more] (c-take-steps (assoc-in w [:state :config :vibes :library :vibe-1 :hit :cells] []) [(press pulser)])]
    [w (into problems more)]))

(defn- c-release-all-after-two-sources
  [holder pulser only]
  (let [[w problems] (c-two-sources holder pulser)
        s (:state w)]
    (is (= holder (get-in s [:vibe-runtime :held :hit :src])))
    (is (= {:held? true :src pulser} (select-keys (get-in s [:playback :pulses :hit]) [:held? :src])))
    (into problems (second (c-take-steps w [{:kind :vibe :event {:event/type :vibe/release-all :only only}}])))))

(deftest a-pulse-goes-with-its-hold-test
  (doseq [[holder pulser] [[:pad :input] [:input :pad]]]
    (testing (str holder " holds HIT, " pulser " pulses it, and release-all of " pulser)
      (is (empty? (c-release-all-after-two-sources holder pulser pulser))))))

(deftest a-pulse-stays-for-its-own-press-test
  (doseq [[holder pulser] [[:pad :input] [:input :pad]]]
    (testing (str holder " holds HIT, " pulser " pulses it, and release-all of " holder)
      (is (empty? (c-release-all-after-two-sources holder pulser holder))))))
