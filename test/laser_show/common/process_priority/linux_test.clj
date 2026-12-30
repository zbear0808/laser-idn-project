(ns laser-show.common.process-priority.linux-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.tools.logging :as log]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.common.process-priority.linux :as linux]
            [laser-show.common.process-priority.linux-api :as linux-api]
            [laser-show.test-support.wait :as wait]))

(def ^:private pass! @#'linux/pass!)
(def ^:private watch! @#'linux/watch!)

(def ^:private second-ns 1000000000)
(def ^:private ms 1000000)

(defn- ended
  []
  (doto (promise) (deliver {:outcome :done})))

(defn- sign-up
  [!state threads]
  (swap! !state update :threads into
         (for [thread threads]
           [thread (@#'linux/newcomer thread ({:watchdog :watchdog :clock :clock} thread :sender) (name thread))])))

(defn- fake-linux
  [answers]
  (let [{:keys [kernel? rtkit-room rtkit guarded?]}
        (merge {:kernel? false :guarded? true :rtkit-room 25 :rtkit :denied} answers)
        !class (atom {})
        !asks (atom [])
        !warned (atom [])
        !waits (atom {})
        !cpu (atom {})
        !acted (atom 0)
        !dead (atom #{})
        !guarded (atom guarded?)
        grant! (fn [tid priority] (swap! !class assoc tid priority) :granted)]
    {:!state (atom (assoc @#'linux/nobody :after (ended)))
     :!class !class :!asks !asks :!warned !warned :!waits !waits :!cpu !cpu :!acted !acted :!dead !dead :!guarded !guarded
     :warn-once! (fn [_ message] (swap! !warned #(if (some #{message} %) % (conj % message))))
     :wake-watchdog! (constantly nil)
     :alive? #(not (@!dead %))
     :real-time? #(contains? @!class %)
     :direct! (fn [tid priority] (if kernel? (grant! tid priority) :refused))
     :with-rtkit (fn [f]
                   (when (instance? Throwable rtkit) (throw rtkit))
                   (f (fn [tid priority]
                        (swap! !asks conj tid)
                        (if (< (count @!class) rtkit-room) (grant! tid priority) rtkit))))
     :lower! #(swap! !class dissoc %)
     :guard! (fn [_] @!guarded)
     :guard-acted #(deref !acted)
     :waits #(get @!waits % 0)
     :cores (constantly 2)
     :cpu-ns #(get @!cpu % 0)}))

(defn- lasers
  [n]
  (map #(keyword (str "laser-" %)) (range n)))

(defn- show
  [n]
  (into [:watchdog :clock] (lasers n)))

(defn- raised
  [{:keys [!class]}]
  (count @!class))

(deftest all-the-threads-are-real-time-or-none-test
  (doseq [[what answers n expected warned]
          [["the kernel allows it, past RealtimeKit's room" {:kernel? true} 96 98 0]
           ["RealtimeKit has room for them all" {:rtkit-room 18} 16 18 0]
           ["one more than it has room for" {:rtkit-room 18} 17 0 1]
           ["more than it ever gives" {} 24 0 1]
           ["there is no RealtimeKit" {:rtkit-room 0 :rtkit :unreachable} 4 0 1]
           ["no handler for its limit" {:guarded? false} 4 0 1]
           ["no handler for the limit the app inherited" {:guarded? false :kernel? true} 4 0 1]
           ["no libsystemd" {:rtkit (IllegalArgumentException. "test: no library")} 4 0 1]]
          :let [{:keys [!state !warned !asks] :as linux} (fake-linux answers)]]
    (testing what
      (sign-up !state (show n))
      (pass! linux 0)
      (is (= expected (raised linux)))
      (let [asks (count @!asks)]
        (doseq [s (range 1 21)] (pass! linux (* s second-ns)))
        (is (= asks (count @!asks)) "not asked for again in a loop"))
      (is (= warned (count @!warned)) (str @!warned))))
  (testing "the watchdog is above the clock, and the clock above the senders"
    (let [{:keys [!state !class] :as linux} (fake-linux {})]
      (sign-up !state (show 1))
      (pass! linux 0)
      (is (< 0 (:laser-0 @!class) (:clock @!class) (:watchdog @!class) 15)))))

(deftest nobody-is-raised-before-the-warm-up-has-ended-test
  (let [{:keys [!state] :as linux} (fake-linux {:kernel? true})
        warm-up (promise)]
    (sign-up !state (show 2))
    (doseq [after [nil warm-up]]
      (swap! !state assoc :after after)
      (pass! linux 0)
      (is (zero? (raised linux))))
    (deliver warm-up {:outcome :stopped})
    (pass! linux second-ns)
    (is (= 4 (raised linux)))))

(deftest a-guard-that-goes-puts-all-back-within-a-pass-test
  (doseq [answers [{:kernel? true} {}]
          :let [{:keys [!state !guarded !warned] :as linux} (fake-linux answers)]]
    (sign-up !state (show 2))
    (pass! linux 0)
    (is (= 4 (raised linux)))
    (reset! !guarded false)
    (pass! linux second-ns)
    (is (zero? (raised linux)))
    (pass! linux (* 2 second-ns))
    (is (= [0 1] [(raised linux) (count @!warned)]) answers)))

(defn- passes-that-ask
  [{:keys [!asks] :as linux} seconds]
  (vec (keep (fn [s]
               (let [asks (count @!asks)]
                 (pass! linux (* s second-ns))
                 (when (< asks (count @!asks)) s)))
             seconds)))

(deftest a-refusal-that-may-pass-is-asked-again-test
  (doseq [[answer times] {:denied [0 21 321 621]
                          :no-answer [0 1 22 322 622]}
          :let [{:keys [!state !warned] :as linux} (fake-linux {:rtkit-room 0 :rtkit answer})]]
    (sign-up !state (show 2))
    (is (= times (passes-that-ask linux (range 700))) answer)
    (is (= 1 (count @!warned)))
    (pass! (assoc linux :with-rtkit (:with-rtkit (fake-linux {}))) (* 1000 second-ns))
    (is (nil? (:refused @!state)) "and once it says yes, that is that")))

(deftest a-laser-past-the-room-puts-all-back-until-some-go-test
  (doseq [[room lasers more fits] [[18 15 [:one :two] 17]
                                   [25 23 [:one] 25]]
          :let [{:keys [!state !dead !warned !asks] :as linux} (fake-linux {:rtkit-room room})]]
    (sign-up !state (show lasers))
    (pass! linux 0)
    (is (= fits (raised linux)))
    (sign-up !state more)
    (pass! linux (* 30 second-ns))
    (is (= [0 1] [(raised linux) (count @!warned)]))
    (when (= 25 room)
      (let [asks (count @!asks)]
        (doseq [s (range 31 2000 7)] (pass! linux (* s second-ns)))
        (is (= asks (count @!asks)) "more than it ever gives: never asked")))
    (swap! !dead conj :one)
    (pass! linux (* 2060 second-ns))
    (is (= (min room (+ lasers 1 (count more))) (raised linux)))))

(deftest a-thread-that-has-ended-says-nothing-of-the-kernel-test
  (let [{:keys [!state !class !warned direct!] :as linux} (fake-linux {})
        dying (fn [tid priority]
                (if (= :laser-0 tid) (do (swap! (:!dead linux) conj tid) :refused) (direct! tid priority)))]
    (sign-up !state (show 2))
    (pass! linux 0)
    (swap! !class dissoc :laser-0 :laser-1)
    (pass! (assoc linux :direct! dying) second-ns)
    (is (= [true []] [(contains? @!class :laser-1) @!warned]) "RealtimeKit was still asked for the other")))

(deftest a-warm-up-nobody-ends-is-said-once-test
  (let [{:keys [!state !warned] :as linux} (fake-linux {})]
    (swap! !state assoc :after nil)
    (sign-up !state (show 2))
    (doseq [s (range 200)] (pass! linux (* s second-ns)))
    (is (= [0 1] [(raised linux) (count @!warned)]))))

(deftest a-watchdog-that-has-ended-leaves-none-real-time-test
  (let [{:keys [!state !dead] :as linux} (fake-linux {:kernel? true})]
    (sign-up !state (show 2))
    (pass! linux 0)
    (reset! !dead #{:watchdog})
    (pass! linux second-ns)
    (pass! linux (* 2 second-ns))
    (is (= [:watchdog] (keys @(:!class linux))) "its own entry is no thread any more")))

(deftest only-a-laser-that-has-ended-lost-the-class-test
  (let [{:keys [!state !class !dead direct!] :as linux} (fake-linux {:kernel? true})]
    (sign-up !state (show 2))
    (pass! linux 0)
    (swap! !class dissoc :laser-0)
    (pass! (assoc linux :direct! (fn [tid priority] (if (= :laser-0 tid) (do (swap! !dead conj tid) :refused) (direct! tid priority))))
           second-ns)
    (is (= #{:watchdog :clock :laser-1} (set (keys @!class))) "the others keep it")))

(deftest a-class-taken-away-is-asked-for-again-within-the-rate-test
  (let [{:keys [!state !class !asks !warned] :as linux} (fake-linux {})
        lose! #(reset! !class {})]
    (sign-up !state (show 14))
    (pass! linux 0)
    (swap! !class dissoc :clock)
    (pass! linux second-ns)
    (is (= [16 17] [(raised linux) (count @!asks)]) "only the one that lost it")
    (swap! !class dissoc :clock :laser-0 :laser-1 :laser-2 :laser-3 :laser-4 :laser-5 :laser-6 :laser-7)
    (pass! linux (* 2 second-ns))
    (is (= [0 17] [(raised linux) (count @!asks)]) "past the rate none keeps it")
    (pass! linux (* 25 second-ns))
    (is (= 16 (raised linux)))
    (doseq [minute (range 1 10)]
      (lose!)
      (pass! linux (* minute 60 second-ns)))
    (is (= [16 []] [(raised linux) @!warned]))))

(defn- run-on!
  [{:keys [!cpu !waits]} thread cpu-ms waits]
  (swap! !cpu update thread (fnil + 0) (* cpu-ms ms))
  (swap! !waits update thread (fnil + 0) waits))

(defn- watching
  [linux]
  (let [!load (atom nil)]
    (fn [now] (swap! !load #(watch! linux % now)))))

(defn- wait-all!
  [linux threads]
  (run! #(run-on! linux % 0 1) threads))

(defn- counting-warnings
  [f]
  (let [!logged (atom 0)]
    (with-redefs [log/log* (fn [_ level _ _] (when (= :warn level) (swap! !logged inc)))]
      (f !logged))))

(deftest threads-that-each-wait-but-fill-the-computer-are-put-back-test
  (counting-warnings
   (fn [!logged]
     (let [{:keys [!state] :as linux} (fake-linux {:kernel? true})
           look! (watching linux)
           work! (fn [from-ms to-ms each-ms]
                   (doseq [t (range from-ms to-ms 20)]
                     (run! #(run-on! linux % each-ms 1) (rest (show 3)))
                     (look! (* t ms))))]
       (sign-up !state (show 3))
       (run-on! linux :laser-0 9000 1)
       (pass! linux 0)
       (testing "four threads, 0.8 of the 2 cores between them"
         (work! 0 5000 4)
         (is (= 5 (raised linux))))
       (testing "a short burst of it"
         (work! 5000 5400 9)
         (work! 5400 8000 2)
         (is (= 5 (raised linux))))
       (testing "1.2 cores"
         (work! 8000 10100 6)
         (is (= [0 1] [(raised linux) @!logged])))))))

(deftest a-thread-that-runs-on-puts-all-back-to-ordinary-test
  (counting-warnings
   (fn [!logged]
     (let [{:keys [!state !acted !class !warned] :as linux} (fake-linux {:kernel? true})
           look! (watching linux)
           raise! (fn [now] (wait-all! linux (show 2)) (pass! linux now) (raised linux))
           acts! (fn [thread cpu-ms] (run-on! linux thread cpu-ms 0) (swap! !class dissoc thread) (swap! !acted inc))]
       (sign-up !state (show 2))
       (is (= 4 (raise! 0)))
       (look! 0)
       (testing "busy, but it waits"
         (dotimes [_ 50] (run-on! linux :clock 40 1) (look! 0))
         (is (= 4 (raised linux))))
       (testing "no wait"
         (dotimes [_ 6] (run-on! linux :clock 10 0) (look! 0))
         (is (= [0 1] [(raised linux) @!logged])))
       (testing "it rests, then waits for that thread's first wait, whatever the others do"
         (pass! linux (* 9 second-ns))
         (run-on! linux :clock 1 0)
         (pass! linux (* 11 second-ns))
         (is (zero? (raised linux)))
         (run-on! linux :clock 0 1)
         (pass! linux (* 12 second-ns))
         (is (= 4 (raised linux))))
       (testing "the handler acted: the second rest is twice as long"
         (look! (* 12 second-ns))
         (acts! :clock 51)
         (look! (* 12 second-ns))
         (is (= [0 2] [(raised linux) @!logged]))
         (pass! linux (* 31 second-ns))
         (is (zero? (raised linux))))
       (testing "a thread hung in a call uses no CPU time, which will do for a wait"
         (pass! linux (* 33 second-ns))
         (is (= 4 (raised linux))))
       (testing "the kernel still counted what it ran before: it rests no longer for that"
         (look! (* 33 second-ns))
         (acts! :clock 2)
         (look! (* 33 second-ns))
         (is (= [0 2] [(raised linux) @!logged]))
         (pass! linux (* 34 second-ns))
         (is (= [4 2] [(raised linux) (:strikes @!state)])))
       (testing "5 healthy minutes take one back"
         (pass! linux (* 333 second-ns))
         (is (= 1 (:strikes @!state)))
         (pass! linux (* 340 second-ns))
         (is (= 1 (:strikes @!state)))
         (pass! linux (* 634 second-ns))
         (is (= 0 (:strikes @!state))))
       (testing "the handler acts on one it was just given, which is no refusal"
         (reset! !class {})
         (pass! (assoc linux :direct! (fn [tid priority]
                                        (if (= :laser-1 tid) (do (swap! !acted inc) :refused) ((:direct! linux) tid priority))))
                (* 650 second-ns))
         (is (= [0 [] nil] [(raised linux) @!warned (:refused @!state)])))
       (testing "it acts before they are asked for, and while they are"
         (doseq [when-acts [:guard! :direct!]
                 :let [f (when-acts linux)
                       acts (assoc linux when-acts (fn [& args]
                                                     (@#'linux/all-ordinary! linux [] "test," 0)
                                                     (apply f args)))]]
           (reset! !class {})
           (swap! !state assoc :rest-until nil)
           (pass! acts (* 700 second-ns))
           (is (zero? (raised linux)) when-acts)))))))

(deftest a-thread-the-handler-lowers-at-every-raise-is-given-up-on-test
  (let [{:keys [!state !class !acted !dead !warned direct!] :as linux} (fake-linux {:kernel? true})
        look! (watching linux)
        !raises (atom 0)
        acts (assoc linux :direct! (fn [tid priority]
                                     (let [answer (direct! tid priority)]
                                       (when (= :clock tid)
                                         (swap! !raises inc)
                                         (run-on! linux :clock 1 1)
                                         (swap! !class dissoc :clock)
                                         (swap! !acted inc))
                                       answer)))]
    (counting-warnings
     (fn [_]
       (sign-up !state (show 2))
       (doseq [s (range 600)]
         (pass! acts (* s second-ns))
         (look! (* s second-ns)))
       (is (= [3 0 1] [@!raises (raised linux) (count @!warned)]))
       (swap! !dead conj :clock)
       (pass! acts (* 601 second-ns))
       (is (= 3 (raised linux)) "until it has ended")))))

(deftest a-healthy-thread-is-never-given-up-on-test
  (let [{:keys [!state !class !warned] :as linux} (fake-linux {:kernel? true})
        look! (watching linux)
        threads (rest (show 2))]
    (sign-up !state (show 2))
    (testing "one that hardly works, its class taken each minute for 10 hours"
      (doseq [minute (range 600)
              :let [now (* minute 60 second-ns)]]
        (pass! linux now)
        (doseq [s [1 2 3 4]]
          (run! #(run-on! linux % 1/2 1) threads)
          (look! (+ now (* s second-ns))))
        (reset! !class {}))
      (pass! linux (* 36000 second-ns))
      (is (= [4 []] [(raised linux) @!warned])))
    (testing "one given up on, when something else takes the class from it alone, leaves no mix"
      (swap! !state assoc-in [:threads :laser-0 :runs] 3)
      (swap! !class dissoc :laser-0)
      (pass! linux (* 36001 second-ns))
      (is (= [0 1] [(raised linux) (count @!warned)])))))

(def ^:private !system @#'process-priority/!system)

(defn- fake-api
  []
  (-> (fake-linux {:kernel? true})
      (dissoc :!state :warn-once! :wake-watchdog!)
      (assoc :this-thread #(.threadId (Thread/currentThread))
             :alive? (fn [^Thread thread] (.isAlive thread)))))

(deftest a-late-clock-waits-only-while-it-is-real-time-test
  (let [{:keys [!state] :as linux} (fake-linux {:kernel? true})
        waited-ns (fn [deadline] (let [began (System/nanoTime)]
                                   (@#'linux/wait-if-late! linux deadline)
                                   (- (System/nanoTime) began)))]
    (sign-up !state (show 1))
    (waited-ns 0)
    (is (> 100000 (apply min (repeatedly 20 #(waited-ns (System/nanoTime))))) "ordinary")
    (pass! linux 0)
    (is (<= 100000 (waited-ns (System/nanoTime))) "late")
    (is (> 100000 (apply min (repeatedly 20 #(waited-ns (+ (System/nanoTime) 5000000))))) "in time")))

(defn- on-a-fake-linux
  [f]
  (let [done (promise)
        !warned (atom [])
        !api (atom (fake-api))]
    (try
      (with-redefs [app-dirs/platform (constantly {:os :linux :arch :x86-64})
                    linux-api/api (fn [] @!api)
                    log/log* (fn [_ level _ message] (when (= :warn level) (swap! !warned conj message)))]
        (f {:!api !api
            :!warned !warned
            :start! (fn []
                      (process-priority/raise!)
                      (doseq [role [:clock :sender :sender]]
                        (.start (doto (Thread. ^Runnable (fn [] (process-priority/real-time! role) (deref done 60000 nil)))
                                  (.setDaemon true)))))}))
      (finally
        (deliver done true)
        (reset! !system nil)))))

(defn- priorities-become?
  [{:keys [!class]} expected]
  (wait/until #(= expected (sort (vals @!class))) {:timeout-ms 10000}))

(deftest the-app-s-calls-raise-its-threads-once-the-warm-up-has-ended-test
  (on-a-fake-linux
   (fn [{:keys [!api start!]}]
     (let [warm-up (promise)
           first-system @!api]
       (start!)
       (process-priority/real-time-after! warm-up)
       (is (not (wait/until #(pos? (raised first-system)) {:timeout-ms 1500})))
       (deliver warm-up :done)
       (is (priorities-become? first-system [10 10 12 14]))
       (reset! !api (fake-api))
       (process-priority/raise!)
       (is (priorities-become? first-system []) "a system that is replaced leaves nobody raised")))))

(deftest a-watchdog-or-manager-that-fails-leaves-none-real-time-test
  (doseq [call [:cpu-ns :real-time?]]
    (on-a-fake-linux
     (fn [{:keys [!api !warned start!]}]
       (let [!fails (atom false)
             {f call :as api} @!api
             api (assoc api call (fn [x] (when @!fails (throw (IllegalStateException. "test: failed"))) (f x)))]
         (reset! !api api)
         (start!)
         (process-priority/real-time-after! (ended))
         (is (priorities-become? api [10 10 12 14]))
         (reset! !fails true)
         (is (priorities-become? api []) call)
         (reset! !fails false)
         (is (not (wait/until #(pos? (raised api)) {:timeout-ms 1500})) "and none is asked for again")
         (is (= 1 (count @!warned)) (str @!warned)))))))
