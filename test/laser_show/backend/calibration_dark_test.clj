(ns laser-show.backend.calibration-dark-test
  "A laser whose calibration or safety zone can't be applied stays dark, and
   says so: the calibration's output errors, the test pattern, a throw while
   reporting them, and the status the card shows."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging.test :as log-test]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.routing.rig :as rig]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.points :as points])
  (:import [laser_show.animation.kernel PointKernel]))

(defn- calibration-dark-fixture
  [f]
  (state/init-state! (domains/build-initial-state))
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (try (f)
       (finally
         (output-errors/clear!)
         (show-time/reset-runtime!))))

(use-fixtures :each calibration-dark-fixture)

(def ^:private dark-frame
  (frame/from-vectors [[0.9 0.9 0.0 1.0 1.0] [-0.9 -0.9 0.0 1.0 1.0]]))

(def ^:private unknown-item
  {:id #uuid "00000000-0000-0000-0000-0000000000d1" :effect-id :acme/keystone :enabled? true :params {}})

(def ^:private unknown-message
  "Its calibration uses an effect this version doesn't have: :acme/keystone, so it stays dark")

(defn- error-message
  [k id]
  (get-in (output-errors/snapshot) [[k id] :message]))

(defn- dark-snapshot
  [& {:keys [playing?]}]
  (let [s (state/get-raw-state)]
    {:tick 1 :at-ns (System/nanoTime) :playing? playing?
     :cues [{:cell [0 0] :zone-frames {:all (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [0.4 0.0 1.0 1.0 1.0]])}}]
     :projector-ctx nil :preview (delay nil)
     :routing (rig/routing (rig/routing-inputs s))
     :engine-inputs (me/engine-inputs s (System/currentTimeMillis))}))

(defn- lit-count
  [f]
  (count (remove #(and (< (% 2) 1e-6) (< (% 3) 1e-6) (< (% 4) 1e-6)) (frame/->vectors f))))

(deftest emptying-the-chain-clears-its-error-test
  (let [apply-projector-effects #'me/apply-projector-effects]
    (is (= [] (apply-projector-effects dark-frame :proj-a {:items [unknown-item]} {:time-ms 0 :bpm 120.0})))
    (is (= unknown-message (error-message :projector-effects :proj-a)))
    (testing "the unknown effect deleted, the chain empty: drawn, and the error doesn't stay"
      (is (= dark-frame (apply-projector-effects dark-frame :proj-a {:items []} {:time-ms 0 :bpm 120.0})))
      (is (nil? (error-message :projector-effects :proj-a))))))

(deftest an-unknown-calibration-effect-darkens-the-test-pattern-test
  (state/swap-state! #(-> %
                          (assoc-in [:projectors :p] {})
                          (assoc-in [:projector-ui :calibrating-projector-id] :p)))
  (is (pos? (lit-count (me/projector-frame :p (dark-snapshot)))) "the pattern lights with no calibration")
  (state/swap-state! assoc-in [:chains :projector-effects :p :items] [unknown-item])
  (let [out (me/projector-frame :p (dark-snapshot))]
    (is (zero? (count out)) "neither its content nor its zone outline lights")
    (is (= unknown-message (error-message :projector-effects :p)))))

(def ^:private not-a-frame-effect
  {:id :test-gives-no-frame :name "Test: gives no frame" :category :calibration :parameters []
   :frame-op (fn [_ _] (fn [_] [[0.0 0.0 1.0 1.0 1.0]]))})

(def ^:private failing-chains
  {"a chain that can't be read"
   [{:type :group :items 5}]
   "items that aren't a list"
   5
   "a chain whose last effect gives no Frame"
   [{:id #uuid "00000000-0000-0000-0000-0000000000d2" :effect-id :test-gives-no-frame :enabled? true :params {}}]
   "a readable chain whose last step throws outside every effect"
   [{:id #uuid "00000000-0000-0000-0000-0000000000d2" :effect-id :test-gives-no-frame :enabled? true :params {}}
    {:id #uuid "00000000-0000-0000-0000-0000000000d3" :effect-id :scale :enabled? true :clamp-after? false
     :params {:x-scale 1.1}}]})

(defn- card-status
  [id]
  (output-runtime/projector-status {:stats {:frames-sent 1 :draw-fps 60.0} :running? true :thread :alive}
                                   (output-runtime/status-errors (state/get-raw-state) (output-errors/snapshot) id)
                                   id (System/nanoTime)))

(deftest a-calibration-chain-that-throws-darkens-the-laser-test
  (effects/register-effect! not-a-frame-effect)
  (try
    (doseq [[label items] failing-chains
            pattern? [false true]
            zone [nil {:limit [-0.8 -0.8 0.8 0.8]}]
            :let [draw #(me/projector-frame :p (dark-snapshot :playing? true))]]
      (testing (str label (if pattern? ", the test pattern" ", a show") (when zone ", in a limit"))
        (output-errors/clear!)
        (state/swap-state! #(-> %
                                (assoc-in [:projectors :p] {:safety zone})
                                (assoc-in [:projector-ui :calibrating-projector-id] (when pattern? :p))
                                (assoc-in [:chains :projector-effects :p :items] items)))
        (is (= [] (draw)) "nothing of it lights, the pattern's outline neither")
        (is (str/starts-with? (str (error-message :projector-effects :p)) "Its calibration failed, so it stays dark: "))
        (is (nil? (error-message :safety :p)) "the calibration's error, not the zone's")
        (is (= {:state :error :error (error-message :projector-effects :p)}
               (select-keys (card-status :p) [:state :error :kind])))
        (testing "and once the chain works it draws, with nothing wrong"
          (state/swap-state! assoc-in [:chains :projector-effects :p :items] [])
          (is (pos? (lit-count (draw))))
          (is (= :streaming (:state (card-status :p)))))))
    (finally
      (swap! effects/!effect-registry dissoc :test-gives-no-frame))))

(deftest a-chain-that-throws-leaves-the-other-lasers-alone-test
  (state/swap-state! #(-> %
                          (assoc-in [:projectors :p] {})
                          (assoc-in [:projectors :q] {})
                          (assoc-in [:chains :projector-effects :p :items] (failing-chains "a chain that can't be read"))))
  (let [snap (dark-snapshot :playing? true)]
    (is (= [] (me/projector-frame :p snap)))
    (is (pos? (lit-count (me/projector-frame :q snap))))
    (is (= :streaming (:state (card-status :q))))))

(deftest a-chain-that-fails-on-some-frames-draws-on-the-others-test
  (let [failing? (atom false)]
    (effects/register-effect! (assoc not-a-frame-effect :frame-op
                                     (fn [_ _] (fn [f] (if @failing? [[0.0 0.0 1.0 1.0 1.0]] f)))))
    (try
      (doseq [pattern? [false true]]
        (testing (if pattern? "the test pattern" "a show")
          (state/swap-state! #(-> %
                                  (assoc-in [:projectors :p] {})
                                  (assoc-in [:projector-ui :calibrating-projector-id] (when pattern? :p))
                                  (assoc-in [:chains :projector-effects :p :items]
                                            (failing-chains "a chain whose last effect gives no Frame"))))
          (doseq [fails? [true false true false true]]
            (reset! failing? fails?)
            (let [out (me/projector-frame :p (dark-snapshot :playing? true))]
              (is (= fails? (zero? (lit-count out))) "the same chain, dark only while it fails")
              (is (= (if fails? :error :streaming) (:state (card-status :p))))))
          (testing "then nothing drawn: no error left"
            (state/swap-state! assoc-in [:projector-ui :calibrating-projector-id] nil)
            (is (nil? (me/projector-frame :p (dark-snapshot))))
            (is (= :streaming (:state (card-status :p)))))))
      (finally
        (swap! effects/!effect-registry dissoc :test-gives-no-frame)))))

(deftest an-error-reading-one-calibration-leaves-the-other-status-readable-test
  (let [state {:projectors {:p {} :q {}} :chains {:projector-effects {:p {:items [unknown-item]}}}}
        unknown-calibration @#'me/unknown-calibration]
    (with-redefs-fn {#'me/unknown-calibration (fn [items] (if (seq items) (throw (StackOverflowError.)) (unknown-calibration items)))}
      (fn []
        (is (= {[:projector-effects :p] {:message "Its calibration can't be read: java.lang.StackOverflowError"}}
               (output-runtime/status-errors state {} :p)))
        (is (= {} (output-runtime/status-errors state {} :q)))))))

(deftest a-throw-while-reporting-goes-dark-test
  (state/swap-state! assoc-in [:projectors :p] {})
  (with-redefs-fn {#'output-errors/ok! (fn [[kind]] (when (= :projector-effects kind) (throw (ex-info "report failed" {}))))}
    (fn []
      (testing "the show"
        (is (= [] (me/projector-frame :p (dark-snapshot :playing? true))))
        (is (= "report failed" (error-message :safety :p))))
      (output-errors/clear!)
      (testing "the test pattern"
        (state/swap-state! assoc-in [:projector-ui :calibrating-projector-id] :p)
        (is (= [] (me/projector-frame :p (dark-snapshot))))
        (is (= "report failed" (error-message :safety :p)))))))

(deftest a-failing-effect-without-a-name-is-named-by-its-id-test
  (effects/register-effect! {:id :test-nameless-fails :name "x" :category :calibration :parameters [] :touches :xy
                             :point-kernel (fn [_ _] (reify PointKernel
                                                       (run [_ _a _base _idx] (throw (ex-info "fails" {})))))})
  (swap! effects/!effect-registry update :test-nameless-fails dissoc :name)
  (try
    (#'me/apply-projector-effects dark-frame :proj-a
                                  {:items [{:id :nameless :effect-id :test-nameless-fails :enabled? true :params {}}]}
                                  {:time-ms 0 :bpm 120.0})
    (is (= "Its calibration failed at test-nameless-fails, so it stays dark" (error-message :projector-effects :proj-a)))
    (is (= "fails" (error-message :effect :nameless)))
    (finally
      (swap! effects/!effect-registry dissoc :test-nameless-fails))))

(deftest config-errors-test
  (testing "nothing that keeps it dark"
    (is (= {} (me/config-errors nil nil :p)))
    (is (= {} (me/config-errors {:limit [-0.5 -0.5 0.5 0.5]} {:items []} :p))))
  (testing "a zone that can't be read"
    (is (= [[:safety :p]] (keys (me/config-errors {:limit [-0.5 -0.5 0.5 0.5] :blocks []} nil :p))))
    (is (string? (get-in (me/config-errors {:limit [0.5 0.5 0.5 0.5]} nil :p) [[:safety :p] :message]))))
  (testing "an enabled unknown calibration effect"
    (is (= {[:projector-effects :p] {:message unknown-message}}
           (me/config-errors nil {:items [unknown-item]} :p))))
  (testing "a disabled one, alone or in a disabled group, plays nothing and keeps nothing dark"
    (is (= {} (me/config-errors nil {:items [(assoc unknown-item :enabled? false)]} :p)))
    (is (= {} (me/config-errors nil {:items [{:type :group :enabled? false :items [unknown-item]}]} :p))))
  (testing "both"
    (is (= #{[:safety :p] [:projector-effects :p]}
           (set (keys (me/config-errors {:blocked :all} {:items [unknown-item]} :p))))))
  (testing "a chain that can't be read is that laser's error, not a throw"
    (let [errors (me/config-errors nil {:items [{:type :group :items 5}]} :p)]
      (is (= [[:projector-effects :p]] (keys errors)))
      (is (str/starts-with? (get-in errors [[:projector-effects :p] :message]) "Its calibration can't be read: "))))
  (testing "and the status still reads every laser"
    (let [state {:projectors {:p {} :q {}}
                 :chains {:projector-effects {:p {:items [{:type :group :items 5}]}}}}]
      (is (contains? (output-runtime/status-errors state {} :p) [:projector-effects :p]))
      (is (= {} (output-runtime/status-errors state {} :q))))))

(defn- pattern-snapshot
  [& {:keys [brightness playing?]}]
  (assoc-in (dark-snapshot :playing? playing?) [:engine-inputs :brightness] brightness))

(deftest a-cause-gone-while-nothing-draws-clears-the-safety-error-test
  (state/swap-state! #(-> %
                          (assoc-in [:projectors :p] {})
                          (assoc-in [:projector-ui :calibrating-projector-id] :p)))
  (testing "Calibrate on a brightness that isn't a number: dark, a safety error"
    (is (= [] (me/projector-frame :p (pattern-snapshot :brightness nil))))
    (is (some? (error-message :safety :p))))
  (testing "Calibrate stopped: nothing drawn, and nothing wrong"
    (state/swap-state! assoc-in [:projector-ui :calibrating-projector-id] nil)
    (is (nil? (me/projector-frame :p (dark-snapshot))))
    (is (nil? (error-message :safety :p))))
  (testing "a show stopped on an unreadable zone, then the zone fixed"
    (state/swap-state! assoc-in [:projectors :p :safety] {:limit [-1 -1 1 1] :foo 1})
    (is (= [] (me/projector-frame :p (dark-snapshot :playing? true))))
    (is (some? (error-message :safety :p)))
    (is (nil? (me/projector-frame :p (dark-snapshot))))
    (is (nil? (error-message :safety :p)) "the stopped show clears it")
    (is (contains? (me/config-errors {:limit [-1 -1 1 1] :foo 1} nil :p) [:safety :p])
        "while the zone the settings still have reports it")
    (state/swap-state! assoc-in [:projectors :p :safety] nil)
    (is (= {} (me/config-errors nil nil :p))))
  (testing "a show stopped on an unknown calibration effect, then the chain emptied"
    (state/swap-state! assoc-in [:chains :projector-effects :p :items] [unknown-item])
    (is (= [] (me/projector-frame :p (dark-snapshot :playing? true))))
    (is (= unknown-message (error-message :projector-effects :p)))
    (state/swap-state! assoc-in [:chains :projector-effects :p :items] [])
    (is (nil? (me/projector-frame :p (dark-snapshot))))
    (is (nil? (error-message :projector-effects :p))))
  (testing "a playing show that composes nothing for the laser keeps it, its cause may still be live"
    (output-errors/report! [:safety :p] "old")
    (is (nil? (me/projector-frame :p (assoc (dark-snapshot :playing? true) :composed {:p (delay nil)}))))
    (is (= "old" (error-message :safety :p)))
    (output-errors/ok! [:safety :p]))
  (testing "E-STOP over the test pattern clears it"
    (output-errors/report! [:safety :p] "old")
    (state/swap-state! assoc-in [:projector-ui :calibrating-projector-id] :p)
    (is (= [] (me/projector-frame :p (assoc-in (dark-snapshot) [:engine-inputs :estop?] true))))
    (is (nil? (error-message :safety :p))))
  (testing "a laser the tick doesn't have clears it"
    (output-errors/report! [:safety :q] "old")
    (is (nil? (me/projector-frame :q (dark-snapshot))))
    (is (nil? (error-message :safety :q))))
  (testing "no snapshot clears it"
    (output-errors/report! [:safety :p] "old")
    (is (nil? (me/projector-frame :p nil)))
    (is (nil? (error-message :safety :p))))
  (testing "an Identify the tick doesn't have the laser for, with an until that isn't a number, is nil"
    (is (nil? (me/projector-frame :q (assoc-in (dark-snapshot) [:engine-inputs :identify :q] "soon")))))
  (testing "Identify's dark flash keeps it: the next flash reports it again"
    (output-errors/report! [:safety :p] "old")
    (let [now 10000
          snap (-> (dark-snapshot)
                   (assoc-in [:engine-inputs :identify :p] (+ now 2750))
                   (assoc-in [:engine-inputs :wall-ms] now))]
      (is (= [] (me/projector-frame :p snap)))
      (is (= "old" (error-message :safety :p))))))

(deftest status-reads-what-keeps-a-laser-dark-from-its-settings-test
  (let [state {:projectors {:p {:safety {:limit [0.5 0.5 0.5 0.5]}} :q {}}
               :chains {:projector-effects {:q {:items [unknown-item]}}}}
        streamed {:stats {:frames-sent 0 :draw-fps 0.0 :last-attempt-ns 0 :opening-since-ns nil}
                  :driver-status nil :busy? false :running? true :thread :alive}
        status (fn [id errors]
                 (output-runtime/projector-status streamed (output-runtime/status-errors state errors id) id 0))]
    (testing "idle, no frame drawn: still an error"
      (is (= {:state :error :kind :safety} (select-keys (status :p {}) [:state :kind])))
      (is (= {:state :error :error unknown-message} (status :q {}))))
    (testing "an error the engine reported comes first"
      (is (= "drawn" (:detail (status :p {[:safety :p] {:message "drawn"}})))))
    (testing "a laser whose settings are fine"
      (is (= {:state :starting} (status :r {}))))))

(deftest a-chase-that-reaches-the-laser-on-some-ticks-keeps-its-safety-error-test
  (state/swap-state! assoc-in [:projectors :p] {})
  (let [warns (atom 0)
        drawn (dark-snapshot :playing? true)
        nothing (assoc drawn :composed {:p (delay nil)})]
    (with-redefs-fn {#'safety/apply-safety (fn [_ _] (throw (ex-info "zone failed" {})))
                     #'output-errors/report! (let [report! output-errors/report!]
                                               (fn [k e]
                                                 (when-not (contains? (output-errors/snapshot) k)
                                                   (swap! warns inc))
                                                 (report! k e)))}
      (fn []
        (doseq [snap (take 8 (cycle [drawn nothing]))]
          (me/projector-frame :p snap)
          (is (= "zone failed" (error-message :safety :p)) "present on every tick, drawn or not"))
        (is (= 1 @warns) "reported once, not once a cycle")))
    (testing "the show stopped: cleared"
      (is (nil? (me/projector-frame :p (dark-snapshot))))
      (is (nil? (error-message :safety :p))))))

(def ^:private seven-points
  (frame/from-vectors (points/lit-circle 7)))

(def ^:private failing-effects
  [{:id :test-fails-to-build :name "Test: fails to build" :category :calibration :parameters [] :touches :xy
    :point-kernel (fn [_ _] (throw (ex-info "test: can't be made" {})))}
   {:id :test-makes-no-stage :name "Test: makes no stage" :category :calibration :parameters [] :touches :xy
    :point-kernel (fn [_ _] 5)}
   {:id :test-fails-at-a-point :name "Test: fails at a point" :category :calibration :parameters [] :touches :xy
    :point-kernel (fn [_ _] (reify PointKernel
                              (run [_ _a _base _idx] (throw (ex-info "test: a point" {})))))}
   {:id :test-gives-seven-points :name "Test: gives seven points" :category :calibration :parameters []
    :frame-op (fn [_ _] (fn [_] seven-points))}
   {:id :test-fails-at-seven :name "Test: fails at seven" :category :calibration :parameters [] :touches :xy
    :point-kernel (fn [_ {:keys [point-count]}]
                    (when (= 7 point-count) (throw (ex-info "test: seven points" {}))))}])

(def ^:private failing-reasons
  {:test-fails-to-build "test: can't be made"
   :test-makes-no-stage "Test: makes no stage: its factory made neither nil nor a stage"
   :test-fails-at-a-point "test: a point"
   :test-fails-at-seven "test: seven points"})

(defn- with-failing-effects
  [f]
  (run! effects/register-effect! failing-effects)
  (try (f)
       (finally (swap! effects/!effect-registry #(apply dissoc % (map :id failing-effects))))))

(defn- fx-item
  [n effect-id params]
  {:id (java.util.UUID. 23 n) :effect-id effect-id :enabled? true :params params})

(def ^:private mirror-item (fx-item 1 :axis-transform {:mirror-x? true}))

(defn- draw-saved!
  [saved pattern?]
  (state/swap-state! #(-> %
                          (assoc-in [:projectors :p] {:safety {:limit [-0.8 -0.8 0.8 0.8]}})
                          (assoc-in [:projector-ui :calibrating-projector-id] (when pattern? :p))
                          (assoc-in [:chains :projector-effects] saved)))
  (me/projector-frame :p (dark-snapshot :playing? true)))

(deftest a-disabled-calibration-effect-is-no-failure-test
  (with-failing-effects
    (fn []
      (doseq [pattern? [false true]
              :let [drawn (points/frame-bits (draw-saved! {:p {:items [mirror-item]}} pattern?))]
              [label item] (concat (for [id (conj (map :id failing-effects) :acme/keystone)
                                         :let [off (assoc (fx-item 2 id {}) :enabled? false)]
                                         [where item] {"off" off
                                                       "in a group that is on" {:type :group :enabled? true :items [off]}
                                                       "in a group that is off" {:type :group :enabled? false :items [(fx-item 2 id {})]}}]
                                     [(str id " " where) item])
                                   [["a group that is off and can't be read" {:type :group :enabled? false :items 5}]])]
        (testing (str label (if pattern? ", the test pattern" ", a show"))
          (is (= drawn (points/frame-bits (draw-saved! {:p {:items [item mirror-item]}} pattern?))) "the bits drawn without it")
          (is (= {} (output-errors/snapshot)))
          (is (= :streaming (:state (card-status :p)))))))))

(deftest a-laser-with-no-calibration-draws-test
  (doseq [pattern? [false true]
          :let [drawn (points/frame-bits (draw-saved! {} pattern?))]
          saved [nil {:p nil} {:p {:items []}} {:p {:items ()}} {:p {:items [{:type :group :enabled? true :items []}]}} {:q 5}]]
    (testing (str (pr-str saved) (if pattern? ", the test pattern" ", a show"))
      (is (< 0 (lit-count (draw-saved! saved pattern?))))
      (is (= drawn (points/frame-bits (draw-saved! saved pattern?))))
      (is (= {} (output-errors/snapshot)))
      (is (= :streaming (:state (card-status :p)))))))

(def ^:private pin-of-text (fx-item 3 :corner-pin {:tl-x "-0.9"}))

(deftest a-calibration-effect-that-fails-darkens-the-laser-test
  (with-failing-effects
    (fn []
      (doseq [pattern? [false true]
              [label items names]
              [["a Corner Pin whose corner is text" [pin-of-text] "Corner Pin"]
               ["it, before one that works" [pin-of-text mirror-item] "Corner Pin"]
               ["it, after one that works" [mirror-item pin-of-text] "Corner Pin"]
               ["it, in a group" [{:type :group :enabled? true :items [mirror-item pin-of-text]}] "Corner Pin"]
               ["a dimmer whose amount is text" [(fx-item 2 :intensity {:amount "0.2"})] "Intensity"]
               ["an add-on's that can't be made" [(fx-item 2 :test-fails-to-build {})] "Test: fails to build"]
               ["an add-on's that makes no stage" [(fx-item 2 :test-makes-no-stage {})] "Test: makes no stage"]
               ["an add-on's that throws at a point" [(fx-item 2 :test-fails-at-a-point {})] "Test: fails at a point"]
               ["one that can't be made for the count before it"
                [(fx-item 2 :test-gives-seven-points {}) (fx-item 4 :test-fails-at-seven {}) mirror-item] "Test: fails at seven"]
               ["two" [(fx-item 2 :test-fails-at-a-point {}) mirror-item pin-of-text] "Test: fails at a point, Corner Pin"]
               ["two of one kind" [pin-of-text (assoc pin-of-text :id (java.util.UUID. 23 9))] "Corner Pin"]
               ["one of two pins the user named" [(assoc (fx-item 2 :corner-pin {}) :name "Left mirror") (assoc pin-of-text :name "Balcony pin")] "Balcony pin"]
               ["one with a blank name" [(assoc pin-of-text :name " ")] "Corner Pin"]]
              :let [message (str "Its calibration failed at " names ", so it stays dark")]]
        (testing (str label (if pattern? ", the test pattern" ", a show"))
          (output-errors/clear!)
          (is (= [] (draw-saved! {:p {:items items}} pattern?)) "nothing of it lights, the pattern's outline neither")
          (is (= message (error-message :projector-effects :p)))
          (doseq [{:keys [id effect-id]} items
                  :when (contains? failing-reasons effect-id)]
            (is (= (failing-reasons effect-id) (error-message :effect id)) "it failed as its stub means it to"))
          (is (nil? (error-message :safety :p)) "the calibration's error, not the zone's")
          (is (= {:state :error :error message} (card-status :p)))
          (testing "and once it's off it draws, with nothing wrong"
            (is (pos? (lit-count (draw-saved! {:p {:items (mapv #(assoc % :enabled? false) items)}} pattern?))))
            (is (= :streaming (:state (card-status :p))))))))))

(deftest an-effect-that-fails-leaves-the-other-lasers-alone-test
  (let [draw-q (fn [saved]
                 (state/swap-state! #(-> % (assoc :projectors {:p {} :q {}}) (assoc-in [:chains :projector-effects] saved)))
                 (let [snap (dark-snapshot :playing? true)]
                   [(me/projector-frame :p snap) (points/frame-bits (me/projector-frame :q snap))]))
        [_ drawn] (draw-q {:q {:items [mirror-item]}})]
    (doseq [saved [{:items [pin-of-text]} 5]]
      (is (= [[] drawn] (draw-q {:p saved :q {:items [mirror-item]}})))
      (is (= [:error :streaming] (map (comp :state card-status) [:p :q]))))))

(deftest a-failure-is-dark-with-the-reports-off-test
  (output-errors/without-reports
    (is (= [] (draw-saved! {:p {:items [pin-of-text]}} false)) "an .ild export's thread, which reports nothing")
    (is (= [] (draw-saved! {:p 5} false))))
  (is (= {} (output-errors/snapshot))))

(def ^:private not-a-list
  "what is saved isn't a list of effects. Remove the laser and add it again, then draw its safety zone again: that goes too")

(deftest a-saved-calibration-of-the-wrong-shape-darkens-the-laser-test
  (doseq [saved [5 false "x" [mirror-item] {:itmes [mirror-item]} {} {:items nil} {:items {}} {:items ""} {:items 5} {:items #{mirror-item}}
                 {:items [mirror-item 5]} {:items [nil]}
                 {:items [{:type :group :enabled? true :itmes [mirror-item]} mirror-item]}
                 {:items [{:type :group :enabled? true :itmes [mirror-item]}]}
                 {:items [{:type :group :items [{:type :group :items {}}]}]}]]
    (testing (pr-str saved)
      (testing "idle: an error already"
        (output-errors/clear!)
        (state/swap-state! #(-> % (assoc-in [:projectors :p] {}) (assoc-in [:chains :projector-effects] {:p saved})))
        (is (= {:state :error :error (str "Its calibration can't be read: " not-a-list)} (card-status :p))))
      (doseq [pattern? [false true]
              :let [message (str "Its calibration failed, so it stays dark: " not-a-list)]]
        (testing (if pattern? "the test pattern" "a show")
          (output-errors/clear!)
          (is (= [] (draw-saved! {:p saved} pattern?)))
          (is (= message (error-message :projector-effects :p)))
          (is (nil? (error-message :safety :p)))
          (is (= {:state :error :error message} (card-status :p)))
          (is (pos? (lit-count (draw-saved! {:p {:items []}} pattern?))) "and drawn once it's mended")
          (is (= :streaming (:state (card-status :p)))))))))

(deftest an-effect-that-throws-once-a-frame-is-dark-and-an-error-test
  (effects/register-effect! {:id :test-throws-once :name "Test: throws once" :category :calibration :parameters [] :touches :xy
                             :point-kernel (fn [_ _]
                                             (let [thrown? (volatile! false)]
                                               (reify PointKernel
                                                 (run [_ _a _base _idx]
                                                   (when-not @thrown?
                                                     (vreset! thrown? true)
                                                     (throw (ex-info "test: once" {})))))))})
  (try
    (doseq [pattern? [false true]]
      (output-errors/clear!)
      (log-test/with-log
        (is (= [] (draw-saved! {:p {:items [(fx-item 2 :test-throws-once {})]}} pattern?)))
        (is (= ["test: once"] (keep #(some-> (:throwable %) ex-cause ex-message) (log-test/the-log))) "the log has the throw and its stack"))
      (is (= {:state :error :error "Its calibration failed, so it stays dark: test: once"} (card-status :p))
          "an error that says why, though the effect worked when it was run again alone"))
    (finally
      (swap! effects/!effect-registry dissoc :test-throws-once))))

(def ^:private working-effects
  [[:rgb-curves {:r-curve-points [[0.0 0.0] [0.5 0.6] [1.0 1.0]]}]
   [:axis-transform {:mirror-x? true}]
   [:lens {:amount 0.1}]
   [:scanner-geometry {:pincushion-y 0.1 :bow-x 0.1 :linearity-y 0.05}]
   [:grid-warp {:mesh {:cols 2 :rows 2 :points [[-0.9 -1.0] [1.0 -0.8] [-1.0 1.0] [0.8 0.9]]}}]
   [:corner-pin {:tl-x -0.9 :tl-y 0.8}]
   [:hue-shift {:degrees 30.0}]
   [:hue-shift {:degrees {:type :pos-x :min -90.0 :max 90.0 :active? true}}]
   [:saturation {:amount 0.5}]
   [:set-hue {:hue 20.0}]
   [:set-hue {:hue {:type :radial :min 0.0 :max 360.0 :active? true}}]
   [:oklab-hue-shift {:degrees 30.0}]
   [:oklab-hue-shift {:degrees {:type :pos-y :min -90.0 :max 90.0 :active? true}}]])

(def ^:private bad-points
  (let [good [0.2 0.3 1.0 0.5 0.2]]
    (for [v [##NaN ##Inf ##-Inf 1e19 -1e19 1e300 Double/MAX_VALUE]
          at [[0] [1] [0 1] [2] [3] [4] [2 3] [3 4] [2 3 4]]]
      (reduce #(assoc %1 %2 v) good at))))

(defn- wire-of
  [points items]
  (state/swap-state! #(-> %
                          (assoc-in [:projectors :p] {:safety {:limit [-0.9 -0.9 0.9 0.9]}})
                          (assoc-in [:chains :projector-effects] {:p {:items items}})))
  (frame-rules/sanitize-frame
   (me/projector-frame :p (assoc (dark-snapshot :playing? true)
                                 :composed {:p (delay {:frame (frame/from-vectors points)
                                                       :fit {:points-in 7 :points 7 :scan-rate 30000}})}))))

(defn- lit-points
  [f]
  (into #{} (remove (fn [[_ _ r g b]] (every? #(< (double %) 1e-6) [r g b]))) (frame/->vectors f)))

(deftest a-bad-point-in-a-cue-leaves-a-healthy-laser-lit-test
  (let [before [[-0.5 0.1 0.0 0.0 0.0] [-0.4 0.1 1.0 0.6 0.3]]
        after [[0.3 0.4 0.0 0.0 0.0] [0.6 0.4 0.4 1.0 0.9]]]
    (doseq [[effect-id params] working-effects
            :let [items [(fx-item 4 effect-id params)]
                  good (lit-points (wire-of (into before after) items))]
            bad bad-points]
      (testing (str effect-id " " (pr-str params) ", a point " (pr-str bad))
        (let [lit (lit-points (wire-of (into (conj before bad) after) items))]
          (is (seq good))
          (is (every? lit good) "every good point lights where the calibration puts it")
          (when-not (every? #(Double/isFinite %) (if (= :rgb-curves effect-id) (subvec bad 0 2) bad))
            (is (= good lit) "and the one that isn't finite doesn't"))
          (is (= {} (output-errors/snapshot))))))))

(deftest a-colour-that-is-no-number-never-lights-later-in-the-chain-test
  (doseq [[effect-id params] working-effects
          :when (contains? #{:hue-shift :saturation :set-hue :oklab-hue-shift} effect-id)
          later [[:intensity {:amount 0.5}] [:color-filter {:r-mult 0.5}] [:set-color {:red 1.0 :green 1.0 :blue 1.0}] [:set-hue {:hue 90.0}]]
          bad bad-points
          :when (not (every? #(Double/isFinite %) (subvec bad 2)))]
    (is (= #{} (lit-points (wire-of [[0.2 0.3 0.0 0.0 0.0] bad] [(fx-item 4 effect-id params) (fx-item 5 (first later) (second later))])))
        (pr-str effect-id params later bad))))
