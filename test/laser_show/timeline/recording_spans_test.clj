(ns laser-show.timeline.recording-spans-test
  "What the timeline editor's overlay draws of a pass while it records
   (laser-show.timeline.recording's pass-spans, pass-view-spans and
   draw-passes; 02-record.md §4 Views, 02a §7): the items the pass's write
   gives, at the same starts and lengths, on the same tracks; only what is
   in view; each entry folded once as the log grows, never the whole log
   on every tick; and each pass drawn until app state has written it.

   The random passes come from (walk/seeds \"RECORD_SPANS_FUZZ\" …):
   RECORD_SPANS_FUZZ_SEED=<seed> for one, RECORD_SPANS_FUZZ_SEEDS=<n> for 1
   to n. A failure prints the seed and its events, shrunk."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.replay :as replay])
  (:import [java.util SplittableRandom]))

(def ^:private sp-s1 #uuid "00000000-0000-4000-8000-0000000005e1")
(def ^:private sp-hit #uuid "00000000-0000-4000-8000-0000000000a1")
(def ^:private sp-vibe #uuid "00000000-0000-4000-8000-0000000000a2")
(def ^:private sp-look #uuid "00000000-0000-4000-8000-0000000000a3")
(def ^:private sp-rec #uuid "00000000-0000-4000-8000-0000000000e1")

(def ^:private sp-shape-cue
  {:items [{:type :preset :preset-id :circle :enabled? true}]})

(def ^:private sp-show
  {:name "S1" :editor-type :timeline
   :tracks [{:id #uuid "00000000-0000-4000-8000-0000000000f0" :type :track :name "Intro"}
            {:id #uuid "00000000-0000-4000-8000-0000000000f9" :type :group :name "Performance"
             :items [{:id sp-hit :type :track :name "HIT" :record {:input #{:hit :flash}}}
                     {:id sp-vibe :type :track :name "VIBE" :record {:input #{:vibe :blackout}}}
                     {:id sp-look :type :track :name "LOOK" :record {:input #{:fx}}}]}]
   :items [{:id #uuid "00000000-0000-4000-8000-000000000a00" :type :preset :preset-id :circle :enabled? true
            :track-id #uuid "00000000-0000-4000-8000-0000000000f0" :timeline/start 0.0 :timeline/duration 32.0}]})

(defn- sp-run
  "state after event through the pipeline and what it dispatches inline."
  [state event t]
  (let [effects (events/handle-event-pipeline (assoc event :state state :time t))
        s (or (:state effects) state)]
    (if-let [d (:dispatch effects)]
      (sp-run s d t)
      s)))

(defn- sp-world
  "The starter cues and vibes, beds [0 1] (Shapes) and [1 1] (Lines),
   Lines' look the Scale in [0 3], show s1 open with HIT (and FLASH), VIBE
   (and BLACKOUT) and LOOK armed, Shapes current."
  []
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-vibes)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
      (assoc-in [:chains :cue-chains [0 1]] (assoc sp-shape-cue :name "Pad"))
      (assoc-in [:chains :cue-chains [1 1]] (assoc sp-shape-cue :name "Wash"))
      (assoc-in [:chains :cue-chains [2 0] :target] :zone/a)
      (assoc-in [:grid :column-targets 0] :zone/b)
      (assoc-in [:config :vibes :library :vibe-1 :bed] [0 1])
      (assoc-in [:config :vibes :library :vibe-2 :bed] [1 1])
      (assoc-in [:chains :effect-chains [0 3]] {:name "Grow" :items [{:id :grow :effect-id :scale :enabled? true :params {}}] :active? false})
      (assoc-in [:config :vibes :library :vibe-2 :fx] [[0 3]])
      (assoc-in [:chains :shows sp-s1] (model/normalize-timeline-cue sp-show))
      (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id sp-s1})
      (assoc-in [:recording :armed sp-s1] #{sp-hit sp-vibe sp-look})
      (sp-run {:event/type :vibe/select :vibe :vibe-1} 99000)))

(defn- sp-entry [seq t m] (merge {:seq seq :t t} m))

(defn- sp-section-7-2
  "02 §7.2's session and log, by hand: v1's bed r0 open at the start, a
   HIT tap at 8.5 decaying to 9.536, the change to v2 at 10.2 (its look's
   [0 3] on), BLACKOUT at 12.0 and its release at 14.0, Stop at 16.0."
  []
  (let [w (sp-world)
        bed0 (recording/voice-entry w :bed {:cell [0 1] :run :r0})
        hit (-> (recording/voice-entry w :hit {:cell [2 0] :run :r1 :mode :decay}) (assoc :vibe :vibe-1 :vibe-name "Shapes"))
        bed2 (assoc (recording/voice-entry w :bed {:cell [1 1] :run :r2}) :vibe :vibe-2 :vibe-name "Lines")
        bed3 (assoc bed2 :run :r3)
        chain (get-in w [:chains :effect-chains [0 3]])
        sess {:id sp-rec :show-id sp-s1 :key [:show sp-s1] :mode :replace
              :routes {:hit #{sp-hit} :vibe #{sp-vibe} :blackout #{sp-vibe} :fx #{sp-look}}
              :open {:r0 (assoc bed0 :vibe :vibe-1 :vibe-name "Shapes")} :open-press {} :dark? false :look {} :next-pass 1}
        log [(sp-entry 1 100550 {:kind :press :role :hit :src :input :vibe :vibe-1})
             (sp-entry 2 100550 (assoc hit :kind :voice-start :cause 1))
             (sp-entry 3 100610 {:kind :release :role :hit})
             (sp-entry 4 101068 {:kind :voice-end :run :r1})
             (sp-entry 5 101400 {:kind :vibe-change :to :vibe-2 :from :vibe-1 :src :pad})
             (sp-entry 6 101400 {:kind :voice-end :run :r0})
             (sp-entry 7 101400 (assoc bed2 :kind :voice-start :cause 5))
             (sp-entry 8 101400 {:kind :fx-on :cell [0 3] :by :set :chain chain :vibe :vibe-2 :vibe-name "Lines" :cause 5})
             (sp-entry 9 102300 {:kind :blackout :on? true})
             (sp-entry 10 102300 {:kind :voice-end :run :r2})
             (sp-entry 11 102300 {:kind :fx-off :cell [0 3] :vibe :vibe-2 :vibe-name "Lines" :cause 9})
             (sp-entry 12 103300 {:kind :blackout :on? false})
             (sp-entry 13 103300 (assoc bed3 :kind :voice-start :cause 12))
             (sp-entry 14 103300 {:kind :fx-on :cell [0 3] :by :set :chain chain :vibe :vibe-2 :vibe-name "Lines" :cause 12})]
        report {:event/type :recording/pass-ended :session sp-rec :show-id sp-s1 :pass 1
                :span [8.0 16.0] :loop? false :ended :stop :last? true
                :stamps {1 8.5 2 8.5 3 8.62 4 9.536 5 10.2 6 10.2 7 10.2 8 10.2 9 12.0 10 12.0 11 12.0 12 14.0 13 14.0 14 14.0}
                :offsets {:r0 37.25} :beat-offset 56.0 :samples {}}]
    {:world (-> w (assoc-in [:recording :session] sess) (assoc-in [:recording :log] log))
     :sess sess :log log :report report}))

(defn- sp-shape
  "What the lanes draw of an item: its type, start, length, name, offset,
   how many effects it holds, and an :automation item's slot and points."
  [x]
  [(:type x) (:timeline/start x) (:timeline/duration x) (:name x) (:timeline/offset x) (some-> (:effects x) count)
   (:slot x) (:points x)])

(defn- sp-shapes [xs] (sort-by pr-str (map sp-shape xs)))

(defn- sp-by-role
  "{role shapes} of spans (or pass-takes' :by-role)."
  [by-role]
  (into {} (map (fn [[role xs]] [role (sp-shapes xs)])) by-role))

(defn- sp-on-tracks
  "{track-id shapes}: spans on the tracks routes sends their roles to,
   those of leaves only, as the pass's write lays them."
  [spans routes leaves]
  (reduce (fn [m sp]
            (reduce #(update %1 %2 (fnil conj []) (sp-shape sp)) m (filter leaves (get routes (:role sp)))))
          {}
          spans))

(defn- sp-written
  "{track-id shapes}: what the main lanes of show got from pass n of
   session sid (its copies)."
  [show sid n]
  (reduce (fn [m it]
            (if (and (:take/source it) (= sid (get-in it [:recorded :session])) (= n (get-in it [:recorded :pass])))
              (update m (:track-id it) (fnil conj []) (sp-shape it))
              m))
          {}
          (:items show)))

(defn- sp-sorted-vals [m] (into {} (map (fn [[k v]] [k (sort-by pr-str v)])) m))

(defn- sp-leaves [show]
  (into #{} (comp (filter model/leaf-track?) (map :id))
        (tree-seq model/track-group? #(:items % []) {:type :group :items (:tracks show)})))


;; A pass's spans are its items

(deftest spans-are-the-items-the-pass-writes-test
  (let [{:keys [world sess log report]} (sp-section-7-2)
        spans (recording/pass-spans sess log report)]
    (testing "the same items, role by role, as pass-takes gives"
      (is (= (sp-by-role (:by-role (recording/pass-takes sess log report)))
             (sp-by-role (group-by :role spans)))))
    (testing "in beats, as stamped: the HIT's clip from its press to its decay's end, the press a tick at 8.5"
      (let [hit (sort-by (juxt :timeline/start :type) (filter #(= :hit (:role %)) spans))]
        (is (= [[:group 8.5 (- 9.536 8.5) "Shapes · Cue 3.1"] [:press 8.5 (- 8.62 8.5) nil]]
               (mapv (juxt :type :timeline/start :timeline/duration :name) hit)))))
    (testing "each on the tracks the write lays its role on, at the same start and length"
      (let [state (:state (recording/write-pass world report))
            show (get-in state [:chains :shows sp-s1])]
        (is (= (sp-sorted-vals (sp-written show sp-rec 1))
               (sp-sorted-vals (sp-on-tracks spans (:routes sess) (sp-leaves show)))))
        (is (= #{sp-hit sp-vibe sp-look} (set (keys (sp-written show sp-rec 1)))))))))


;; Random passes: pass-spans and pass-takes agree

(defn- sp-pick [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(defn- sp-chance? [^SplittableRandom rng p] (< (.nextDouble rng) (double p)))

(def ^:private sp-chains
  [{:name "Grow" :items [{:id :grow :effect-id :scale :enabled? true :params {}}]}
   {:name "" :items [{:id :hue :effect-id :hue-shift :enabled? true :params {}}
                     {:id :dim :effect-id :intensity :enabled? true :params {}}]}
   {:name "Empty" :items []}])

(def ^:private sp-cues
  [(assoc sp-shape-cue :name "Hit")
   (assoc sp-shape-cue :name "")
   (assoc sp-shape-cue :name "Zoned" :zone-patterns [{:effect-id :zone-chase :enabled? true}])])

(defn- sp-voice [rng voice run]
  {:kind :voice-start :voice voice :role (if (= :bed voice) :vibe voice) :run run
   :cell [(.nextInt ^SplittableRandom rng 4) (.nextInt ^SplittableRandom rng 3)]
   :cue (sp-pick rng sp-cues) :vibe :vibe-1 :vibe-name (sp-pick rng ["Shapes" nil]) :target :all})

(defn- sp-random-events
  "n random events, each [stamp entries]: entries pass-takes takes (presses,
   releases, voices starting and ending, vibe changes, BLACKOUT, the look's
   cells), numbered from 1, every entry of an event at its stamp. The
   stamps rise from 8.0, now and then one dated back, lying less than
   max-dip beats before the latest (1.9 by default: an input late by up to
   250 ms is less than 2.5 beats behind at 600 BPM); the first few, and now
   and then a later one, are logged before the pass opened (nil)."
  ([rng n] (sp-random-events rng n 1.9))
  ([^SplittableRandom rng n max-dip]
   (loop [i 0 sq 1 beat 8.0 top 8.0 runs [] dark? false looks #{} out []]
     (if (= i n)
       out
       (let [early? (or (< i (.nextInt rng 3)) (sp-chance? rng 0.03))
             b (cond early? nil
                     (sp-chance? rng 0.1) (max 8.0 (- top (* (double max-dip) (.nextDouble rng))))
                     :else (+ beat (* 0.4 (.nextDouble rng))))
             run-of (fn [k] (keyword (str "r" k)))
             pick-run (fn [] (when (seq runs) (first (sp-pick rng runs))))
             role (sp-pick rng [:hit :accent :flash])
             es (case (.nextInt rng 9)
                  0 (cond-> [{:kind :press :role role :src :input :vibe :vibe-1}]
                      (sp-chance? rng 0.7) (conj (assoc (sp-voice rng role (run-of sq)) :cause sq))
                      (sp-chance? rng 0.3) (into (keep (fn [[r v]] (when (= v role) {:kind :voice-end :run r})) runs)))
                  1 (cond-> [{:kind :release :role role}]
                      (sp-chance? rng 0.2) (into (keep (fn [[r v]] (when (= v role) {:kind :voice-end :run r})) runs)))
                  2 [{:kind :voice-end :run (or (when-not (sp-chance? rng 0.05) (pick-run)) :nobody)}]
                  3 (cond-> [{:kind :vibe-change :to :vibe-2 :from :vibe-1 :src :pad}]
                      true (into (keep (fn [[r v]] (when (= v :bed) {:kind :voice-end :run r})) runs))
                      true (conj (assoc (sp-voice rng :bed (run-of sq)) :cause sq))
                      (seq looks) (conj {:kind :fx-off :cell (first looks) :vibe :vibe-2 :vibe-name "Lines" :cause sq})
                      (sp-chance? rng 0.8) (conj {:kind :fx-on :cell [(.nextInt rng 3) 3] :by :set :chain (sp-pick rng sp-chains)
                                                  :vibe :vibe-2 :vibe-name (sp-pick rng ["Lines" nil]) :cause sq}))
                  4 (cond-> [{:kind :blackout :on? (not dark?)}]
                      (sp-chance? rng 0.5) (into (map (fn [[r]] {:kind :voice-end :run r}) runs)))
                  5 [(if (and (seq looks) (sp-chance? rng 0.5))
                       {:kind :fx-off :cell (first looks) :vibe :vibe-1 :vibe-name "Shapes"}
                       {:kind :fx-on :cell [(.nextInt rng 3) 3] :by (sp-pick rng [:set :flash]) :chain (sp-pick rng sp-chains)
                        :vibe :vibe-1 :vibe-name "Shapes"})]
                  6 [(if-let [r (pick-run)] (assoc (sp-voice rng :hit r) :cause sq) {:kind :release :role role})]
                  7 [{:kind :blackout :on? (sp-chance? rng 0.5)}]
                  8 [{:kind :no-such-kind :cell [(.nextInt rng 4) (.nextInt rng 4)] :role role}])
             es (into [] (map-indexed (fn [k e] (cond-> (assoc e :seq (+ sq k) :t (* 10 i))
                                                   (and (#{:fx-on :fx-off} (:kind e)) (not (:cause e))) (assoc :cause (+ sq k)))))
                      es)
             runs (reduce (fn [rs e] (case (:kind e)
                                       :voice-start (if (some #(= (:run e) (first %)) rs) rs (conj rs [(:run e) (:voice e)]))
                                       :voice-end (filterv #(not= (:run e) (first %)) rs)
                                       rs))
                          runs es)
             dark? (reduce (fn [d e] (if (= :blackout (:kind e)) (:on? e) d)) dark? es)
             looks (reduce (fn [ls e] (case (:kind e) :fx-on (conj ls (:cell e)) :fx-off (disj ls (:cell e)) ls)) looks es)]
         (recur (inc i) (+ sq (count es)) (if b (max beat b) beat) (if b (max top b) top) runs dark? looks
                (conj out [b es])))))))

(defn- sp-random-carry
  "What a random session carries open into its pass: voices, holds, the
   dark and look cells."
  [^SplittableRandom rng]
  {:open (into {} (keep (fn [k] (when (sp-chance? rng 0.5)
                                  [(keyword (str "c" k)) (dissoc (sp-voice rng (sp-pick rng [:hit :bed]) (keyword (str "c" k))) :kind)])))
               (range 2))
   :open-press (into {} (keep (fn [r] (when (sp-chance? rng 0.3) [r {:src :input :vibe :vibe-1}]))) [:hit :flash])
   :dark? (sp-chance? rng 0.3)
   :look (into {} (keep (fn [k] (when (sp-chance? rng 0.4)
                                  [[k 3] {:by :set :chain (sp-pick rng sp-chains) :vibe :vibe-1 :vibe-name "Shapes"}])))
               (range 2))})

(defn- sp-pass-of
  "{:sess :log :report} of a carry and events."
  [carry events]
  (let [log (into [] (mapcat second) events)
        stamps (into {} (mapcat (fn [[b es]] (map (fn [e] [(:seq e) b]) es))) events)
        top (reduce max 8.0 (keep first events))]
    {:sess (merge {:id sp-rec :show-id sp-s1 :mode :replace :next-pass 1
                   :routes {:hit #{sp-hit} :accent #{sp-hit} :flash #{sp-hit} :vibe #{sp-vibe} :blackout #{sp-vibe} :fx #{sp-look}
                            :fader-1 #{sp-look} :fader-2 #{sp-hit}}}
                  carry)
     :log log
     :report {:session sp-rec :pass 1 :span [8.0 (+ top 0.75)] :stamps stamps
              :offsets (into {} (map (fn [r] [r 3.25])) (keys (:open carry))) :beat-offset 0.0 :samples {}}}))

(defn- sp-random-samples
  "What the clock sampled of each fader over a pass from 8.0 to e: now and
   then nothing, one held still, or one moving, a sample now and then not
   finite, the last at e as the clock's close adds it."
  [^SplittableRandom rng e]
  (into {}
        (keep (fn [slot]
                (case (.nextInt rng 3)
                  0 nil
                  1 [slot [[8.0 0.4] [e 0.4]]]
                  [slot (let [n (+ 2 (.nextInt rng 40))
                              pts (mapv (fn [i] [(+ 8.0 (* (- (double e) 8.0) (/ (double i) n)))
                                                 (if (sp-chance? rng 0.05) ##NaN (* 1.2 (- (.nextDouble rng) 0.1)))])
                                        (range n))]
                          (conj pts [e (second (peek pts))]))])))
        [:slider-1 :slider-2]))

(defn- sp-disagreement
  "Where pass-spans and pass-takes disagree on carry, events and the
   faders' samples, or nil."
  [carry events samples]
  (let [{:keys [sess log report]} (sp-pass-of carry events)
        report (assoc report :samples samples)
        want (sp-by-role (:by-role (recording/pass-takes sess log report)))
        got (sp-by-role (group-by :role (recording/pass-spans sess log report)))]
    (when (not= want got)
      {:pass-takes want :pass-spans got})))

(defn- sp-agreement-checks
  "trials random passes a seed, their late stamps up to max-dip beats
   behind, each pass-spans against pass-takes; a failure shrunk."
  [trials max-dip]
  (doseq [seed (walk/seeds "RECORD_SPANS_FUZZ" [20261204 7 4242])]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [trial trials]
        (let [carry (sp-random-carry rng)
              events (sp-random-events rng (+ 5 (.nextInt rng 60)) max-dip)
              samples (sp-random-samples rng (second (:span (:report (sp-pass-of carry events)))))
              failure (sp-disagreement carry events samples)]
          (is (nil? failure)
              (when failure
                (let [{:keys [steps]} (walk/shrink events #(sp-disagreement carry % samples))]
                  (str "seed " seed ", trial " trial ": pass-spans and pass-takes disagree\n"
                       "carry " (pr-str carry) "\nsamples " (pr-str samples) "\nevents, shrunk " (pr-str steps)
                       "\n" (pr-str (sp-disagreement carry steps samples)) "\nfirst " (pr-str failure))))))))))

(deftest spans-agree-with-pass-takes-test
  (sp-agreement-checks 40 1.9))

(deftest spans-agree-up-to-the-fastest-tempo-test
  (testing "a late input's stamp can lie 250 ms behind: 4.16 beats at 999 BPM, a show's fastest locked tempo"
    (sp-agreement-checks 40 4.1)))


(deftest an-entry-kind-neither-knows-is-ignored-alike-test
  (let [{:keys [sess log report]} (sp-section-7-2)
        odd [{:seq 15 :t 0 :kind :no-such-kind :cell [0 0] :role :hit}
             {:seq 16 :t 0 :kind :no-such-kind :cell [1 0] :role :vibe}]
        log' (into log odd)
        report' (update report :stamps assoc 15 11.0 16 nil)]
    (is (= (sp-by-role (:by-role (recording/pass-takes sess log report)))
           (sp-by-role (:by-role (recording/pass-takes sess log' report'))))
        "pass-takes passes over a kind it doesn't know, stamped or carried")
    (is (= (sp-shapes (recording/pass-spans sess log report))
           (sp-shapes (recording/pass-spans sess log' report')))
        "and so does the overlay's fold")))


;; Only what is in view

(defn- sp-long-pass
  "A ten-minute pass at 120 BPM, a HIT tapped every half beat: about
   10,000 entries."
  [n]
  (let [cue (assoc sp-shape-cue :name "Hit")
        events (mapv (fn [i]
                       (let [q (inc (* 4 i)) b (+ 8.0 (* 0.5 i)) r (keyword (str "h" i))]
                         [[b [{:seq q :t i :kind :press :role :hit :src :input :vibe :vibe-1}
                              {:seq (+ q 1) :t i :kind :voice-start :voice :hit :role :hit :run r :cell [2 0] :cue cue
                               :vibe :vibe-1 :vibe-name "Shapes" :target :all :cause q}]]
                          [(+ b 0.1) [{:seq (+ q 2) :t i :kind :release :role :hit}]]
                          [(+ b 0.45) [{:seq (+ q 3) :t i :kind :voice-end :run r}]]]))
                     (range n))]
    (sp-pass-of {:open {} :open-press {} :dark? false :look {}} (into [] cat events))))

(deftest view-spans-are-the-spans-in-view-test
  (let [{:keys [sess log report]} (sp-long-pass 600)
        {[s e] :span} report
        [_ passes] (recording/draw-passes nil {:session sess :log log :written #{}}
                                          {:session sp-rec :current nil :stamped-to (:seq (peek log))
                                           :reports {1 report}}
                                          nil)
        {:keys [acc end]} (first passes)
        all (recording/pass-view-spans acc ##-Inf ##Inf end)
        rng (SplittableRandom. 20261204)]
    (is (= e end))
    (is (= (sp-shapes (recording/pass-spans sess log report)) (sp-shapes all)))
    (dotimes [_ 200]
      (let [b0 (+ (- s 4.0) (* (.nextDouble rng) (+ 8.0 (- e s))))
            b1 (+ b0 (* 40.0 (.nextDouble rng)))
            seen (recording/pass-view-spans acc b0 b1 end)]
        (is (= (sp-shapes (filter #(and (< (:timeline/start %) b1) (> (+ (:timeline/start %) (:timeline/duration %)) b0)) all))
               (sp-shapes seen))
            (str "view " [b0 b1]))))))

(defn- sp-with-gaps
  "events with a gap of 10 to 40 beats, in which nothing is logged, before
   now and then one of them: its stamp and every later one moved on by it
   (a nil stamp stays nil), so stamps still lie at most as far before an
   earlier one as they did."
  [^SplittableRandom rng events]
  (first (reduce (fn [[out off] [b es]]
                   (let [off (if (sp-chance? rng 0.15) (+ (double off) 10.0 (* 30.0 (.nextDouble rng))) off)]
                     [(conj out [(when b (+ (double b) (double off))) es]) off]))
                 [[] 0.0]
                 events)))

(defn- sp-acc-of
  "The fold of the pass of carry and events, closed, and its end."
  [carry events]
  (let [{:keys [sess log report]} (sp-pass-of carry events)
        [_ [{:keys [acc end]}]] (recording/draw-passes nil {:session sess :log log :written #{}}
                                                       {:session sp-rec :current nil :stamped-to (:seq (peek log) 0)
                                                        :reports {1 report}}
                                                       nil)]
    [acc end (:span report)]))

(defn- sp-view-miss
  "How pass-view-spans of the pass of carry and events, in view [b0 b1],
   differs from the pass's spans that lie there, or nil."
  [carry events [b0 b1]]
  (let [[acc end] (sp-acc-of carry events)
        all (recording/pass-view-spans acc ##-Inf ##Inf end)
        want (sp-shapes (filter #(and (< (:timeline/start %) b1) (> (+ (:timeline/start %) (:timeline/duration %)) b0)) all))
        got (sp-shapes (recording/pass-view-spans acc b0 b1 end))]
    (when (not= want got)
      {:view [b0 b1] :missing (remove (set got) want) :extra (remove (set want) got)})))

(deftest view-spans-of-random-passes-with-gaps-test
  (doseq [seed (walk/seeds "RECORD_SPANS_FUZZ" [20261204 7 4242])]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [trial 30]
        (let [carry (sp-random-carry rng)
              events (sp-with-gaps rng (sp-random-events rng (+ 5 (.nextInt rng 60))))
              [_ _ [s e]] (sp-acc-of carry events)
              views (repeatedly 100 #(let [b0 (+ (- (double s) 4.0) (* (.nextDouble rng) (+ 8.0 (- (double e) (double s)))))]
                                       [b0 (+ b0 (* 40.0 (.nextDouble rng)))]))
              misses (keep #(sp-view-miss carry events %) views)]
          (is (empty? misses)
              (when-let [{:keys [view]} (first misses)]
                (let [{:keys [steps]} (walk/shrink events #(sp-view-miss carry % view))]
                  (str "seed " seed ", trial " trial ": " (count misses) " of 100 views wrong; view " (pr-str view)
                       "\ncarry " (pr-str carry) "\nevents, shrunk " (pr-str steps)
                       "\n" (pr-str (sp-view-miss carry steps view)))))))))))


;; Folded once, entry by entry

(defn- sp-counting
  "[what f gives, how many times it called the fold's private fn v] (v
   wrapped as it is: sp-end returns a primitive double)."
  [v f]
  (let [n (atom 0)
        orig @v
        counted (if (= v #'recording/sp-end)
                  (fn ^double [span] (swap! n inc) (double (orig span)))
                  (fn [& args] (swap! n inc) (apply orig args)))]
    [(with-redefs-fn {v counted} f) @n]))

(deftest a-long-pass-folds-each-entry-once-test
  (let [{:keys [sess log report]} (sp-long-pass 2500)
        rec {:session sp-rec :current 1 :stamped-to (:seq (peek log))
             :passes {1 {:start 8.0 :start-ms 0.0 :stamps (:stamps report) :offsets {}}}}
        app {:session sess :log log :written #{}}
        [cache [p]] (recording/draw-passes nil app rec 1258.0)
        [cache2 [p2]] (recording/draw-passes cache app rec 1258.1)]
    (is (= 10000 (count log)))
    (is (identical? (:acc p) (:acc p2)) "a tick with nothing new folds nothing")
    (is (= 1258.1 (:end p2)) "the open pass ends at the playhead")
    (let [[in-view ends] (sp-counting #'recording/sp-end #(recording/pass-view-spans (:acc p2) 1242.0 1258.0 1258.1))]
      (is (= 64 (count in-view)) "the 32 HITs in the view, a clip and a press each")
      (is (< ends 400) (str "found reading " ends " spans' ends: those near the view, not the pass's 5,000 (a scan reads 10,000)")))
    (testing "a new entry is folded on its own"
      (let [e {:seq 10001 :t 0 :kind :press :role :hit :src :input :vibe :vibe-1}
            [[_ [p3]] folded] (sp-counting #'recording/sp-step
                                           #(recording/draw-passes cache2 (assoc app :log (conj log e))
                                                                   (-> rec (assoc :stamped-to 10001) (assoc-in [:passes 1 :stamps 10001] 1258.2))
                                                                   1258.3))
            open (filter :open? (recording/pass-view-spans (:acc p3) 1250.0 1260.0 1258.3))]
        (is (= 1 folded) "one entry folded, not the pass's 10,001")
        (is (= [[:press 1258.2]] (mapv (juxt :type :timeline/start) open)) "the press, held, ticks at its stamp")
        (is (= (recording/pass-view-spans (:acc p3) ##-Inf ##Inf 1258.3)
               (recording/pass-view-spans (:acc (first (second (recording/draw-passes nil (assoc app :log (conj log e))
                                                                                      (-> rec (assoc :stamped-to 10001) (assoc-in [:passes 1 :stamps 10001] 1258.2))
                                                                                      1258.3))))
                                          ##-Inf ##Inf 1258.3))
            "the same as folding the whole log at once")))
    (testing "an entry logged before the pass opened (nil) folds the pass again, with it carried"
      (let [e {:seq 10001 :t 0 :kind :blackout :on? true}
            [_ [p3]] (recording/draw-passes cache2 (assoc app :log (conj log e))
                                            (-> rec (assoc :stamped-to 10001) (assoc-in [:passes 1 :stamps 10001] nil))
                                            1258.3)]
        (is (some #(and (= :blackout (:type %)) (= 8.0 (:timeline/start %)) (:open? %))
                  (recording/pass-view-spans (:acc p3) 0.0 20.0 1258.3)))))))


(deftest a-stamp-that-isnt-finite-leaves-the-open-pass-drawn-test
  (let [cue (assoc sp-shape-cue :name "Hit")
        log [{:seq 1 :t 0 :kind :press :role :hit :src :input :vibe :vibe-1}
             {:seq 2 :t 0 :kind :voice-start :voice :hit :role :hit :run :h1 :cell [2 0] :cue cue
              :vibe :vibe-1 :vibe-name "Shapes" :target :all :cause 1}
             {:seq 3 :t 0 :kind :release :role :hit}]
        {:keys [sess]} (sp-pass-of {:open {} :open-press {} :dark? false :look {}} [])
        rec {:session sp-rec :current 1 :stamped-to 3
             :passes {1 {:start 8.0 :start-ms 0.0 :stamps {1 8.5 2 8.5 3 ##NaN} :offsets {}}}}
        [_ [{:keys [acc end]}]] (recording/draw-passes nil {:session sess :log log :written #{}} rec 10.0)]
    (is (= 10.0 end) "the open pass still ends at the playhead")
    (is (some #(and (= :group (:type %)) (:open? %) (= 8.5 (:timeline/start %)))
              (recording/pass-view-spans acc 8.0 12.0 end))
        "its open voice still drawn to it")))

(deftest a-start-that-isnt-finite-is-folded-once-test
  (let [log [{:seq 1 :t 0 :kind :press :role :hit :src :input :vibe :vibe-1}
             {:seq 2 :t 0 :kind :release :role :hit}]
        {:keys [sess]} (sp-pass-of {:open {} :open-press {} :dark? false :look {}} [])
        rec {:session sp-rec :current 1 :stamped-to 2
             :passes {1 {:start ##NaN :start-ms 0.0 :stamps {1 8.5 2 9.0} :offsets {}}}}
        app {:session sess :log log :written #{}}
        [cache [p]] (recording/draw-passes nil app rec 10.0)
        [[_ [p2]] folded] (sp-counting #'recording/sp-step #(recording/draw-passes cache app rec 10.1))]
    (is (zero? folded) "a tick with nothing new folds nothing, the probe's B4")
    (is (identical? (:acc p) (:acc p2)) "the cached fold")))


;; On the clock: drawn until written

(def ^:private sp-o-ms 1.0e6)

(def ^:private sp-tick-ms (/ 1000.0 60))

(defn- sp-handle
  "[state passes-written] after the recording's reports, as their handlers
   write them."
  [state reports]
  (reduce (fn [[s ws] r]
            (case (:event/type r)
              :recording/pass-ended (if-let [res (recording/write-pass s r)] [(:state res) (conj ws (:pass r))] [s ws])
              :recording/session-ended [(recording/end-session s r) ws]
              [s ws]))
          [state #{}]
          reports))

(defn- sp-app [state]
  {:session (get-in state [:recording :session]) :log (get-in state [:recording :log])
   :written (get-in state [:recording :written])})

(defn- sp-tick
  "The world one tick on: show time stepped, what the overlay draws of the
   tick (before the tick's reports are handled, as the editor draws a tick
   while the event thread writes it), then the reports written. Each tick
   keeps {:drawn {pass spans} :listed #{pass} :ends {pass end} :playhead
   :written #{pass} :state}."
  [{:keys [state rt now cache] :as w}]
  (let [now (+ (double now) sp-tick-ms)
        {:keys [runtime reports]} (show-time/step rt state {:wall-ms (+ now sp-o-ms)} now)
        rec (:recording runtime)
        playhead (get (show-time/positions runtime) [:show sp-s1])
        [cache passes] (recording/draw-passes cache (sp-app state) rec playhead)
        sid (get-in state [:recording :session :id])
        done (get-in state [:recording :written] #{})
        listed (into #{} (filter #(and (number? %) (not (contains? done [sid %]))))
                     (concat (keys (:passes rec)) (keys (:reports rec))))
        [state' written] (sp-handle state (filter #(#{:recording/pass-ended :recording/session-ended} (:event/type %)) reports))]
    (-> w
        (assoc :state state' :rt runtime :now now :cache cache)
        (update :ticks conj {:drawn (into {} (map (fn [{:keys [pass acc end]}] [pass (recording/pass-view-spans acc ##-Inf ##Inf end)])) passes)
                             :ends (into {} (map (juxt :pass :end)) passes)
                             :open (some #(when (:open? %) (:pass %)) passes)
                             :listed listed :playhead playhead :written written :session sid :state state'}))))

(defn- sp-for [w ms] (nth (iterate sp-tick w) (long (Math/round (/ (double ms) sp-tick-ms)))))

(defn- sp-event [w event] (update w :state sp-run event (+ (:now w) sp-o-ms)))

(defn- sp-recording
  "A clock world recording s1 from the cursor at cursor, the loop [16 24)
   on, in mode, from a stopped clock (at once)."
  [mode cursor]
  (let [state (-> (sp-world)
                  (assoc-in [:chains :shows sp-s1 :loop] {:enabled? true :start 16.0 :duration 8.0})
                  (assoc-in [:recording :settings :overdub?] (= :overdub mode))
                  (assoc-in [:ui :timeline-editor sp-s1 :cursor-beat] cursor))
        w (sp-tick {:state state :rt show-time/initial-runtime :now 0.0 :ticks []})]
    (assoc w :state (:state (recording/start-plan (:state w) sp-s1 {:beats 0.0 :running? false :now-ms (+ (:now w) sp-o-ms)}
                                                  {:input-time (+ (:now w) sp-o-ms)})))))

(defn- sp-tap [w role] (-> w (sp-event {:event/type :vibe/press :role role}) (sp-for 100) (sp-event {:event/type :vibe/release :role role})))

(defn- sp-stop [w] (update w :state recording/stop-session {} (+ (:now w) sp-o-ms)))

(defn- sp-performance
  "A pass from the loop's start, 16, at 120 BPM: a HIT at 17, a vibe change
   at 18.4 (the bed and its look), BLACKOUT on at 23 and off at 17 after
   the wrap, a FLASH held from 18.4 to 19.6, a seek to 4 at 20.6 (a jump),
   a HIT at 5.2, then Stop at 6.8."
  [mode]
  (-> (sp-recording mode 16.0)
      (sp-for 500) (sp-tap :hit)
      (sp-for 600) (sp-tap :vibe)
      (sp-for 2200) (sp-event {:event/type :vibe/press :role :blackout})
      (sp-for 1000) (sp-event {:event/type :vibe/press :role :blackout})
      (sp-for 700) (sp-event {:event/type :vibe/press :role :flash}) (sp-for 600) (sp-event {:event/type :vibe/release :role :flash})
      (sp-for 500) (sp-event {:event/type :timeline/seek :show-id sp-s1 :beat 4.0})
      (sp-for 600) (sp-tap :hit)
      (sp-for 700) sp-stop
      (sp-for 600)))

(deftest a-pass-is-drawn-until-it-is-written-test
  (doseq [mode [:replace :overdub]]
    (testing (name mode)
      (let [{:keys [ticks]} (sp-performance mode)
            leaves (sp-leaves (get-in (:state (first ticks)) [:chains :shows sp-s1]))
            routes (some #(get-in (:state %) [:recording :session :routes]) ticks)
            writes (filter (comp seq :written) ticks)]
        (is (= #{1 2 3} (into #{} (mapcat :written) ticks)) "a wrap, a jump and the Stop: three passes written")
        (testing "every pass the clock has that app state hasn't written is drawn"
          (doseq [{:keys [drawn listed]} ticks]
            (is (= listed (set (keys drawn))))))
        (testing "the open pass ends at the playhead"
          (doseq [{:keys [open ends playhead]} ticks :when open]
            (is (<= playhead (ends open) (+ playhead 1e-6)))))
        (testing "at its write a pass's items are its last spans: the same starts and lengths, on the same tracks"
          (doseq [{:keys [drawn written state session]} writes
                  n written]
            (is (= (sp-sorted-vals (sp-written (get-in state [:chains :shows sp-s1]) session n))
                   (sp-sorted-vals (sp-on-tracks (get drawn n) routes leaves)))
                (str "pass " n))))
        (testing "something was recorded on every track"
          (is (every? (fn [t] (some (fn [{:keys [drawn]}] (some #(contains? (get routes (:role %)) t) (mapcat val drawn))) ticks))
                      [sp-hit sp-vibe sp-look])))))))


(defn- sp-three-passes
  "A session v1's bed r0, a HIT and the look's [0 3] open into, and its log
   over three passes: pass 1 [8 12) the change to v2 at 10 (r0 and [0 3]
   off, r2 and [1 3] on), left open; pass 2 [12 16) BLACKOUT at 14 (r2 and
   [1 3] off), still dark at its end; pass 3 [16 …), open, BLACKOUT's
   release at 16.5 (r3 and [1 3] on) and the HIT's at 17. Each pass carries
   into the next a voice, a press, the dark or a look cell."
  []
  (let [w (sp-world)
        chain (get-in w [:chains :effect-chains [0 3]])
        bed (fn [run cell] (assoc (recording/voice-entry w :bed {:cell cell :run run}) :vibe :vibe-1 :vibe-name "Shapes"))
        look {:by :set :chain chain :vibe :vibe-2 :vibe-name "Lines"}
        sess {:id sp-rec :show-id sp-s1 :key [:show sp-s1] :mode :replace :next-pass 1
              :routes {:hit #{sp-hit} :vibe #{sp-vibe} :blackout #{sp-vibe} :fx #{sp-look}}
              :open {:r0 (bed :r0 [0 1])} :open-press {:hit {:src :input :vibe :vibe-1}} :dark? false
              :look {[0 3] (assoc look :vibe :vibe-1 :vibe-name "Shapes")}}
        log [(sp-entry 1 0 {:kind :vibe-change :to :vibe-2 :from :vibe-1 :src :pad})
             (sp-entry 2 0 {:kind :voice-end :run :r0})
             (sp-entry 3 0 (assoc (bed :r2 [1 1]) :kind :voice-start :cause 1))
             (sp-entry 4 0 (assoc look :kind :fx-off :cell [0 3] :cause 1))
             (sp-entry 5 0 (assoc look :kind :fx-on :cell [1 3] :cause 1))
             (sp-entry 6 0 {:kind :blackout :on? true})
             (sp-entry 7 0 {:kind :voice-end :run :r2})
             (sp-entry 8 0 (assoc look :kind :fx-off :cell [1 3] :cause 6))
             (sp-entry 9 0 {:kind :blackout :on? false})
             (sp-entry 10 0 (assoc (bed :r3 [1 1]) :kind :voice-start :cause 9))
             (sp-entry 11 0 (assoc look :kind :fx-on :cell [1 3] :cause 9))
             (sp-entry 12 0 {:kind :release :role :hit})]
        report (fn [n span stamps]
                 {:event/type :recording/pass-ended :session sp-rec :show-id sp-s1 :pass n :span span
                  :loop? false :ended :jump :last? false :stamps stamps :offsets {} :beat-offset 0.0 :samples {}})
        r1 (assoc (report 1 [8.0 12.0] {1 10.0 2 10.0 3 10.0 4 10.0 5 10.0}) :offsets {:r0 3.25})
        r2 (report 2 [12.0 16.0] {6 14.0 7 14.0 8 14.0})
        p3 {:start 16.0 :start-ms 0.0 :stamps {9 16.5 10 16.5 11 16.5 12 17.0} :offsets {}}]
    {:state (-> w (assoc-in [:recording :session] sess) (assoc-in [:recording :log] log))
     :reports {1 r1 2 r2}
     :rec {:session sp-rec :current 3 :stamped-to 12 :reports {1 r1 2 r2} :passes {3 p3}}
     :r3 (report 3 [16.0 19.0] (:stamps p3))}))

(deftest a-pass-is-drawn-from-the-cache-until-the-render-sees-it-written-test
  (let [{:keys [state reports rec r3]} (sp-three-passes)
        draw (fn [cache state rec] (recording/draw-passes cache (sp-app state) rec 19.0))
        spans (fn [{:keys [acc end]}] (sp-shapes (recording/pass-view-spans acc ##-Inf ##Inf end)))
        by-pass (fn [passes] (into {} (map (juxt :pass identity)) passes))
        [c0 ps0] (draw nil state rec)
        state1 (:state (recording/write-pass state (reports 1)))
        rec1 (update rec :reports dissoc 1)
        state2 (:state (recording/write-pass state1 (reports 2)))
        rec2 (update rec1 :reports dissoc 2)
        p0 (by-pass ps0)]
    (is (= [1 2 3] (mapv :pass ps0)))
    (testing "one write behind the clock: the clock has let pass 1 go, the render hasn't seen it written"
      (let [[_ ps] (draw c0 state rec1)]
        (is (= [1 2 3] (mapv :pass ps)) "pass 1 is still drawn")
        (is (identical? (:acc (p0 1)) (:acc (first ps))) "from the cache, as it was")))
    (testing "each pass folds from what the one before it leaves open: the carry its write gives"
      (let [[c1 ps1] (draw c0 state1 rec1)
            [_ ps2] (draw c1 state2 rec2)]
        (is (= [2 3] (mapv :pass ps1)))
        (is (= [3] (mapv :pass ps2)))
        (is (identical? (:acc (p0 2)) (:acc ((by-pass ps1) 2))) "pass 2's fold outlives pass 1's write")
        (is (every? #(identical? (:acc (p0 3)) %) [(:acc ((by-pass ps1) 3)) (:acc (first ps2))]) "and pass 3's both writes")
        (is (= (sp-shapes (mapcat val (:by-role (recording/pass-takes (get-in state1 [:recording :session])
                                                                       (get-in state1 [:recording :log]) (reports 2)))))
               (spans (p0 2)))
            "pass 2, folded before pass 1 was written, is what its own write lays")
        (is (= (sp-shapes (mapcat val (:by-role (recording/pass-takes (get-in state2 [:recording :session])
                                                                       (get-in state2 [:recording :log]) r3))))
               (spans (p0 3)))
            "and so is pass 3, ended at the playhead")))))



;; A fader as it records (P2): its curve from the pass's samples

(defn- sp-curve-shape
  "What the lanes draw of an :automation item: its type, slot, name, start,
   length and points."
  [x]
  ((juxt :type :slot :name :timeline/start :timeline/duration :points) x))

(deftest fader-spans-are-the-curves-the-pass-writes-test
  (let [samples {:slider-1 [[8.0 1.0] [9.0 0.5] [16.0 0.5]] :slider-2 [[8.0 0.3] [16.0 0.3]]}
        both {:fader-1 #{sp-hit} :fader-2 #{sp-vibe}}
        written (replay/automation-items samples {:span [8.0 16.0] :session sp-rec :pass 1})
        [span :as spans] (recording/fader-spans samples both 8.0 16.0 ##-Inf ##Inf 50.0)]
    (is (= (mapv sp-curve-shape written) (mapv sp-curve-shape spans))
        "fader 1's curve as automation-items writes it; fader 2 never moved, so none")
    (is (= :fader-1 (:role span)) "under the role that routes it to its tracks")
    (is (empty? (recording/fader-spans samples {:fader-2 #{sp-vibe}} 8.0 16.0 ##-Inf ##Inf 50.0))
        "only a slot a route takes")
    (is (empty? (recording/fader-spans samples {:hit #{sp-hit}} 8.0 16.0 ##-Inf ##Inf 50.0)))
    (is (empty? (recording/fader-spans {:slider-1 [[8.0 0.4] [12.0 0.4]]} both 8.0 16.0 ##-Inf ##Inf 50.0))
        "a fader that never moved makes no item")
    (is (= [8.0 4.5] ((juxt :timeline/start :timeline/duration) (first (recording/fader-spans {:slider-1 [[8.0 1.0] [9.0 0.5]]} both 8.0 12.5 ##-Inf ##Inf 50.0))))
        "open, it reaches the pass's end so far, the playhead")
    (is (= [[0.0 1.0] [1.0 0.0]] (:points (first (recording/fader-spans {:slider-1 [[8.0 1.4] [9.0 -0.2] [9.5 ##NaN]]} both 8.0 12.0 ##-Inf ##Inf 50.0))))
        "values clamped to 0..1, a sample that isn't finite left out, as automation-items has them")
    (let [line {:slider-1 [[8.0 0.0] [9.0 0.5] [10.0 1.0] [11.0 0.2]]}]
      (is (= [[0.0 0.0] [2.0 1.0] [3.0 0.2]]
             (:points (first (replay/automation-items line {:span [8.0 12.0] :session sp-rec :pass 1})))
             (:points (first (recording/fader-spans line both 8.0 12.0 ##-Inf ##Inf 50.0))))
          "thinned as the write thins it: a sample on the line between its neighbours goes"))))

(def ^:private sp-thin-epsilon
  "The write's thinning tolerance (replay/automation-items')."
  0.004)

(defn- sp-line-at
  "points' polyline (beats from s) at beat, flat past its ends, as the
   lanes draw an :automation item's curve."
  ^double [points s beat]
  (let [b (- (double beat) (double s))
        [b0 v0] (first points)
        [bn vn] (peek points)]
    (cond
      (<= b (double b0)) (double v0)
      (>= b (double bn)) (double vn)
      :else (let [i (loop [lo 0 hi (dec (count points))]
                      (if (< (inc lo) hi)
                        (let [mid (quot (+ lo hi) 2)]
                          (if (<= (double (first (points mid))) b) (recur mid hi) (recur lo mid)))
                        lo))
                  [x1 y1] (points i)
                  [x2 y2] (points (inc i))]
              (if (== (double x1) (double x2))
                (double y2)
                (+ (double y1) (* (- (double y2) (double y1)) (/ (- b (double x1)) (- (double x2) (double x1))))))))))

(deftest fader-spans-keep-to-what-is-in-view-test
  (let [rng (SplittableRandom. 20261205)
        ;; Ten minutes at 120 BPM, a sample a tick (60 a second), the fader wandering
        raw (loop [i 0 v 0.5 out (transient [])]
              (if (= i 36000)
                (persistent! out)
                (let [v (-> (+ v (* 0.04 (- (.nextDouble rng) 0.5))) (max 0.0) (min 1.0))]
                  (recur (inc i) v (conj! out [(+ 8.0 (/ i 30.0)) v])))))
        samples {:slider-1 raw}
        routes {:fader-1 #{sp-hit}}
        s 8.0
        e 1208.0]
    (is (= (:points (first (replay/automation-items samples {:span [s e] :session sp-rec :pass 1})))
           (:points (first (recording/fader-spans samples routes s e ##-Inf ##Inf 50.0))))
        "the whole pass: the curve the write makes")
    (dotimes [_ 100]
      (let [zoom (nth [2.0 7.5 50.0 400.0] (.nextInt rng 4))
            b0 (+ s (* (.nextDouble rng) (- e s)))
            b1 (+ b0 (/ 1000.0 zoom))
            [{:keys [points]}] (recording/fader-spans samples routes s e b0 b1 zoom)
            beats (mapv #(+ s (double (first %))) points)
            column #(long (Math/floor (* (- (double %) b0) zoom)))
            ;; Once a column: the view's samples share them
            reach (memoize
                   (fn [c]
                     (let [l (+ b0 (/ c zoom)) r (+ b0 (/ (inc c) zoom))
                           vs (into [(sp-line-at points s l) (sp-line-at points s r)]
                                    (keep (fn [[b v]] (when (and (>= (+ s (double b)) l) (< (+ s (double b)) r)) (double v))))
                                    points)]
                       [(reduce min vs) (reduce max vs)])))]
        (is (<= (count points) (+ 2 (* 4 (inc (long (Math/ceil (* (- b1 b0) zoom))))))) "at most four a pixel column")
        (is (every? (fn [[b v]]
                      (let [[lo hi] (reach (column b))]
                        (<= (- lo sp-thin-epsilon 1e-9) (double v) (+ hi sp-thin-epsilon 1e-9))))
                    (filter #(and (>= (double (first %)) b0) (< (double (first %)) b1)) raw))
            (str "every sample in view within the write's tolerance of the line in its pixel column, at zoom " zoom))
        (is (<= (first beats) b0) "the line runs on past the view's left edge")
        (is (>= (peek beats) (min b1 (double (first (peek raw))))) "and past its right")
        (is (apply <= beats) "in beat order")))))
