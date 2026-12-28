(ns laser-show.test-support.open-sweep
  "The show the open sweeps make bad: a state holding each kind of saved number
   (base-state), the paths to them (swept-paths, number-paths) and what goes in their
   place (bad-values). laser-show.services.open-sweep-test plays each one, and
   laser-show.views.open-render-sweep-test draws the screen that shows it."
  (:require [clojure.edn :as edn]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.rigs :as rigs]
            [laser-show.test-support.starter :as starter]
            [laser-show.timeline.model :as model]))

(def replay-show
  "base-state's recorded show with vibe pieces: its id."
  #uuid "00000000-0000-4000-8000-0000000005f1")
(def recorded-show
  "base-state's recorded show with takes: its id."
  #uuid "00000000-0000-4000-8000-0000000005ec")
(def mtc-show
  "base-state's show that chases MIDI timecode: its id."
  #uuid "00000000-0000-4000-8000-0000000005f2")
(def cdj-show
  "base-state's show that chases a CDJ: its id."
  #uuid "00000000-0000-4000-8000-0000000005f3")
(def ^:private session #uuid "00000000-0000-4000-8000-0000000005d1")
(def cue-reroute-id
  "The Reroute on base-state's cue at [0 1]."
  #uuid "00000000-0000-4000-8000-0000000005f6")
(def cell-reroute-id
  "The Reroute in base-state's effects cell at [1 3]."
  #uuid "00000000-0000-4000-8000-0000000005f7")
(def ^:private pg-grid-warp-id #uuid "00000000-0000-4000-8000-0000000005f8")

(def ^:private pg-grid-warp
  {:id pg-grid-warp-id :effect-id :grid-warp :enabled? true
   :params {:mesh {:cols 3 :rows 3
                   :points [[-1.0 -1.0] [0.0 -1.0] [1.0 -1.0] [-1.0 0.0] [0.2 0.0] [1.0 0.0] [-1.0 1.0] [0.0 1.0] [1.0 1.0]]}}})

(defn- sweep-reroute [id]
  {:id id :effect-id :reroute :enabled? true
   :params {:table {:auto/left :auto/odd :group/gone :auto/right :auto/right 7 "text" :auto/left}}})
(def ^:private strobe {:title "Strobe" :artist "deadmau5" :duration-ms 637000})

(def bad-values
  "What a sweep puts in a saved number's place: what isn't a finite number, and counts no
   control allows."
  [##NaN ##Inf "7" nil 10000000 1000000000])

(defn- timeline [extra]
  (model/normalize-timeline-cue
   (merge {:editor-type :timeline
           :tracks [{:id :t :type :track}]
           :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                    :timeline/start 0.0 :timeline/duration 8.0}
                   {:id :n :type :note :track-id :t :name "C4" :midi {:note 60 :channel 9 :velocity 100}
                    :timeline/start 8.0 :timeline/duration 1.0}]}
          extra)))

(defn- sweep-ilda-file []
  (ilda-support/load-fixture! "laser-dac-test.ild"))

(defn- sweep-ilda-item [timing]
  (assoc (cue-chains/create-preset-instance :ilda {:params {:file (sweep-ilda-file) :timing timing
                                                            :playback (if (= :beats timing) :hold :loop)}})
         :id (if (= :beats timing) #uuid "5a5a5a5a-0000-0000-0000-0000000001da" #uuid "5a5a5a5a-0000-0000-0000-0000000000da")))

(defn base-state
  "A state with a rig of three lasers, the starter cues, effects and vibes, and a cue, a
   cell or a show for each kind of saved number; no app needs to run."
  []
  (let [rig (rigs/rig-state 3 :groups {1 [:graphics] 3 [:crowd]})
        st (-> (domains/build-initial-state)
               (merge (select-keys rig [:projectors]))
               (assoc-in [:projectors :p1 :lead-ms] 40)
               (update :zone-groups merge (:zone-groups rig))
               starter/apply-starter-cue-chains starter/apply-starter-vibes starter/apply-starter-effects
               (assoc-in [:timing :bpm] 120.0)
               (assoc-in [:grid :one-at-a-time] #{0 2})
               (tg/with-cue [0 1]
                         {:items [(cue-chains/create-preset-instance
                                   :circle {:effects [{:id #uuid "5a5a5a5a-0000-0000-0000-000000000002" :effect-id :reveal
                                                       :enabled? true
                                                       :params {:start {:type :sine :min 0.0 :period 1.0
                                                                        :max {:type :triangle :min 0.1 :max 0.3 :period 2.0}}
                                                                :offset 0.25 :along :stroke
                                                                :end {:type :sawtooth :min 0.0 :period 4.0
                                                                      :max {:type :midi :channel 1 :cc 9 :min 0.0 :max 1.0}}}}
                                                      {:id #uuid "5a5a5a5a-0000-0000-0000-000000000003" :effect-id :clip
                                                       :enabled? true
                                                       :params {:x-min -0.5 :x-max 0.5 :y-min -1.0 :y-max 0.6 :mode :outside}
                                                       :keyframe-modulator {:enabled? true :driver :time :period 2.0
                                                                            :time-unit :beats :loop-mode :loop
                                                                            :edge-behavior :clamp :normalize? true
                                                                            :keyframes [{:position 0.0 :params {:x-min -0.5 :y-max 0.6 :mode :outside}}
                                                                                        {:position 1.0 :params {:x-min 0.2 :y-max -0.4 :mode :outside}}]}}]})
                                  (cue-chains/create-preset-instance
                                   :circle {:effects [{:id #uuid "5a5a5a5a-0000-0000-0000-000000000001" :effect-id :translate
                                                       :enabled? true :params {:x 0.0 :y 0.0}
                                                       :keyframe-modulator {:enabled? true :driver :time :period 2.0
                                                                            :time-unit :beats :loop-mode :loop
                                                                            :edge-behavior :clamp :normalize? true
                                                                            :keyframes [{:position 0.0 :params {:x 0.0}}
                                                                                        {:position 1.0 :params {:x 0.5}}]}}]})]
                          :speed 1.5
                          :reroutes [(sweep-reroute cue-reroute-id)]})
               (tg/with-cue [2 2] {:items [(sweep-ilda-item :fps)]})
               (assoc-in [:chains :projector-effects :p1] {:items [pg-grid-warp]})
               (tg/with-cue [3 2] {:items [(cue-chains/create-preset-instance :circle)]
                                                      :target-steps {:rows [:auto/left :graphics :crowd]
                                                                     :steps [[:auto/left] [] [:graphics :crowd]]
                                                                     :rate 2.0 :offset 1.0 :step-on :clock :clock :cue
                                                                     :restart-on :own}})
               (tg/with-cue [6 5] {:items [(cue-chains/create-preset-instance
                                                               :text {:params {:text "SWEEP" :font :simplex :motion :scroll :scroll-speed 0.5 :window 1.5}})]
                                                      :speed {:type :macro :slot :slider-2 :min 0.5 :max 2.0 :default 0.5}})
               (tg/with-cue [6 6] {:items [(cue-chains/create-preset-instance
                                                               :abstract {:params {:mix 0.5 :x2-freq -2 :phase-2-speed 0.25 :decay 0.5}})]})
               (tg/with-cue [6 7] {:items [(cue-chains/create-preset-instance
                                                               :abstraction {:params {:b1-m-amp 0.25 :b1-blank :falling :b2-x-mode :multiplier
                                                                                      :b2-x-ofs 0.01 :rot-x-speed 30.0 :use-z? true :mirror-x? true}})]})
               (tg/with-cue [7 5] {:items [(cue-chains/create-preset-instance :star)
                                           (cue-chains/create-preset-instance :beam-fan)]})
               (tg/with-fx [5 5]
                         {:active? true :items [{:id #uuid "5a5a5a5a-0000-0000-0000-000000000002" :effect-id :set-color
                                                 :enabled? true :params {:red 1.0 :green 0.0 :blue 0.0}
                                                 :keyframe-modulator {:enabled? true :driver :point-index :period 4.0
                                                                      :time-unit :beats :loop-mode :loop
                                                                      :edge-behavior :clamp :normalize? true
                                                                      :repeats 2.0 :scroll 0.5
                                                                      :keyframes [{:position 0.0 :params {:red 1.0 :green 0.0 :blue 0.0}}
                                                                                  {:position 1.0 :params {:red 0.0 :green 0.0 :blue 1.0}}]}}]})
               (tg/with-fx [1 3]
                         {:active? true :items [(sweep-reroute cell-reroute-id)]})
               (assoc-in [:chains :shows]
                         (merge {replay-show (model/normalize-timeline-cue
                                              (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn")))
                                 mtc-show (timeline {:name "TC" :timeline/chase :mtc :timeline/tc-start 3600.0 :timeline/tc-fps 25
                                                     :timeline/tempo-bpm 120.0 :timeline/length 16.0})
                                 cdj-show (timeline {:name "Strobe" :timeline/chase :djlink :timeline/tempo-bpm 128.0
                                                     :show/anchor-ms 120 :show/track strobe :timeline/length 64.0
                                                     :items [(assoc (sweep-ilda-item :beats) :track-id :t
                                                                    :timeline/start 0.0 :timeline/duration 8.0)]})}
                                (update-vals (edn/read-string (slurp "test-resources/recorded-shows/recorded-show.edn"))
                                             model/normalize-timeline-cue)))
               (assoc-in [:backend :djlink :session] session))
        decks {:event/type :djlink/decks :session session :mixer? false :state st :time 0
               :decks {1 {:player 1 :loaded? true :track strobe :playing? true :on-air? true :master? true
                          :caps {:precise? true :metadata? true :beats? true}}}}]
    (:state (events/handle-event-pipeline decks))))

(defn- fold
  [k]
  (cond (integer? k) :i
        (#{replay-show recorded-show mtc-show cdj-show} k) k
        (uuid? k) :id
        (vector? k) :cell
        :else k))

(defn number-paths
  "[[shape path] …] of every number in x, shape the path with ids and indexes folded."
  [x path shape]
  (cond (number? x) [[shape path]]
        (map? x) (mapcat (fn [[k v]] (number-paths v (conj path k) (conj shape (fold k)))) x)
        (vector? x) (mapcat (fn [i v] (number-paths v (conj path i)
                                                    (conj shape (if (and (map? v) (keyword? (:type v)))
                                                                  [(:type v) (contains? v :take-id)]
                                                                  :i))))
                            (range) x)
        :else []))

(defn swept-paths
  "{shape path}: one path to a number per path shape in files, persistent/project-files' map."
  [files]
  (into (sorted-map)
        (for [[f data] files [shape p] (number-paths data [] [])]
          [(pr-str (into [f] shape)) (into [f] p)])))
