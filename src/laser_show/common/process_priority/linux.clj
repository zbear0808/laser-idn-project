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
(def ^:private ^:const LOAD_OVER_NS 1000000000)
(def ^:private ^:const MOST_LOAD 1/2)
(def ^:private ^:const UNTOLD_NS 60000000000)

(def ^:private ask-again-ns
  {:no-answer [0 21000000000 300000000000]
   :too-many [Long/MAX_VALUE]
   :other [21000000000 300000000000]})

(def ^:private nobody
  {:threads {} :after nil :up? false :over? false
   :trips 0 :strikes 0 :calm-since nil :rest-until nil :ran-on {}
   :asked [] :refused nil :held nil :untold-since nil})

(defn- lower-all!
  [{:keys [!state lower!]}]
  (swap! !state assoc :up? false)
  (run! (comp lower! :tid) (vals (:threads @!state))))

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
         (not (refused? state now)))))

(defn- ask-one
  [{:keys [!state alive? cpu-ns]} ask! [thread {:keys [tid role]}]]
  (swap! !state update-in [:threads thread] assoc :raised-cpu (cpu-ns thread))
  (let [answer (ask! tid (priorities role))]
    (if (or (= :granted answer) (alive? thread)) answer :gone)))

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
      :gone {:answer :later}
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

(defn- raise-lost!
  [{:keys [!state warn-once! wake-watchdog! guard-acted] :as linux} {:keys [trips]} lost now]
  (let [{:keys [threads held]} (swap! !state #(cond-> % (= trips (:trips %)) (assoc :up? true)))
        these (set (keys threads))
        acted (guard-acted)
        _ (wake-watchdog!)
        {:keys [by answer]} (ask! linux lost now)]
    (cond
      (not= [trips acted] [(:trips @!state) (guard-acted)]) (lower-all! linux)
      (= :granted answer) (do (swap! !state assoc :held these :by by :refused nil)
                              (when (not= held these)
                                (log/info "Linux priority:" (dec (count these)) "threads and their watchdog are real-time;"
                                          (who-granted by))))
      (= :later answer) (lower-all! linux)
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
    (swap! !state forgive now)
    (cond
      (and up? (not-any? (comp #{:watchdog} :role) (vals threads))) (lower-all! linux)
      (and (seq lost) (may-ask? linux state now)) (raise-lost! linux state lost now)
      (and up? (not (guard! by))) (lower-all! linux))))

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

(defn- watched
  [mark cpu waits-now]
  (let [ran (- cpu (:cpu mark cpu))]
    (cond
      (nil? mark) {:cpu cpu :waits (waits-now)}
      (< ran LOOK_NS) mark
      (not= (:waits mark) (waits-now)) {:cpu cpu :waits (waits-now)}
      (< ran STUCK_NS) mark
      :else :stuck)))

(defn- watch-one
  [{:keys [cpu-ns waits real-time?]} mark thread tid]
  (let [mark (watched mark (cpu-ns thread) #(waits tid))]
    (when (or (not= :stuck mark) (real-time? tid))
      mark)))

(defn- handler-lowered
  [{:keys [real-time?]} threads]
  (vec (for [[thread {:keys [tid role]}] threads
             :when (and (not= :watchdog role) (not (real-time? tid)))]
         thread)))

(defn- ran-since-raised?
  [{:keys [cpu-ns]} threads thread]
  (<= HANDLER_ACTS_NS (- (cpu-ns thread) (:raised-cpu (threads thread) 0))))

(defn- after-the-handler!
  [linux threads now]
  (let [lowered (handler-lowered linux threads)]
    (if (and (seq lowered) (not-any? #(ran-since-raised? linux threads %) lowered))
      (all-ordinary-for-now! linux)
      (all-ordinary! linux lowered (str (:name (threads (first lowered)) "a thread") " ran on without a wait,") now))))

(defn- load-now
  [{:keys [cpu-ns cores]} {:keys [at cpus]} threads now]
  (let [cpus-now (into {} (map (juxt identity cpu-ns)) (keys threads))
        used (reduce + (for [[thread cpu] cpus-now
                             :let [before (get cpus thread)]
                             :when before]
                         (max 0 (- cpu before))))]
    {:at now :cpus cpus-now :too-much? (boolean (and at (< (* MOST_LOAD (cores) (- now at)) used)))}))

(defn- watch!
  [{:keys [!state guard-acted lower!] :as linux} {:keys [acted marks load]} now]
  (let [acted-now (guard-acted)
        {:keys [up? threads]} @!state
        marks (when up?
                (into {} (for [[thread {:keys [tid role]}] threads
                               :when (not= :watchdog role)]
                           [thread (watch-one linux (get marks thread) thread tid)])))
        stuck (some (fn [[thread mark]] (when (= :stuck mark) thread)) marks)
        {:keys [tid name]} (threads stuck)
        load (when up?
               (if (and load (< (- now (:at load)) LOAD_OVER_NS)) load (load-now linux load threads now)))]
    (cond
      (not up?) {:acted acted-now}
      stuck (do (lower! tid)
                (all-ordinary! linux [stuck] (str name " ran on without a wait,") now)
                {:acted acted-now})
      (not= acted acted-now) (do (after-the-handler! linux threads now)
                                 {:acted acted-now})
      (:too-much? load) (do (all-ordinary! linux [] "together they used over half of the computer's CPU time," now)
                            {:acted acted-now})
      :else {:acted acted-now :marks marks :load load})))

(defn- looked-after?
  [{:keys [!state current?]}]
  (and (current?) (not (:over? @!state))))

(defn- run-watchdog!
  [{:keys [!state guard-acted this-thread lower!] :as linux}]
  (try
    (lower! (this-thread))
    (loop [seen {:acted (guard-acted)}]
      (LockSupport/parkNanos (if (:up? @!state) WATCH_NS PASS_NS))
      (when (looked-after? linux)
        (recur (watch! linux seen (System/nanoTime)))))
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
      (swap! !state assoc-in [:threads thread] {:tid (this-thread) :role role :name (.getName thread)}))
    (LockSupport/unpark @manager)
    (catch Throwable t
      (warn-once! t "a thread couldn't ask to be real-time; other programs can hold up the lasers"))))

(defn system
  "What process-priority runs on Linux, given its :warn-once! and :current?."
  [context]
  (let [manager (promise)
        watchdog (promise)
        linux (merge (linux-api/api) context {:!state (atom nobody)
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
     :real-time-after! (fn [ended]
                         (swap! (:!state linux) assoc :after ended)
                         nil)}))
