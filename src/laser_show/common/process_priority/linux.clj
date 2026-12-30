(ns laser-show.common.process-priority.linux
  "Linux: the threads that tick or send in the real-time class, all of them or none. They only sign up.
   A thread of ours asks for them, the kernel first, then RealtimeKit, and again when something takes the
   class away. A second one, above them all, asks the kernel which are real-time, whoever raised them, and puts
   all back to ordinary when one runs on without a wait: for a minute, and the third time for good."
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
(def ^:private ^:const RAN_ON_NS 70000000)
(def ^:private ^:const REST_NS 60000000000)
(def ^:private ^:const MOST_STRIKES 3)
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
   :strikes 0 :rest-until nil
   :asked [] :refused nil :held nil :untold-since nil})

(defn- newcomer
  [tid role thread-name]
  {:tid tid :role role :name thread-name})

(defn- lower-all!
  [{:keys [!state lower!]}]
  (swap! !state assoc :up? false)
  (run! (comp lower! :tid) (vals (:threads @!state))))

(defn- give-up!
  [{:keys [!state warn-once!] :as linux} t]
  (swap! !state assoc :over? true)
  (try
    (lower-all! linux)
    (catch Throwable _))
  (warn-once! t "the real-time threads can't be looked after, so there are none; other programs can hold up the lasers"))

(defn- without-the-dead
  [threads alive?]
  (into {} (filter (comp alive? key)) threads))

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
  [{:keys [threads after strikes rest-until] :as state} now]
  (let [roles (into #{} (map :role) (vals threads))]
    (and after
         (realized? after)
         (:watchdog roles)
         (< 1 (count roles))
         (< strikes MOST_STRIKES)
         (or (nil? rest-until) (<= rest-until now))
         (not (refused? state now)))))

(defn- ask-one
  [{:keys [alive?]} ask! [thread {:keys [tid role]}]]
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

(defn- raise-lost!
  [{:keys [!state warn-once!] :as linux} {:keys [threads held]} was-up? lost now]
  (let [these (set (keys threads))
        {:keys [by answer]} (ask! linux lost now)]
    (cond
      (not (:up? @!state)) (lower-all! linux)
      (and was-up? (= :gone answer)) nil
      (= :granted answer) (do (swap! !state assoc :held these :by by :refused nil)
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

(defn- pass!
  [{:keys [!state real-time? alive? guard!] :as linux} now]
  (let [{:keys [threads up? by]} (swap! !state update :threads without-the-dead alive?)
        lost (->> threads
                  (remove (comp real-time? :tid val))
                  (sort-by (comp - priorities :role val)))
        asks? #(and (seq lost) (may-ask? % now))
        state (swap! !state #(cond-> % (asks? %) (assoc :up? true)))]
    (say-when-untold! linux now)
    (cond
      (and up? (not-any? (comp #{:watchdog} :role) (vals threads))) (lower-all! linux)
      (asks? state) (raise-lost! linux state up? lost now)
      (and up? (not (guard! by))) (lower-all! linux))))

(defn- strike!
  [{:keys [!state] :as linux} why for-good? now]
  (let [{:keys [strikes]} (swap! !state #(assoc %
                                                :up? false
                                                :rest-until (+ now REST_NS)
                                                :strikes (if for-good? MOST_STRIKES (inc (:strikes %)))))]
    (lower-all! linux)
    (log/warn "Linux priority:" why "so every real-time thread is ordinary"
              (if (< strikes MOST_STRIKES) "for a minute" "until the app starts again; other programs can hold up the lasers"))))

(defn- unseen
  [{:keys [guard-acted]} now]
  {:acted (guard-acted) :marks {} :since now :used 0})

(defn- marked
  [mark cpu waits-now]
  (if (or (nil? mark)
          (and (<= LOOK_NS (- cpu (:cpu mark))) (not= (:waits mark) (waits-now))))
    {:cpu cpu :waits (waits-now)}
    mark))

(defn- look
  [{:keys [!state real-time? cpu-ns waits]} marks]
  (into {} (for [[thread {:keys [tid role name]}] (:threads @!state)
                 :when (real-time? tid)
                 :let [cpu (cpu-ns thread)
                       {:keys [last-cpu] :as mark} (get marks thread)
                       mark (marked mark cpu #(waits tid))]]
             [thread (assoc mark
                            :tid tid
                            :name name
                            :last-cpu cpu
                            :used (- cpu (or last-cpu cpu))
                            :ran-on? (and (not= :watchdog role) (<= RAN_ON_NS (- cpu (:cpu mark)))))])))

(defn- watch!
  [{:keys [!state guard-acted limited? cores lower!] :as linux} {:keys [acted marks since used]} now]
  (let [seen (look linux marks)
        ran-on (some #(when (:ran-on? %) (:name %)) (vals seen))
        lowered (some (fn [[thread {:keys [name]}]] (when-not (seen thread) name)) marks)
        used (transduce (map :used) + used (vals seen))
        a-second? (<= LOAD_OVER_NS (- now since))]
    (cond
      (not= acted (guard-acted)) (do (strike! linux (str (or lowered "a thread") " ran on without a wait,") false now)
                                     (unseen linux now))
      ran-on (do (strike! linux (str ran-on " ran on without a wait,") (limited?) now)
                 (unseen linux now))
      (and a-second? (< (* MOST_LOAD (cores) (- now since)) used))
      (do (strike! linux "together they used over half of the computer's CPU time," false now)
          (unseen linux now))
      :else (do (when-not (:up? @!state)
                  (run! (comp lower! :tid) (vals seen)))
                {:acted acted :marks seen :since (if a-second? now since) :used (if a-second? 0 used)}))))

(defn- looked-after?
  [{:keys [!state current?]}]
  (and (current?) (not (:over? @!state))))

(defn- run-watchdog!
  [{:keys [this-thread lower!] :as linux}]
  (try
    (lower! (this-thread))
    (loop [seen (unseen linux (System/nanoTime))]
      (LockSupport/parkNanos WATCH_NS)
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
        linux (merge (linux-api/api) context {:!state (atom nobody) :manager manager})
        watchdog (worker/daemon-thread "priority-watchdog" (fn []
                                                             (sign-up! linux :watchdog)
                                                             (run-watchdog! linux)))]
    (deliver manager (worker/daemon-thread "process-priority" #(run-manager! linux)))
    {:raise! (fn []
               (run! (fn [^Thread thread] (.start thread)) [watchdog @manager])
               nil)
     :real-time! #(sign-up! linux %)
     :wait-if-late! #(wait-if-late! linux %)
     :real-time-after! (fn [ended]
                         (swap! (:!state linux) assoc :after ended)
                         nil)}))
