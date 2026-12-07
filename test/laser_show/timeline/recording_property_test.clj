(ns laser-show.timeline.recording-property-test
  "S-1 (00 §5, 02 §11): a voice clip draws what its cue drew, where it
   drew it. On seeded random grid cues (presets and groups, timed children,
   item targets, a cue target, a column default, a show default, a track
   target, a show target, an open voice's offset), the cue rendered at its
   own beat b gives the same {target frame} as a show holding its voice
   clip (recording/voice-clip) rendered at start + b − offset.
   RECORD_S1_FUZZ_SEED=<seed> for one seed, RECORD_S1_FUZZ_SEEDS=<n> for
   seeds 1 to n; a failure prints its seed and its cue's items, shrunk
   (test-support.walk/shrink)."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.routing.targets :as targets]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording])
  (:import [java.util SplittableRandom]))

(def ^:private seeds (walk/seeds "RECORD_S1_FUZZ" [1 2 3]))

(def ^:private cases-per-seed 40)

(def ^:private presets [:circle :square :triangle :star :horizontal-line])

(def ^:private zone-targets [nil nil :zone/a :zone/b [:zone/a :zone/b] :all])

(defn- pick [^SplittableRandom rnd xs] (nth xs (.nextInt rnd (count xs))))

(defn- gen-item
  "A preset or a group; only nested ones are timed: a cue with timed
   top-level items is a grid timeline (cue-chains/timeline-cue?), which
   makes no clip."
  [^SplittableRandom rnd depth top?]
  (let [base (cond-> {:id (random-uuid) :enabled? true}
               (pick rnd [false false true]) (assoc :target (pick rnd (remove nil? zone-targets)))
               (and (not top?) (pick rnd [false false true])) (assoc :timeline/start (double (.nextInt rnd 6))
                                                    :timeline/duration (+ 1.0 (.nextInt rnd 6))))]
    (if (and (pos? depth) (pick rnd [false true]))
      (assoc base :type :group :items (vec (repeatedly (inc (.nextInt rnd 3)) #(gen-item rnd (dec depth) false))))
      (assoc base :type :preset :preset-id (pick rnd presets)))))

(defn- gen-case [^SplittableRandom rnd]
  {:items (vec (repeatedly (inc (.nextInt rnd 3)) #(gen-item rnd 2 true)))
   :cue-target (pick rnd zone-targets)
   :column (pick rnd zone-targets)
   :show-default (pick rnd zone-targets)
   :track-target (pick rnd zone-targets)
   :show-target (pick rnd zone-targets)
   :offset (pick rnd [0.0 0.0 2.5 37.25])
   :start (pick rnd [0.0 4.0 8.5])
   :b (+ (pick rnd [0.0 2.5 37.25]) (* 0.25 (.nextInt rnd 24)))})

(defn- ctx [beats]
  (cue-timing/get-cue-timing-context {:accumulated-beats beats :accumulated-ms 0.0 :phase-offset 0.0} 120.0))

(defn- check
  "nil when the clip draws what the cue drew, else what differs."
  [{:keys [items cue-target column show-default track-target show-target offset start b]}]
  (let [cue (cond-> {:items items} cue-target (assoc :target cue-target))
        entry {:cue cue :cell [0 0] :role :hit :voice :hit :vibe :v :vibe-name "V"
               :target (:target (targets/cue-fallback cue-target column show-default))}
        b (+ (double offset) (double b))
        clip (-> (recording/voice-clip entry start (+ start 64.0) offset {:session :s :pass 1})
                 (assoc :track-id :t))
        show (model/normalize-timeline-cue
              (cond-> {:editor-type :timeline
                       :tracks [(cond-> {:id :t :type :track} track-target (assoc :target track-target))]
                       :items [clip]}
                show-target (assoc :target show-target)))
        live (frame-service/generate-frames-by-zone cue (ctx b) {:column-target column :show-target show-default})
        replayed (frame-service/generate-frames-by-zone show (ctx (+ start (- b offset))) {:show-target show-default})]
    (when-not (= live replayed)
      {:live (update-vals live count) :replayed (update-vals replayed count)})))

(deftest voice-clip-draws-what-the-cue-drew-test
  (doseq [seed seeds]
    (let [rnd (SplittableRandom. (long seed))
          cases (with-redefs [random-uuid (walk/counting-uuids)]
                  (vec (repeatedly cases-per-seed #(gen-case rnd))))
          failing (first (keep-indexed (fn [i c] (when-let [f (check c)] [i c f])) cases))]
      (when-let [[i c f] failing]
        (let [{:keys [steps]} (walk/shrink (:items c) #(check (assoc c :items %)))]
          (is false (str "RECORD_S1_FUZZ_SEED=" seed ", case " i ": " (pr-str f)
                         "\nshrunk items: " (pr-str steps) "\ncase: " (pr-str (dissoc c :items))))))
      (is (nil? failing)))))
