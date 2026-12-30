(ns laser-show.common.process-priority.linux
  "Linux: the threads that tick or send in the real-time class, all of them or none. They only sign up.
   A thread of ours asks for them, the kernel first, then RealtimeKit, and again when something takes the
   class away; a second one, above them all, puts them all back to ordinary when one runs on without a wait."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.process-priority.linux-api :as linux-api]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker])
  (:import [java.util.concurrent.locks LockSupport]))

(def ^:private priorities
  {:watchdog 14 :clock 12 :sender 10})

(def ^:private ^:const RTKIT_THREADS 25)
(def ^:private ^:const RTKIT_ASKS 25)
(def ^:private ^:const RTKIT_ASKS_NS 21000000000)

(def ^:private ^:const PASS_NS 1000000000)
(def ^:private ^:const GATHER_NS 100000000)
(def ^:private ^:const WATCH_NS 20000000)
(def ^:private ^:const LOOK_NS 5000000)
(def ^:private ^:const STUCK_NS 50000000)
(def ^:private ^:const REST_NS 10000000000)
(def ^:private ^:const MOST_REST_DOUBLINGS 6)
(def ^:private ^:const CALM_NS 300000000000)
(def ^:private ^:const HANDLER_ACTS_NS 45000000)
(def ^:private ^:const HANDLER_AT_NS 50000000)
(def ^:private ^:const PAST_THE_HANDLER_NS 10000000)
(def ^:private ^:const MOST_HANDLER_RUNS 3)
(def ^:private ^:const MOST_OWED_NS 120000000)
(def ^:private ^:const NEAR_THE_KILL_NS 150000000)
(def ^:private ^:const LATE_WAIT_NS 100000)
(def ^:private ^:const LOAD_OVER_NS 1000000000)
(def ^:private ^:const MOST_LOAD 1/2)
(def ^:private ^:const UNTOLD_NS 60000000000)

(def ^:private ask-again-ns
  {:no-answer [0 21000000000 300000000000]
   :too-many [Long/MAX_VALUE]
   :other [21000000000 300000000000]})

(def ^:private nobody
  {:threads {} :after nil :up? false :over? false
   :acted 0 :trips 0 :strikes 0 :calm-since nil :rest-until nil :ran-on {}
   :asked [] :refused nil :held nil :untold-since nil})

(defn- newcomer
  [tid role thread-name]
  {:tid tid :role role :name thread-name :owed 0 :runs 0})

(defn- owes
  [{:keys [owed from]} cpu]
  (+ owed (if from (max 0 (- cpu from)) 0)))

(defn- settled
  [entry cpu]
  (assoc entry :owed (owes entry cpu) :from nil :mark nil))

(defn- raised
  [entry cpu]
  (assoc (settled entry cpu) :from cpu :raised-cpu cpu))

(defn- lowered-by-the-handler
  [{:keys [owed] :as entry} runs]
  (-> entry
      (assoc :owed (+ PAST_THE_HANDLER_NS (max HANDLER_AT_NS owed)) :from nil :mark nil)
      (update :runs + runs)))

(defn- spent?
  [{:keys [owed runs role]}]
  (and (not= :watchdog role)
       (or (<= MOST_HANDLER_RUNS runs) (< MOST_OWED_NS owed))))

(defn- update-threads
  [state entries f]
  (reduce-kv (fn [state thread x]
               (cond-> state
                 (get-in state [:threads thread]) (update-in [:threads thread] f x)))
             state
             entries))

(defn- lower-all!
  [{:keys [!state lower! cpu-ns]}]
  (swap! !state assoc :up? false)
  (run! (comp lower! :tid) (vals (:threads @!state)))
  (let [cpus (into {} (for [[thread {:keys [from]}] (:threads @!state) :when from] [thread (cpu-ns thread)]))]
    (swap! !state update-threads cpus settled)))

(defn- give-up!
  [{:keys [!state warn-once!] :as linux} t]
  (swap! !state #(-> % (assoc :over? true) (update :trips inc)))
  (try
    (lower-all! linux)
    (catch Throwable _))
  (warn-once! t "the real-time threads can't be looked after, so there are none; other programs can hold up the lasers"))

(defn- without-the-dead
  [threads alive?]
  (into {} (filter (comp alive? key)) threads))

(defn- wait-seen?
  [{:keys [waits cpu-ns]} ran-on threads]
  (every? (fn [[thread then]]
            (or (not (threads thread))
                (not= (:waits then) (waits (:tid (threads thread))))
                (= (:cpu then) (cpu-ns thread))))
          ran-on))

(defn- refused?
  [{:keys [refused threads]} now]
  (when-let [{:keys [until size]} refused]
    (and (< now until) (<= size (count threads)))))

(defn- refuse
  [{:keys [refused threads] :as state} answer now]
  (let [times (:times refused 0)
        waits (ask-again-ns answer (:other ask-again-ns))
        wait (nth waits (min times (dec (count waits))))]
    (assoc state :held nil :refused {:times (inc times)
                                     :until (if (= Long/MAX_VALUE wait) wait (+ now wait))
                                     :size (count threads)})))

(defn- may-ask?
  [linux {:keys [threads after rest-until ran-on] :as state} now]
  (let [roles (into #{} (map :role) (vals threads))]
    (and after
         (realized? after)
         (:watchdog roles)
         (< 1 (count roles))
         (or (nil? rest-until) (<= rest-until now))
         (wait-seen? linux ran-on threads)
         (not-any? spent? (vals threads))
         (not (refused? state now)))))

(defn- ask-one
  [{:keys [!state alive? cpu-ns]} ask! [thread {:keys [tid role]}]]
  (let [cpus {thread (cpu-ns thread)}]
    (swap! !state update-threads cpus raised)
    (let [answer (ask! tid (priorities role))]
      (swap! !state update-threads cpus (fn [{:keys [from] :as entry} cpu] (if from entry (assoc entry :from cpu))))
      (if (or (= :granted answer) (alive? thread)) answer :gone))))

(defn- ask-each
  [linux ask! lost]
  (or (first (remove #{:granted :gone} (map #(ask-one linux ask! %) lost)))
      :granted))

(defn- ask-rtkit!
  [{:keys [!state guard! with-rtkit] :as linux} lost now]
  (let [asked (filterv #(< (- now %) RTKIT_ASKS_NS) (:asked @!state))]
    (cond
      (< RTKIT_THREADS (count (:threads @!state))) :too-many
      (< RTKIT_ASKS (+ (count asked) (count lost))) :later
      (not (guard! :rtkit)) :unguarded
      :else (do (swap! !state assoc :asked (into asked (repeat (count lost) now)))
                (with-rtkit #(ask-each linux % lost))))))

(defn- ask-first!
  [{:keys [direct! guard!] :as linux} lost]
  (if-not (guard! :kernel)
    [:unguarded nil]
    (loop [[thread & others] lost]
      (let [answer (if thread (ask-one linux direct! thread) :gone)]
        (if (and (= :gone answer) others)
          (recur others)
          [answer others])))))

(defn- ask!
  [{:keys [direct!] :as linux} lost now]
  (let [[answer others] (ask-first! linux lost)]
    (case answer
      :unguarded {:answer :unguarded}
      :granted {:by :kernel :answer (ask-each linux direct! others)}
      :gone {:answer :gone}
      :refused {:by :rtkit :answer (try
                                     (ask-rtkit! linux lost now)
                                     (catch IllegalArgumentException _ :no-rtkit))})))

(def ^:private why-refused
  {:too-many "RealtimeKit has room for 25 threads at most"
   :denied "RealtimeKit said no: it has no room for them all, was asked too often just now, or doesn't serve this login"
   :unreachable "the kernel doesn't allow it and there is no RealtimeKit"
   :refused "the kernel allowed only some of them"
   :no-answer "RealtimeKit didn't answer"
   :unguarded "the kernel's limit on real-time threads, which ends the app, can't be guarded here"
   :no-rtkit "the kernel doesn't allow it and there is no libsystemd to ask RealtimeKit through"})

(def ^:private who-granted
  {:kernel "the kernel allows it"
   :rtkit "RealtimeKit allowed it"})

(defn- struck
  [{:keys [strikes] :as state} now]
  (let [rest-until (+ now (* REST_NS (bit-shift-left 1 (min strikes MOST_REST_DOUBLINGS))))]
    (-> state
        (assoc :up? false :strikes (inc strikes) :rest-until rest-until :calm-since rest-until)
        (update :trips inc))))

(defn- all-ordinary!
  [{:keys [!state waits cpu-ns] :as linux} ran-on why now]
  (let [{:keys [strikes rest-until threads]} (swap! !state struck now)]
    (lower-all! linux)
    (swap! !state assoc :ran-on (into {} (for [thread ran-on
                                               :let [{:keys [tid]} (threads thread)]]
                                           [thread {:waits (waits tid) :cpu (cpu-ns thread)}])))
    (log/warn "Linux priority:" why "so every real-time thread is ordinary for"
              (quot (- rest-until now) 1000000000) "s; times lately:" strikes)))

(defn- all-ordinary-for-now!
  [{:keys [!state] :as linux}]
  (swap! !state update :trips inc)
  (lower-all! linux))

(defn- handler-runs!
  [{:keys [!state guard-acted]}]
  (let [acted (guard-acted)
        [before _] (swap-vals! !state assoc :acted acted)]
    (- acted (:acted before))))

(defn- lowered-threads
  [{:keys [!state real-time?]}]
  (let [threads (into {} (remove (comp #{:watchdog} :role val)) (:threads @!state))
        lowered (into {} (filter (fn [[_ {:keys [from tid]}]] (and from (not (real-time? tid))))) threads)]
    (if (seq lowered) lowered threads)))

(defn- after-the-handler!
  [{:keys [!state cpu-ns] :as linux} runs now]
  (let [lowered (lowered-threads linux)
        ran-on? (some (fn [[thread {:keys [raised-cpu]}]] (<= HANDLER_ACTS_NS (- (cpu-ns thread) (or raised-cpu 0)))) lowered)
        {:keys [up?]} (swap! !state update-threads (update-vals lowered (constantly runs)) lowered-by-the-handler)]
    (cond
      (not up?) nil
      ran-on? (all-ordinary! linux (keys lowered) (str (:name (val (first lowered))) " ran on without a wait,") now)
      :else (all-ordinary-for-now! linux))))

(defn- raise-lost!
  [{:keys [!state warn-once! wake-watchdog!] :as linux} {:keys [trips up?]} lost now]
  (let [{:keys [threads held]} (swap! !state assoc :up? true)
        these (set (keys threads))
        _ (wake-watchdog!)
        {:keys [by answer]} (ask! linux lost now)
        runs (handler-runs! linux)]
    (cond
      (pos? runs) (do (after-the-handler! linux runs now)
                      (lower-all! linux))
      (not= trips (:trips @!state)) (lower-all! linux)
      (and up? (= :gone answer)) nil
      (= :granted answer) (do (swap! !state assoc :held these :by by :refused nil :ran-on {})
                              (when (not= held these)
                                (log/info "Linux priority:" (dec (count these)) "threads and their watchdog are real-time;"
                                          (who-granted by))))
      (#{:later :gone} answer) (lower-all! linux)
      :else (let [{{:keys [until]} :refused} (do (lower-all! linux)
                                                 (swap! !state refuse answer now))]
              (when (< now until)
                (warn-once! nil (str "the show clock and the lasers' threads stay ordinary: " (why-refused answer)
                                     "; other programs can hold them up")))))))

(defn- say-when-untold!
  [{:keys [!state warn-once!]} now]
  (let [{:keys [after untold-since]} @!state]
    (cond
      after nil
      (nil? untold-since) (swap! !state assoc :untold-since now)
      (< UNTOLD_NS (- now untold-since))
      (warn-once! nil "nothing said that the warm-up has ended, so no thread is real-time; other programs can hold up the lasers"))))

(defn- say-when-spent!
  [{:keys [!state warn-once!]}]
  (when-let [{:keys [name]} (first (filter spent? (vals (:threads @!state))))]
    (warn-once! nil (str name " runs on without a wait whenever it is real-time, so no thread is until it has ended; "
                         "other programs can hold up the lasers"))))

(defn- forgive
  [{:keys [up? strikes calm-since] :as state} now]
  (if (and up? (pos? strikes) (<= CALM_NS (- now calm-since)))
    (assoc state :strikes (dec strikes) :calm-since now)
    state))

(defn- pass!
  [{:keys [!state real-time? alive? guard!] :as linux} now]
  (let [{:keys [threads up? by] :as state} (swap! !state update :threads without-the-dead alive?)
        lost (->> threads
                  (remove (comp real-time? :tid val))
                  (sort-by (comp - priorities :role val)))]
    (say-when-untold! linux now)
    (say-when-spent! linux)
    (swap! !state forgive now)
    (cond
      (and up? (not-any? (comp #{:watchdog} :role) (vals threads))) (lower-all! linux)
      (and (seq lost) (may-ask? linux state now)) (raise-lost! linux state lost now)
      (and up? (or (seq lost) (not (guard! by)))) (lower-all! linux))))

(defn- proven
  [{{:keys [wait-from] marked :cpu} :mark :as entry} cpu]
  (if (and wait-from (< marked cpu))
    (-> entry
        (assoc :owed 0 :from wait-from :runs 0)
        (update :mark dissoc :wait-from))
    entry))

(defn- looked-at
  [entry cpu waits-now now]
  (let [{:keys [mark] :as entry} (proven entry cpu)
        ran (- cpu (:cpu mark cpu))]
    (cond
      (nil? mark) (assoc entry :mark {:cpu cpu :waits (waits-now) :at now})
      (and (< ran LOOK_NS) (or (zero? ran) (< (- now (:at mark)) PASS_NS))) entry
      (not= (:waits mark) (waits-now)) (assoc entry :mark {:cpu cpu :waits (waits-now) :at now :wait-from (:cpu mark)})
      :else entry)))

(defn- stuck?
  [{:keys [mark] :as entry} cpu]
  (or (<= STUCK_NS (- cpu (:cpu mark cpu)))
      (<= NEAR_THE_KILL_NS (owes entry cpu))))

(defn- look!
  [{:keys [!state cpu-ns waits real-time?]} now]
  (let [looks (for [[thread {:keys [tid role from] :as entry}] (:threads @!state)
                    :when (and from (not= :watchdog role))
                    :let [real-time? (real-time? tid)
                          cpu (cpu-ns thread)
                          looked (if real-time? (looked-at entry cpu #(waits tid) now) (settled entry cpu))]]
                {:thread thread :entry entry :looked looked :stuck? (and real-time? (stuck? looked cpu))})
        changed (into {} (comp (remove #(identical? (:entry %) (:looked %))) (map (juxt :thread identity))) looks)]
    (when (seq changed)
      (swap! !state update-threads changed (fn [current {:keys [entry looked]}] (if (identical? entry current) looked current))))
    (some #(when (:stuck? %) (:thread %)) looks)))

(defn- load-now
  [{:keys [cpu-ns cores]} {:keys [at cpus]} threads now]
  (let [cpus-now (into {} (map (juxt identity cpu-ns)) (keys threads))
        used (reduce + (for [[thread cpu] cpus-now
                             :let [before (get cpus thread)]
                             :when before]
                         (max 0 (- cpu before))))]
    {:at now :cpus cpus-now :too-much? (boolean (and at (< (* MOST_LOAD (cores) (- now at)) used)))}))

(defn- watch!
  [{:keys [!state lower!] :as linux} load now]
  (let [runs (handler-runs! linux)
        {:keys [up? threads]} @!state]
    (cond
      (pos? runs) (do (after-the-handler! linux runs now)
                      nil)
      up? (let [stuck (look! linux now)
                {:keys [tid name]} (threads stuck)
                load (if (and load (< (- now (:at load)) LOAD_OVER_NS)) load (load-now linux load threads now))]
            (cond
              stuck (do (lower! tid)
                        (all-ordinary! linux [stuck] (str name " ran on without a wait,") now)
                        nil)
              (:too-much? load) (do (all-ordinary! linux [] "together they used over half of the computer's CPU time," now)
                                    nil)
              :else load)))))

(defn- looked-after?
  [{:keys [!state current?]}]
  (and (current?) (not (:over? @!state))))

(defn- run-watchdog!
  [{:keys [!state this-thread lower!] :as linux}]
  (try
    (lower! (this-thread))
    (loop [load nil]
      (LockSupport/parkNanos (if (:up? @!state) WATCH_NS PASS_NS))
      (when (looked-after? linux)
        (recur (watch! linux load (System/nanoTime)))))
    (catch Throwable t
      (give-up! linux t))))

(defn- run-manager!
  [linux]
  (try
    (loop []
      (LockSupport/parkNanos PASS_NS)
      (timing/park-until (+ (System/nanoTime) GATHER_NS) (constantly true))
      (when (looked-after? linux)
        (pass! linux (System/nanoTime))
        (recur)))
    (lower-all! linux)
    (catch Throwable t
      (give-up! linux t))))

(defn- sign-up!
  [{:keys [!state this-thread warn-once! manager]} role]
  (try
    (let [thread (Thread/currentThread)]
      (swap! !state assoc-in [:threads thread] (newcomer (this-thread) role (.getName thread))))
    (LockSupport/unpark @manager)
    (catch Throwable t
      (warn-once! t "a thread couldn't ask to be real-time; other programs can hold up the lasers"))))

(defn- wait-if-late!
  [{:keys [!state]} deadline]
  (let [soonest (+ (System/nanoTime) LATE_WAIT_NS)]
    (when (and (:up? @!state) (< deadline soonest))
      (timing/park-until soonest (constantly true)))))

(defn system
  "What process-priority runs on Linux, given its :warn-once! and :current?."
  [context]
  (let [manager (promise)
        watchdog (promise)
        {:keys [guard-acted] :as api} (linux-api/api)
        linux (merge api context {:!state (atom (assoc nobody :acted (guard-acted)))
                                  :manager manager
                                  :wake-watchdog! #(LockSupport/unpark @watchdog)})]
    (deliver manager (worker/daemon-thread "process-priority" #(run-manager! linux)))
    (deliver watchdog (worker/daemon-thread "priority-watchdog" (fn []
                                                                  (sign-up! linux :watchdog)
                                                                  (run-watchdog! linux))))
    {:raise! (fn []
               (run! (fn [^Thread thread] (.start thread)) [@watchdog @manager])
               nil)
     :real-time! #(sign-up! linux %)
     :wait-if-late! #(wait-if-late! linux %)
     :real-time-after! (fn [ended]
                         (swap! (:!state linux) assoc :after ended)
                         nil)}))
