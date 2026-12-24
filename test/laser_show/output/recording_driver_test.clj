(ns laser-show.output.recording-driver-test
  "The recording driver's own contract checks:
   a call sequence as the app makes it leaves no violation, and each
   hand-made bad one leaves the clause it breaks. A :block-send-ms send ends
   when its session closes (C-4)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.output.recording-driver :as rd]
            [laser-show.test-support.wait :as wait]))

(def ^:private streaming "output-streaming-p")

(def ^:private ctx {:id :p :scan-rate 30000 :fps 60 :cancelled? (constantly false)})

(def ^:private good-points [[0.0 0.0 0.0 0.0 0.0] [0.5 0.5 1.0 0.0 0.0]])

(def ^:private good-frame (frame/from-vectors good-points))

(defn- on-thread
  [thread-name f]
  (let [out (promise)
        t (Thread. ^Runnable (fn [] (deliver out (try {:value (f)} (catch Throwable e {:thrown e}))))
                   ^String thread-name)]
    (.start t)
    (deref out 5000 {:timed-out thread-name})))

(defn- value! [result]
  (when-let [e (:thrown result)] (throw e))
  (when-let [thread-name (:timed-out result)] (throw (ex-info (str "test: " thread-name " did not return") {})))
  (:value result))

(defn- call! [rec k thread-name & args]
  (on-thread thread-name #(apply (get-in rec [:driver k]) (cond-> (vec args) (= :send-frame! k) (conj nil)))))

(defn- open! [rec]
  (value! (call! rec :open streaming {} ctx)))

(defn- blocked! [rec]
  (wait/until #(pos? @(:blocked rec)) {:timeout-ms 2000}))

(defn- found [rec]
  (mapv (juxt :clause :call) (rd/violations rec)))

(deftest a-good-sequence-breaks-nothing-test
  (let [rec (rd/recording-driver {:ready (constantly true) :status (constantly {:level :ok})
                                  :fail-send? #{1} :capabilities {:max-points-per-frame 4}})
        s (open! rec)]
    (value! (call! rec :ready? streaming s))
    (value! (call! rec :send-frame! streaming s good-frame))
    (value! (call! rec :status "output-status" s))
    (is (:thrown (call! rec :send-frame! streaming s good-frame)) "send 1 fails")
    (value! (call! rec :on-error streaming s (ex-info "test" {})))
    (value! (call! rec :send-frame! streaming s []))
    (value! (call! rec :send-frame! streaming s (frame/from-vectors (conj good-points [0.0 0.0 0.0 0.0 0.0] [0.1 0.1 0.0 1.0 0.0]))))
    (dotimes [_ 3] (value! (call! rec :send-frame! streaming s [])))
    (value! (call! rec :close! "output-close-p" s))
    (is (= [] (rd/violations rec)))
    (is (= [:open :ready? :send :status :send :on-error :send :send :send :send :send :close]
           (mapv first @(:calls rec))))))

(deftest c-1-frame-shape-test
  (doseq [[frame clauses why] [[(frame/from-vectors [[0.0 0.0 0.0 0.0 0.0]]) [[:c-1 :send]] "one point"]
                               [(frame/from-vectors [[0.0 0.0 1.0 0.0 0.0] [0.5 0.0 1.0 0.0 0.0]]) [[:c-1 :send]] "a lit first point"]
                               [(frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [##NaN 0.0 1.0 0.0 0.0]]) [[:c-1 :send]] "NaN"]
                               [(frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [##Inf 0.0 1.0 0.0 0.0]]) [[:c-1 :send]] "infinite"]
                               [[[0.0 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 0.0 0.0]] [[:c-1 :send]] "a vector with points"]
                               [(list [0.0 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 0.0 0.0]) [[:c-1 :send]] "a list"]
                               [(frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 0.0 0.0]]) [] "a good frame"]
                               [(frame/from-vectors [[0.0 0.0 1e-7 0.0 -2.0] [0.5 0.0 1.0 0.0 0.0]]) [] "dark: every colour below 1e-6"]
                               [[] [] "empty"]]]
    (let [rec (rd/recording-driver)
          s (open! rec)]
      (value! (call! rec :send-frame! streaming s frame))
      (is (= clauses (found rec)) why))))

(deftest c-2-blank-after-a-failed-call-test
  (testing "after a send or :ready? that threw (not to reopen), the next send is []"
    (doseq [[opts fail] [[{:fail-send? #{0}} :send-frame!]
                         [{:ready (constantly true) :fail-ready? #{0}} :ready?]]]
      (let [rec (rd/recording-driver opts)
            s (open! rec)]
        (is (:thrown (if (= :send-frame! fail)
                       (call! rec :send-frame! streaming s good-frame)
                       (call! rec :ready? streaming s))))
        (value! (call! rec :on-error streaming s (ex-info "test" {})))
        (value! (call! rec :send-frame! streaming s good-frame))
        (value! (call! rec :send-frame! streaming s good-frame))
        (is (= [[:c-2 :send]] (found rec)) (str fail)))))
  (testing "a [] that throws needs no second []: the engine sends its next frame"
    (let [rec (rd/recording-driver {:fail-send? #{0 1}})
          s (open! rec)]
      (is (:thrown (call! rec :send-frame! streaming s good-frame)))
      (value! (call! rec :on-error streaming s (ex-info "test" {})))
      (is (:thrown (call! rec :send-frame! streaming s [])))
      (value! (call! rec :send-frame! streaming s good-frame))
      (is (= [] (found rec))))))

(deftest c-3-sessions-test
  (testing "a call after the session's :close!"
    (let [rec (rd/recording-driver {:ready (constantly true)})
          s (open! rec)]
      (value! (call! rec :close! "output-close-p" s))
      (value! (call! rec :send-frame! streaming s []))
      (value! (call! rec :ready? streaming s))
      (is (= [[:c-3 :send] [:c-3 :ready?]] (found rec)))))
  (testing "a session :open never returned: made by hand, or from an open that threw"
    (let [rec (rd/recording-driver {:fail-open? #{0}})]
      (is (:thrown (call! rec :open streaming {} ctx)))
      (value! (call! rec :send-frame! streaming (with-meta {:config {}} {:session 0}) []))
      (value! (call! rec :send-frame! streaming {:config {}} []))
      (is (= [[:c-3 :send] [:c-3 :send]] (found rec)))))
  (testing "a send or :ready? while another runs"
    (let [rec (rd/recording-driver {:ready (constantly true) :block-send-ms {0 5000}})
          s (open! rec)
          stuck (future (call! rec :send-frame! streaming s good-frame))]
      (is (blocked! rec))
      (value! (call! rec :ready? streaming s))
      (value! (call! rec :close! "output-close-p" s))
      (is (:thrown @stuck))
      (is (= [[:c-3 :ready?]] (found rec))))))

(deftest c-4-closed-once-test
  (let [rec (rd/recording-driver)
        s (open! rec)]
    (value! (call! rec :close! "output-close-p" s))
    (value! (call! rec :close! "output-close-p" s))
    (is (= [[:c-4 :close]] (found rec)))))

(deftest c-7-threads-test
  (let [rec (rd/recording-driver {:ready (constantly true) :status (constantly nil)})
        s (open! rec)]
    (value! (call! rec :open "output-lifecycle" {} ctx))
    (value! (call! rec :open "output-streaming-q" {} ctx))
    (value! (call! rec :send-frame! "output-close-p" s []))
    (value! (call! rec :ready? "output-streaming-q" s))
    (value! (call! rec :on-error "output-status" s (ex-info "test" {})))
    (value! (call! rec :status streaming s))
    (value! (call! rec :close! streaming s))
    (is (= [[:c-7 :open] [:c-7 :open] [:c-7 :send] [:c-7 :ready?] [:c-7 :on-error] [:c-7 :status] [:c-7 :close]]
           (found rec)))
    (is (= "on output-lifecycle, not output-streaming-p" (:what (first (rd/violations rec)))))))

(deftest c-8-nothing-after-reopen-test
  (doseq [[opts fail] [[{:fail-send? #(when (= 0 %) {:reopen? true})} :send-frame!]
                       [{:ready (constantly true) :fail-ready? #(when (= 0 %) {:reopen? true})} :ready?]]]
    (let [rec (rd/recording-driver (assoc opts :ready (constantly true)))
          s (open! rec)]
      (is (:thrown (if (= :send-frame! fail)
                     (call! rec :send-frame! streaming s good-frame)
                     (call! rec :ready? streaming s))))
      (value! (call! rec :on-error streaming s (ex-info "test" {})))
      (value! (call! rec :send-frame! streaming s []))
      (value! (call! rec :close! "output-close-p" s))
      (is (= [[:c-8 :on-error] [:c-8 :send]] (found rec)) (str fail)))))

(deftest c-13-dark-tail-before-close-test
  (doseq [[why opts sends clauses] [["a lit frame, then 3 empty ones" {} [good-frame [] [] []] []]
                                    ["a lit frame last" {} [good-frame] [[:c-13 :close]]]
                                    ["one empty frame last is dark" {} [good-frame []] []]
                                    ["a lit frame after empty ones" {} [[] [] good-frame] [[:c-13 :close]]]
                                    ["nothing sent" {} [] []]
                                    ["only empty frames: never lit" {} [[]] []]
                                    ["a reopen: C-8" {:fail-send? #(when (= 1 %) {:reopen? true})} [good-frame good-frame] []]
                                    ["the tail's [] threw" {:fail-send? #{1}} [good-frame []] []]
                                    ["a lit send threw last: C-13 owes a tail" {:fail-send? #{0}} [good-frame] [[:c-13 :close]]]]]
    (let [rec (rd/recording-driver opts)
          s (open! rec)]
      (doseq [frame sends]
        (call! rec :send-frame! streaming s frame))
      (value! (call! rec :close! "output-close-p" s))
      (is (= clauses (found rec)) why)))
  (testing "a send still in flight at the close: C-4"
    (let [rec (rd/recording-driver {:block-send-ms {0 5000}})
          s (open! rec)
          stuck (future (call! rec :send-frame! streaming s good-frame))]
      (is (blocked! rec))
      (value! (call! rec :close! "output-close-p" s))
      (is (:thrown @stuck))
      (is (= [] (found rec)))))
  (testing "a close under a streaming thread still running: the app gave up waiting (C-4)"
    (let [rec (rd/recording-driver)
          s (open! rec)
          sent (promise)
          release (promise)
          sender (Thread. ^Runnable (fn []
                                      ((get-in rec [:driver :send-frame!]) s good-frame nil)
                                      (deliver sent true)
                                      (deref release 5000 nil))
                          ^String streaming)]
      (.start sender)
      (is (deref sent 2000 false))
      (value! (call! rec :close! "output-close-p" s))
      (deliver release true)
      (.join sender 2000)
      (is (= [] (found rec)))))
  (testing "what it says"
    (let [rec (rd/recording-driver)
          s (open! rec)]
      (value! (call! rec :send-frame! streaming s good-frame))
      (value! (call! rec :close! "output-close-p" s))
      (is (= {:clause :c-13 :call :close :session 0 :what "closed after a lit frame with no dark tail"}
             (select-keys (first (rd/violations rec)) [:clause :call :session :what]))))))

(deftest c-12-max-points-test
  (let [frame (frame/from-vectors (into [[0.0 0.0 0.0 0.0 0.0]] (repeat 4 [0.5 0.0 1.0 0.0 0.0])))]
    (doseq [[limit clauses] [[4 [[:c-12 :send]]] [4.9 [[:c-12 :send]]] [5 []] [1 [[:c-12 :send]]]
                             [nil []] [0 []] [-3 []] [##NaN []] ["4" []]]]
      (let [rec (rd/recording-driver {:capabilities {:max-points-per-frame limit}})
            s (open! rec)]
        (value! (call! rec :send-frame! streaming s frame))
        (is (= clauses (found rec)) (pr-str limit))))
    (testing "1 counts as 2"
      (let [rec (rd/recording-driver {:capabilities {:max-points-per-frame 1}})
            s (open! rec)]
        (value! (call! rec :send-frame! streaming s (frame/take frame 2)))
        (is (= [] (found rec)))))
    (is (= {:max-points-per-frame 4} (:capabilities (:driver (rd/recording-driver {:capabilities {:max-points-per-frame 4}}))))
        "the app reads the limit from the driver map")))

(deftest unchecked-clauses-test
  (let [rec (rd/recording-driver {:unchecked {:c-12 "test: it sends past the limit" :c-7 "test: called by hand"}
                                  :capabilities {:max-points-per-frame 2}})
        s (value! (call! rec :open "main" {} ctx))]
    (value! (call! rec :send-frame! streaming s (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [1.0 1.0 1.0 1.0 1.0] [1.0 1.0 1.0 1.0 1.0]])))
    (value! (call! rec :send-frame! streaming s (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0]])))
    (is (= [[:c-1 :send]] (found rec)) "only the clauses it names are off"))
  (is (thrown? AssertionError (rd/recording-driver {:unchecked {:c-99 "test"}})) "a clause it doesn't check")
  (is (thrown? AssertionError (rd/recording-driver {:unchecked {:c-7 ""}})) "without a reason"))

(deftest block-send-ends-on-close-test
  (testing "C-4: closing the session ends a send stuck in :block-send-ms, which throws, as a socket's send does"
    (let [rec (rd/recording-driver {:block-send-ms {0 5000}})
          s (open! rec)
          t0 (System/nanoTime)
          stuck (future (call! rec :send-frame! streaming s good-frame))]
      (is (blocked! rec))
      (value! (call! rec :close! "output-close-p" s))
      (let [{:keys [thrown]} (deref stuck 2000 nil)
            ms (/ (- (System/nanoTime) t0) 1e6)]
        (is (re-find #"ended by its session's :close!" (str (ex-message thrown))))
        (is (< ms 2000) (str "the send took " ms " ms"))
        (is (zero? @(:blocked rec))))
      (is (= [] (rd/violations rec)) "a send stuck while its session closes breaks nothing")))
  (testing "{:ms n :ignores-close? true} sleeps through the close, as a send no close can end does, and
            returns as it would have"
    (let [rec (rd/recording-driver {:block-send-ms {0 {:ms 300 :ignores-close? true}} :result (constantly {:transfers 1})})
          s (open! rec)
          t0 (System/nanoTime)
          stuck (future (call! rec :send-frame! streaming s good-frame))]
      (is (blocked! rec))
      (value! (call! rec :close! "output-close-p" s))
      (is (= 1 @(:blocked rec)) "still blocked after the close")
      (is (= {:transfers 1} (value! (deref stuck 2000 {:timed-out "the send"}))))
      (is (<= 300 (/ (- (System/nanoTime) t0) 1e6)))
      (is (= [] (rd/violations rec)))))
  (testing "without a close, it blocks for its ms and returns"
    (let [rec (rd/recording-driver {:block-send-ms {0 100} :result (constantly {:transfers 1})})
          s (open! rec)
          t0 (System/nanoTime)]
      (is (= {:transfers 1} (value! (call! rec :send-frame! streaming s good-frame))))
      (is (<= 100 (/ (- (System/nanoTime) t0) 1e6))))))
