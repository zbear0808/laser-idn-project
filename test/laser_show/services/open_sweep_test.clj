(ns laser-show.services.open-sweep-test
  "Every number a saved show holds, one per path shape, made ##NaN, ##Inf,
   text or nil, then opened as Open opens it (persistent/apply-loaded-project)
   and played on the show clock. A hand-edited or foreign file can hold any
   of them, and the clock's contract is that a bad value costs at most its
   own cue: no tick may throw, and nothing that darkens every laser
   ([:show-clock], [:routing]) or stops the status and the stuck-key
   watchdog may fail. The fixture is the starter show, the replay fixture's
   show (press, FX, BLACKOUT and automation items), the recorded-show
   fixture's (takes and their spans, lane items, main-lane copies, offsets),
   a show following timecode and one following a CDJ, all chasing, on a
   3-laser rig: a saved field the fixture doesn't hold isn't swept."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.show-time :as show-time]
            [laser-show.app]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.mtc :as mtc]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.rigs :as rigs]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]))

(def ^:private replay-show #uuid "00000000-0000-4000-8000-0000000005f1")
(def ^:private recorded-show #uuid "00000000-0000-4000-8000-0000000005ec")
(def ^:private mtc-show #uuid "00000000-0000-4000-8000-0000000005f2")
(def ^:private cdj-show #uuid "00000000-0000-4000-8000-0000000005f3")
(def ^:private session #uuid "00000000-0000-4000-8000-0000000005d1")
(def ^:private strobe {:title "Strobe" :artist "deadmau5" :duration-ms 637000})

(def ^:private bad-values [##NaN ##Inf "7" nil])

(def ^:private darkening-keys
  "Output-error keys whose failure darkens every laser, or stops the status
   and the stuck-key watchdog."
  #{[:show-clock] [:routing] [:show-clock-status] [:vibe-step]})

(def ^:private tick-times-ns [0 100000000 1000000000 4000000000])

(defn- timeline [extra]
  (model/normalize-timeline-cue
   (merge {:editor-type :timeline
           :tracks [{:id :t :type :track}]
           :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                    :timeline/start 0.0 :timeline/duration 8.0}]}
          extra)))

(defn- base-state []
  (let [rig (rigs/rig-state 3 :groups {1 [:graphics] 3 [:crowd]})
        st (-> (domains/build-initial-state)
               (merge (select-keys rig [:projectors]))
               (update :zone-groups merge (:zone-groups rig))
               starter/apply-starter-cue-chains starter/apply-starter-vibes starter/apply-starter-effects
               (assoc-in [:timing :bpm] 120.0)
               (assoc-in [:chains :shows]
                         (merge {replay-show (model/normalize-timeline-cue
                                              (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn")))
                                 mtc-show (timeline {:name "TC" :timeline/chase :mtc :timeline/tc-start 3600.0
                                                     :timeline/tempo-bpm 120.0 :timeline/length 16.0})
                                 cdj-show (timeline {:name "Strobe" :timeline/chase :djlink :timeline/tempo-bpm 128.0
                                                     :show/anchor-ms 120 :show/track strobe :timeline/length 64.0})}
                                (update-vals (edn/read-string (slurp "test-resources/recorded-shows/recorded-show.edn"))
                                             model/normalize-timeline-cue)))
               (assoc-in [:backend :djlink :session] session))
        ;; The deck plays Strobe, so the CDJ show is matched and driving
        decks {:event/type :djlink/decks :session session :mixer? false :state st :time 0
               :decks {1 {:player 1 :loaded? true :track strobe :playing? true :on-air? true :master? true
                          :caps {:precise? true :metadata? true :beats? true}}}}]
    (:state (events/handle-event-pipeline decks))))

(defn- fold
  "How a path shape holds a map key: a fixture show's id as it is, being a
   kind of its own; other ids, cells and numbers folded."
  [k]
  (cond (integer? k) :i
        (#{replay-show recorded-show mtc-show cdj-show} k) k
        (uuid? k) :id
        (vector? k) :cell
        :else k))

(defn- number-paths
  "[shape path] of every number in x at path: shape is path folded so one
   leaf stands for all its kind (fold), and an element with a :type keeps
   it and its lane (a take's or the main one), being a kind too: a press's
   numbers are swept apart from a clip's, a take lane's from the main
   lane's."
  [x path shape]
  (cond (number? x) [[shape path]]
        (map? x) (mapcat (fn [[k v]] (number-paths v (conj path k) (conj shape (fold k)))) x)
        (vector? x) (mapcat (fn [i v] (number-paths v (conj path i)
                                                    (conj shape (if (and (map? v) (keyword? (:type v)))
                                                                  [(:type v) (contains? v :take-id)]
                                                                  :i))))
                            (range) x)
        :else []))

(defn- play
  "st with every grid cue and every fixture show playing."
  [st]
  (reduce (fn [s [k opts]] (update s :playback cue-timing/activate-cue k (random-uuid) opts))
          st
          (concat (for [cell (keys (get-in st [:chains :cue-chains]))] [cell {}])
                  (for [id [replay-show recorded-show mtc-show cdj-show]] [(shows/play-key id) {:timeline? true :start-beat 0.0}]))))

(defn- trouble
  "What went wrong playing st for the ticks: the first throw out of a tick,
   as its class and the first laser-show frame, or the darkening keys that
   failed; nil when nothing did."
  [st]
  (state/init-state! st)
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (or (some (fn [t]
              (try (show-clock/tick! t) nil
                   (catch Throwable e
                     (str (.getSimpleName (class e)) " at "
                          (first (filter #(str/includes? (str %) "laser_show") (.getStackTrace e)))))))
            tick-times-ns)
      (not-empty (filterv darkening-keys (keys (output-errors/snapshot))))))

(deftest every-saved-number-made-bad-keeps-the-clock-running-test
  (with-redefs [mtc/current (constantly {:state :running :seconds 3602.0 :fps 25})
                djlink/positions (constantly {1 {:ms 2000 :at-ns 0 :pitch 1.0 :playing? true :precise? true}})]
    (try
      (let [base (base-state)
            files (persistent/project-files base)
            swept (into (sorted-map)
                        (for [[f data] files [shape p] (number-paths data [] [])]
                          [(pr-str (into [f] shape)) (into [f] p)]))
            leaves (vals swept)
            failures (for [p leaves b bad-values
                           :let [r (trouble (play (persistent/apply-loaded-project base (assoc-in files p b) "/tmp/x.zip")))]
                           :when r]
                       [p b r])]
        (is (< 80 (count leaves)) "the fixture holds the saved numbers")
        (is (every? (fn [kind] (some #(str/includes? % kind) (keys swept)))
                    ["[:group true]" "[:press true]" "[:press false]" "[:fx true]" "[:fx false]" "[:automation true]"
                     "[:automation false]" "[:blackout true]" "[:blackout false]" ":spans" ":timeline/offset"])
            "every item a pass writes, on a take's lane and the main one, a take's spans and an offset")
        (is (nil? (trouble (play (persistent/apply-loaded-project base files "/tmp/x.zip")))) "the show as saved")
        (is (empty? failures) (str/join "\n" (map pr-str failures)))
        (is (empty? (for [b bad-values
                          :let [r (trouble (play (assoc-in (persistent/apply-loaded-project base files "/tmp/x.zip")
                                                           [:timing :bpm] b)))]
                          :when r]
                      [b r]))
            "a bad BPM in app state, past the one Open reads (persistent/opened-bpm)"))
      (finally
        (output-errors/clear!)
        (show-time/reset-runtime!)))))
