(ns laser-show.backend.streaming-engine-pull-test
  "A buffered driver's pull loop:
   pull-step's table, and the loop
   against the recording driver's fake FIFO."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.point-budget :as point-budget]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.timing :as timing]
            [laser-show.output.recording-driver :as rd]
            [laser-show.test-support.engines :as test-engines]
            [laser-show.test-support.wait :as wait]))

(use-fixtures :each rd/keeps-the-contract)

(def ^:private ms (timing/ms->nanos 1))

(def ^:private interval-ns (timing/fps->interval-nanos 60))

(defn- info [multiple]
  {:scan-rate 25000 :max-points 4096 :points-multiple multiple :interval-ns interval-ns})

(defn- state [queued]
  {:queued-points queued :capacity-points 4096 :scan-rate 30000})

(deftest pull-step-table-test
  (let [now 1000000000
        step #(select-keys (se/pull-step (state %1) 30 (info %2) now) [:budget :present-at-ns :wake-at-ns :underrun?])]
    (is (= {:budget 0 :present-at-ns nil :wake-at-ns (+ now ms) :underrun? false} (step 900 1))
        "at the target: ask again once 1 ms of points has played")
    (is (= {:budget 600 :present-at-ns (+ now (* 10 ms)) :wake-at-ns now :underrun? false} (step 300 1)))
    (is (= {:budget 900 :present-at-ns now :wake-at-ns now :underrun? true} (step 0 1)))
    (is (= {:budget 0 :present-at-ns nil :wake-at-ns (+ now interval-ns) :underrun? false} (step 4000 1))
        "104 ms to drain, capped at one frame interval")
    (is (= {:budget 766 :present-at-ns (+ now (* 10 ms)) :wake-at-ns now :underrun? false} (step 300 383))))
  (testing "the invariants"
    (doseq [queued (range 0 4097 37) multiple [1 7 383 5000]
            :let [now 5000
                  {:keys [budget present-at-ns wake-at-ns]} (se/pull-step (state queued) 30 (info multiple) now)]]
      (is (<= budget (- 4096 queued)) (pr-str [queued multiple]))
      (is (<= budget 4096))
      (when (>= queued 900) (is (zero? budget)))
      (when present-at-ns (is (<= now present-at-ns)))
      (is (<= now wake-at-ns (+ now interval-ns)))))
  (testing "the frame limit caps the budget, rounded down to the multiple"
    (is (= 200 (:budget (se/pull-step (state 0) 30 (assoc (info 50) :max-points 220) 0)))))
  (testing "without its own scan rate, the info's"
    (is (= 750 (:budget (se/pull-step (dissoc (state 0) :scan-rate) 30 (info 1) 0))))))

(defn- fill-provider
  [requests]
  (let [frame (frame/from-vectors (into [[0.0 0.0 0.0 0.0 0.0]] (map (fn [i] [(/ i 40.0) 0.0 1.0 1.0 1.0])) (range 1 20)))]
    (fn [request]
      (swap! requests conj request)
      (point-budget/fill frame (:point-budget request) (:max-points request)))))

(defn- start-pull!
  ([rec provider] (start-pull! rec provider 30))
  ([rec provider lead-ms]
   (se/start! (se/create-driver-engine (:driver rec) {} provider :id :rec
                                       :lead-ms-of (if (fn? lead-ms) lead-ms (constantly lead-ms))))))

(defn- sends [rec] (filterv #(= :send (first %)) @(:calls rec)))

(deftest pull-driver-fills-to-lead-test
  (let [rec (rd/recording-driver {:fifo {:capacity 8192 :scan-rate 30000}})
        engine (start-pull! rec (fill-provider (atom [])) 100)
        samples (atom [])]
    (try
      (is (wait/until #(seq (sends rec)) {:timeout-ms 1000}))
      (Thread/sleep 100)
      (let [end (+ (System/nanoTime) (timing/ms->nanos 2000))]
        (while (< (System/nanoTime) end)
          (swap! samples conj (rd/fifo-queued rec 0 (System/nanoTime)))
          (Thread/sleep 5)))
      (finally
        (test-engines/stop! engine)))
    (is (= [] @(:overfills rec)))
    (is (<= (- 3000 300) (nth (sort @samples) (quot (count @samples) 2)) (+ 3000 20))
        "held at the 3,000-point target (100 ms), a frame over at most")
    (is (<= (apply max @samples) (+ 3000 20)) "never more than one frame over it")
    (is (zero? (:underruns (se/get-stats engine))))))

(deftest pull-lead-edit-is-live-test
  (let [rec (rd/recording-driver {:fifo {:capacity 8192 :scan-rate 30000}})
        lead (atom 20)
        engine (start-pull! rec (fill-provider (atom [])) #(deref lead))
        queued #(rd/fifo-queued rec 0 (System/nanoTime))]
    (try
      (is (wait/until #(seq (sends rec)) {:timeout-ms 1000}))
      (Thread/sleep 100)
      (is (< (queued) 1000) "held near 600 points (20 ms)")
      (reset! lead 100)
      (is (wait/until #(< 2500 (queued)) {:timeout-ms 1000}) "the next asks fill to 3,000 points (100 ms)")
      (finally
        (test-engines/stop! engine)))
    (is (= 1 (count (filter (comp #{:open} first) @(:calls rec)))) "on the same session: no restart")))

(deftest pull-driver-gets-present-at-test
  (let [rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}})
        requests (atom [])
        engine (start-pull! rec (fill-provider requests))]
    (try
      (is (wait/until #(< 20 (count (sends rec))) {:timeout-ms 2000}))
      (finally
        (test-engines/stop! engine)))
    (let [lit (filterv :point-budget @(:sent-ctx rec))]
      (is (seq lit))
      (is (every? #(<= (:rendered-at-ns %) (:present-at-ns %) (+ (:rendered-at-ns %) (timing/ms->nanos 31))) lit)
          "it plays after the queue ahead of it, at most the lead later")
      (is (= (map :point-budget lit) (map :point-budget (take (count lit) @requests)))
          "the provider was asked for the budget the driver gets"))
    (is (every? #(nil? (:point-budget %)) (take-last se/DARK_FRAMES @(:sent-ctx rec))) "the dark tail asks for none")))

(deftest session-info-scan-rate-sets-budget-test
  (let [rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}
                                  :buffer-state (fn [answer _] (dissoc answer :scan-rate))
                                  :session-info {:scan-rate 10000 :points-multiple 50 :max-points-per-frame 220}})
        requests (atom [])
        engine (start-pull! rec (fill-provider requests))]
    (try
      (is (wait/until #(< 5 (count @requests)) {:timeout-ms 1000}))
      (finally
        (test-engines/stop! engine)))
    (is (= [:session-info] (second @(:calls rec))) "asked once, right after :open")
    (is (= 200 (:point-budget (first @requests))) "300 points at 10 kpps × 30 ms, capped at 220, down to 4 × 50")
    (is (every? #(zero? (mod (:point-budget %) 50)) @requests))
    (is (every? #(= 220 (:max-points %)) @requests))
    (is (every? #(<= (second %) 220) (sends rec)) "frames cut to the session's limit")))

(deftest pull-driver-keepalive-within-max-gap-test
  (doseq [[why tweak] [["a queue that never drains" (fn [answer _] (assoc answer :queued-points 4096))]]]
    (testing why
      (let [sent-at (atom [])
            rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000} :buffer-state tweak})
            engine (start-pull! rec (fn [_] (swap! sent-at conj (System/nanoTime)) []))]
        (try
          (Thread/sleep 400)
          (finally
            (test-engines/stop! engine)))
        (let [gaps (map #(/ (- %2 %1) 1e6) @sent-at (rest @sent-at))]
          (is (<= 4 (count @sent-at)) (pr-str gaps))
          (is (every? #(<= 45.0 % 75.0) gaps) "one keepalive each 50 ms at 60 fps, no more"))))))

(deftest pull-buffer-state-throws-reopen-test
  (let [rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}
                                  :buffer-state (fn [answer i]
                                                  (if (= 5 i) (throw (ex-info "test: gone" {:reopen? true})) answer))})
        engine (start-pull! rec (fill-provider (atom [])))]
    (try
      (is (wait/until #(= 2 (count (filter (comp #{:open} first) @(:calls rec)))) {:timeout-ms 3000}))
      (finally
        (test-engines/stop! engine)
        (output-errors/clear!)))
    (is (= {0 {:closes 1} 1 {:closes 1}} (rd/sessions rec)) "the dead session closed once, then a new one opened")))

(deftest pull-stop-sends-dark-tail-test
  (let [rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}})
        engine (start-pull! rec (fill-provider (atom [])))]
    (try
      (is (wait/until #(< 3 (count (sends rec))) {:timeout-ms 1000}))
      (finally
        (test-engines/stop! engine)))
    (is (= (repeat se/DARK_FRAMES [:send 0]) (take-last se/DARK_FRAMES (sends rec))))
    (is (= [:close] (peek @(:calls rec))))))

(deftest pull-keepalive-never-overfills-test
  (let [rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}
                                  :buffer-state (fn [answer _] (assoc answer :queued-points 4090))})
        engine (start-pull! rec (fill-provider (atom [])))]
    (try
      (is (wait/until #(<= 3 (count (sends rec))) {:timeout-ms 1000}))
      (finally
        (test-engines/stop! engine)))
    (is (every? #(zero? (second %)) (sends rec)) "6 points of room: a 20-point keepalive goes out dark and empty")))

(deftest pull-underrun-counts-each-drain-once-test
  (let [rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}
                                  :buffer-state (fn [answer i]
                                                  (if (<= 20 i 22)
                                                    (assoc answer :queued-points 0)
                                                    (update answer :queued-points max 1)))})
        engine (start-pull! rec (fill-provider (atom [])))]
    (try
      (is (wait/until #(pos? (:underruns (se/get-stats engine))) {:timeout-ms 2000}))
      (Thread/sleep 200)
      (finally
        (test-engines/stop! engine)))
    (is (= 1 (:underruns (se/get-stats engine))) "empty for 3 asks in a row is one underrun")))

(deftest pull-no-send-after-close-from-blocked-buffer-state-test
  (let [block? (atom false)
        release (promise)
        rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}
                                  :buffer-state (fn [answer _]
                                                  (when @block? @release)
                                                  (assoc answer :queued-points 0))})
        engine (start-pull! rec (fill-provider (atom [])))]
    (is (wait/until #(seq (sends rec)) {:timeout-ms 1000}))
    (reset! block? true)
    (Thread/sleep 50)
    (test-engines/stop! engine)
    (deliver release true)
    (Thread/sleep 200)
    (let [calls @(:calls rec)
          after-close (drop-while #(not= :close (if (vector? %) (first %) %)) calls)]
      (is (seq after-close))
      (is (not-any? #(and (vector? %) (= :send (first %))) after-close) (pr-str (take-last 5 calls))))))

(deftest pull-unknown-buffer-state-paces-like-push-test
  (doseq [[why tweak] [["no answer" (constantly nil)]
                       ["an answer that isn't finite" (fn [answer _] (assoc answer :queued-points ##NaN))]]]
    (testing why
      (let [sent-at (atom [])
            requests (atom [])
            provider (fill-provider requests)
            rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000} :buffer-state tweak})
            engine (start-pull! rec (fn [request] (swap! sent-at conj (System/nanoTime)) (provider request)))]
        (try
          (Thread/sleep 400)
          (finally
            (test-engines/stop! engine)))
        (let [gaps (map #(/ (- %2 %1) 1e6) @sent-at (rest @sent-at))]
          (is (<= 18 (count @sent-at) 26) (pr-str (count @sent-at)))
          (is (every? #(<= 12.0 % 30.0) gaps) (pr-str gaps))
          (is (every? #(nil? (:point-budget %)) @requests) "sized as the push loop: no budget")
          (is (every? #(= 20 (second %)) (drop-last se/DARK_FRAMES (sends rec))) "the frame as made, never filled"))))))

(defn- fixed-provider
  [n]
  (let [frame (frame/from-vectors (into [[0.0 0.0 0.0 0.0 0.0]] (map (fn [i] [(/ (mod i 40) 40.0) 0.0 1.0 1.0 1.0])) (range 1 n)))]
    (fn [_] frame)))

(deftest pull-frame-longer-than-room-waits-test
  (doseq [[queued expect] [[800 #(<= % 200)] [0 #(= % 300)]]]
    (let [rec (rd/recording-driver {:fifo {:capacity 1000 :scan-rate 30000}
                                    :buffer-state (fn [answer _] (assoc answer :queued-points queued))})
          engine (start-pull! rec (fixed-provider 300))]
      (try
        (Thread/sleep 300)
        (finally
          (test-engines/stop! engine)))
      (let [counts (map second (drop-last se/DARK_FRAMES (sends rec)))]
        (is (seq counts))
        (is (every? #(or (zero? %) (expect %)) counts) (pr-str [queued (frequencies counts)]))
        (when (zero? queued) (is (some pos? counts)))))))

(deftest pull-frame-longer-than-capacity-is-cut-test
  (let [rec (rd/recording-driver {:fifo {:capacity 1000 :scan-rate 30000}})
        engine (start-pull! rec (fixed-provider 1500))]
    (try
      (Thread/sleep 400)
      (finally
        (test-engines/stop! engine)))
    (let [counts (map second (sends rec))]
      (is (some pos? counts))
      (is (every? #(<= % 1000) counts) (pr-str (frequencies counts)))
      (is (= [] @(:overfills rec))))))

(deftest pull-skip-waits-for-the-queue-to-drain-test
  (let [rec (rd/recording-driver {:fifo {:capacity 1000 :scan-rate 30000}
                                  :buffer-state (fn [answer _] (assoc answer :queued-points 700))})
        calls (atom 0)
        frame ((fixed-provider 900) nil)
        engine (start-pull! rec (fn [_] (swap! calls inc) frame) 100)]
    (try
      (Thread/sleep 300)
      (finally
        (test-engines/stop! engine)))
    (is (<= @calls 40) (str @calls " provider calls; 600 points over at 30,000 pps is 20 ms each"))))
