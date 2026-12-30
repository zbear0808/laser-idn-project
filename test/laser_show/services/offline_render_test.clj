(ns laser-show.services.offline-render-test
  "A cue played alone, away from the clock (services.offline-render): the
   faders it renders with are the ones it is given, not the input store's;
   the .ild export is a laser's frames as it is sent them, written a frame
   at a time. That its ticks are the clock's is
   routing.rig-shows-test's (the-contact-sheet-plays-a-cue-as-the-show-clock-does-test)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.show-time :as show-time]
            [laser-show.animation.types :as t]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.input.store :as store]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(deftest input-values-are-the-callers-test
  (let [state (rig-shows/open-show "item-zones")
        given {[:macro :slider-1] 0.25}]
    (with-redefs [store/get-all-continuous-values (constantly {[:midi 0 7] 1.0})]
      (let [ticks (offline-render/cue-ticks state (tg/ck 0 0) [0.0 1.0] given)]
        (is (every? #(= given (get-in % [:projector-ctx :input-values])) (vals ticks))
            "each tick renders with the values given, not the store's")))
    (testing "input-values reads the store once, each fader through the macro map"
      (with-redefs [store/get-all-continuous-values (constantly {[:midi 0 7] 0.5})]
        (is (= 0.5 (get (offline-render/input-values (assoc-in state [:config :input :macro-map] {[:midi 0 7] :slider-1}))
                        [:macro :slider-1])))))))

(deftest says-what-is-missing-test
  (let [state (rig-shows/open-show "item-zones")]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"No cue at" (offline-render/cue-ticks state (tg/ck 9 9) [0.0] {})))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"beats" (offline-render/cue-ticks state (tg/ck 0 0) [] {})))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"beats" (offline-render/cue-ticks state (tg/ck 0 0) [-1.0] {})))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"beats" (offline-render/cue-ticks state (tg/ck 0 0) [##Inf] {})) "not a finite beat")
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"beats" (offline-render/cue-ticks state (tg/ck 0 0) [##NaN] {})))))

(deftest sent-frame-is-what-the-driver-is-sent-test
  (let [lit [0.5 0.5 1.0 1.0 1.0]
        sent (fn [f] (with-redefs [me/projector-frame (fn [_ _] f)] (offline-render/sent-frame :p {})))
        sent-points (fn [points] (frame/->vectors (sent (frame/from-vectors points))))]
    (is (= [[0.5 0.5 0.0 0.0 0.0] lit] (sent-points [lit])) "one lit point: a dark copy first, as the sanitizer sends it")
    (is (= [[0.0 0.0 0.0 0.0 0.0] [0.0 0.0 1.0 1.0 1.0]] (sent-points [[##NaN 0.0 1.0 1.0 1.0] [0.0 0.0 1.0 1.0 1.0]]))
        "a point that isn't finite is dropped")
    (let [cut (sent-points (vec (repeat 70000 lit)))]
      (is (= ilda/max-points (count cut)) "cut to an ILDA frame's 65,535 points")
      (is (t/blanked? (peek cut)) "ending dark"))
    (is (= [[0.0 0.0 0.0 0.0 0.0]] (frame/->vectors (sent nil))) "nothing drawn: one blanked point, an ILDA frame's least")
    (is (= [[0.0 0.0 0.0 0.0 0.0]] (frame/->vectors (sent []))) "a stage that failed dark: the same")))

(deftest a-cue-whose-steps-are-saved-huge-renders-test
  (doseq [ts [{:rate 1e300} {:rate -1e300} {:offset 1e19}]]
    (let [state (tg/assoc-cue-in (rig-shows/open-show "item-zones") [0 0] [:target-steps]
                                 (merge {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]]} ts))]
      (is (= 3 (count (offline-render/cue-ticks state (tg/ck 0 0) [0.0 1.0 2.0] {}))) (str (pr-str ts) ": every beat renders")))))

(deftest frame-beats-test
  (let [state (assoc-in (rig-shows/open-show "item-zones") [:timing :bpm] 120.0)]
    (is (= 60 (count (offline-render/frame-beats state (tg/ck 0 0) 4.0 30.0))) "4 beats at 120 BPM: 2 s, 60 frames at 30 a second")
    (is (= [0.0 (/ 1.0 15.0)] (take 2 (offline-render/frame-beats state (tg/ck 0 0) 4.0 30.0))))
    (is (= [0.0] (offline-render/frame-beats state (tg/ck 0 0) 0.001 30.0)) "at least one")))

(deftest still-is-the-played-moment-test
  (let [state (persistent/default-show-state (domains/build-initial-state))
        [id show] (first (get-in state [:chains :shows]))
        k (shows/play-key id)
        frames (fn [tick] (update-vals (:zone-frames (first (:cues tick))) frame/->vectors))
        beats [0.0 2.5 63.75 80.0 131.3 200.0 255.0]
        played (offline-render/cue-ticks state k beats {})
        still (fn [state beat & [opts]] (offline-render/still state k beat {} opts))
        loop-on (assoc-in state (conj (shows/show-path id) :loop) {:enabled? true :start 0.0 :duration 16.0})]
    (is (some seq (map frames (vals played))))
    (doseq [beat beats]
      (is (= (frames (played beat)) (frames (still state beat))) (str "at " beat)))
    (is (= (frames (still state 80.0)) (frames (still loop-on 80.0))) "its loop doesn't move it")
    (is (= (frames (still state 256.0)) (frames (still state 300.0))) "past the end: the end")
    (testing "a soloed track, alone"
      (let [track (:track-id (first (filter #(<= (:timeline/start %) 80.0) (:items show))))
            solo (still state 80.0 {:soloed #{track}})
            only (still (update-in state (conj (shows/show-path id) :items) (fn [items] (filterv #(= track (:track-id %)) items))) 80.0)]
        (is (= (frames only) (frames solo)))))
    (testing "nothing it does reaches the live error status"
      (output-errors/clear!)
      (with-redefs [fit-guard/guard (fn [& _] (output-errors/report! [:laser-under-test] "from a still") {:frame [] :fit nil})]
        (let [{:keys [preview]} (still (assoc-in state [:projectors :p1] {:name "A" :host "10.0.0.1" :port 7255 :service-id 1 :enabled? true
                                                                          :zone-groups [] :exclude-from-all? false}) 80.0)]
          (run! deref (vals (:projector-frames @preview)))))
      (is (= {} (output-errors/snapshot))))))

(def ^:private export-opts {:key (tg/ck 0 0) :projector :p2 :beats 2.0 :format 5 :name "Zones"})

(defn- export-chunks [state opts]
  (let [chunks (atom [])]
    (offline-render/ilda-export! state (merge export-opts opts) {} #(swap! chunks conj (vec %)))
    @chunks))

(defn- export-of ^bytes [state opts]
  (byte-array (apply concat (export-chunks state opts))))

(defn- export-state []
  (assoc-in (rig-shows/open-show "item-zones") [:timing :bpm] 120.0))

(deftest ilda-export-is-the-laser-as-it-is-sent-test
  (let [state (export-state)
        data (export-of state {})
        {:keys [frames]} (ilda/index data)
        points (mapcat #(frame/->vectors (ilda/decode-frame data %)) frames)
        [x0 y0 x1 y1] (get-in state [:projectors :p2 :safety :limit])]
    (is (= 30 (count frames)) "2 beats at 120 BPM, at 30 frames a second")
    (is (some (complement t/blanked?) points) "it draws")
    (is (every? (fn [[x y :as p]] (or (t/blanked? p) (and (<= (- x0 1e-4) x (+ x1 1e-4)) (<= (- y0 1e-4) y (+ y1 1e-4))))) points)
        "every lit point inside the laser's safety limit")
    (testing "the bytes are encode's of the laser's sent frames, in both formats"
      (doseq [fmt [5 1]]
        (let [ticks (offline-render/cue-ticks state (tg/ck 0 0) (offline-render/frame-beats state (tg/ck 0 0) 2.0 30.0) {})]
          (is (= (vec (ilda/encode (mapv #(offline-render/sent-frame :p2 %) (vals ticks)) {:format fmt :name "Zones"}))
                 (vec (export-of state {:format fmt})))
              (str "format " fmt)))))
    (testing "too many frames are refused before any is rendered or written"
      (let [rendered (atom 0)
            written (atom 0)]
        (with-redefs [me/projector-frame (fn [& _] (swap! rendered inc) [])]
          (is (thrown-with-msg? clojure.lang.ExceptionInfo #"245760 frames are more than an ILDA file holds \(65535\)\."
                                (offline-render/ilda-export! (assoc-in state [:timing :bpm] 30.0) (assoc export-opts :beats 4096.0) {}
                                                             (fn [_] (swap! written inc))))))
        (is (= [0 0] [@rendered @written]))))))

(deftest ilda-export-writes-each-frame-before-it-renders-the-next-test
  (let [state (export-state)
        rendered (atom 0)
        seen (atom [])
        projector-frame me/projector-frame]
    (with-redefs [me/projector-frame (fn [pid snapshot & _] (swap! rendered inc) (projector-frame pid snapshot nil))
                  offline-render/cue-ticks (fn [& _] (throw (ex-info "the export keeps no map of its ticks" {})))]
      (offline-render/ilda-export! state (assoc export-opts :beats 16.0) {} (fn [^bytes chunk] (swap! seen conj [@rendered (alength chunk)]))))
    (is (= (concat [0] (range 1 241) [240]) (map first @seen))
        "16 beats at 120 BPM, 240 frames: the start, then each frame's section as soon as it's rendered, then the end")
    (is (= [0 32] [(second (first @seen)) (second (last @seen))]) "format 5 starts with no palette; the end is one header")))

(deftest ilda-export-leaves-the-live-error-status-alone-test
  (let [state (export-state)
        export! #(offline-render/ilda-export! state export-opts {} (fn [_]))]
    (try
      (output-errors/clear!)
      (output-errors/report! [:safety :p2] "the live laser's zone is failing")
      (export!)
      (is (= "the live laser's zone is failing" (get-in (output-errors/snapshot) [[:safety :p2] :message]))
          "the export's frames working don't clear the live laser's error")
      (output-errors/clear!)
      (with-redefs [safety/apply-safety (fn [& _] (throw (ex-info "zone broke in the export" {})))]
        (export!))
      (is (= {} (output-errors/snapshot)) "nor does the export's failure show on the live laser")
      (testing "outside an export, reports still count"
        (output-errors/report! [:safety :p2] "live")
        (is (contains? (output-errors/snapshot) [:safety :p2])))
      (finally
        (output-errors/clear!)))))

(def ^:private pin-of-text
  {:id #uuid "00000000-0000-0000-0000-0000000000e1" :effect-id :corner-pin :enabled? true :params {:tl-x "-0.9"}})

(deftest ilda-export-says-why-a-failed-calibration-left-it-dark-test
  (let [export-with (fn [saved opts]
                      (let [chunks (atom [])
                            why (offline-render/ilda-export! (assoc-in (export-state) [:chains :projector-effects :p2] saved)
                                                             (merge export-opts opts) {} #(swap! chunks conj (vec %)))
                            data (byte-array (apply concat @chunks))
                            {:keys [frames]} (ilda/index data)]
                        [why (count frames) (boolean (some (complement t/blanked?) (mapcat #(frame/->vectors (ilda/decode-frame data %)) frames)))]))]
    (output-errors/clear!)
    (testing "a calibration that works, none, or a failing effect that is off: lit, and nothing to say"
      (doseq [saved [nil {:items []} {:items [(assoc pin-of-text :params {:tl-x -0.9})]} {:items [(assoc pin-of-text :enabled? false)]}]]
        (is (= [nil 30 true] (export-with saved {})) (pr-str saved))))
    (testing "one that fails, is unknown or misshapen: the file is whole and dark, and the reason is the card's"
      (is (= ["Its calibration failed at Corner Pin, so it stays dark" 30 false] (export-with {:items [pin-of-text]} {})))
      (is (= ["Its calibration uses an effect this version doesn't have: :acme/keystone, so it stays dark" 30 false]
             (export-with {:items [(assoc pin-of-text :effect-id :acme/keystone)]} {})))
      (let [[why & dark] (export-with {:itmes [pin-of-text]} {})]
        (is (= [30 false] dark))
        (is (re-find #"what is saved isn't a list of effects" (str why)))))
    (testing "dark for another reason: nothing said of the calibration"
      (with-redefs [safety/apply-safety (fn [_ _] [])]
        (is (= [nil 30 false] (export-with {:items []} {})))))
    (testing "one that fails on some frames only: lit, so nothing to say"
      (let [n (atom 0)
            chain-run effects/chain-run]
        (with-redefs [effects/chain-run (fn [f chain ctx] (cond-> (chain-run f chain ctx) (< (swap! n inc) 5) (assoc :clean? false :error (ex-info "boom" {}))))]
          (is (= [nil 30 true] (export-with {:items [(assoc pin-of-text :params {:tl-x -0.9})]} {}))))))
    (is (= {} (output-errors/snapshot)) "and nothing is reported")))

(defn- stm-turning-cue [speed]
  {:speed speed
   :items [{:id (java.util.UUID. 7 1) :type :preset :preset-id :circle :enabled? true :params {:num-points 32}
            :effects [{:id (java.util.UUID. 7 2) :effect-id :rotation :enabled? true
                       :params {:angle {:type :sawtooth :min 0.0 :max 360.0 :period 3.0}}}]}]})

(defn- stm-frames-at [speed given]
  (let [state (tg/with-cue (rig-shows/open-show "item-zones") [5 5] (stm-turning-cue speed))]
    (mapcat (comp vals :zone-frames) (:cues (get (offline-render/cue-ticks state (tg/key-at state [5 5]) [1.0] given) 1.0)))))

(deftest a-speed-knob-reads-the-values-given-test
  (let [knob {:type :midi :channel 1 :cc 22 :min 0.25 :max 4.0}
        given {[:midi 0 22] 1.0}]
    (is (seq (stm-frames-at 4.0 {})))
    (is (= (stm-frames-at 4.0 {}) (stm-frames-at knob given)) "CC 22 at 1.0: the cue plays at 4x, as Speed 4 does")
    (is (not= (stm-frames-at 0.25 {}) (stm-frames-at knob given)) "not at the knob's Min")))

(deftest a-played-cue-keeps-its-untimed-frames-test
  (let [circle {:id :c :type :preset :preset-id :circle :enabled? true :effects [] :params {:radius 0.3}}
        abstract {:id :a :type :preset :preset-id :abstract :enabled? true :effects [] :params {:phase-speed 0.0} :target :graphics}
        state (tg/set-cues (domains/build-initial-state) {[0 0] {:items [circle abstract]}})
        ticks (vals (offline-render/cue-ticks state (tg/ck 0 0) [0.0 0.5 1.0] {}))
        frames (fn [k] (map #(get-in % [:cues 0 :zone-frames k]) ticks))
        one? (fn [fs] (every? #(identical? (first fs) %) fs))]
    (is (= 3 (count (filter some? (frames :all)))))
    (is (one? (frames :all)) "an untimed preset: the one frame, beat after beat")
    (is (not (one? (frames :graphics))) "a timed one: drawn again each beat")
    (is (every? #(not (contains? % :preset-frames)) ticks) "the memo stays out of the ticks")))

(deftest a-clip-that-counts-in-seconds-renders-as-the-clock-plays-it-test
  (try
    (let [file (ilda-support/load-fixture! "GHOST.ild")
          id #uuid "00000000-0000-4000-8000-0000000000c1"
          k (shows/play-key id)
          clip {:id :g :type :preset :preset-id :ilda :track-id :t :enabled? true :effects []
                :params {:file file :playback :loop :timing :fps :fps 30.0}
                :timeline/start 1.0 :timeline/duration 60.0}
          state (-> (domains/build-initial-state)
                    (assoc-in [:timing :bpm] 90.0)
                    (assoc-in [:chains :shows] {id {:editor-type :timeline :tracks [{:id :t :type :track}] :items [clip]}}))
          at [2.02 5.52 13.02]
          frames #(get-in % [:cues 0 :zone-frames :all])
          offline (update-vals (offline-render/cue-ticks state k at {}) frames)
          played (fn [clip]
                   (let [playing (update state :playback cue-timing/activate-cue k (random-uuid) {:timeline? true :start-beat 0.0})
                         step (fn [rt beat] (:runtime (show-time/step rt playing {} (* beat (/ 60000.0 90.0)))))]
                     (loop [rt (step show-time/initial-runtime 0.0) out {} [b & more] (sort (concat at (map #(* 0.02 %) (range 1 652))))]
                       (if (nil? b)
                         out
                         (let [rt (step rt b)
                               timing (:cue-timing (first (show-time/active-runs playing rt)))
                               ctx (cue-timing/get-cue-timing-context timing 90.0)]
                           (recur rt (assoc out b (ilda/ilda-frame (:params clip) (playback/clip-timing-ctx ctx clip 90.0))) more))))))]
      (is (= (map #(ilda/frame (:sha file) (long (* 20.0 (- % 1.0)))) at) (vals offline)) "20 frames a beat")
      (is (= offline (select-keys (played clip) at)) "ticked every fiftieth of a beat or every quarter: the same frames"))
    (finally (ilda-support/empty-store!))))
