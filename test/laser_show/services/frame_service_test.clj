(ns laser-show.services.frame-service-test
  "Frame service: frames by zone and cue destinations independent of the
   preview, preview-data from a tick's cues, and per-item zone routing."
  (:require [laser-show.test-support.grid :as tg]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.show-time :as show-time]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.input.timecode-hub :as timecode-hub]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.animation.frames :as frames]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.faders :as faders]))

(defn setup-test-state
  "Set up test state before each test"
  [f]
  (state/init-state! (domains/build-initial-state))
  (f))

(use-fixtures :each setup-test-state)

(def ^:private test-timing-ctx
  {:accumulated-beats 2.0
   :accumulated-ms 1000.0
   :phase-offset 0.0
   :effective-beats 2.0
   :time-ms 1000
   :bpm 120.0
   :trigger-time 0})

(deftest test-generate-frames-by-zone-inherits-default
  (testing "Item without a target of its own inherits its track's"
    (let [test-cue-chain {:tracks [{:id #uuid "10000000-0000-0000-0000-000000000000"
                                    :name "Track 1"
                                    :target :all}]
                          :items [{:type :preset
                                   :preset-id :circle
                                   :track-id #uuid "10000000-0000-0000-0000-000000000000"
                                   :enabled? true
                                   :effects []}]}
          result (frame-service/generate-frames-by-zone
                  test-cue-chain test-timing-ctx)]

      (is (= 1 (count result)) "Should have exactly 1 zone")
      (is (contains? result :all) "Item without a target of its own should route to :all")
      (is (nil? (:left result)) "Should not have :left zone")
      (is (nil? (:right result)) "Should not have :right zone"))))

(deftest test-generate-frames-by-zone-empty-zones-excluded
  (testing "Empty zones do not appear in result map"
    (let [test-cue-chain {:target :left
                          :tracks [{:id #uuid "10000000-0000-0000-0000-000000000000"
                                    :name "Track 1"
                                    :target :left}]
                          :items [{:type :preset
                                   :preset-id :circle
                                   :track-id #uuid "10000000-0000-0000-0000-000000000000"
                                   :enabled? true
                                   :effects []}]}
          result (frame-service/generate-frames-by-zone
                  test-cue-chain test-timing-ctx)]

      (is (= #{:left} (set (keys result))) "Only :left should have a frame")
      (is (nil? (:all result)) ":all should not have a frame")
      (is (nil? (:right result)) ":right should not have a frame")
      (is (nil? (:center result)) ":center should not have a frame"))))

(def ^:private track-1 #uuid "10000000-0000-0000-0000-000000000000")
(def ^:private track-2 #uuid "20000000-0000-0000-0000-000000000000")

(defn- chain-to [zone preset-id track-id]
  {:target zone
   :tracks [{:id track-id :name "Track" :target zone}]
   :items [{:type :preset :preset-id preset-id :track-id track-id :enabled? true :effects []}]})

(defn- rendered
  [& cells-and-chains]
  (mapv (fn [[cell chain]]
          {:cell cell
           :zone-frames (frame-service/generate-frames-by-zone chain test-timing-ctx)})
        (partition 2 cells-and-chains)))

(defn- two-cues []
  (rendered [5 0] (chain-to :all :circle track-1)
            [6 0] (chain-to :left :square track-2)))

(deftest test-cue-destinations-includes-all-active-cues
  (testing "cue-destinations includes ALL active cues regardless of zone routing"
    (let [cue-dests (:cue-destinations (frame-service/preview-data (two-cues)))]
      (is (= {[5 0] #{:all} [6 0] #{:left}} cue-dests)
          "the cue routed to :left is there too (the bug fix), each with its zones"))))

(deftest test-cue-destinations-not-affected-by-preview-cells
  (testing "cue-destinations tracks every cue, whatever the preview's cells show"
    (doseq [target [nil :all :left :right :auto/center]]
      (state/swap-state! assoc-in [:config :preview :grid-cells] [{:target target}])
      (is (= #{[5 0] [6 0]} (set (keys (:cue-destinations (frame-service/preview-data (two-cues))))))
          (str "with one cell on " target)))))

(deftest test-frame-data-contains-combined-points
  (testing ":points joins every cue's zones, blanked between them"
    (let [cues (two-cues)
          {:keys [points]} (frame-service/preview-data cues)
          [a b] (map #(frames/concatenate-frames (vec (vals (:zone-frames %)))) cues)]
      (is (= (frame/frame? a) (frame/frame? points)) "the cues' frames' kind")
      (is (= (frames/concatenate-frames [a b]) points))))
  (testing "one join over every cue's zones is each cue's join, joined: a cue of two zones, one empty, one of nothing"
    (let [[c1 c2] (two-cues)
          cues [(update c1 :zone-frames assoc :auto/left (get-in c2 [:zone-frames :left]) :auto/right [])
                {:cell [7 0] :zone-frames {}}
                c2]
          per-cue (keep #(frames/concatenate-frames (vec (vals (:zone-frames %)))) cues)]
      (is (= (frames/concatenate-frames (vec per-cue)) (:points (frame-service/preview-data cues)))))))

(deftest test-zone-frames-single-active-cue
  (testing "Single active cue produces zone-frames entry for its destination zone"
    (let [[cue] (rendered [5 0] (chain-to :all :circle track-1))
          ref-frames (:ref-frames (frame-service/preview-data [cue]))]
      (is (= #{:all} (set (keys ref-frames))))
      (is (= (get-in cue [:zone-frames :all]) (get ref-frames :all))))))

(deftest test-zone-frames-multiple-cues-same-zone
  (testing "Cues to the same zone are joined there with a blanking jump, as the engine joins them"
    (let [cues (rendered [5 0] (chain-to :all :circle track-1)
                         [6 0] (chain-to :all :square track-2))
          [a b] (map #(get-in % [:zone-frames :all]) cues)
          zone (get-in (frame-service/preview-data cues) [:ref-frames :all])]
      (is (= (frames/concatenate-frames [a b]) zone))
      (is (= (+ (count a) 2 (count b)) (count zone)) "two blanking points between the cues"))))

(deftest test-zone-frames-empty-when-no-active-cues
  (testing "No cues, or cues that rendered nothing: nil"
    (is (nil? (frame-service/preview-data [])))
    (is (nil? (frame-service/preview-data [{:cell [0 0] :zone-frames {}}])))))

(deftest test-zone-frames-zones-match-cue-destinations
  (testing "zone-frames keys match union of all cue destination zones"
    (let [{:keys [ref-frames cue-destinations]} (frame-service/preview-data (two-cues))]
      (is (= (set (keys ref-frames)) (into #{} cat (vals cue-destinations)))))))

(defn- render-with-tracks [tracks]
  (frame-service/generate-frames-by-zone
   {:editor-type :timeline
    :tracks tracks
    :items [{:id :a :type :preset :preset-id :circle :track-id :t1 :enabled? true :effects []
             :timeline/start 0.0 :timeline/duration 4.0}
            {:id :b :type :preset :preset-id :square :track-id :t2 :enabled? true :effects []
             :timeline/start 0.0 :timeline/duration 4.0}]}
   test-timing-ctx))

(deftest muted-track-clips-do-not-render-test
  (let [both (render-with-tracks [{:id :t1 :type :track} {:id :t2 :type :track}])
        one (render-with-tracks [{:id :t1 :type :track :muted? true} {:id :t2 :type :track}])]
    (is (< (count (:all one)) (count (:all both))))
    (is (pos? (count (:all one))))))

(deftest muted-folder-mutes-children-test
  (is (empty? (render-with-tracks [{:id :f :type :group :muted? true
                                    :items [{:id :t1 :type :track} {:id :t2 :type :track}]}]))))

(defn- timeline-cue [extra]
  (merge {:editor-type :timeline
          :tracks [{:id :t :type :track}]
          :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                   :timeline/start 0.0 :timeline/duration 4.0}]}
         extra))

(deftest clip-local-loop-modulator-starts-at-clip-test
  (let [clip (fn [start]
               {:id :a :type :preset :preset-id :circle :track-id :t :enabled? true
                :timeline/start start :timeline/duration 8.0
                :effects [{:id :fx :effect-id :scale :enabled? true
                           :params {:x-scale {:type :sine :min 0.5 :max 1.5 :period 3.0}}}]})
        render (fn [start beats]
                 (frame-service/generate-frames-by-zone
                  (timeline-cue {:items [(clip start)]})
                  {:accumulated-beats beats :effective-beats beats :phase-offset 0.0
                             :accumulated-ms (* beats 500.0) :time-ms (* beats 500.0) :bpm 120.0 :trigger-time 0}))]
    (is (= (render 0.0 1.25) (render 8.0 9.25))
        "the same clip moved to beat 8 looks the same 1.25 beats into it")
    (is (not= (render 0.0 1.25) (render 0.0 2.0)) "the modulator does move")))

(deftest timeline-clip-effects-see-pulses-test
  (testing "a clip's own clock keeps the presses (playback/clip-timing-ctx keeps the key)"
    (let [punch {:type :envelope :source :hit :min 1.0 :max 1.5 :attack 0.0 :release 1.0 :curve :linear :hold? false}
          cue (timeline-cue {:items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true
                                      :timeline/start 8.0 :timeline/duration 8.0
                                      :effects [{:id :fx :effect-id :scale :enabled? true
                                                 :params {:x-scale punch :y-scale 1.0}}]}]})
          width (fn [pulses]
                  (let [frame (:all (frame-service/generate-frames-by-zone
                                     cue (cond-> {:accumulated-beats 9.0 :effective-beats 9.0 :phase-offset 0.0
                                                  :accumulated-ms 4500.0 :time-ms 4500.0 :bpm 120.0}
                                           pulses (assoc :pulses pulses))))
                        xs (map first (remove (fn [[_ _ r g b]] (= 0.0 r g b)) (frame/->vectors frame)))]
                    (- (apply max xs) (apply min xs))))
          hit (fn [beats] {:hit {:count 1 :beats beats :ms (* 500.0 beats) :held? false :since-release beats :recent [beats]}})
          rest-width (width nil)]
      (is (< (Math/abs (- (* 1.5 rest-width) (width (hit 0.0)))) 1e-9) "a press now: the peak")
      (is (< (Math/abs (- (* 1.25 rest-width) (width (hit 0.5)))) 1e-9) "half a beat on: half way back")
      (is (< (Math/abs (- rest-width (width (hit 2.0)))) 1e-9) "at rest again"))))

(defn- beats-ctx [beats]
  {:accumulated-beats beats :effective-beats beats :phase-offset 0.0
   :accumulated-ms (* beats 500.0) :time-ms (* beats 500.0) :bpm 120.0 :trigger-time 0})

(def ^:private sine-scale
  [{:id :fx :effect-id :scale :enabled? true
    :params {:x-scale {:type :sine :min 0.5 :max 1.5 :period 3.0} :y-scale 1.0}}])

(deftest negative-own-time-draws-nothing-test
  (let [clip {:id :a :type :preset :preset-id :circle :track-id :t :enabled? true
              :timeline/start 1.0 :timeline/duration 4.0 :effects sine-scale}
        group {:id :g :type :group :track-id :t :enabled? true :timeline/start 1.0 :timeline/duration 4.0
               :items [{:id :c1 :type :preset :preset-id :square :enabled? true :effects []
                        :timeline/start 0.0 :timeline/duration 8.0}]
               :effects sine-scale}
        render (fn [item beats] (frame-service/generate-frames-by-zone (timeline-cue {:items [item]}) (beats-ctx beats)))]
    (doseq [item [clip group]
            :let [trimmed (model/trim-start item 0.0 nil)]]
      (testing (:id item)
        (is (= [0.0 5.0 -1.0] ((juxt :timeline/start :timeline/duration :timeline/offset) trimmed)))
        (is (= {} (render trimmed 0.5)) "nothing before the content's start, children included")
        (is (seq (render item 1.0)))
        (doseq [b [1.0 1.75 3.5 4.9]]
          (is (= (render item b) (render trimmed b)) (str "from 1, the untrimmed clip's frames: " b)))))))

(defn- render-at [cue beats]
  (frame-service/generate-frames-by-zone
   cue {:accumulated-beats beats :effective-beats beats :phase-offset 0.0
                  :accumulated-ms (* beats 500.0) :time-ms (* beats 500.0) :bpm 120.0 :trigger-time 0}))

(def ^:private scale-fx {:id :fx :effect-id :scale :enabled? true :params {:x-scale 0.5}})

(defn- clip-at [start & [effects]]
  {:id :a :type :preset :preset-id :circle :track-id :t :enabled? true
   :timeline/start start :timeline/duration 16.0 :effects (or effects [])})

(deftest track-effect-applies-to-its-clips-test
  (let [on-clip (timeline-cue {:items [(clip-at 0.0 [scale-fx])]})
        on-track (timeline-cue {:tracks [{:id :t :type :track :effects [scale-fx]}]
                                :items [(clip-at 0.0)]})
        in-folder (timeline-cue {:tracks [{:id :f :type :group :effects [scale-fx]
                                           :items [{:id :t :type :track}]}]
                                 :items [(clip-at 0.0)]})
        plain (timeline-cue {:items [(clip-at 0.0)]})]
    (is (not= (render-at plain 1.0) (render-at on-clip 1.0)) "the effect does something")
    (is (= (render-at on-clip 1.0) (render-at on-track 1.0)))
    (is (= (render-at on-clip 1.0) (render-at in-folder 1.0)) "folder effects apply to their tracks")
    (is (= (render-at plain 1.0)
           (render-at (assoc-in on-track [:tracks 0 :effects 0 :enabled?] false) 1.0))
        "a disabled track effect does nothing")))

(deftest track-effect-uses-timeline-time-test
  (let [sine {:id :fx :effect-id :scale :enabled? true
              :params {:x-scale {:type :sine :min 0.5 :max 1.5 :period 3.0}}}
        on-track (timeline-cue {:tracks [{:id :t :type :track :effects [sine]}]
                                :items [(clip-at 8.0)]})
        clip-from-0 (timeline-cue {:items [(clip-at 0.0 [sine])]})]
    (is (= (render-at clip-from-0 9.25) (render-at on-track 9.25))
        "a track modulator is at timeline beat 9.25, not 1.25 into the clip")))

(deftest once-mode-on-a-track-effect-follows-the-playhead-test
  (let [saw {:id :fx :effect-id :scale :enabled? true
             :params {:x-scale {:type :sawtooth :min 0.0 :max 1.0 :period 4.0 :loop-mode :once}}}
        cue (timeline-cue {:tracks [{:id :t :type :track :effects [saw]}]
                           :items [(clip-at 0.0)]})
        t0 (System/currentTimeMillis)
        width-at (fn [ms]
                   (let [t (reduce (fn [t now] (cue-timing/update-cue-timing t now 120.0 1.0 {:enabled? false} {:length 64.0}))
                                   (cue-timing/start-timing t0 0.0 {:timeline? true :start-beat 0.0})
                                   (concat (range t0 (+ t0 ms) 33) [(+ t0 ms)]))
                         frame (get (frame-service/generate-frames-by-zone
                                     cue (cue-timing/get-cue-timing-context t 120.0))
                                    :all)
                         xs (map first (remove #(every? zero? (subvec % 2 5)) (frame/->vectors frame)))]
                     (- (apply max xs) (apply min xs))))]
    (is (< (Math/abs (- 1.0 (width-at 0))) 0.01) "at the start the sawtooth is at 1")
    (is (< (Math/abs (- 0.5 (width-at 1000))) 0.01) "2 beats into 4: half")
    (is (< (width-at 3000) 0.01) "done: held at 0")))

(def ^:private grid-scale
  {:effects [{:id :grid-scale :effect-id :scale :enabled? true :params {:x-scale 0.5 :y-scale 1.0}}]})

(def ^:private grid-ctx
  {:accumulated-beats 2.0 :accumulated-ms 1000.0 :phase-offset 0.0 :effective-beats 2.0 :time-ms 1000 :bpm 120.0})

(defn- square [x] (frame/from-vectors [[x 0.0 1.0 1.0 1.0] [(+ x 0.2) 0.0 1.0 1.0 1.0] [(+ x 0.2) 0.2 1.0 1.0 1.0] [x 0.2 1.0 1.0 1.0]]))

(defn- counting-chains
  [f]
  (let [calls (atom 0)
        apply-chain effects/apply-effect-chain]
    (with-redefs [effects/apply-effect-chain (fn [& args] (swap! calls inc) (apply apply-chain args))]
      [(f) @calls])))

(deftest unchecked-xy-reaches-later-group-and-global-transforms-test
  (let [point [[0.75 0.0 1.0 0.0 0.0]]
        up {:effect-id :scale :clamp-after? false :params {:x-scale 2.0}}
        item {:id :p :type :preset :preset-id :circle :effects [up]}
        plain {:items [item]}
        group {:items [{:id :g :type :group :items [item] :effects (:effects grid-scale)}]}
        render #(get (frame-service/generate-frames-by-zone %1 test-timing-ctx
                                                            {:global-effects %2 :global-ctx grid-ctx}) :all)]
    (with-redefs [presets/generate-frame (constantly (frame/from-vectors point))]
      (is (= point (frame/->vectors (render plain grid-scale))) "the global transform sees x=1.5 from the item")
      (is (= point (frame/->vectors (render group nil))) "the parent group's transform sees x=1.5 from its child")
      (is (= [[1.0 0.0 1.0 0.0 0.0]] (frame/->vectors (render plain nil)))
          "without another transform the finished picture is still bounded"))))

(deftest global-effects-run-once-per-distinct-frame-test
  (let [shared (square 0.0)
        other (square 0.4)
        [out calls] (counting-chains #(frame-service/apply-global-effects-once
                                       {:auto/left shared :auto/right shared :all other} grid-scale grid-ctx))]
    (is (= 2 calls) "two pictures, two runs of the chain, though three keys")
    (is (identical? (:auto/left out) (:auto/right out)) "both keys hold the one result object")
    (is (= (effects/apply-effect-chain shared grid-scale grid-ctx) (:auto/left out)) "what the chain makes of it")
    (is (not (identical? (:auto/left out) (:all out))))
    (testing "no chain: every frame as it was, the same objects"
      (let [out (frame-service/apply-global-effects-once {:auto/left shared :auto/right shared} nil grid-ctx)]
        (is (identical? shared (:auto/left out)))
        (is (identical? shared (:auto/right out)))))
    (testing "an empty frame is left out, as before"
      (is (= #{:all} (set (keys (frame-service/apply-global-effects-once {:all other :auto/left []} grid-scale grid-ctx)))))
      (is (= #{:all} (set (keys (frame-service/apply-global-effects-once {:all other :auto/left []} nil grid-ctx))))))
    (testing "no chain and nothing empty: the very map"
      (let [frames {:auto/left shared :all other}]
        (is (identical? frames (frame-service/apply-global-effects-once frames nil grid-ctx)))))))

(deftest no-grid-effects-skip-the-grid-pass-test
  (let [cue {:items [{:id :a :type :preset :preset-id :circle :enabled? true :effects [] :target :auto/left}
                     {:id :b :type :preset :preset-id :square :enabled? true :effects [] :target :auto/right}]}
        [frames calls] (counting-chains #(frame-service/generate-frames-by-zone cue test-timing-ctx {}))]
    (is (= #{:auto/left :auto/right} (set (keys frames))))
    (is (zero? calls) "no grid chain: no pass over the cue's frames")
    (is (= 2 (second (counting-chains #(frame-service/generate-frames-by-zone cue test-timing-ctx {:global-effects grid-scale :global-ctx grid-ctx}))))
        "a grid chain: one run per picture")))

(deftest distinct-frames-are-not-shared-test
  (let [a (square 0.0)
        b (square 0.0)
        [out calls] (counting-chains #(frame-service/apply-global-effects-once {:auto/left a :auto/right b} grid-scale grid-ctx))]
    (is (= a b))
    (is (= 2 calls) "equal frames that aren't one object are two pictures: no value hashing")
    (is (not (identical? (:auto/left out) (:auto/right out))))
    (testing "through the render: two items, two pictures, each through the chain once"
      (let [cue {:items [{:id :a :type :preset :preset-id :circle :enabled? true :effects [] :target :auto/left}
                         {:id :b :type :preset :preset-id :circle :enabled? true :effects [] :target :auto/right}]}
            [frames calls] (counting-chains #(frame-service/generate-frames-by-zone
                                              cue test-timing-ctx {:global-effects grid-scale :global-ctx grid-ctx}))]
        (is (= #{:auto/left :auto/right} (set (keys frames))))
        (is (= 2 calls))
        (is (not (identical? (:auto/left frames) (:auto/right frames))))))))

(defn- memo-tick
  [cues prev]
  (let [memo (frame-service/preset-memo prev)]
    [(into {} (map (fn [[cell cue]]
                     [cell (frame-service/generate-frames-by-zone cue test-timing-ctx {:preset-memo memo :cell cell})]))
           cues)
     (frame-service/preset-frames memo)]))

(defn- memo-off
  [cue]
  (frame-service/generate-frames-by-zone cue test-timing-ctx {}))

(defn- one-item
  [id preset-id params]
  {:items [{:id id :type :preset :preset-id preset-id :enabled? true :effects [] :params params}]})

(deftest preset-memo-returns-the-same-frame-until-params-change-test
  (let [u1 #uuid "00000000-0000-0000-0000-0000000000b1"
        c1 (one-item u1 :circle {:radius 0.5})
        [t1 m1] (memo-tick {[0 0] c1} nil)
        [t2 m2] (memo-tick {[0 0] c1} m1)
        c3 (one-item u1 :circle {:radius 0.6})
        [t3 m3] (memo-tick {[0 0] c3} m2)
        c4 (one-item u1 :square {:radius 0.6})
        [t4 m4] (memo-tick {[0 0] c4} m3)]
    (is (= (memo-off c1) (get t1 [0 0])) "memo on draws what memo off draws")
    (is (= 1 (count m1)))
    (is (identical? (get-in t1 [[0 0] :all]) (get-in t2 [[0 0] :all])) "nothing changed: the very frame of the last tick")
    (is (= (memo-off c3) (get t3 [0 0])) "an edit misses")
    (is (not= (get t1 [0 0]) (get t3 [0 0])))
    (is (= 1 (count m3)) "the 0.5 frame falls out after one tick")
    (is (= (memo-off c4) (get t4 [0 0])) "another preset with the same params misses")
    (is (= 1 (count m4)))
    (testing "with an equal params map that isn't the same object, a hit"
      (let [[t5] (memo-tick {[0 0] (one-item u1 :square (into {} {:radius 0.6}))} m4)]
        (is (identical? (get-in t4 [[0 0] :all]) (get-in t5 [[0 0] :all])))))
    (testing "the bits decide: 0.5 and 1/2 miss, and so do 0.0 and -0.0"
      (let [[t6] (memo-tick {[0 0] (one-item u1 :circle {:radius 1/2})} m1)
            [z1 mz] (memo-tick {[0 0] (one-item u1 :circle {:radius 0.0})} nil)
            [z2] (memo-tick {[0 0] (one-item u1 :circle {:radius -0.0})} mz)]
        (is (not (identical? (get-in t1 [[0 0] :all]) (get-in t6 [[0 0] :all]))))
        (is (not (identical? (get-in z1 [[0 0] :all]) (get-in z2 [[0 0] :all]))))))
    (testing "nothing playing: nothing kept"
      (let [[_ m] (memo-tick {} m4)]
        (is (zero? (count m)))))
    (testing "a time-driven preset is never kept"
      (let [ab (one-item u1 :abstract {})
            [a1 ma] (memo-tick {[0 0] ab} nil)
            [a2] (memo-tick {[0 0] ab} ma)]
        (is (zero? (count ma)))
        (is (= (memo-off ab) (get a1 [0 0])))
        (is (not (identical? (get-in a1 [[0 0] :all]) (get-in a2 [[0 0] :all]))))))
    (testing "a generator that throws keeps nothing"
      (with-redefs [presets/generate-frame-with-params (fn [& _] (throw (ex-info "boom" {})))]
        (let [memo (frame-service/preset-memo m1)]
          (is (thrown? Exception (frame-service/generate-frames-by-zone (one-item u1 :star {:radius 0.5}) test-timing-ctx
                                                                       {:preset-memo memo :cell [0 0]})))
          (is (zero? (count (frame-service/preset-frames memo)))))))))

(deftest preset-memo-never-shares-a-frame-between-slots-test
  (let [u1 #uuid "00000000-0000-0000-0000-0000000000b1"
        u2 #uuid "00000000-0000-0000-0000-0000000000b2"
        params {:radius 0.5}
        cues {[0 0] (one-item u1 :circle params) [0 1] (one-item u2 :circle params)}
        [t1 m1] (memo-tick cues nil)
        [t2] (memo-tick cues m1)]
    (is (= (get-in t1 [[0 0] :all]) (get-in t1 [[0 1] :all])))
    (doseq [t [t1 t2]]
      (is (not (identical? (get-in t [[0 0] :all]) (get-in t [[0 1] :all]))) "equal params, two cells: two frame objects"))
    (is (identical? (get-in t1 [[0 1] :all]) (get-in t2 [[0 1] :all])) "each slot keeps its own")
    (testing "one item id in two cells"
      (let [cues {[0 0] (one-item u1 :circle params) [1 0] (one-item u1 :circle params)}
            [t1 m1] (memo-tick cues nil)
            [t2] (memo-tick cues m1)]
        (doseq [t [t1 t2]]
          (is (not (identical? (get-in t [[0 0] :all]) (get-in t [[1 0] :all])))))))
    (testing "one item id twice in one cue: a second hit in a tick draws its own"
      (let [twice {:items [{:id u1 :type :preset :preset-id :circle :enabled? true :effects [] :params params :target :auto/left}
                           {:id u1 :type :preset :preset-id :circle :enabled? true :effects [] :params params :target :auto/right}]}
            [t1 m1] (memo-tick {[0 0] twice} nil)
            [t2] (memo-tick {[0 0] twice} m1)]
        (is (= (memo-off twice) (get t1 [0 0])))
        (doseq [t [t1 t2]]
          (is (not (identical? (get-in t [[0 0] :auto/left]) (get-in t [[0 0] :auto/right])))))))))

(deftest equal-items-of-a-cached-preset-each-draw-test
  (let [item (fn [id preset-id params target]
               {:id id :type :preset :preset-id preset-id :enabled? true :effects [] :params params :target target})
        routing (rig/routing (rig/routing-inputs {:projectors {:p1 {:name "Laser A" :host "10.0.0.1" :zone-groups []}}}))
        composed (fn [zone-frames] (:frame (frame-service/laser-frame [{:cell [0 0] :zone-frames zone-frames}] routing :p1)))
        objects (fn [fs] (count (reduce (fn [acc f] (if (some #(identical? f %) acc) acc (conj acc f))) [] fs)))
        copied (fn [zone-frames] (update-vals zone-frames (comp frame/from-vectors frame/->vectors)))]
    (doseq [[preset-id params] [[:text {:text "HI"}]
                                [:ilda {:file (ilda-support/load-fixture! "GHOST.ild") :playback :loop :timing :fps :fps 30.0}]]]
      (testing (str preset-id ", one to everyone and one to the left half")
        (let [cues {[0 0] {:items [(item :a preset-id params :all) (item :b preset-id params :auto/left)]}
                    [1 0] {:items [(item :c preset-id params :auto/left)]}}
              [t1 m1] (memo-tick cues nil)
              [t2 m2] (memo-tick cues m1)
              frames-of (fn [t] [(get-in t [[0 0] :all]) (get-in t [[0 0] :auto/left]) (get-in t [[1 0] :auto/left])])]
          (doseq [t [t1 t2]
                  :let [[a b c :as fs] (frames-of t)]]
            (is (= a b c) "the same picture")
            (is (= 3 (objects fs)) "three frame objects")
            (is (= (composed (copied (get t [0 0]))) (composed (get t [0 0]))) "the laser draws both"))
          (is (every? true? (map identical? (frames-of t1) (frames-of t2))) "each slot keeps its own")
          (is (= 2 (count m1) (count m2)) "only the second and third are kept"))))
    (testing "one item id twice in one cue"
      (let [twice {:items [(item :a :text {:text "HI"} :all) (item :a :text {:text "HI"} :auto/left) (item :a :text {:text "HI"} :auto/right)]}
            [t1 m1] (memo-tick {[0 0] twice} nil)
            [t2] (memo-tick {[0 0] twice} m1)]
        (doseq [t [t1 t2]]
          (is (= 3 (objects (vals (get t [0 0]))))))))))

(deftest frame-keys-are-normal-targets-test
  (let [item (fn [id zone] {:id id :type :preset :preset-id :square :enabled? true :effects [] :target zone})
        render #(frame-service/generate-frames-by-zone {:items %} test-timing-ctx)]
    (is (= #{[:auto/left :auto/right]} (set (keys (render [(item :a [:auto/right :auto/left])]))))
        "a vector target: its refs sorted, so a key")
    (is (= #{:graphics} (set (keys (render [(item :a [:graphics :graphics])])))) "one ref left: that ref")
    (let [frames (render [(item :a [:auto/right :auto/left]) (item :b [:auto/left :auto/right])])
          one (render [(item :a [:auto/left :auto/right])])]
      (is (= [[:auto/left :auto/right]] (keys frames)) "the same refs in another order: one key")
      (is (= (frames/concatenate-frames [(val (first one)) (val (first one))]) (val (first frames)))
          "and their frames joined, as two items on one group are"))
    (is (= #{[:auto/left :auto.laser/p1]} (set (keys (render [(item :a [:auto.laser/p1 :auto/left])])))))
    (is (= #{:all} (set (keys (render [(item :a nil)])))) "a keyword, or the fallback, as before")
    (is (= #{:auto/right} (set (keys (frame-service/generate-frames-by-zone {:target [:auto/right] :items [(item :a nil)]} test-timing-ctx))))
        "the cue's target, in normal form too")))

(deftest union-target-is-one-key-test
  (let [item (fn [id t & {:as more}] (merge {:id id :type :preset :preset-id :square :enabled? true :effects [] :target t} more))
        render #(frame-service/generate-frames-by-zone % test-timing-ctx)
        alone (render {:items [(item :a [:auto/right :auto/left])]})]
    (is (= [[:auto/left :auto/right]] (keys alone)) "Left and Right: one key, the union")
    (testing "two items on the same union share it, joined"
      (let [frames (render {:items [(item :a [:auto/right :auto/left]) (item :b [:auto/left :auto/right])]})]
        (is (= [[:auto/left :auto/right]] (keys frames)))
        (is (= (frames/concatenate-frames [(val (first alone)) (val (first alone))]) (val (first frames))))))
    (testing "a group's union reaches its children, and one of them can still go elsewhere"
      (let [frames (render {:items [{:id :g :type :group :enabled? true :target [:auto/left :graphics]
                                     :items [(item :c nil) (item :d :group/c)]}]})]
        (is (= #{[:graphics :auto/left] :group/c} (set (keys frames))))))
    (testing "the cue's union is every inheriting item's key"
      (is (= [[:auto/left :group/c]] (keys (render {:target [:group/c :auto/left] :items [(item :a nil) (item :b nil)]})))))))

(deftest column-and-show-defaults-reach-items-test
  (let [item (fn [id t] {:id id :type :preset :preset-id :square :enabled? true :effects [] :target t})
        cue {:items [(item :a nil) (item :b :group/c)
                     {:id :g :type :group :enabled? true :items [(item :c nil)]}]}
        keys-of (fn [cue ctx] (set (keys (frame-service/generate-frames-by-zone cue test-timing-ctx ctx))))]
    (is (= #{:auto/left :group/c} (keys-of cue {:column-target :auto/left :show-target :auto/right}))
        "what inherits takes its column's default, through a group too; an item's own stays")
    (is (= #{:auto/right :group/c} (keys-of cue {:show-target :auto/right})) "no column default: the show's")
    (is (= #{:all :group/c} (keys-of cue {})) "neither: All")
    (is (= #{:graphics :group/c} (keys-of (assoc cue :target :graphics) {:column-target :auto/left :show-target :auto/right}))
        "the cue's own beats both")
    (testing "the tick's render context carries them, read once from app state"
      (let [ctx (frame-service/render-context (-> (domains/build-initial-state)
                                                  (assoc-in [:grid :column-targets] {2 :auto/left})
                                                  (assoc-in [:config :default-target] :auto/right))
                                              {} (:global show-time/initial-runtime))]
        (is (= {2 :auto/left} (:column-targets ctx)))
        (is (= :auto/right (:show-target ctx)))))))

(deftest render-context-takes-raw-or-prepared-inputs-test
  (testing "render-context derives the faders' slots from the store's own values;
            render-context-with-inputs takes the clock's, already derived, as they are"
    (let [state (assoc-in (domains/build-initial-state) [:config :input :macro-map] {[:gamepad 0 :trigger-left] :slider-1})
          raw {[:gamepad 0 :trigger-left] 0.75 [:macro :slider-2] 0.0}
          prepared {[:gamepad 0 :trigger-left] 0.75 [:macro :slider-1] 0.75}
          inputs (juxt :input-values (comp :input-values :global-ctx))]
      (is (= [prepared prepared] (inputs (frame-service/render-context state raw (:global show-time/initial-runtime))))
          "the learned trigger's value at fader 1's slot, the stale slot gone")
      (let [ctx (frame-service/render-context-with-inputs state prepared (:global show-time/initial-runtime) nil {})]
        (is (= [prepared prepared] (inputs ctx)))
        (is (identical? prepared (:input-values ctx)) "not looked up again")))))

(deftest item-points-only-when-asked-test
  (let [cue {:items [{:id :ring :type :preset :preset-id :circle :enabled? true :effects [] :params {:num-points 99}}
                     {:id :box :type :preset :preset-id :square :enabled? true :effects [] :target :auto/left}
                     {:id :grp :type :group :enabled? true :target :auto/right
                      :items [{:id :inner :type :preset :preset-id :circle :enabled? true :effects []}]}
                     {:id :off :type :preset :preset-id :circle :enabled? false :effects []}]}
        asked (frame-service/generate-frames-by-zone cue test-timing-ctx {:item-points? true})
        plain (frame-service/generate-frames-by-zone cue test-timing-ctx {})]
    (is (= asked plain) "the same frames")
    (is (nil? (meta plain)) "not asked: no counts (only an open editor needs them)")
    (is (= [[:ring {:all 100}] [:box {:auto/left (count (:auto/left plain))}] [:grp {:auto/right (count (:auto/right plain))}]]
           (:item-points (meta asked)))
        "each top-level item's points by key, in order: the circle's 99 and its dark first point; none for one that is off")))

(deftest preview-ref-frames-follow-ref-membership-test
  (let [a (square 0.0) b (square 0.4) c (square -0.4)
        cues [{:cell [0 0] :zone-frames {[:auto/left :graphics] b :auto/left a}}
              {:cell [1 0] :zone-frames {:auto/left c}}]
        {:keys [ref-frames]} (frame-service/preview-data cues)]
    (is (= (frames/concatenate-frames [a b c]) (:auto/left ref-frames))
        "every key that names Left, in key order (the single key first), then the next cue's")
    (is (= b (:graphics ref-frames)) "a key that names two refs counts for each")
    (is (= #{:auto/left :graphics} (set (keys ref-frames))))
    (testing "with keyword keys, today's zone frames"
      (let [cues (two-cues)]
        (is (= {:all (get-in cues [0 :zone-frames :all]) :left (get-in cues [1 :zone-frames :left])}
               (:ref-frames (frame-service/preview-data cues))))))))

(deftest preview-projector-frames-are-what-the-engine-composes-test
  (let [state {:projectors {:p1 {:name "Laser A" :host "10.0.0.1" :zone-groups []}
                            :p2 {:name "Laser B" :host "10.0.0.2" :zone-groups [] :enabled? false}}}
        routing (rig/routing (rig/routing-inputs state))
        a (square 0.0)
        heavy (frame/from-vectors (for [i (range 3000)] [(* 0.5 (Math/cos (* i 0.002))) (* 0.5 (Math/sin (* i 0.002))) 1.0 1.0 1.0]))
        cues [{:cell [0 0] :zone-frames {:auto/left a :auto/right heavy}}]
        {:keys [projector-frames]} (frame-service/preview-data cues (frame-service/laser-frames cues routing))
        frame (get projector-frames :p1)]
    (is (= #{:p1} (set (keys projector-frames))) "each laser the routing has: not one that is off")
    (is (not (realized? frame)) "composed only when a cell shows it")
    (is (= (assoc (fit-guard/guard (:frame (compose/projector-frame cues routing :p1)) 25000 fit-guard/defaults) :regions 2)
           @frame)
        "the engine's composition and fit guard: its halves, fitted, then thinned")
    (is (= @frame (frame-service/laser-frame cues routing :p1)) "laser-frame, which the engines read")
    (testing "given the tick's laser-frames, the preview shows those very delays"
      (let [composed (frame-service/laser-frames cues routing)]
        (is (identical? composed (:projector-frames (frame-service/preview-data cues composed))))))
    (is (= 1804 (count (:frame @frame))) "4 + 2 + 3,000 points, cut to 60%")
    (testing "a laser nothing reaches: nil"
      (is (nil? @(get (:projector-frames (let [cues [{:cell [0 0] :zone-frames {:graphics a}}]] (frame-service/preview-data cues (frame-service/laser-frames cues routing))))
                     :p1))))
    (testing "without routing: none"
      (is (= {} (:projector-frames (frame-service/preview-data cues)))))))

(deftest laser-frames-compose-the-tick-once-test
  (let [state {:projectors {:p1 {:name "Laser 1" :host "10.0.0.1" :zone-groups [:g1]}
                            :p2 {:name "Laser 2" :host "10.0.0.2" :zone-groups [:g2]}
                            :p3 {:name "Laser 3" :host "10.0.0.3" :zone-groups [:g3]}}
               :zone-groups {:g1 {:name "G1"} :g2 {:name "G2"} :g3 {:name "G3"}}}
        routing (rig/routing (rig/routing-inputs state))
        a (square 0.0)
        cues [{:cell [0 0] :zone-frames {:g1 a :g2 a :g3 a}}]
        calls (atom 0)
        orig compose/cue-pictures
        expected (into {} (map (fn [pid] [pid (frame-service/laser-frame cues routing pid)])) [:p1 :p2 :p3])]
    (with-redefs [compose/cue-pictures (fn [cs r] (swap! calls inc) (orig cs r))]
      (let [unused (frame-service/laser-frames cues routing)]
        (is (= 3 (count unused)))
        (is (zero? @calls) "a tick no laser reads never fans out"))
      (let [composed (frame-service/laser-frames cues routing)]
        (doseq [pid [:p1 :p2 :p3]]
          (is (= (get expected pid) @(get composed pid))))
        (is (= 1 @calls) "forcing every laser's delay calls cue-pictures once")))))

(defn- reroute-fx
  [id table]
  {:id id :effect-id :reroute :enabled? true :params {:table table}})

(defn- circle-cue
  [& reroutes]
  {:items [{:id :c :type :preset :preset-id :circle :enabled? true :effects []}]
   :reroutes (vec reroutes)})

(defn- at-beats
  [beats]
  {:accumulated-beats beats :effective-beats beats :phase-offset 0.0 :accumulated-ms (* 500.0 beats)
   :time-ms (* 500.0 beats) :bpm 120.0})

(def ^:private every-ref-ctx
  {:known? (constantly true)})

(defn- render-with
  [cue cue-beats global-beats & {:keys [cells global-effects zone-ctx pulses]}]
  (frame-service/generate-frames-by-zone
   cue (cond-> (at-beats cue-beats) pulses (assoc :pulses pulses))
   {:zone-effects cells
    :global-effects global-effects
    :global-ctx (cond-> (at-beats global-beats) pulses (assoc :pulses pulses))
    :zone-ctx (or zone-ctx every-ref-ctx)}))

(defn- the-circle []
  (:all (frame-service/generate-frames-by-zone (circle-cue) (at-beats 0.0) {})))

(defn- steps-cue
  [rows & {:as settings}]
  {:items [{:id :c :type :preset :preset-id :circle :enabled? true :effects []}]
   :target-steps (merge {:rows rows :steps (mapv vector rows) :rate 1.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own}
                        settings)})

(deftest cue-reroute-runs-before-grid-reroutes-test
  (testing "the cue's Reroute takes the All picture to Left, then the cell's takes Left to Right"
    (let [P (the-circle)
          cue (circle-cue (reroute-fx :cue-r {:all :auto/left}))
          cells [{:cell [0 1] :effect (reroute-fx :cell-r {:auto/left :auto/right})}]]
      (is (= {:auto/left P} (render-with cue 0.0 0.0)) "the cue's alone")
      (is (= {:auto/right P} (render-with cue 0.0 0.0 :cells cells)) "then the cell's"))))

(deftest grid-reroutes-run-in-reading-order-test
  (testing "twelve cells, put in out of order: the stage reads them row by row, left to right"
    (let [order [13 10 12 2 1 11 20 21 23 22 3 0]
          chains (reduce (fn [m n] (assoc m [(mod n 10) (quot n 10)]
                                          {:active? true :items [(reroute-fx (keyword (str "p" n)) {:auto/left :auto/right})]}))
                         {} order)
          state (tg/placed {:chains {:effect-chains chains}})
          cells (frame-service/get-active-zone-effects state)]
      (is (= [[0 0] [1 0] [2 0] [3 0] [0 1] [1 1] [2 1] [3 1] [0 2] [1 2] [2 2] [3 2]] (tg/fx-slots state (mapv :cell cells))))
      (is (= :p0 (get-in cells [0 :effect :id])))))
  (testing "a Reroute in row 0 runs before one in row 1, whichever was put in first"
    (let [X (the-circle)
          first-row {:active? true :items [(reroute-fx :s {:auto/left :auto/right})]}
          second-row {:active? true :items [(reroute-fx :t {:auto/right :group/c})]}
          state (tg/placed {:chains {:effect-chains (array-map [0 1] second-row [1 0] first-row)}})
          cells (frame-service/get-active-zone-effects state)
          cue {:target :auto/left :items [{:id :c :type :preset :preset-id :circle :enabled? true :effects []}]}]
      (is (= [[1 0] [0 1]] (tg/fx-slots state (mapv :cell cells))))
      (is (= {:group/c X} (render-with cue 0.0 1.0 :cells cells)) "Left to Right, then on to C")))
  (testing "only enabled Reroutes of cells that are on, in chain order, through groups; no point effect"
    (let [state (tg/placed {:chains {:effect-chains {[0 0] {:active? true :items [{:type :group :enabled? true
                                                                        :items [(reroute-fx :a {})
                                                                                (assoc (reroute-fx :b {}) :enabled? false)]}
                                                                       {:id :sc :effect-id :scale :enabled? true :params {}}
                                                                       (reroute-fx :c {})]}
                                          [1 0] {:active? false :items [(reroute-fx :d {})]}}}})]
      (is (= [:a :c] (mapv (comp :id :effect) (frame-service/get-active-zone-effects state)))))))

(defn- with-fake-stage!
  [id run-zones f]
  (effects/register-effect! {:id id :name "Fake zone stage" :category :zone :scope #{:global} :parameters []
                             :run-zones run-zones
                             :frame-op (fn [_ _ _ _] nil)})
  (try
    (f)
    (finally
      (swap! effects/!effect-registry dissoc id))))

(deftest zone-stage-runs-each-effects-own-stage-test
  (let [P (the-circle)
        calls (atom [])
        item {:id :fake :effect-id :test-fake-zone-stage :enabled? true :params {}}]
    (with-fake-stage! :test-fake-zone-stage
      (fn [frames params _]
        (swap! calls conj params)
        {:frames (update-keys frames (constantly :auto/odd)) :f (constantly :auto/odd)})
      (fn []
        (let [out (render-with (circle-cue item) 1.0 1.0)]
          (is (= {:auto/odd P} out) "the stage runs the registered effect's :run-zones")
          (is (= 1 (count @calls)))
          (is (nil? (meta out)) "nothing rides on the frames"))))))

(deftest reroute-cell-moves-every-playing-cue-test
  (let [P (the-circle)
        reroute (reroute-fx :rr {:auto/left :auto/odd :auto/right :auto/even})
        state (tg/placed {:chains {:effect-chains {[0 0] {:active? true :items [reroute]}}}})
        cells (frame-service/get-active-zone-effects state)
        left-cue {:target :auto/left :items [{:id :c :type :preset :preset-id :circle :enabled? true :effects []}]}
        right-cue {:target :auto/right :items [{:id :c :type :preset :preset-id :circle :enabled? true :effects []}]}
        alternating (steps-cue [:auto/left :auto/right])]
    (is (= [:rr] (mapv (comp :id :effect) cells)) "a Reroute cell that is on runs in the zone stage")
    (is (= {:auto/odd P} (render-with left-cue 0.0 0.0 :cells cells)) "a cue drawn into Left goes to Odd")
    (is (= {:auto/even P} (render-with right-cue 0.0 0.0 :cells cells)) "one drawn into Right to Even")
    (is (= {:auto/odd P} (render-with alternating 0.0 0.0 :cells cells)) "a cue's own steps light Left, then the cell reroutes it")
    (is (= {:auto/even P} (render-with alternating 1.0 0.0 :cells cells)) "and Right on the next step")
    (is (= {:all P} (render-with (circle-cue) 0.0 0.0 :cells cells)) "All isn't in the table, so it stays")
    (is (nil? (meta (render-with left-cue 0.0 0.0 :cells cells))) "a Reroute has no step to store")))

(deftest stage-runs-before-point-effects-test
  (let [P (the-circle)
        half {:effects [{:id :half :effect-id :scale :enabled? true :params {:x-scale 0.5 :y-scale 1.0}}]}
        cue (circle-cue (reroute-fx :p {:all :auto/right}))
        out (render-with cue 1.0 1.0 :global-effects half)]
    (is (= [:auto/right] (keys out)) "moved first")
    (is (= (effects/apply-effect-chain P half (at-beats 1.0)) (:auto/right out)) "then the point effect on the moved picture"))
  (testing "the point chain leaves the zone-stage effects out"
    (let [state (tg/placed {:chains {:effect-chains {[0 0] {:active? true :items [(reroute-fx :p {})
                                                                       {:id :sc :effect-id :scale :enabled? true :params {}}]}}}})]
      (is (= [:sc] (mapv :id (:effects (frame-service/get-active-global-effects state)))))
      (is (nil? (frame-service/get-active-global-effects (tg/placed {:chains {:effect-chains {[0 0] {:active? true :items [(reroute-fx :p {})]}}}})))
          "a cell of Reroutes only: no point chain at all")
      (is (= [:p] (mapv (comp :id :effect) (:zone-effects (frame-service/render-context state {} (:global show-time/initial-runtime)))))
          "the render context carries them apart"))))

(deftest copy-gets-point-effects-once-test
  (let [half {:effects [{:id :half :effect-id :scale :enabled? true :params {:x-scale 0.5 :y-scale 1.0}}]}
        cue (steps-cue [:auto/left :auto/right :group/c :group/d] :steps [[:auto/left :group/c] [:auto/right :group/d]])
        [out calls] (counting-chains #(render-with cue 0.0 0.0 :global-effects half))]
    (is (= [[:auto/left :group/c]] (keys out)) "A and C lit: one frame under both")
    (is (= 1 calls) "one picture, one run of the point chain")))

(deftest throwing-stage-effect-leaves-the-frames-test
  (let [P (the-circle)
        broken {:id :broken :effect-id :test-throwing-zone-stage :enabled? true :params {}}
        good (reroute-fx :good {:all :auto/right})]
    (with-fake-stage! :test-throwing-zone-stage
      (fn [_ _ _] (throw (ex-info "broken" {})))
      (fn []
        (output-errors/clear!)
        (is (= {:auto/right P} (render-with (circle-cue broken good) 1.0 1.0)) "the broken one is skipped, the next one runs")
        (is (some? (get (output-errors/snapshot) [:reroutes :cue :broken])) "reported under its id")
        (is (= {:all P} (render-with (circle-cue broken) 1.0 1.0)) "alone: the frames as they were")
        (testing "a cell's too"
          (is (= {:all P} (render-with (circle-cue) 1.0 1.0 :cells [{:cell [2 1] :effect (assoc broken :id :cell-broken)}])))
          (is (some? (get (output-errors/snapshot) [:reroutes :effects :cell-broken]))))
        (output-errors/clear!)))))

(deftest unregistered-cue-stage-item-is-skipped-quietly-test
  (let [P (the-circle)
        gone {:id :gone :effect-id :no-such-effect :enabled? true :params {}}
        good (reroute-fx :good {:all :auto/right})]
    (output-errors/clear!)
    (is (= {:auto/right P} (render-with (circle-cue gone good) 1.0 1.0)) "the next one runs")
    (is (nil? (get (output-errors/snapshot) [:reroutes :cue :gone])) "as a cell's is: skipped, not reported")
    (output-errors/clear!)))

(deftest a-loop-that-doesnt-play-doesnt-wrap-the-windows-test
  (let [cue (fn [lp] (assoc (timeline-cue {}) :loop lp))]
    (is (seq (render-at (cue {:enabled? true :start 0.0 :duration 4.0}) 5.0))
        "a loop of 0-4: beat 5 sees the clip at its beat 1")
    (doseq [lp [{:enabled? true :start "0" :duration 4.0} {:enabled? true :duration 4.0}
                {:enabled? true :start 0.0 :duration ##NaN}]]
      (is (= {} (render-at (cue lp) 5.0))
          (str (pr-str lp) ": no loop (model/loop-of), as the playhead (cue-timing) has none: beat 5 is past the clip")))))

(deftest steps-cue-and-global-clock-test
  (let [P (the-circle)
        on (fn [clock] (render-with (steps-cue [:auto/left :auto/right] :clock clock) 1.0 6.0))]
    (is (= {:auto/right P} (on :cue)) "the cue's start: beat 1 is step 1")
    (is (= {:auto/left P} (on :global)) "the show's beats: beat 6 is step 6")))

(deftest steps-on-a-press-test
  (let [P (the-circle)
        cue (steps-cue [:auto/left :auto/right :group/c] :step-on :hit)
        press (fn [n] {:hit {:count n :beats 0.25 :ms 125.0 :held? false :since-release 0.25 :recent [0.25]}})]
    (is (= {:auto/left P} (render-with cue 7.3 7.3)) "no press: step 0, whatever the beat")
    (is (= {:auto/right P} (render-with cue 7.3 7.3 :pulses (press 1))) "one HIT: one step")
    (is (= {:auto/left P} (render-with cue 7.3 7.3 :pulses (press 3))) "three: round to A again")
    (testing "the step goes with the frames"
      (is (= 1 (:target-step (meta (render-with cue 7.3 7.3 :pulses (press 1)))))))))

(deftest no-reroute-renders-as-before-test
  (let [cue (circle-cue)
        plain (frame-service/generate-frames-by-zone (dissoc cue :reroutes) (at-beats 1.0) {})
        stage-calls (atom 0)
        reroute-def (effects/get-effect :reroute)]
    (swap! effects/!effect-registry assoc :reroute
           (assoc reroute-def :run-zones (fn [& args] (swap! stage-calls inc) (apply (:run-zones reroute-def) args))))
    (try
      (is (= plain (render-with cue 1.0 1.0)) "no Reroute on the cue, none in a cell")
      (is (= plain (render-with (circle-cue (assoc (reroute-fx :p {:all :auto/left}) :enabled? false)) 1.0 1.0))
          "a disabled Reroute is none")
      (is (zero? @stage-calls) "the stage doesn't even run")
      (is (nil? (meta (render-with cue 1.0 1.0))) "and nothing new rides on the frames")
      (render-with (circle-cue (reroute-fx :p {:all :auto/left})) 1.0 1.0)
      (is (= 1 @stage-calls) "an enabled one runs it")
      (finally
        (swap! effects/!effect-registry assoc :reroute reroute-def)))
    (is (= plain (render-with cue 1.0 1.0 :zone-ctx nil)) "no zone context: the same")))

(deftest item-points-follow-the-stage-test
  (let [cue (assoc (circle-cue (reroute-fx :p {:all :auto/right})) :items
                   [{:id :ring :type :preset :preset-id :circle :enabled? true :effects []}])
        out (frame-service/generate-frames-by-zone cue (at-beats 1.0) {:item-points? true :zone-ctx every-ref-ctx
                                                                  :global-ctx (at-beats 1.0)})]
    (is (= [[:ring {:auto/right (count (:auto/right out))}]] (:item-points (meta out)))
        "an editor's \"Most points\" finds the item where the Reroute put it")))

(deftest split-clip-renders-as-the-whole-test
  (let [whole {:id :a :type :preset :preset-id :circle :track-id :t :enabled? true
               :timeline/start 0.0 :timeline/duration 4.0
               :effects [{:id :fx :effect-id :rotation :enabled? true
                          :params {:angle {:type :sine :min 0.0 :max 180.0 :period 3.0}}}]}
        cue (timeline-cue {:items [whole]})
        split (model/apply-op cue {:op :split-clips :clip-ids #{:a} :at 2.0 :snap? false})
        render (fn [c b] (frame-service/generate-frames-by-zone c (beats-ctx b)))]
    (is (= 2 (count (:items split))))
    (doseq [b [1.5 2.25 3.0]]
      (is (= (render cue b) (render split b)) (str "beat " b)))
    (is (not= (render cue 1.5) (render cue 3.0)) "the rotation does move")))

(def ^:private takes-show
  (model/apply-op (timeline-cue {:items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                                          :timeline/start 0.0 :timeline/duration 4.0}]}) {:op :add-take :track-id :t :take {:id :k1 :span [0.0 8.0]
                      :items [{:id :sq :type :preset :preset-id :square :enabled? true :effects []
                               :timeline/start 0.0 :timeline/duration 4.0}]}}))

(defn- without-lanes [cue]
  (-> cue
      (update :items #(filterv (comp nil? :take-id) %))
      (update :tracks (fn [ts] (mapv #(dissoc % :takes) ts)))))

(deftest lane-items-dont-play-test
  (let [two-takes (model/apply-op takes-show {:op :add-take :track-id :t :take {:id :k2 :span [0.0 8.0] :mode :overdub
                                                  :items [{:id :tri :type :preset :preset-id :triangle :enabled? true :effects []
                                                           :timeline/start 1.0 :timeline/duration 2.0}]}})
        render (fn [c b] (frame-service/generate-frames-by-zone c (beats-ctx b)))]
    (is (some :take-id (:items two-takes)))
    (doseq [b [0.5 1.5 3.0]]
      (is (= (render (without-lanes two-takes) b) (render two-takes b)) (str "beat " b)))))

(defn- take-id-of [cue n]
  (some #(when (= n (:name %)) (:id %)) (:takes (first (:tracks cue)))))

(deftest auditioned-take-plays-instead-of-the-main-lane-test
  (let [k1-alone (timeline-cue {:items [{:id :sq :type :preset :preset-id :square :track-id :t :enabled? true :effects []
                                         :timeline/start 0.0 :timeline/duration 4.0}]})
        replaced (model/apply-op takes-show {:op :add-take :track-id :t :take {:id :k2 :span [0.0 8.0] :items []}})
        render (fn [c opts] (frame-service/generate-frames-by-zone c (beats-ctx 1.0) opts))]
    (is (= (render k1-alone {}) (render replaced {:audition {:t :k1}})) "k1's square, not the main lane")
    (is (= {} (render replaced {:audition {:t (take-id-of replaced "Take 2")}})) "an empty take: nothing on its track")
    (is (= {} (render replaced {})) "the main lane, empty after the replace")))

(deftest audition-of-a-missing-take-is-ignored-test
  (let [render (fn [opts] (frame-service/generate-frames-by-zone takes-show (beats-ctx 1.0) opts))]
    (is (= (render {}) (render {:audition {:t :gone}})))
    (is (= (render {}) (render {:audition {:nope :k1}})))))

(deftest no-light-items-draw-nothing-test
  (doseq [item [{:id :p :type :press :role :hit :press {:src :input}}
                {:id :f :type :fx :effects [{:id :e :effect-id :scale :enabled? true :params {:x-scale 2.0 :y-scale 2.0}}]}
                {:id :a :type :automation :slot :slider-1 :points [[0.0 1.0]]}
                {:id :b :type :blackout}]]
    (is (= {} (frame-service/generate-frames-by-zone
               (timeline-cue {:items [(assoc item :track-id :t :timeline/start 0.0 :timeline/duration 4.0)]})
               (beats-ctx 1.0)))
        (str (:type item)))))

(deftest pass-quiets-what-it-records-test
  (let [clip (fn [id preset track] {:id id :type :preset :preset-id preset :track-id track :enabled? true :effects []
                                     :timeline/start 0.0 :timeline/duration 4.0})
        cue (model/normalize-timeline-cue
             {:editor-type :timeline :tracks [{:id :t :type :track} {:id :armed :type :track}]
              :items [(clip :a :circle :t)
                      (clip :b :square :armed)
                      (assoc (clip :bed :triangle :t) :recorded {:voice :bed :role :vibe})
                      {:id :d :type :blackout :track-id :t :timeline/start 0.0 :timeline/duration 4.0}]})
        render (fn [c opts] (frame-service/generate-frames-by-zone c (beats-ctx 1.0) opts))
        only (fn [ids] (update cue :items (fn [items] (filterv #(contains? ids (:id %)) items))))]
    (is (= (render cue {}) (render cue {:pass nil})) "no :pass: as before")
    (is (= (render (only #{:a :bed}) {}) (render cue {:pass {:tracks #{:armed}}}))
        "replace mode: the armed track's main lane is quiet")
    (is (= (render (only #{:a :b}) {}) (render cue {:pass {:tracks #{} :bed? true}})) "bed clips quiet while :bed?")
    (is (= (render cue {}) (render cue {:pass {:tracks #{} :blackout? true}}))
        "a :blackout item draws nothing either way; while :blackout? it doesn't play (P1 darkens by it)")))

(defn- xs [frame] (mapv first (remove (fn [[_ _ r g b]] (= 0.0 r g b)) (frame/->vectors frame))))

(deftest show-look-runs-between-the-zone-stage-and-the-grid-test
  (testing "the cue's Reroute moves its picture, then the show's look (a translate) runs, then the grid's Scale"
    (let [P (the-circle)
          cue (circle-cue (reroute-fx :cue-p {:all :auto/left}))
          look [{:offset 0.0 :cells [(tg/ck 0 1)]
                 :effects [{:id :t :effect-id :translate :enabled? true :params {:x 0.1 :y 0.0}}]}]
          grid {:effects [{:id :s :effect-id :scale :enabled? true :params {:x-scale 1.2 :y-scale 1.0 :uniform? false}}]}
          out (frame-service/generate-frames-by-zone
               cue (at-beats 0.0)
               {:show-look look :global-effects grid :global-ctx (at-beats 0.0) :zone-ctx every-ref-ctx})]
      (is (= [:auto/left] (keys out)) "the zone stage ran first")
      (is (every? true? (map (fn [x0 x] (< (Math/abs (- (* 1.2 (+ x0 0.1)) x)) 1e-9)) (xs P) (xs (:auto/left out))))
          "the look before the grid: (x + 0.1) × 1.2, not x × 1.2 + 0.1")))
  (testing ":dark? draws nothing, its editor's metadata kept"
    (is (= {} (frame-service/generate-frames-by-zone (circle-cue) (at-beats 0.0) {:dark? true})))
    (is (= {:item-points []} (meta (frame-service/generate-frames-by-zone (circle-cue) (at-beats 0.0) {:dark? true :item-points? true}))))))

(deftest point-cells-combine-in-reading-order-test
  (let [translate {:active? true :items [{:id :tr :effect-id :translate :enabled? true :params {:x 0.5 :y 0.0}}]}
        rotation {:active? true :items [{:id :ro :effect-id :rotation :enabled? true :params {:angle 90.0}}]}
        hue {:active? true :items [{:id :hu :effect-id :hue-shift :enabled? true :params {:degrees 60.0}}]}
        order (fn [state] (mapv :id (:effects (frame-service/get-active-global-effects state))))]
    (is (= [:ro :tr] (order (-> (domains/build-initial-state) (tg/with-fx [3 3] translate) (tg/with-fx [0 3] rotation))))
        "G2 a: D1's Rotation before D4's Translate, though D4 was put first")
    (is (= [:hu :ro :tr] (order (-> (domains/build-initial-state)
                                    (tg/with-fx [3 3] translate) (tg/with-fx [0 3] rotation) (tg/with-fx [7 0] hue))))
        "row by row: A8 before row D")
    (is (= [:hu :ro :tr] (order (-> (domains/build-initial-state)
                                    (tg/with-fx [7 0] hue) (tg/with-fx [0 3] rotation) (tg/with-fx [3 3] translate)
                                    (tg/assoc-fx-in [7 0] [:name] "Hue"))))
        "the same cells put in another order, or edited: the same chain")))

(deftest a-master-cell-runs-last-test
  (let [fx (fn [effect-id params] {:active? true :items [{:id effect-id :effect-id effect-id :enabled? true :params params}]})
        master (faders/master-cell)
        orange {:items [{:id :o :type :preset :preset-id :circle :enabled? true :effects []
                         :params {:red 1.0 :green 0.6 :blue 0.2}}]}
        state (fn [cells] (tg/with-fxs (domains/build-initial-state) cells))
        brightest (fn [cells level]
                    (let [rc (frame-service/render-context (assoc-in (state cells) [:config :input :macro-map] {[:midi 0 7] :slider-1})
                                                           {[:midi 0 7] level} (show-time/global-clock))]
                      (reduce max 0.0 (mapcat #(drop 2 %) (frame/->vectors (:all (frame-service/generate-frames-by-zone orange test-timing-ctx rc)))))))
        close? (fn [a b] (< (Math/abs (- (double a) (double b))) 1e-9))
        order (fn [chain] (mapv :effect-id (:effects chain)))]
    (doseq [[added level] [[(fx :set-color {:red 1.0 :green 1.0 :blue 1.0}) 0.25]
                           [(fx :intensity {:amount 3.0}) 0.25]
                           [(fx :color-filter {:r-mult 2.0 :g-mult 2.0 :b-mult 2.0}) 0.25]
                           [(fx :threshold {:threshold 0.04}) 0.03]]]
      (is (close? level (brightest {[0 3] master [1 3] added} level))
          (str (get-in added [:items 0 :effect-id]) " in the cell after the Master, fader 1 at " level)))
    (testing "the other cells keep their reading order, on the live grid and under a show's own look"
      (let [s (state {[0 0] master
                      [2 0] (fx :hue-shift {:degrees 60.0})
                      [1 1] (fx :set-color {:red 1.0 :green 1.0 :blue 1.0})})]
        (is (= [:hue-shift :set-color :intensity] (order (frame-service/get-active-global-effects s))))
        (is (= [:hue-shift :set-color :intensity] (order (:global-effects (frame-service/show-grid s)))))))
    (testing "a Master in a cell with other effects, in a group too, still runs last, and they keep their place"
      (let [the-master (first (:items master))
            white (first (:items (fx :set-color {:red 1.0 :green 1.0 :blue 1.0})))
            hue (fx :hue-shift {:degrees 60.0})]
        (doseq [[what cells] [["before a colour in its cell" {[0 3] {:active? true :items [the-master white]}}]
                              ["after a colour in its cell" {[0 3] {:active? true :items [white the-master]}}]
                              ["in a group" {[0 3] {:active? true :items [{:id :g :type :group :items [the-master]} white]}}]
                              ["a colour in a later cell" {[0 3] {:active? true :items [the-master (first (:items hue))]}
                                                           [1 3] {:active? true :items [white]}}]]]
          (is (close? 0.25 (brightest cells 0.25)) what))
        (let [s (state {[0 3] {:active? true :items [the-master (first (:items hue))]}
                        [1 3] {:active? true :items [white]}})]
          (is (= [:hue-shift :set-color :intensity] (order (frame-service/get-active-global-effects s))))
          (is (= [:hue-shift :set-color :intensity] (order (:global-effects (frame-service/show-grid s))))))
        (testing "one that is off dims nothing"
          (doseq [off [(assoc the-master :enabled? false)
                       {:id :g :type :group :enabled? false :items [the-master]}]]
            (is (close? 1.0 (brightest {[0 3] {:active? true :items [off white]}} 0.25)))))))))

(deftest show-grid-leaves-out-the-fx-sets-point-effects-but-a-master-test
  (let [scale {:active? true :items [{:id :sc :effect-id :scale :enabled? true :params {:x-scale 2.0}}]}
        master (assoc (faders/master-cell) :active? true)
        rainbow {:active? true :items [{:id :hu :effect-id :hue-shift :enabled? true :params {:degrees 60.0}}]}
        hop {:active? true :items [(reroute-fx :hop {:auto/left :auto/right})]}
        state (tg/placed {:chains {:effect-chains {[0 1] scale [5 5] hop [0 3] master [6 0] rainbow}}
               :vibe-runtime {:fx-on [(tg/fk 0 1) (tg/fk 5 5) (tg/fk 0 3)]}})
        {:keys [live-cells global-effects] :as grid} (frame-service/show-grid state)]
    (is (= #{(tg/fk 0 3) (tg/fk 6 0)} live-cells) "the FX set's cells are left out, but the one holding a Master")
    (is (= #{:intensity :hue-shift} (set (map :effect-id (:effects global-effects)))))
    (is (not (contains? grid :zone-effects)) "the FX set's Reroutes aren't its: the live grid's stay on a show's frames")
    (is (= 3 (count (:effects (frame-service/get-active-global-effects state)))) "the live grid, as today: every point effect")))

(deftest ilda-item-follows-cue-time-test
  (let [file (ilda-support/load-fixture! "GHOST.ild")
        item {:id :g :type :preset :preset-id :ilda :enabled? true :effects []
              :params {:file file :playback :loop :timing :fps :fps 30.0}}
        frame-at (fn [i] (ilda/frame (:sha file) i))
        ctx (fn [ms beats] {:accumulated-beats beats :effective-beats beats :phase-offset 0.0
                            :accumulated-ms ms :time-ms ms :bpm 120.0})]
    (testing "a grid cue's item shows the frame its cue's time gives"
      (is (= (frame-at 0) (:all (frame-service/generate-frames-by-zone {:items [item]} (ctx 0.0 0.0)))))
      (is (= (frame-at 30) (:all (frame-service/generate-frames-by-zone {:items [item]} (ctx 1000.0 2.0))))))
    (testing "a show's clip counts from its own start"
      (let [show (timeline-cue {:items [(assoc item :track-id :t :timeline/start 8.0 :timeline/duration 64.0)]})]
        (is (= (frame-at 0) (:all (frame-service/generate-frames-by-zone show (ctx 4000.0 8.0)))))
        (is (= (frame-at 30) (:all (frame-service/generate-frames-by-zone show (ctx 5000.0 10.0)))))
        (is (empty? (frame-service/generate-frames-by-zone show (ctx 2000.0 4.0))) "before it starts")))))

(def ^:private replay-show-id #uuid "00000000-0000-4000-8000-0000000005f1")

(def ^:private replay-frames-golden-file "test-resources/recorded-shows/replay-frames-golden.edn")

(defn- played-frames
  [shows beats prepare]
  (state/init-state! (-> (domains/build-initial-state)
                         (assoc-in [:timing :bpm] 120.0)
                         (assoc-in [:chains :shows] shows)
                         prepare))
  (show-time/reset-runtime!)
  (try
    (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})
                  events/dispatch! (fn [_])]
      (doseq [id (keys shows)]
        (state/swap-state! update :playback cue-timing/activate-cue (shows/play-key id) (random-uuid)
                           {:timeline? true :start-beat 0.0}))
      (let [last-beat (double (apply max beats))
            at (set (map double beats))]
        (into (sorted-map)
              (keep (fn [i]
                      (let [s (show-clock/tick! (* i 125000000))
                            b (* 0.25 i)]
                        (when (contains? at b)
                          [b (into {} (map (fn [c] [(:cell c) (:zone-frames c)])) (:cues s))]))))
              (range (inc (long (* 4 last-beat)))))))
    (finally
      (show-clock/stop!)
      (show-time/reset-runtime!))))

(defn replay-show-frames
  "{beat {target digest}}: what replay-show.edn draws, played on the show
   clock from beat 0 at 120 BPM and ticked every quarter beat to beat 16, so
   every frame goes through cue-render and generate-frames-by-zone."
  []
  (let [show (model/normalize-timeline-cue (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn")))
        k (shows/play-key replay-show-id)]
    (into (sorted-map)
          (update-vals (played-frames {replay-show-id show} (map #(* 0.25 %) (range 65)) identity)
                       #(into (sorted-map) (update-vals (get % k) rig-shows/digest))))))

(defn record-replay-frames-golden!
  "Write replay-frames-golden.edn from today's render, when a change means
   the replay fixture to draw otherwise."
  []
  (with-open [w (io/writer replay-frames-golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; What replay-show.edn draws at each quarter beat from 0 to 16")
      (println ";; (laser-show.services.frame-service-test/record-replay-frames-golden!),")
      (println ";; each frame's numbers hashed in steps of 1/65536 (rig-shows/digest).")
      (pprint/pprint (replay-show-frames)))))

(deftest replay-show-frames-golden-test
  (let [expected (edn/read-string (slurp replay-frames-golden-file))
        got (replay-show-frames)]
    (is (= (sort (keys expected)) (keys got)) "every quarter beat from 0 to 16")
    (doseq [b (sort (keys expected))]
      (is (= (get expected b) (get got b)) (str "beat " b)))))

(deftest replay-show-frames-golden-from-packed-presets-test
  (let [expected (edn/read-string (slurp replay-frames-golden-file))
        got (rig-shows/with-packed-presets replay-show-frames)]
    (is (= (sort (keys expected)) (keys got)))
    (doseq [b (sort (keys expected))]
      (is (= (get expected b) (get got b)) (str "beat " b)))))

(def ^:private s2 #uuid "00000000-0000-4000-8000-0000000c0002")
(def ^:private e7 #uuid "00000000-0000-4000-8000-0000000c00e7")
(def ^:private e8 #uuid "00000000-0000-4000-8000-0000000c00e8")

(defn- width-of [frame]
  (let [xs (xs frame)]
    (if (seq xs) (- (apply max xs) (apply min xs)) 0.0)))

(defn- scale-effect [id x] {:id id :effect-id :scale :enabled? true :params {:x-scale x :y-scale 1.0 :uniform? false}})

(defn- curve [id e pts & {:as more}]
  (merge {:id id :type :automation :name "X Scale" :param {:effect e :key :x-scale} :points pts :track-id :curves
          :timeline/start 0.0 :timeline/duration 16.0}
         more))

(defn- driven-show
  [track-effects folder-effects items]
  (model/normalize-timeline-cue
   {:editor-type :timeline :timeline/length 16.0
    :tracks [{:id :f :type :group :effects folder-effects
              :items [{:id :t :type :track :effects track-effects}]}
             {:id :curves :type :track :curve-of (:param (first items) {:effect e7 :key :x-scale})}]
    :items (into [{:id :c :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                   :timeline/start 0.0 :timeline/duration 16.0}]
                 items)}))

(defn- show-width [show beat prepare]
  (width-of (:all (get-in (played-frames {s2 show} [beat] prepare) [(double beat) (shows/play-key s2)]))))

(deftest param-curves-reach-track-and-folder-effects-test
  (let [flat (show-width (driven-show [] [] []) 2 identity)]
    (testing "a track effect's curve: X scale 0.6 → 1.0 at 0, 0.7 → 2.0 from 4"
      (let [show (driven-show [(scale-effect e7 1.0)] [] [(curve :a3 e7 [[0.0 0.6] [4.0 0.7]])])]
        (is (< (Math/abs (- flat (show-width show 0 identity))) 1e-6))
        (is (< (Math/abs (- (* 2.0 flat) (show-width show 4 identity))) 1e-6))
        (is (< (Math/abs (- (* 2.0 flat) (show-width show 8 identity))) 1e-6) "held past its last point")))
    (testing "a folder effect's curve"
      (let [show (driven-show [] [(scale-effect e8 1.0)] [(curve :a4 e8 [[0.0 0.55]])])]
        (is (< (Math/abs (- (* 0.5 flat) (show-width show 2 identity))) 1e-6))))
    (testing "its curve track muted: the static value"
      (let [show (-> (driven-show [(scale-effect e7 1.0)] [] [(curve :a3 e7 [[0.0 0.7]])])
                     (assoc-in [:tracks 1 :muted?] true))]
        (is (< (Math/abs (- flat (show-width show 2 identity))) 1e-6))))))

(deftest clip-envelopes-reach-their-clip-only-test
  (let [clip (fn [id start fx] {:id id :type :preset :preset-id :circle :track-id :t :enabled? true :effects [fx]
                                :timeline/start start :timeline/duration 4.0})
        show (fn [env] (model/normalize-timeline-cue
                        {:editor-type :timeline :timeline/length 16.0 :tracks [{:id :t :type :track}]
                         :items [(clip :c1 0.0 (cond-> (scale-effect e7 1.0) env (assoc :automation env)))
                                 (clip :c2 4.0 (scale-effect e8 1.0))]}))
        flat (show-width (show nil) 2 identity)]
    (is (< (Math/abs (- (* 2.0 flat) (show-width (show {:x-scale [[0.0 0.7]]}) 2 identity))) 1e-6) "its own clip")
    (is (< (Math/abs (- flat (show-width (show {:x-scale [[0.0 0.7]]}) 6 identity))) 1e-6) "the next clip, not")))

(deftest automation-stays-off-the-grid-and-fx-looks-test
  (let [driven (fn [items] (driven-show [(scale-effect e7 1.0)] [] (into [(curve :a3 e7 [[0.0 0.7]])] items)))
        grid (fn [st] (tg/with-fx st [0 1] {:active? true :items [(scale-effect e7 1.0)]}))
        flat (show-width (driven-show [] [] []) 2 identity)]
    (testing "a grid cell's effect with the curve's effect id isn't driven"
      (is (< (Math/abs (- (* 2.0 flat) (show-width (driven []) 2 grid))) 1e-6)))
    (testing "nor an FX item's"
      (let [fx {:id :fx1 :type :fx :name "Look" :fx/cell (tg/fk 0 1) :fx/beat-offset 0.0 :effects [(scale-effect e7 1.0)]
                :track-id :t :timeline/start 0.0 :timeline/duration 16.0 :recorded {:vibe :v-1 :by :set :session :s :pass 1}}]
        (is (< (Math/abs (- (* 2.0 flat) (show-width (driven [fx]) 2 identity))) 1e-6))))))

(deftest automation-touch-reaches-the-render-test
  (let [show (driven-show [(scale-effect e7 1.0)] [] [(curve :a3 e7 [[0.0 0.55]])])
        entry {:cell (shows/play-key s2) :cue-chain show
               :cue-timing {:accumulated-beats 2.0 :accumulated-ms 1000.0 :phase-offset 0.0}
               :params (replay/param-index show (model/playing-items show {}))}
        ctx-of (fn [render-ctx] (:ctx (frame-service/cue-render entry render-ctx 120.0)))]
    (is (= {e7 {:x-scale 0.55}} (:param-automation (ctx-of {}))))
    (is (not (contains? (ctx-of {}) :automation-touch)) "no touch: nothing added")
    (is (= {e7 #{:x-scale}} (:automation-touch (ctx-of {:automation-touch {e7 #{:x-scale}}})))
        "the recorded show's touches, on its timing context beside its curves")))

(deftest a-blackout-wins-over-automation-test
  (let [show (driven-show [(scale-effect e7 1.0)] []
                          [(curve :a3 e7 [[0.0 0.7]]) {:id :b :type :blackout :track-id :t :timeline/start 1.0 :timeline/duration 2.0}])]
    (is (= {} (get-in (played-frames {s2 show} [2] identity) [2.0 (shows/play-key s2)])))
    (is (pos? (show-width show 4 identity)) "after it, drawn again")))

(deftest a-bad-automation-off-never-stops-a-tick-test
  (let [clip-show (fn [off] (model/normalize-timeline-cue
                             {:editor-type :timeline :timeline/length 16.0 :tracks [{:id :t :type :track}]
                              :items [{:id :c1 :type :preset :preset-id :circle :track-id :t :enabled? true
                                       :timeline/start 0.0 :timeline/duration 8.0
                                       :effects [(cond-> (assoc (scale-effect e7 1.0) :automation {:x-scale [[0.0 0.7]]})
                                                   (some? off) (assoc :automation-off off))]}]}))
        driven (show-width (clip-show nil) 2 identity)]
    (doseq [off [5 "x" {:x-scale true} [] [7]]]
      (output-errors/clear!)
      (is (< (Math/abs (- driven (show-width (clip-show off) 2 identity))) 1e-6)
          (str (pr-str off) ": read as no override, the envelope plays"))
      (is (nil? (get (output-errors/snapshot) [:effect e7])) (str (pr-str off) ": the effect didn't fail")))
    (doseq [off [#{:x-scale "y"} [:x-scale]]]
      (is (< (Math/abs (- (* 0.5 driven) (show-width (clip-show off) 2 identity))) 1e-6)
          (str (pr-str off) ": its keywords are kept, so X scale is off and plays its own 1.0")))))

(def ^:private recorded-show-id #uuid "00000000-0000-4000-8000-0000000005ec")

(def ^:private automated-frames-golden-file "test-resources/recorded-shows/automated-frames-golden.edn")

(defn recorded-show-automated-frames
  "{beat {target digest}}: what recorded-show.edn draws at beats 8, 10, 12
   and 15, where its circle's X scale envelope and its Set Hue curve drive
   it (C-4), played on the show clock from beat 0 at 120 BPM."
  []
  (let [shows (update-vals (edn/read-string (slurp "test-resources/recorded-shows/recorded-show.edn")) model/normalize-timeline-cue)
        k (shows/play-key recorded-show-id)]
    (into (sorted-map)
          (update-vals (played-frames shows [8.0 10.0 12.0 15.0] identity)
                       #(into (sorted-map) (update-vals (get % k) rig-shows/digest))))))

(defn record-automated-frames-golden!
  "Write automated-frames-golden.edn from today's render, when a change
   means parameter automation to draw otherwise."
  []
  (with-open [w (io/writer automated-frames-golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; What recorded-show.edn draws at beats 8, 10, 12 and 15, its envelope and its")
      (println ";; curve playing (laser-show.services.frame-service-test/record-automated-frames-golden!),")
      (println ";; each frame's numbers hashed in steps of 1/65536 (rig-shows/digest).")
      (pprint/pprint (recorded-show-automated-frames)))))

(deftest recorded-show-automated-frames-golden-test
  (let [expected (edn/read-string (slurp automated-frames-golden-file))
        got (recorded-show-automated-frames)]
    (is (= [8.0 10.0 12.0 15.0] (sort (keys expected))))
    (doseq [b (sort (keys expected))]
      (is (= (get expected b) (get got b)) (str "beat " b)))))

(deftest recorded-show-automated-frames-golden-from-packed-presets-test
  (let [expected (edn/read-string (slurp automated-frames-golden-file))
        got (rig-shows/with-packed-presets recorded-show-automated-frames)]
    (doseq [b (sort (keys expected))]
      (is (= (get expected b) (get got b)) (str "beat " b)))))

(def ^:private plan-steps
  {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right] [] [:auto/left :auto/right]]
   :rate 2.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own})

(def ^:private inheriting-circle {:id :c :type :preset :preset-id :circle :enabled? true :effects []})

(def ^:private own-square {:id :own :type :preset :preset-id :square :enabled? true :effects [] :target :auto.laser/p2})

(defn- stepping-cue [& items]
  {:items (vec items) :target-steps plan-steps})

(deftest target-steps-move-only-inheriting-items-test
  (let [P (the-circle)
        S (:auto.laser/p2 (render-with {:items [own-square]} 0.0 0.0))
        at #(render-with (stepping-cue inheriting-circle own-square) % 9.0)]
    (is (= [{:auto/left P :auto.laser/p2 S}
            {:auto/right P :auto.laser/p2 S}
            {:auto.laser/p2 S}
            {[:auto/left :auto/right] P :auto.laser/p2 S}
            {:auto/left P :auto.laser/p2 S}]
           (mapv at [0.0 0.5 1.0 1.5 2.0]))
        "at cue beats 0 to 2: the circle steps Left, Right, rest, Left + Right, Left; the square stays on its laser")
    (is (= [0 1 2 3 4] (mapv #(:target-step (meta (at %))) [0.0 0.5 1.0 1.5 2.0])) "the step rides on the frames, a rest's too")
    (testing "a group with its own target, and its children, never step"
      (let [grouped (stepping-cue {:id :g :type :group :enabled? true :target :graphics :items [inheriting-circle]})]
        (is (= [{:graphics P} {:graphics P} {:graphics P}] (mapv #(render-with grouped % 0.0) [0.0 0.5 1.0])))))
    (testing "a group that inherits passes the step down: its child with a target of its own keeps it"
      (let [grouped (stepping-cue {:id :g :type :group :enabled? true :items [inheriting-circle own-square]})]
        (is (= {:auto/right P :auto.laser/p2 S} (render-with grouped 0.5 0.0)))
        (is (= {:auto.laser/p2 S} (render-with grouped 1.0 0.0)) "a rest darkens only what inherits")))
    (testing "a track with its own target never steps"
      (let [cue (assoc (timeline-cue {:tracks [{:id :t :type :track :target :graphics}]}) :target-steps plan-steps)]
        (is (= [:graphics] (keys (render-at cue 1.0))))))))

(deftest rest-is-dark-not-the-column-test
  (let [P (the-circle)
        render (fn [beats]
                 (frame-service/generate-frames-by-zone
                  (stepping-cue inheriting-circle) (at-beats beats)
                  {:column-target :graphics :show-target :beams :global-ctx (at-beats beats)}))]
    (is (= {} (render 1.0)) "step 2 is a rest: nothing that inherits draws, not the column's nor the show's")
    (is (= 2 (:target-step (meta (render 1.0)))) "the rest's step is still on the frames")
    (is (= {:auto/left P} (render 0.0)) "a lit step is the cue's own target, not the column's")
    (is (= {:graphics P} (frame-service/generate-frames-by-zone
                          (circle-cue) (at-beats 1.0) {:column-target :graphics :global-ctx (at-beats 1.0)}))
        "without steps, the column's as before")
    (is (= {:auto/right P} (frame-service/generate-frames-by-zone (stepping-cue inheriting-circle) (at-beats 0.5) {}))
        "no global clock in the render context: the cue's own beats still step")))

(deftest steps-loop-with-the-cue-test
  (let [cue (assoc (timeline-cue {:items [(clip-at 0.0)]})
                   :loop {:enabled? true :start 0.0 :duration 4.0}
                   :target-steps {:rows [:auto/left :auto/right :group/c :group/d]
                                  :steps [[:auto/left] [:auto/right] [:group/c] [:group/d]]
                                  :rate 1.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own})
        zone (fn [beats] (first (keys (render-with cue beats beats))))]
    (is (= [:auto/left :auto/right :group/c :group/d] (mapv zone [0.0 1.0 2.0 3.0])) "a row a beat")
    (is (= [:auto/left :auto/right :group/c] (mapv zone [4.0 5.0 6.0])) "the loop starts it again with the cue")))

(deftest steps-that-arent-a-map-play-the-cues-target-test
  (let [P (the-circle)]
    (doseq [bad ["x" 7 [] [[:auto/left]]]]
      (let [frames (render-with {:items [inheriting-circle] :target :auto/right :target-steps bad} 1.0 1.0)]
        (is (= {:auto/right P} frames) (str (pr-str bad) ": the cue's own target"))
        (is (nil? (meta frames)) (str (pr-str bad) ": no step"))))))

(deftest a-cue-without-steps-carries-no-step-test
  (is (nil? (meta (render-with (circle-cue) 1.0 1.0))) "no :target-step, no meta")
  (is (not (contains? (meta (render-with (circle-cue (reroute-fx :p {:all :auto/left})) 1.0 1.0)) :target-step))))

(deftest a-replayed-fader-curve-stops-filling-the-setup-cache-test
  (let [^java.util.Map setups @#'effects/setups
        show (model/normalize-timeline-cue (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn")))
        dims (atom 0)
        dimmer @#'frame-service/dimmer]
    (.clear setups)
    (with-redefs [frame-service/dimmer (fn [v] (when-let [d (dimmer v)] (swap! dims inc) d))]
      (played-frames {replay-show-id show} [16.0] identity))
    (is (< 40 @dims) "the dimmer ran on most of the ticks")
    (is (<= (.size setups) 16) "one setup per effect instance, not one a tick")))
