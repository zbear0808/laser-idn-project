(ns laser-show.animation.keyframes-test
  (:require
   [laser-show.test-support.grid :as tg]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects.color]
   [laser-show.animation.keyframes :as kf]
   [laser-show.animation.modulation :as mod]
   [laser-show.animation.modulator-evaluators :as mod-eval]
   [laser-show.animation.types :as t]
   [laser-show.events.handlers.keyframe :as keyframe]
   [laser-show.state.persistent :as persistent]
   [laser-show.test-support.points :as points]
   [laser-show.test-support.rig-shows :as rig-shows]))

(deftest new-config-normalizes-as-shown-test
  (let [path [:chains :effect-chains (tg/fid 0 0) :items]
        state (tg/placed {:chains {:effect-chains {[0 0] {:items [{:id (random-uuid) :effect-id :scale :enabled? true
                                                         :params {:x-scale 1.0 :y-scale 1.0}}]}}}})
        km (get-in (keyframe/handle-toggle-enabled state {:items-path path} [0] true)
                   (conj path 0 :keyframe-modulator))]
    (is (true? (:normalize? km)) "stored ticked, as the panel shows it and the engine plays it")
    (is (< (Math/abs (- (/ 1.0 (Math/sqrt 2.0))
                        (kf/get-keyframe-position (assoc km :driver :radial) {:x 1.0 :y 0.0})))
           1e-9)
        "and on the Radial driver it plays normalized")))

(deftest missing-keys-play-as-the-panel-shows-test
  (let [fx {:effect-id :scale :id #uuid "00000000-0000-4000-8000-00000000aaa1" :enabled? true
            :params {:x-scale 1.0 :y-scale 1.0}
            :keyframe-modulator {:enabled? true :driver :time
                                 :keyframes [{:position 0.2 :params {:x-scale 20.0}}
                                             {:position 0.8 :params {:x-scale 80.0}}]}}
        files (assoc-in (rig-shows/show-file "starter") ["content.edn" :chains :cue-chains (tg/cid 0 0) :items 0 :effects] [fx])
        opened (persistent/apply-loaded-project (rig-shows/rig-state) files "kf.zip")
        km (get-in opened (tg/cue-path opened [0 0] :items 0 :effects 0 :keyframe-modulator))]
    (is (= kf/default-config (select-keys km (keys kf/default-config)))
        "opened with every setting the panel shows")
    (is (= 80.0 (:x-scale (kf/eval-keyframe km (mod/make-context {:accumulated-beats 3.6 :bpm 120.0}))))
        "3.6 beats into 4 is past the last keyframe, which Clamp holds")))

(deftest filled-replaces-settings-no-edit-makes-test
  (let [km {:enabled? true :driver :time :period 2.0 :time-unit :seconds :loop-mode :once
           :edge-behavior :wrap :normalize? false :repeats 3.0 :scroll -0.25 :moves :back :keyframes []}]
    (is (identical? km (:keyframe-modulator (kf/filled {:keyframe-modulator km}))) "valid settings stay")
    (doseq [[k bad] [[:period ##NaN] [:period ##Inf] [:period 0] [:period -1.0] [:period "4"] [:period nil]
                     [:driver :sideways] [:driver nil] [:time-unit :ms] [:loop-mode "loop"]
                     [:edge-behavior nil] [:normalize? "yes"]
                     [:repeats 0] [:repeats -2.0] [:repeats ##NaN] [:repeats "2"] [:scroll ##Inf] [:scroll "0.5"] [:scroll nil]]]
      (is (= (assoc km k (get kf/default-config k))
             (:keyframe-modulator (kf/filled {:keyframe-modulator (assoc km k bad)})))
          (pr-str k bad)))))

(deftest filled-puts-an-unreadable-keyframe-at-the-start-test
  (let [km (fn [& positions]
             {:keyframe-modulator (assoc kf/default-config :keyframes (mapv #(hash-map :position % :params {:x 0.5}) positions))})]
    (doseq [bad [##NaN ##Inf "0.5" nil]]
      (is (= (km 0.0 1.0) (kf/filled (km bad 1.0))) (pr-str bad)))))

(deftest filled-fills-every-animation-in-the-chains-test
  (let [km {:enabled? true :driver :radial :keyframes [{:position 0.0 :params {:x 0.0}}]}
        fx {:effect-id :translate :id 1 :params {:x 0.0} :keyframe-modulator km}
        chains {:cue-chains {[0 0] {:items [{:type :group :items [{:type :preset :effects [fx]}]}]}}
                :effect-chains {(tg/fid 1 0) {:items [fx]}}
                :shows {:s {:tracks [{:effects [fx]}]}}}
        filled (kf/filled chains)
        filled-km (merge kf/default-config km)]
    (is (= filled-km (get-in filled [:cue-chains [0 0] :items 0 :items 0 :effects 0 :keyframe-modulator]))
        "in a group's preset, every missing setting, and what it has kept")
    (is (= filled-km (get-in filled [:effect-chains (tg/fid 1 0) :items 0 :keyframe-modulator])))
    (is (= filled-km (get-in filled [:shows :s :tracks 0 :effects 0 :keyframe-modulator])))
    (is (= :radial (get-in filled [:effect-chains (tg/fid 1 0) :items 0 :keyframe-modulator :driver])))
    (is (identical? filled (kf/filled filled)) "safe to run twice")
    (let [plain (assoc-in chains [:effect-chains (tg/fid 1 0) :items] [(dissoc fx :keyframe-modulator)])]
      (is (identical? (:effect-chains plain) (:effect-chains (kf/filled plain)))
          "a chain with no animation comes back identical"))
    (testing "chains that aren't a map of chains: left as they are"
      (doseq [x [nil "x" {:cue-chains 5}]]
        (is (= x (kf/filled x)) (pr-str x))))))

(deftest spatial-driver?-test
  (testing "time is not spatial"
    (is (false? (kf/spatial-driver? :time)))
    (is (false? (kf/spatial-driver? nil))))
  
  (testing "spatial drivers"
    (is (true? (kf/spatial-driver? :point-index)))
    (is (true? (kf/spatial-driver? :pos-x)))
    (is (true? (kf/spatial-driver? :pos-y)))
    (is (true? (kf/spatial-driver? :radial))))
  
  (testing "unknown drivers are not spatial"
    (is (false? (kf/spatial-driver? :unknown)))
    (is (false? (kf/spatial-driver? :foo-bar)))))

(deftest get-keyframe-position-time-driver-test
  (testing "time driver uses time calculation"
    (let [config {:driver :time :period 1.0 :time-unit :beats}
          context (mod/make-context {:accumulated-beats 0.5 :accumulated-ms 250.0 :time-ms 250 :bpm 120.0})]
      (is (< (Math/abs (- 0.5 (kf/get-keyframe-position config context))) 0.01))))
  
  (testing "time driver uses effective-beats directly when available"
    (let [config {:driver :time :period 1.0 :time-unit :beats}
          context {:effective-beats 0.5 :bpm 120.0}]
      (is (< (Math/abs (- 0.5 (kf/get-keyframe-position config context))) 0.01))))
  
  (testing "time driver defaults when driver not specified"
    (let [config {:period 1.0 :time-unit :beats}
          context (mod/make-context {:accumulated-beats 0.5 :accumulated-ms 250.0 :time-ms 250 :bpm 120.0})]
      (is (< (Math/abs (- 0.5 (kf/get-keyframe-position config context))) 0.01)))))

(deftest get-keyframe-position-seconds-loop-test
  (testing ":seconds time-unit in loop mode uses real time, independent of BPM"
    (let [config {:driver :time :period 2.0 :time-unit :seconds :loop-mode :loop}]
      (doseq [bpm [60.0 120.0 174.0]]
        (is (< (Math/abs (- 0.25 (kf/get-keyframe-position
                                  config {:accumulated-ms 500.0
                                          :effective-beats (* 0.5 (/ bpm 60.0))
                                          :bpm bpm})))
               1e-9)
            (str "bpm " bpm))))))

(deftest get-keyframe-position-spatial-drivers-test
  (doseq [[config context expected] [[{:driver :point-index} {:point-index 2 :point-count 5} 0.5]
                                     [{:driver :point-index} {:point-index 0 :point-count 10} 0.0]
                                     [{:driver :point-index} {:point-index 9 :point-count 10} 1.0]
                                     [{:driver :point-index} {:point-index 0 :point-count 1} 0.0]
                                     [{:driver :pos-x} {:x 0.5} 0.75]
                                     [{:driver :pos-x} {:x -1.0} 0.0]
                                     [{:driver :pos-x} {:x 1.0} 1.0]
                                     [{:driver :pos-x} {:x 0.0} 0.5]
                                     [{:driver :pos-y} {:y 0.5} 0.75]
                                     [{:driver :pos-y} {:y -1.0} 0.0]
                                     [{:driver :pos-y} {:y 1.0} 1.0]
                                     [{:driver :radial} {:x 0.0 :y 0.0} 0.0]
                                     [{:driver :radial :normalize? true} {:x 1.0 :y 1.0} 1.0]
                                     [{:driver :radial :normalize? true} {:x 1.0 :y 0.0} (/ 1.0 (Math/sqrt 2.0))]]]
    (is (< (Math/abs (- expected (kf/get-keyframe-position config context))) 1e-9) (pr-str config context))))

(deftest eval-keyframe-with-drivers-test
  (let [keyframes [{:position 0.0 :params {:scale 0.0}}
                   {:position 1.0 :params {:scale 100.0}}]]
    
    (testing "time driver (existing behavior, backward compat)"
      (let [config {:enabled? true
                    :driver :time
                    :period 1.0
                    :time-unit :beats
                    :keyframes keyframes}
            context {:effective-beats 0.5 :bpm 120.0}]
        (is (< (Math/abs (- 50.0 (:scale (kf/eval-keyframe config context)))) 0.001))))
    
    (testing "point-index driver"
      (let [config {:enabled? true
                    :driver :point-index
                    :keyframes keyframes}
            context {:point-index 2 :point-count 5}]
        (is (< (Math/abs (- 50.0 (:scale (kf/eval-keyframe config context)))) 0.001))))
    
    (testing "pos-x driver"
      (let [config {:enabled? true
                    :driver :pos-x
                    :keyframes keyframes}
            context {:x 0.0}]
        (is (< (Math/abs (- 50.0 (:scale (kf/eval-keyframe config context)))) 0.001))))
    
    (testing "pos-y driver"
      (let [config {:enabled? true
                    :driver :pos-y
                    :keyframes keyframes}
            context {:y 0.0}]
        (is (< (Math/abs (- 50.0 (:scale (kf/eval-keyframe config context)))) 0.001))))
    
    (testing "radial driver"
      (let [config {:enabled? true
                    :driver :radial
                    :edge-behavior :clamp
                    :keyframes keyframes}
            context {:x 0.0 :y 0.0}]
        (is (< (Math/abs (- 0.0 (:scale (kf/eval-keyframe config context)))) 0.001))))

    (testing "radial driver away from the center: its distance over the corner's"
      (let [config {:enabled? true
                    :driver :radial
                    :normalize? true
                    :keyframes keyframes}]
        (is (< (Math/abs (- 100.0 (:scale (kf/eval-keyframe config {:x 1.0 :y 1.0})))) 0.001))
        (is (< (Math/abs (- (/ 50.0 (Math/sqrt 2.0)) (:scale (kf/eval-keyframe config {:x 0.5 :y 0.0})))) 0.001))))
    
    (testing "backward compatibility - no driver defaults to time"
      (let [config {:enabled? true
                    :period 1.0
                    :time-unit :beats
                    :keyframes keyframes}
            context {:effective-beats 0.5 :bpm 120.0}]
        (is (< (Math/abs (- 50.0 (:scale (kf/eval-keyframe config context)))) 0.001))))))

(deftest edge-behavior-clamp-test
  (let [keyframes [{:position 0.2 :params {:value 0.2} :interpolation :linear}
                   {:position 0.8 :params {:value 0.8}}]]
    
    (testing "clamp stays at first keyframe value for positions before first"
      (let [config {:enabled? true 
                    :driver :point-index 
                    :edge-behavior :clamp
                    :keyframes keyframes}]
        (is (== 0.2 (:value (kf/eval-keyframe config {:point-index 0 :point-count 10}))))))
    
    (testing "clamp stays at last keyframe value for positions after last"
      (let [config {:enabled? true 
                    :driver :point-index 
                    :edge-behavior :clamp
                    :keyframes keyframes}]
        (is (== 0.8 (:value (kf/eval-keyframe config {:point-index 9 :point-count 10}))))))
    
    (testing "clamp interpolates correctly between keyframes"
      (let [config {:enabled? true 
                    :driver :point-index 
                    :edge-behavior :clamp
                    :keyframes keyframes}]
        (is (< (Math/abs (- 0.5 (:value (kf/eval-keyframe config {:point-index 5 :point-count 11})))) 0.01))))))

(deftest edge-behavior-wrap-test
  (let [keyframes [{:position 0.0 :params {:value 0.0} :interpolation :linear}
                   {:position 0.5 :params {:value 1.0} :interpolation :linear}
                   {:position 1.0 :params {:value 0.0}}]]
    
    (testing "wrap interpolates through keyframe range"
      (let [config {:enabled? true 
                    :driver :point-index 
                    :edge-behavior :wrap
                    :keyframes keyframes}]
        (is (< (Math/abs (- 0.5 (:value (kf/eval-keyframe config {:point-index 2 :point-count 9})))) 0.01))))))

(deftest eval-keyframe-applies-the-defaults-test
  (testing "a spatial driver past its first or last keyframe holds that keyframe (clamp)"
    (let [config (assoc kf/default-config
                        :driver :pos-x
                        :keyframes [{:position 0.2 :params {:value 10.0}}
                                    {:position 0.8 :params {:value 90.0}}])]
      (is (< (Math/abs (- 10.0 (:value (kf/eval-keyframe config {:x -1.0})))) 0.001))
      (is (< (Math/abs (- 90.0 (:value (kf/eval-keyframe config {:x 1.0})))) 0.001))))
  (testing "a time driver loops: 1.5 beats into a 1-beat period is half way"
    (let [config (assoc kf/default-config
                        :period 1.0
                        :keyframes [{:position 0.0 :params {:value 0.0}}
                                    {:position 1.0 :params {:value 100.0}}])]
      (is (< (Math/abs (- 50.0 (:value (kf/eval-keyframe config (mod/make-context {:accumulated-beats 1.5 :accumulated-ms 750.0 :time-ms 750.0 :bpm 120.0}))))) 0.001)))))

(deftest calculate-spatial-position-test
  (testing "point-index calculation"
    (is (== 0.0 (kf/calculate-spatial-position :point-index {:point-index 0 :point-count 5})))
    (is (== 0.5 (kf/calculate-spatial-position :point-index {:point-index 2 :point-count 5})))
    (is (== 1.0 (kf/calculate-spatial-position :point-index {:point-index 4 :point-count 5}))))
  
  (testing "pos-x calculation"
    (is (== 0.0 (kf/calculate-spatial-position :pos-x {:x -1.0})))
    (is (== 0.5 (kf/calculate-spatial-position :pos-x {:x 0.0})))
    (is (== 1.0 (kf/calculate-spatial-position :pos-x {:x 1.0}))))
  
  (testing "pos-y calculation"
    (is (== 0.0 (kf/calculate-spatial-position :pos-y {:y -1.0})))
    (is (== 0.5 (kf/calculate-spatial-position :pos-y {:y 0.0})))
    (is (== 1.0 (kf/calculate-spatial-position :pos-y {:y 1.0}))))
  
  (testing "radial calculation at origin"
    (is (== 0.0 (kf/calculate-spatial-position :radial {:x 0.0 :y 0.0}))))
  
  (testing "unknown driver returns 0.0"
    (is (== 0.0 (kf/calculate-spatial-position :unknown {:x 0.5 :y 0.5}))))
  (testing "a context without its point reads as the origin, point 0"
    (let [base (mod/make-base-context {:time-ms 0.0 :bpm 120.0 :point-count 5})]
      (is (= {:point-index 0.0 :pos-x 0.5 :pos-y 0.5 :radial 0.0}
             (into {} (map (fn [d] [d (kf/calculate-spatial-position d base)])) [:point-index :pos-x :pos-y :radial])))
      (is (== 0.0 (kf/calculate-spatial-position :point-index {}))))))

(deftest eval-keyframe-full-pipeline-test
  (testing "multi-keyframe interpolation with point-index driver"
    (let [keyframes [{:position 0.0 :params {:hue 0.0} :interpolation :linear}
                     {:position 0.5 :params {:hue 180.0} :interpolation :linear}
                     {:position 1.0 :params {:hue 360.0}}]
          config {:driver :point-index
                  :edge-behavior :clamp
                  :keyframes keyframes}]
      (is (< (Math/abs (- 0.0 (:hue (kf/eval-keyframe config {:point-index 0 :point-count 5})))) 0.001))
      (is (< (Math/abs (- 180.0 (:hue (kf/eval-keyframe config {:point-index 2 :point-count 5})))) 0.001))
      (is (< (Math/abs (- 360.0 (:hue (kf/eval-keyframe config {:point-index 4 :point-count 5})))) 0.001))))
  
  (testing "eval-keyframe returns nil for empty keyframes"
    (let [config {:driver :point-index :keyframes []}]
      (is (nil? (kf/eval-keyframe config {:point-index 0 :point-count 5})))))
  
  (testing "eval-keyframe returns nil for missing keyframes"
    (let [config {:driver :point-index}]
      (is (nil? (kf/eval-keyframe config {:point-index 0 :point-count 5}))))))

(deftest eval-keyframe-interpolation-modes-test
  (let [keyframes [{:position 0.0 :params {:val 0.0} :interpolation :linear}
                   {:position 1.0 :params {:val 100.0}}]]
    
    (testing "linear interpolation"
      (let [config {:driver :point-index
                    :keyframes keyframes}
            result (:val (kf/eval-keyframe config {:point-index 2 :point-count 5}))]
        (is (< (Math/abs (- 50.0 result)) 0.001))))
    
    (testing "step interpolation holds until end"
      (let [config {:driver :point-index
                    :keyframes [{:position 0.0 :params {:val 0.0} :interpolation :step}
                                {:position 1.0 :params {:val 100.0}}]}
            result (:val (kf/eval-keyframe config {:point-index 2 :point-count 5}))]
        (is (< (Math/abs (- 0.0 result)) 0.001))))
    
    (testing "exp-decay (ease-out) curves faster at start"
      (let [config {:driver :point-index
                    :keyframes [{:position 0.0 :params {:val 0.0} :interpolation :exp-decay}
                                {:position 1.0 :params {:val 100.0}}]}
            result (:val (kf/eval-keyframe config {:point-index 2 :point-count 5}))]
        (is (> result 50.0))))
    
    (testing "exp-grow (ease-in) curves slower at start"
      (let [config {:driver :point-index
                    :keyframes [{:position 0.0 :params {:val 0.0} :interpolation :exp-grow}
                                {:position 1.0 :params {:val 100.0}}]}
            result (:val (kf/eval-keyframe config {:point-index 2 :point-count 5}))]
        (is (< result 50.0))))))

(deftest context-handling-test
  (testing "missing context values use defaults"
    (let [config {:driver :point-index
                  :keyframes [{:position 0.0 :params {:v 0.0}}
                              {:position 1.0 :params {:v 100.0}}]}]
      (is (number? (:v (kf/eval-keyframe config {}))))))
  
  (testing "nil context uses defaults"
    (let [config {:driver :pos-x
                  :keyframes [{:position 0.0 :params {:v 0.0}}
                              {:position 1.0 :params {:v 100.0}}]}]
      (is (number? (:v (kf/eval-keyframe config nil))))))
  
  (testing "2-arity call with context map"
    (let [config {:driver :point-index
                  :keyframes [{:position 0.0 :params {:v 0.0}}
                              {:position 1.0 :params {:v 100.0}}]}
          context {:point-index 2 :point-count 5 :time-ms 0}]
      (is (< (Math/abs (- 50.0 (:v (kf/eval-keyframe config context)))) 0.001)))))

(deftest keyframe-restart-on-press-test
  (let [config {:driver :time :period 2.0 :time-unit :beats :loop-mode :once :restart-on :accent
                :keyframes [{:position 0.0 :params {:v 0.0}} {:position 1.0 :params {:v 100.0}}]}
        cue {:accumulated-beats 6.0 :effective-beats 6.0 :accumulated-ms 3000.0 :time-ms 3000.0 :bpm 120.0}
        accent (fn [beats]
                 (assoc cue :pulses {:accent {:count 1 :beats beats :ms (* 500.0 beats) :held? false
                                              :since-release beats :recent [beats]}}))]
    (is (= 1.0 (kf/calculate-time-position (dissoc config :restart-on) cue)) "today: done 6 beats into its cue")
    (is (= 1.0 (kf/calculate-time-position config cue)) "no ACCENT yet: done, at rest")
    (is (= 0.5 (kf/calculate-time-position config (accent 1.0))) "ACCENT a beat ago: half way through")
    (is (< (Math/abs (- 50.0 (:v (kf/eval-keyframe config (accent 1.0))))) 1e-9))
    (testing "looping, it runs as today until the first press, then from it"
      (let [looping (assoc config :loop-mode :loop)
            later (assoc cue :accumulated-beats 6.5 :effective-beats 6.5)]
        (is (= (kf/calculate-time-position (dissoc looping :restart-on) later)
               (kf/calculate-time-position looping later)))
        (is (= 0.25 (kf/calculate-time-position looping (accent 0.5))))))))

(def ^:private kt-palette
  [{:position 0.0 :params {:red 0.0}}
   {:position 0.5 :params {:red 0.25}}
   {:position 1.0 :params {:red 1.0}}])

(defn- kt-reds
  [km beats]
  (let [frame (mapv (fn [i] [(- (* i 0.5) 1.0) 0.0 1.0 1.0 1.0]) (range 5))
        out (points/run-chain frame
                                        {:effects [{:id :c :effect-id :set-color :enabled? true
                                                    :params {:red 1.0 :green 1.0 :blue 1.0}
                                                    :keyframe-modulator (merge {:enabled? true :keyframes kt-palette} km)}]}
                                        {:time-ms (* beats 500.0) :bpm 120.0 :accumulated-ms (* beats 500.0)
                                         :accumulated-beats beats :effective-beats beats})]
    (mapv #(double (% t/R)) out)))

(defn- kt-close? [a b]
  (and (= (count a) (count b)) (every? #(< (Math/abs (double %)) 1e-9) (map - a b))))

(deftest defaults-change-nothing-test
  (doseq [km [{:driver :point-index} {:driver :point-index :repeats 1.0 :scroll 0.0}
              {:driver :pos-x} {:driver :pos-x :repeats 1.0 :scroll 0.0}]
          beats [0.0 1.3 7.9]]
    (is (kt-close? [0.0 0.125 0.25 0.625 1.0] (kt-reds km beats))
        (str (pr-str km) " at " beats " beats: the palette across the points, clamped, not moving")))
  (let [f (mod-eval/compile-unified-keyframe-param {:param-key :red :keyframe-mod {:driver :pos-x :repeats 1.0 :scroll 0.0 :keyframes kt-palette}} 5 nil)]
    (is (kt-close? [0.0 0.125 0.25 0.625 1.0] (mapv #(f (double %) 0.0 0) [-1.0 -0.5 0.0 0.5 1.0])) "compiled, the same"))
  (is (< (Math/abs (- 1.0 (:red (kf/eval-keyframe {:driver :pos-x :repeats 1.0 :scroll 0.0 :edge-behavior :clamp :keyframes kt-palette}
                                                  {:x 1.0 :effective-beats 3.3}))))
         1e-9)
      "the last point reads the last keyframe"))

(deftest repeats-and-scroll-test
  (doseq [[repeats scroll s beats expected] [[1.0 0.0 1.0 5.0 1.0]
                                             [2.0 0.0 0.75 5.0 0.5]
                                             [1.0 0.5 0.25 1.0 0.75]
                                             [1.0 -0.5 0.25 1.0 0.75]
                                             [3.0 0.25 0.5 2.0 0.0]]]
    (is (< (Math/abs (- (double expected)
                        (kf/get-keyframe-position {:driver :pos-x :repeats repeats :scroll scroll}
                                                  {:x (- (* 2.0 s) 1.0) :effective-beats beats :accumulated-beats beats})))
           1e-9)
        (pr-str [repeats scroll s beats])))
  (testing "the palette repeats twice across the points"
    (is (kt-close? [0.0 0.25 0.0 0.25 0.0] (kt-reds {:driver :point-index :repeats 2.0} 0.0))))
  (testing "and scrolls: a quarter cycle on in half a beat at 0.5 a beat"
    (is (kt-close? [0.125 0.25 0.625 0.0 0.125] (kt-reds {:driver :point-index :scroll 0.5} 0.5))))
  (testing "in seconds"
    (is (< (Math/abs (- 0.5 (kf/get-keyframe-position {:driver :pos-x :scroll 0.25 :time-unit :seconds}
                                                      {:x -1.0 :accumulated-ms 2000.0 :effective-beats 99.0}))) 1e-9)))
  (testing "compiled per point, as evaluated"
    (let [km {:driver :pos-x :repeats 2.0 :scroll 0.5 :keyframes kt-palette}
          f (mod-eval/compile-unified-keyframe-param {:param-key :red :keyframe-mod km} 5 {:effective-beats 0.5})]
      (is (kt-close? (mapv #(:red (kf/eval-keyframe (assoc km :edge-behavior :clamp) {:x % :effective-beats 0.5})) [-1.0 -0.5 0.0 0.5 1.0])
                     (mapv #(f (double %) 0.0 0) [-1.0 -0.5 0.0 0.5 1.0]))))))

(deftest scroll-follows-restart-on-test
  (let [km {:driver :pos-x :scroll 0.5 :restart-on :accent}
        cue {:accumulated-beats 6.5 :effective-beats 6.5 :accumulated-ms 3250.0 :time-ms 3250.0 :bpm 120.0}
        pressed (assoc cue :pulses {:accent {:count 1 :beats 0.5 :ms 250.0 :held? false :since-release 0.5 :recent [0.5]}})]
    (is (== 0.25 (kf/scroll-phase km cue)) "no ACCENT yet: it scrolls from the cue's start")
    (is (== 0.25 (kf/scroll-phase km pressed)) "ACCENT half a beat ago: from the press")
    (is (== 0.0 (kf/scroll-phase (assoc km :scroll 0.0) pressed)) "no scroll, no phase")))

(def ^:private stm-moving
  {:enabled? true :driver :point-index :moves :forward :period 4.0 :time-unit :beats :loop-mode :loop
   :edge-behavior :clamp :normalize? true
   :keyframes [{:position 0.0 :params {:x 0.0}} {:position 0.5 :params {:x 1.0}} {:position 1.0 :params {:x 0.0}}]})

(defn- stm-at [beat i n]
  {:accumulated-beats beat :effective-beats beat :accumulated-ms (* 500.0 beat) :bpm 120.0 :point-index i :point-count n})

(deftest moving-profile-scrolls-along-the-shape-test
  (is (< (Math/abs (- 0.25 (kf/get-keyframe-position stm-moving (stm-at 1.0 2 5)))) 1e-12)
      "a quarter of the period on, the point at 0.5 reads the profile at 0.25")
  (is (< (Math/abs (- 0.5 (kf/get-keyframe-position stm-moving (stm-at 0.0 2 5)))) 1e-12) "at the start, its own place")
  (is (< (Math/abs (- 0.75 (kf/get-keyframe-position stm-moving (stm-at 1.0 0 5)))) 1e-12) "and it wraps round")
  (is (< (Math/abs (- 0.5 (kf/get-keyframe-position (assoc stm-moving :moves :still) (stm-at 1.0 2 5)))) 1e-12)
      "Still is today's: the point alone")
  (testing "compiled, as interpreted"
    (let [config {:type :unified-keyframe-param :keyframe-mod stm-moving :param-key :x :active? true}]
      (doseq [beat [0.0 1.0 2.7] i (range 5)
              :let [ctx (stm-at beat i 5)]]
        (is (< (Math/abs (- (mod/evaluate-modulator config (mod/make-context ctx))
                            ((mod/compile-per-point-modulator config 5 (mod/make-base-context (dissoc ctx :point-index))) 0.0 0.0 i)))
               1e-12)
            (pr-str beat i))))))

(deftest moves-back-scrolls-the-other-way-test
  (is (< (Math/abs (- 0.75 (kf/get-keyframe-position (assoc stm-moving :moves :back) (stm-at 1.0 2 5)))) 1e-12))
  (is (< (Math/abs (- 0.25 (kf/get-keyframe-position (assoc stm-moving :moves :back :driver :pos-x) {:x -0.5 :effective-beats 4.0 :accumulated-beats 4.0 :bpm 120.0}))) 1e-12)
      "a whole period on, back where it was")
  (doseq [moves [nil :sideways "forward"]]
    (is (< (Math/abs (- 0.5 (kf/get-keyframe-position (assoc stm-moving :moves moves) (stm-at 1.0 2 5)))) 1e-12)
        (str (pr-str moves) " plays Still"))
    (is (not (kf/moves? (assoc stm-moving :moves moves)))))
  (is (not (kf/moves? (assoc stm-moving :driver :time))) "a time driver never moves"))

(deftest moves-and-scroll-add-test
  (is (< (Math/abs (- 0.5 (kf/get-keyframe-position (assoc stm-moving :scroll 0.25) (stm-at 1.0 2 5)))) 1e-12)
      "Forward a quarter period on, scrolled a quarter cycle back: the point's own place")
  (is (< (Math/abs (- 0.0 (kf/get-keyframe-position (assoc stm-moving :moves :back :scroll 0.25 :repeats 2.0) (stm-at 1.0 1 5)))) 1e-12)
      "Back a quarter, a quarter more by Scroll, repeated twice: 2 × 0.25 + 0.5")
  (is (kf/scrolls? (assoc stm-moving :moves :still :scroll 0.5)))
  (is (not (kf/scrolls? (assoc stm-moving :moves :still)))))
