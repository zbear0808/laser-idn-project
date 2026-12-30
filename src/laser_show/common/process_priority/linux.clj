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
(def ^:private ^:const ASK_AGAIN_NS 300000000000)
(def ^:private ^:const UNANSWERED_TRIES 3)

(def ^:private nobody
  {:threads {} :after nil :up? false :over? false
   :trips 0 :rest-until nil :stuck {}
   :asked [] :unanswered 0 :refused nil :held nil})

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

(defn- waited-since?
  [{:keys [waits]} stuck threads]
  (every? (fn [[thread n]]
            (or (not (threads thread)) (not= n (waits (:tid (threads thread))))))
          stuck))

(defn- refused?
  [{:keys [refused held threads]} now]
  (when-let [{:keys [full? at] refused-threads :threads} refused]
    (let [these (set (keys threads))]
      (if (= these refused-threads)
        (or (not= held these) (< (- now at) ASK_AGAIN_NS))
        (and full? (> (count these) (count refused-threads)))))))

(defn- may-ask?
  [linux {:keys [threads after rest-until stuck] :as state} now]
  (let [roles (into #{} (map :role) (vals threads))]
    (and after
         (realized? after)
         (:watchdog roles)
         (< 1 (count roles))
         (or (nil? rest-until) (<= rest-until now))
         (waited-since? linux stuck threads)
         (not (refused? state now)))))

(defn- ask-each
  [{:keys [alive?]} ask! lost]
  (reduce (fn [_ [thread {:keys [tid role]}]]
            (let [answer (ask! tid (priorities role))]
              (if (or (= :granted answer) (not (alive? thread)))
                :granted
                (reduced answer))))
          :granted
          lost))

(defn- ask-rtkit!
  [{:keys [!state guard! with-rtkit] :as linux} lost now]
  (let [asked (filterv #(< (- now %) RTKIT_ASKS_NS) (:asked @!state))]
    (cond
      (< RTKIT_THREADS (count (:threads @!state))) :full
      (< RTKIT_ASKS (+ (count asked) (count lost))) :later
      (not (guard! :rtkit)) :unguarded
      :else (do (swap! !state assoc :asked (into asked (repeat (count lost) now)))
                (with-rtkit #(ask-each linux % lost))))))

(defn- ask!
  [{:keys [direct! guard!] :as linux} lost now]
  (cond
    (not (guard! :kernel)) {:answer :unguarded}
    (= :granted (ask-each linux direct! (take 1 lost))) {:by :kernel :answer (ask-each linux direct! (rest lost))}
    :else {:by :rtkit :answer (try
                                (ask-rtkit! linux lost now)
                                (catch IllegalArgumentException _ :no-rtkit))}))

(def ^:private why-refused
  {:full "RealtimeKit has no room for them all"
   :refused "the system refused it"
   :no-answer "RealtimeKit didn't answer"
   :unguarded "the kernel's limit on real-time threads, which ends the app, can't be guarded here"
   :no-rtkit "there is no libsystemd to ask RealtimeKit through"})

(def ^:private who-granted
  {:kernel "the kernel allows it"
   :rtkit "RealtimeKit allowed it"})

(defn- raise-lost!
  [{:keys [!state warn-once! wake-watchdog!] :as linux} lost now]
  (let [{:keys [trips threads held unanswered]} (swap! !state assoc :up? true)
        these (set (keys threads))
        _ (wake-watchdog!)
        {:keys [by answer]} (ask! linux lost now)]
    (cond
      (not= trips (:trips @!state)) (lower-all! linux)
      (= :granted answer) (do (swap! !state assoc :held these :by by :refused nil :unanswered 0)
                              (when (not= held these)
                                (log/info "Linux priority:" (dec (count these)) "threads and their watchdog are real-time;"
                                          (who-granted by))))
      (= :later answer) (lower-all! linux)
      (and (= :no-answer answer) (< (inc unanswered) UNANSWERED_TRIES)) (do (lower-all! linux)
                                                                            (swap! !state update :unanswered inc))
      :else (do (lower-all! linux)
                (swap! !state assoc :unanswered 0 :refused {:threads these :full? (= :full answer) :at now})
                (warn-once! nil (str "the show clock and the lasers' threads stay ordinary: " (why-refused answer)
                                     "; other programs can hold them up"))))))

(defn- pass!
  [{:keys [!state real-time? alive? guard!] :as linux} now]
  (let [{:keys [threads up? by] :as state} (swap! !state update :threads without-the-dead alive?)
        lost (->> threads
                  (remove (comp real-time? :tid val))
                  (sort-by (comp - priorities :role val)))]
    (cond
      (and up? (not-any? (comp #{:watchdog} :role) (vals threads))) (lower-all! linux)
      (and (seq lost) (may-ask? linux state now)) (raise-lost! linux lost now)
      (and up? (not (guard! by))) (lower-all! linux))))

(defn- rested
  [{:keys [trips] :as state} now]
  (assoc state
         :up? false
         :trips (inc trips)
         :rest-until (+ now (* REST_NS (bit-shift-left 1 (min trips MOST_REST_DOUBLINGS))))))

(defn- all-ordinary!
  [{:keys [!state waits] :as linux} who now]
  (let [{:keys [trips rest-until threads]} (swap! !state rested now)]
    (lower-all! linux)
    (swap! !state assoc :stuck (update-vals threads (comp waits :tid)))
    (log/warn "Linux priority:" who "ran on without a wait, so every real-time thread is ordinary for"
              (quot (- rest-until now) 1000000000) "s; times so far:" trips)))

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

(defn- watch!
  [{:keys [!state guard-acted lower!] :as linux} {:keys [acted marks]} now]
  (let [acted-now (guard-acted)
        {:keys [up? threads]} @!state
        marks (when up?
                (into {} (for [[thread {:keys [tid role]}] threads
                               :when (not= :watchdog role)]
                           [thread (watch-one linux (get marks thread) thread tid)])))
        stuck (some (fn [[thread mark]] (when (= :stuck mark) (threads thread))) marks)]
    (if (and up? (or stuck (not= acted acted-now)))
      (do (some-> stuck :tid lower!)
          (all-ordinary! linux (:name stuck "a thread") now)
          {:acted acted-now})
      {:acted acted-now :marks marks})))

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
