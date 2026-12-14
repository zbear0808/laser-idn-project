(ns laser-show.output.recording-driver
  "A driver for tests that records every call made to it
   (plans/2026-11-19-output-drivers/02@639000ae D1), and checks each call
   against what the app owes a driver (docs/OUTPUT_DRIVERS.md §1.7). Not a
   -test namespace: tests require it."
  (:import [java.util.concurrent CountDownLatch TimeUnit]))

(def clauses
  "The clauses of docs/OUTPUT_DRIVERS.md §1.7 the driver checks each call
   against, the keys of :unchecked and the :clause of a violation.
   :c-1 is the frame's shape, :c-1-doubles that its values are doubles, :c-2
   the [] after a failed call (§1.4's error row)."
  #{:c-1 :c-1-doubles :c-2 :c-3 :c-4 :c-7 :c-8 :c-12})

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

(defn- frame-limit
  [capabilities]
  (let [n (:max-points-per-frame capabilities)]
    (when (and (number? n) (Double/isFinite (double n)) (pos? (double n)))
      (max 2.0 (Math/floor (double n))))))

(defn- finite-number? [v]
  (and (number? v) (Double/isFinite (double v))))

(defn- point? [p]
  (and (vector? p) (= 5 (count p)) (every? finite-number? p)))

(defn- dark? [[_ _ r g b]]
  (and (< (double r) 1e-6) (< (double g) 1e-6) (< (double b) 1e-6)))

(defn- frame-problems
  [frame limit]
  (if-not (vector? frame)
    [[:c-1 (str "a frame that isn't a vector: " (pr-str frame))]]
    (let [n (count frame)
          points? (every? point? frame)]
      (cond-> []
        (not points?) (conj [:c-1 (str "a point that isn't 5 finite numbers: " (pr-str (first (remove point? frame))))])
        (= 1 n) (conj [:c-1 "a frame of one point"])
        (and points? (pos? n) (not (dark? (first frame)))) (conj [:c-1 (str "a lit first point " (pr-str (first frame)))])
        (and points? (not-every? #(every? double? %) frame))
        (conj [:c-1-doubles (str "a point whose values aren't all doubles: "
                                 (pr-str (first (remove #(every? double? %) frame))))])
        (and limit (> n (double limit))) (conj [:c-12 (str n " points, over its :max-points-per-frame of " (long limit))])))))

(defn- call-problems
  [{:keys [id opened? closes in reopened? dark-next?]} {:keys [call thread frame]}]
  (if-not opened?
    [[:c-3 "on a session its :open never returned"]]
    (concat
     (cond
       (and (= :close call) (pos? (long closes))) [[:c-4 "closed again"]]
       (pos? (long closes)) [[:c-3 "after its :close!"]])
     (when (and reopened? (not= :close call))
       [[:c-8 "after its {:reopen? true} error"]])
     (when (and (#{:send :ready?} call) (seq in))
       [[:c-3 (str "while its " (first in) " runs")]])
     (when (not= (expected-thread call id) thread)
       [[:c-7 (str "on " thread ", not " (expected-thread call id))]])
     (when (and (= :send call) dark-next? (seq frame))
       [[:c-2 (str "sent " (count frame) " points after a call that threw, not []")]]))))

(defn- entered
  [state {:keys [call session] :as event}]
  (if (get-in state [:sessions session :opened?])
    (update-in state [:sessions session]
               #(cond-> %
                  (= :close call) (update :closes inc)
                  (#{:send :ready?} call) (update :in conj call)
                  (= :send call) (assoc :dark-next? false)))
    state))

(defn- left
  [state {:keys [call session outcome]}]
  (if (and (#{:send :ready?} call) (get-in state [:sessions session :opened?]))
    (update-in state [:sessions session]
               #(cond-> (update % :in disj call)
                  (= :reopen outcome) (assoc :reopened? true)
                  (= :error outcome) (assoc :dark-next? true)))
    state))

(defn- step
  [state {:keys [call at session thread frame limit id open outcome] :as event}]
  (let [problems (case [call at]
                   [:open :enter] (when (not= (expected-thread :open id) thread)
                                    [[:c-7 (str "on " thread ", not " (expected-thread :open id))]])
                   [:open :exit] nil
                   (case at
                     :enter (concat (call-problems (get-in state [:sessions session]) event)
                                    (when (= :send call) (frame-problems frame limit)))
                     :exit nil))
        state (case [call at]
                [:open :enter] (assoc-in state [:opening open] id)
                [:open :exit] (cond-> (update state :opening dissoc open)
                                (= :ok outcome) (assoc-in [:sessions open]
                                                          {:id (get-in state [:opening open]) :opened? true :closes 0 :in #{}}))
                (case at
                  :enter (entered state event)
                  :exit (left state event)))]
    (update state :found into
            (map (fn [[clause what]]
                   {:clause clause :call call :session (if (= :open call) open session) :thread thread :what what}))
            problems)))

(defn- outcome [t]
  (if (:reopen? (ex-data t)) :reopen :error))

(defn violations
  "What the app's calls to rec's driver broke of docs/OUTPUT_DRIVERS.md §1.7
   so far, in the order they came: [{:clause :call :session :thread :what} …],
   leaving out the clauses rec was made with in :unchecked."
  [rec]
  (let [unchecked (:unchecked rec)]
    (into [] (remove #(contains? unchecked (:clause %))) (:found @(:contract rec)))))

(defn recording-driver
  "{:driver d :calls :frames :threads :blocked}: d a valid driver recording
   each call (before it blocks or throws), with sessions numbered in metadata,
   and checking it against the contract (violations). opts script failures
   and blocks per call: :fail-open? :block-send-ms :ready :status :keep …
   A :block-send-ms send ends when its session's :close! is called, by
   throwing, as a send stuck on a socket does when the socket closes (C-4).
   :blocked counts the calls in a scripted block. :capabilities goes in the
   driver map, and its :max-points-per-frame is checked (C-12). :unchecked
   {clause reason} turns off clauses a test breaks on purpose."
  ([] (recording-driver {}))
  ([{:keys [id ready fail-open? block-open-ms on-open fail-send? block-send-ms fail-ready?
            block-close-ms result status capabilities unchecked]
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
         blocked (atom 0)
         opens (atom -1)
         sends (atom -1)
         readies (atom -1)
         limit (frame-limit capabilities)
         ready-fn (when ready (answers ready))
         thread-name #(.getName (Thread/currentThread))
         record! (fn [call]
                   (swap! threads conj [(first call) (thread-name)])
                   (swap! calls conj call))
         check! (fn [event]
                  (swap! contract step (assoc event :thread (thread-name))))
         checked (fn [call session f]
                   (let [s (session-of session)]
                     (try
                       (let [answer (f)]
                         (check! {:call call :at :exit :session s :outcome :ok})
                         answer)
                       (catch Throwable t
                         (check! {:call call :at :exit :session s :outcome (outcome t)})
                         (throw t)))))
         sleep! (fn [ms]
                  (swap! blocked inc)
                  (try
                    (Thread/sleep (long ms))
                    (finally
                      (swap! blocked dec))))
         stuck! (fn [s ms]
                  (swap! blocked inc)
                  (try
                    (if-let [^CountDownLatch closed (get @closes s)]
                      (when (.await closed (long ms) TimeUnit/MILLISECONDS)
                        (throw (ex-info "test: send ended by its session's :close!" {})))
                      (Thread/sleep (long ms)))
                    (finally
                      (swap! blocked dec))))]
     {:calls calls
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
                                 (check! {:call :open :at :enter :open i :id (:id ctx)})
                                 (try
                                   (when-let [ms (and block-open-ms (block-open-ms i))]
                                     (sleep! ms))
                                   (when on-open
                                     (on-open i config ctx))
                                   (fail! fail-open? "open" i)
                                   (swap! closes assoc i (CountDownLatch. 1))
                                   (let [session (with-meta {:config config} {:session i})]
                                     (check! {:call :open :at :exit :open i :outcome :ok})
                                     session)
                                   (catch Throwable t
                                     (check! {:call :open :at :exit :open i :outcome :error})
                                     (throw t)))))
                       :send-frame! (fn [session frame]
                                      (let [i (swap! sends inc)]
                                        (swap! frames conj-kept keep-n frame)
                                        (record! (of-session session [:send (count frame)]))
                                        (check! {:call :send :at :enter :session (session-of session)
                                                 :frame frame :limit limit})
                                        (checked :send session
                                                 (fn []
                                                   (when-let [ms (and block-send-ms (block-send-ms i))]
                                                     (stuck! (session-of session) ms))
                                                   (fail! fail-send? "send" i)
                                                   (when result (result frame))))))
                       :on-error (fn [session _throwable]
                                   (record! (of-session session [:on-error]))
                                   (check! {:call :on-error :at :enter :session (session-of session)}))
                       :close! (fn [session]
                                 (record! (of-session session [:close]))
                                 (check! {:call :close :at :enter :session (session-of session)})
                                 (some-> ^CountDownLatch (get @closes (session-of session)) .countDown)
                                 (when block-close-ms
                                   (sleep! block-close-ms)))}
                capabilities (assoc :capabilities capabilities)
                ready-fn (assoc :ready? (fn [session]
                                          (let [i (swap! readies inc)]
                                            (check! {:call :ready? :at :enter :session (session-of session)})
                                            (checked :ready? session
                                                     (fn []
                                                       (let [answer (boolean (ready-fn))]
                                                         (record! (of-session session [:ready? answer]))
                                                         (fail! fail-ready? "ready?" i)
                                                         answer))))))
                status (assoc :status (fn [session]
                                        (record! (of-session session [:status]))
                                        (check! {:call :status :at :enter :session (session-of session)})
                                        (status session))))})))
