(ns laser-show.backend.not-a-frame-dark-test
  "Anything that isn't a Frame, a vector of lit points included, ends dark at
   every stage that decides what reaches the wire: the sanitizer, the safety
   zone (the default, a limit, blocked areas), projector-frame's safety
   guard with and without a calibration, and an engine sending what its
   provider gives. Nothing lit gets through as a collection of points.

   This is a safety test (AGENTS.md, Safety Stage): when it fails, fix the
   code or stop and report."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [idn-mock.receiver :as dac]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.output-config :as output-config]
            [laser-show.test-support.engines :as test-engines]
            [laser-show.test-support.fake-dac :as fake-dac]))

(def ^:private lit-points
  [[0.1 0.1 1.0 1.0 1.0] [0.2 0.1 1.0 1.0 1.0] [0.2 0.2 1.0 1.0 1.0]])

(def ^:private not-frames
  {"a vector of lit points" lit-points
   "a list of lit points" (apply list lit-points)
   "a lazy seq of lit points" (map identity lit-points)
   "an array of lit points" (object-array lit-points)
   "one lit point's doubles" (double-array (first lit-points))
   "a vector of lit points with metadata" (with-meta lit-points {:tick 3})
   "nil" nil
   "()" ()
   "{}" {}
   "a map" {:x 0.1 :y 0.1 :r 1.0}
   "a string" "frame"
   "a number" 42
   "[] with metadata" (with-meta [] {:tick 3})})

(def ^:private zones
  {"the default zone" safety/default-safety
   "a limit" {:limit [-0.5 -0.5 0.5 0.5] :blocked []}
   "blocked areas" {:limit [-1.0 -1.0 1.0 1.0] :blocked [[0.6 0.6 0.9 0.9]]}})

(def ^:private calibrations
  {"no calibration" []
   "a mirror" [{:id #uuid "00000000-0000-0000-0000-00000000da01" :effect-id :axis-transform
                :enabled? true :params {:mirror-x? true}}]})

(defn- empty-vector?
  [out]
  (and (vector? out) (empty? out) (not (frame/frame? out))))

(defn- dark-fixture
  [f]
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (try (f)
       (finally
         (output-errors/clear!)
         (show-time/reset-runtime!))))

(use-fixtures :each dark-fixture)

(deftest the-sanitizer-gives-anything-but-a-frame-as-empty-test
  (doseq [[label x] not-frames]
    (testing label
      (is (empty-vector? (frame-rules/sanitize-frame x)))
      (is (empty-vector? (frame-rules/sanitize-frame x 2)))
      (is (nil? (meta (frame-rules/sanitize-frame x)))))))

(deftest the-safety-zone-gives-anything-but-a-frame-as-empty-test
  (doseq [[zone-label zone] zones
          [label x] not-frames]
    (testing (str label " in " zone-label)
      (is (empty-vector? (safety/apply-safety zone x))))))

(defn- snapshot-of
  [x zone items]
  {:tick 1 :at-ns 0 :playing? true :projector-ctx nil
   :engine-inputs {:projectors {:p {:safety zone}}
                   :projector-effects {:p {:items items}}
                   :brightness 0.3
                   :wall-ms 0}
   :composed {:p (delay {:frame x :fit {:points-in 3 :points 3 :scan-rate 30000}})}})

(deftest projector-frame-gives-anything-but-a-frame-dark-test
  (doseq [[zone-label zone] zones
          [calibration-label items] calibrations
          [label x] not-frames
          request [nil {:point-budget 600 :present-at-ns 0 :max-points 1000}]
          :when (some? x)]
    (testing (str label ", " zone-label ", " calibration-label (when request ", a buffered request"))
      (let [out (try (me/projector-frame :p (snapshot-of x zone items) request)
                     (catch Exception e e))]
        (is (or (empty-vector? out) (and (instance? Exception out) (not (coll? x))))
            (pr-str out))))))

(def ^:dynamic ^:private *dark-dac* nil)

(defn- with-dark-dac
  [f]
  (fake-dac/with-checked-dac (atom #{})
    (fn [fake] (binding [*dark-dac* fake] (f)))))

(deftest an-engine-sends-anything-but-a-frame-dark-test
  (with-dark-dac
    (fn []
      (doseq [[label x] (assoc not-frames
                               "a Frame of lit points" (frame/from-vectors lit-points)
                               "a throw" ::throws)
              :let [lit? (frame/frame? x)
                    engine (se/start! (test-engines/create-engine "127.0.0.1" (if (= ::throws x) #(throw (ex-info "provider failed" {})) (constantly x))
                                                                  :port (:port *dark-dac*)
                                                                  :output-config output-config/standard-config))]]
        (testing label
          (try
            (is (dac/wait-for! #(some? @(:session engine)) 1000))
            (let [port (.getLocalPort ^java.net.DatagramSocket (:socket @(:session engine)))
                  mine #(filterv (comp #{port} :port) (dac/frames *dark-dac*))]
              (is (dac/wait-for! #(<= 3 (count (mine))) 3000))
              (test-engines/stop! engine)
              (let [sent (into [] (comp (map :samples) (remove empty?)) (mine))]
                (if lit?
                  (is (seq sent) "a Frame's points arrive")
                  (is (empty? sent) "no frame message carries a sample"))))
            (finally (test-engines/stop! engine))))))))
