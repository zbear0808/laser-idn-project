(ns laser-show.output.recording-driver
  "A driver for tests that records every call made to it
   (plans/2026-11-19-output-drivers/02@639000ae D1), and checks each call
   against what the app owes a driver (docs/OUTPUT_DRIVERS.md §1.7). Not a
   -test namespace: tests require it."
  (:require [clojure.test :as test :refer [is]]
            [laser-show.output.api :as api]
            [laser-show.output.driver :as driver])
  (:import [java.util.concurrent CountDownLatch TimeUnit]))

(def clauses
  "The clauses of docs/OUTPUT_DRIVERS.md §1.7 a recording driver checks, the
   keys of :unchecked: :c-1 is a frame's shape and finite numbers, :c-2 the
   [] after a failed call (§1.4), :c-13 the dark tail before a stop's close."
  #{:c-1 :c-2 :c-3 :c-4 :c-7 :c-8 :c-12 :c-13})

(defn- answers
  [ready]
  (if (fn? ready)
    ready
    (let [left (atom (seq ready))]
      (fn []
        (let [[old _] (swap-vals! left next)]
          (if old (boolean (first old)) true))))))

(defn- fail!
  [fail? kind i]
  (when-let [failed (and fail? (fail? i))]
    (throw (ex-info (str "test: " kind " " i " failed") (if (map? failed) failed {})))))

(defn- conj-kept
  [v n x]
  (let [v (conj v x)
        c (count v)]
    (if (and n (> c (long n)))
      (into [] (subvec v (- c (long n))))
      v)))

(defn- session-of [session]
  (:session (meta session)))

(defn- of-session
  [session call]
  (with-meta call {:session (session-of session)}))

(defn- id-name [id]
  (if (keyword? id) (name id) (str id)))

(defn- expected-thread
  [call id]
  (case call
    :status "output-status"
    :close (str "output-close-" (id-name id))
    (str "output-streaming-" (id-name id))))

(defn- finite-number? [v]
  (and (number? v) (Double/isFinite (double v))))

(defn- point? [p]
  (and (vector? p) (= 5 (count p)) (every? finite-number? p)))

(defn- frame-problems
  [frame limit]
  (if-not (vector? frame)
    [[:c-1 (str "a frame that isn't a vector: " (pr-str frame))]]
    (let [n (count frame)
          points? (every? point? frame)]
      (cond-> []
        (not points?) (conj [:c-1 (str "a point that isn't 5 finite numbers: " (pr-str (first (remove point? frame))))])
        (= 1 n) (conj [:c-1 "a frame of one point"])
        (and points? (pos? n) (not (api/blanked? (first frame)))) (conj [:c-1 (str "a lit first point " (pr-str (first frame)))])
        (and limit (> n (long limit))) (conj [:c-12 (str n " points, over its :max-points-per-frame of " limit)])))))

(defn- thread-problems
  [call id thread]
  (when (not= (expected-thread call id) thread)
    [[:c-7 (str "on " thread ", not " (expected-thread call id))]]))

(defn- no-dark-tail?
  [{:keys [last-sends in reopened? send-threw?]}]
  (and (seq last-sends)
       (not reopened?)
       (empty? in)
       (not send-threw?)
       (boolean (some false? last-sends))))

(defn- call-problems
  [{:keys [id opened? closes in reopened? dark-next?] :as session} {:keys [call thread frame sender-alive?]}]
  (if-not opened?
    [[:c-3 "on a session its :open never returned"]]
    (concat
     (cond
       (and (= :close call) (pos? (long closes))) [[:c-4 "closed again"]]
       (pos? (long closes)) [[:c-3 "after its :close!"]])
     (when (and reopened? (not= :close call))
       [[:c-8 "after its {:reopen? true} error"]])
     (when (and (#{:send :ready? :buffer-state :session-info} call) (seq in))
       [[:c-3 (str "while its " (first in) " runs")]])
     (thread-problems call id thread)
     (when (and (= :send call) dark-next? (seq frame))
       [[:c-2 (str "sent " (count frame) " points after a call that threw, not []")]])
     (when (and (= :close call) (zero? (long closes)) (not sender-alive?) (no-dark-tail? session))
       [[:c-13 "closed after a lit frame with no dark tail"]]))))

(defn- entered
  [state {:keys [call session frame]}]
  (if (get-in state [:sessions session :opened?])
    (update-in state [:sessions session]
               #(cond-> %
                  (= :close call) (update :closes inc)
                  (#{:send :ready? :buffer-state :session-info} call) (update :in conj call)
                  (= :send call) (-> (assoc :dark-next? false)
                                     (update :last-sends conj-kept 3 (empty? frame)))))
    state))

(defn- left
  [state {:keys [call session outcome blank?]}]
  (if (and (#{:send :ready? :buffer-state :session-info} call) (get-in state [:sessions session :opened?]))
    (update-in state [:sessions session]
               #(cond-> (update % :in disj call)
                  (= :send call) (assoc :send-threw? (not= :ok outcome))
                  (= :reopen outcome) (assoc :reopened? true)
                  (and (= :error outcome) (not blank?)) (assoc :dark-next? true)))
    state))

(defn- opened
  [state {:keys [session outcome]}]
  (cond-> (update state :opening dissoc session)
    (= :ok outcome) (assoc-in [:sessions session]
                              {:id (get-in state [:opening session]) :opened? true :closes 0 :in #{}
                               :last-sends []})))

(defn- step
  [state {:keys [call at session thread frame limit id] :as event}]
  (let [[state' problems] (case [call at]
                            [:open :enter] [(assoc-in state [:opening session] id) (thread-problems :open id thread)]
                            [:open :exit] [(opened state event) nil]
                            (case at
                              :enter [(entered state event)
                                      (concat (call-problems (get-in state [:sessions session]) event)
                                              (when (= :send call) (frame-problems frame limit)))]
                              :exit [(left state event) nil]))]
    (update state' :found into
            (map (fn [[clause what]] {:clause clause :call call :session session :thread thread :what what}))
            problems)))

(defn- outcome [t]
  (if (:reopen? (ex-data t)) :reopen :error))

(defn- drained
  [{:keys [queued at-ns]} rate now-ns]
  (max 0 (- (long queued) (long (/ (* (double rate) (- (long now-ns) (long at-ns))) 1e9)))))

(defn fifo-queued
  "How many points rec's fake FIFO (:fifo) still had queued for session s at
   now-ns, or nil before its first :buffer-state or send."
  [rec s now-ns]
  (when-let [q (get @(:fifo-state rec) s)]
    (drained q (get-in rec [:fifo :scan-rate]) now-ns)))

(defn violations
  "What the app's calls to rec's driver broke of docs/OUTPUT_DRIVERS.md §1.7
   so far, in the order they came: [{:clause :call :session :thread :what} …],
   leaving out the clauses rec was made with in :unchecked."
  [rec]
  (let [unchecked (:unchecked rec)]
    (into [] (remove #(contains? unchecked (:clause %))) (:found @(:contract rec)))))

(defn sessions
  "The sessions rec's :open returned, {n {:closes k}}: how often the app
   closed each."
  [rec]
  (update-vals (:sessions @(:contract rec)) #(select-keys % [:closes])))

(defn recording-driver
  "{:driver d :calls :frames :threads :blocked}: d records each call, numbers sessions in
   metadata and checks the contract (violations). opts script failures and blocks (:block-send-ms
   ms ends, throwing, at its session's close; {:ms :ignores-close? true} doesn't), :unchecked {clause why}.
   :fifo {:capacity n :scan-rate r} gives it a :buffer-state over a fake queue drained at r
   (:sent-ctx keeps each send's ctx, :overfills each send past capacity); :buffer-state f, a
   (fn [answer i] answer') over its answers; :session-info, what its :session-info returns."
  ([] (recording-driver {}))
  ([{:keys [id ready fail-open? block-open-ms on-open fail-send? block-send-ms fail-ready?
            block-close-ms result status capabilities unchecked fifo session-info]
     tweak-buffer-state :buffer-state
     keep-n :keep
     :or {id :test/recording}}]
   {:pre [(or (nil? keep-n) (pos-int? keep-n))
          (every? clauses (keys unchecked))
          (every? #(and (string? %) (seq %)) (vals unchecked))]}
   (let [calls (atom [])
         frames (atom [])
         threads (atom [])
         contract (atom {:opening {} :sessions {} :found []})
         closes (atom {})
         senders (atom {})
         blocked (atom 0)
         opens (atom -1)
         sends (atom -1)
         readies (atom -1)
         asks (atom -1)
         fifo-state (atom {})
         sent-ctx (atom [])
         overfills (atom [])
         fifo-send! (fn [s frame]
                      (let [now (System/nanoTime)
                            q (+ (drained (get @fifo-state s {:queued 0 :at-ns now}) (:scan-rate fifo) now) (count frame))]
                        (swap! fifo-state assoc s {:queued q :at-ns now})
                        (when (> q (long (:capacity fifo)))
                          (swap! overfills conj q))))
         limit (driver/frame-limit {:capabilities capabilities} nil)
         ready-fn (when ready (answers ready))
         thread-name #(.getName (Thread/currentThread))
         record! (fn [call]
                   (swap! threads conj [(first call) (thread-name)])
                   (swap! calls conj call))
         check! (fn [event]
                  (swap! contract step (assoc event :thread (thread-name))))
         checked (fn [call f]
                   (try
                     (let [answer (f)]
                       (check! (assoc call :at :exit :outcome :ok))
                       answer)
                     (catch Throwable t
                       (check! (assoc call :at :exit :outcome (outcome t)))
                       (throw t))))
         blocking! (fn [f]
                     (swap! blocked inc)
                     (try
                       (f)
                       (finally
                         (swap! blocked dec))))
         sleep! (fn [ms] (blocking! #(Thread/sleep (long ms))))
         stuck! (fn [s block]
                  (let [{:keys [ms ignores-close?]} (if (map? block) block {:ms block})
                        ^CountDownLatch closed (when-not ignores-close? (get @closes s))]
                    (blocking! #(if closed
                                  (when (.await closed (long ms) TimeUnit/MILLISECONDS)
                                    (throw (ex-info "test: send ended by its session's :close!" {})))
                                  (Thread/sleep (long ms))))))]
     {:calls calls
      :fifo fifo
      :fifo-state fifo-state
      :sent-ctx sent-ctx
      :overfills overfills
      :frames frames
      :threads threads
      :blocked blocked
      :contract contract
      :unchecked (set (keys unchecked))
      :driver (cond-> {:id id
                       :name "Recording driver"
                       :transport :other
                       :fields []
                       :open (fn [config ctx]
                               (let [i (swap! opens inc)]
                                 (record! (with-meta [:open config ctx] {:session i}))
                                 (check! {:call :open :at :enter :session i :id (:id ctx)})
                                 (checked {:call :open :session i}
                                          (fn []
                                            (when-let [ms (and block-open-ms (block-open-ms i))]
                                              (sleep! ms))
                                            (when on-open
                                              (on-open i config ctx))
                                            (fail! fail-open? "open" i)
                                            (swap! closes assoc i (CountDownLatch. 1))
                                            (with-meta {:config config} {:session i})))))
                       :send-frame! (fn [session frame ctx]
                                      (let [i (swap! sends inc)
                                            s (session-of session)]
                                        (swap! frames conj-kept keep-n frame)
                                        (swap! sent-ctx conj-kept keep-n ctx)
                                        (when fifo (fifo-send! s frame))
                                        (swap! senders assoc s (Thread/currentThread))
                                        (record! (of-session session [:send (count frame)]))
                                        (check! {:call :send :at :enter :session s :frame frame :limit limit})
                                        (checked {:call :send :session s :blank? (empty? frame)}
                                                 (fn []
                                                   (when-let [ms (and block-send-ms (block-send-ms i))]
                                                     (stuck! s ms))
                                                   (fail! fail-send? "send" i)
                                                   (when result (result frame))))))
                       :on-error (fn [session _throwable]
                                   (record! (of-session session [:on-error]))
                                   (check! {:call :on-error :at :enter :session (session-of session)}))
                       :close! (fn [session]
                                 (let [s (session-of session)]
                                   (record! (of-session session [:close]))
                                   (check! {:call :close :at :enter :session s
                                            :sender-alive? (let [^Thread sender (get @senders s)]
                                                             (boolean (and sender (not= sender (Thread/currentThread)) (.isAlive sender))))})
                                   (some-> ^CountDownLatch (get @closes s) .countDown)
                                   (when block-close-ms
                                     (sleep! block-close-ms))))}
                capabilities (assoc :capabilities capabilities)
                fifo (assoc :buffer-state (fn [session now-ns]
                                            (let [s (session-of session)
                                                  i (swap! asks inc)]
                                              (check! {:call :buffer-state :at :enter :session s})
                                              (checked {:call :buffer-state :session s}
                                                       (fn []
                                                         (let [now (long now-ns)
                                                               q (drained (get @fifo-state s {:queued 0 :at-ns now})
                                                                          (:scan-rate fifo) now)
                                                               answer {:queued-points q :capacity-points (:capacity fifo)
                                                                       :scan-rate (:scan-rate fifo) :measured? false}]
                                                           (swap! fifo-state assoc s {:queued q :at-ns now})
                                                           (if tweak-buffer-state (tweak-buffer-state answer i) answer))))))
                       :session-info (fn [session]
                                       (let [s (session-of session)]
                                         (record! (of-session session [:session-info]))
                                         (check! {:call :session-info :at :enter :session s})
                                         (checked {:call :session-info :session s} (fn [] session-info)))))
                ready-fn (assoc :ready? (fn [session]
                                          (let [i (swap! readies inc)]
                                            (check! {:call :ready? :at :enter :session (session-of session)})
                                            (checked {:call :ready? :session (session-of session)}
                                                     (fn []
                                                       (let [answer (boolean (ready-fn))]
                                                         (record! (of-session session [:ready? answer]))
                                                         (fail! fail-ready? "ready?" i)
                                                         answer))))))
                status (assoc :status (fn [session]
                                        (record! (of-session session [:status]))
                                        (check! {:call :status :at :enter :session (session-of session)})
                                        (status session))))})))

(defn keeps-the-contract
  "A clojure.test :each fixture: each recording driver the test makes has no
   violations after it."
  [f]
  (let [made (atom [])
        make recording-driver
        tested (volatile! nil)
        report test/report]
    (binding [test/report (fn [m]
                            (when (= :begin-test-var (:type m))
                              (vreset! tested (:var m)))
                            (report m))]
      (with-redefs [recording-driver (fn [& args]
                                       (let [rec (apply make args)]
                                         (swap! made conj rec)
                                         rec))]
        (f)))
    (binding [test/*testing-vars* (cond-> test/*testing-vars* @tested (conj @tested))]
      (doseq [rec (distinct @made)]
        (is (= [] (violations rec))
            (str "the app broke the driver contract calling " (get-in rec [:driver :id])))))))
