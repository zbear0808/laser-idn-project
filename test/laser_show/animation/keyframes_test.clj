(ns laser-show.animation.keyframes-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.keyframes :as kf]
   [laser-show.animation.modulation :as mod]
   [laser-show.events.handlers.keyframe :as keyframe]
   [laser-show.state.persistent :as persistent]
   [laser-show.test-support.rig-shows :as rig-shows]))

(deftest new-config-normalizes-as-shown-test
  (let [path [:chains :effect-chains [0 0] :items]
        state {:chains {:effect-chains {[0 0] {:items [{:id (random-uuid) :effect-id :scale :enabled? true
                                                         :params {:x-scale 1.0 :y-scale 1.0}}]}}}}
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
        files (assoc-in (rig-shows/show-file "starter") ["content.edn" :chains :cue-chains [0 0] :items 0 :effects] [fx])
        opened (persistent/apply-loaded-project (rig-shows/rig-state) files "kf.zip")
        km (get-in opened [:chains :cue-chains [0 0] :items 0 :effects 0 :keyframe-modulator])]
    (is (= kf/default-config (select-keys km (keys kf/default-config)))
        "opened with every setting the panel shows")
    (is (= 80.0 (:x-scale (kf/eval-keyframe km (mod/make-context {:accumulated-beats 3.6 :bpm 120.0}))))
        "3.6 beats into 4 is past the last keyframe, which Clamp holds")))

(deftest filled-replaces-settings-no-edit-makes-test
  (let [km {:enabled? true :driver :time :period 2.0 :time-unit :seconds :loop-mode :once
            :edge-behavior :wrap :normalize? false :moves :back :repeats 2.5 :keyframes []}]
    (is (identical? km (:keyframe-modulator (kf/filled {:keyframe-modulator km}))) "valid settings stay")
    (doseq [[k bad] [[:period ##NaN] [:period ##Inf] [:period 0] [:period -1.0] [:period "4"] [:period nil]
                     [:driver :sideways] [:driver nil] [:time-unit :ms] [:loop-mode "loop"]
                     [:edge-behavior nil] [:normalize? "yes"]
                     [:repeats ##NaN] [:repeats ##-Inf] [:repeats 0] [:repeats -2.0] [:repeats 64.5] [:repeats "2"] [:repeats nil]]]
      (is (= (assoc km k (get kf/default-config k))
             (:keyframe-modulator (kf/filled {:keyframe-modulator (assoc km k bad)})))
          (pr-str k bad)))))

(deftest filled-fills-every-animation-in-the-chains-test
  (let [km {:enabled? true :driver :radial :keyframes [{:position 0.0 :params {:x 0.0}}]}
        fx {:effect-id :translate :id 1 :params {:x 0.0} :keyframe-modulator km}
        chains {:cue-chains {[0 0] {:items [{:type :group :items [{:type :preset :effects [fx]}]}]}}
                :effect-chains {[1 0] {:items [fx]}}
                :shows {:s {:tracks [{:effects [fx]}]}}}
        filled (kf/filled chains)
        filled-km (merge kf/default-config km)]
    (is (= filled-km (get-in filled [:cue-chains [0 0] :items 0 :items 0 :effects 0 :keyframe-modulator]))
        "in a group's preset, every missing setting, and what it has kept")
    (is (= filled-km (get-in filled [:effect-chains [1 0] :items 0 :keyframe-modulator])))
    (is (= filled-km (get-in filled [:shows :s :tracks 0 :effects 0 :keyframe-modulator])))
    (is (= :radial (get-in filled [:effect-chains [1 0] :items 0 :keyframe-modulator :driver])))
    (is (identical? filled (kf/filled filled)) "safe to run twice")
    (let [plain (assoc-in chains [:effect-chains [1 0] :items] [(dissoc fx :keyframe-modulator)])]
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

(defn- repeats-near? [a b]
  (< (Math/abs (- (double a) (double b))) 1e-12))

(deftest repeats-scales-the-place-test
  (doseq [[r p want] [[1.0 0.7 0.7] [1.0 1.0 1.0] [1.0 1.2 1.2] [1.0 -0.3 -0.3]
                      [2.0 0.0 0.0] [2.0 0.25 0.5] [2.0 0.5 1.0] [2.0 0.75 0.5] [2.0 1.0 1.0]
                      [2.5 0.5 0.25] [0.5 1.0 0.5] [3.0 0.4 0.2]]]
    (is (repeats-near? want (kf/repeated-position r p)) (pr-str r p)))
  (let [still (assoc stm-moving :moves :still :repeats 2.0)]
    (is (= [0.0 0.5 1.0 0.5 1.0] (mapv #(kf/get-keyframe-position still (stm-at 0.0 % 5)) (range 5)))
        "twice along five points: each copy runs from the first keyframe to the last")
    (is (= [0.0 1.0 0.0 1.0 0.0] (mapv #(:x (kf/eval-keyframe still (stm-at 0.0 % 5))) (range 5))))
    (is (repeats-near? 0.25 (kf/get-keyframe-position (assoc still :driver :pos-x :repeats 2.5) {:x 0.0}))
        "on X, the middle of the shape is a quarter into its third copy")
    (is (= (mapv #(kf/get-keyframe-position (dissoc stm-moving :moves) (stm-at 0.0 % 5)) (range 5))
           (mapv #(kf/get-keyframe-position (assoc stm-moving :moves :still :repeats 1.0) (stm-at 0.0 % 5)) (range 5)))
        "one repeat draws as before")
    (is (repeats-near? 0.5 (kf/get-keyframe-position (assoc stm-moving :driver :time :repeats 3.0) (stm-at 2.0 1 5)))
        "a time driver ignores it")))

(deftest repeats-then-moves-test
  (let [config (assoc stm-moving :moves :back :repeats 2.0)]
    (is (repeats-near? 0.75 (kf/get-keyframe-position config (stm-at 1.0 1 5)))
        "the point at 0.25 reads 0.5 twice along, then a quarter period on going back")
    (is (repeats-near? 0.25 (kf/get-keyframe-position (assoc config :moves :forward) (stm-at 1.0 1 5))))
    (is (repeats-near? 0.0 (kf/get-keyframe-position (assoc config :repeats 0.5) (stm-at 2.0 4 5)))
        "half along the profile, then half a period on: round to the start")))

(deftest compiled-repeats-as-interpreted-test
  (doseq [r [1.0 2.0 2.5 0.5 0.3] moves [:still :forward :back] beat [0.0 1.0 2.7]
          driver [:point-index :pos-x]
          :let [km (assoc stm-moving :repeats r :moves moves :driver driver)
                config {:type :unified-keyframe-param :keyframe-mod km :param-key :x :active? true}
                compiled (mod/compile-per-point-modulator config 7 (mod/make-base-context (dissoc (stm-at beat 0 7) :point-index)))]
          i (range 7)
          :let [x (- (* i (/ 2.0 6)) 1.0)
                ctx (assoc (stm-at beat i 7) :x x :y 0.0)]]
    (is (repeats-near? (mod/evaluate-modulator config (mod/make-context ctx)) (compiled x 0.0 i))
        (pr-str r moves beat driver i))
    (is (repeats-near? (:x (kf/eval-keyframe km ctx)) (compiled x 0.0 i)) (pr-str :eval-keyframe r moves beat driver i))))
