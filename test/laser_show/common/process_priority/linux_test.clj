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
     :limited? (constantly false)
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
  (let [!seen (atom (@#'linux/unseen linux 0))]
    (fn [now] (swap! !seen #(watch! linux % now)))))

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

(defn- run-on-ms!
  [linux look! thread total-ms at]
  (dotimes [_ (quot total-ms 20)]
    (run-on! linux thread 20 0)
    (look! at)))

(deftest a-thread-that-runs-on-is-a-strike-and-the-third-is-for-good-test
  (counting-warnings
   (fn [!logged]
     (let [{:keys [!state !acted !class] :as linux} (fake-linux {:kernel? true})
           look! (watching linux)
           at (fn [s] (pass! linux (* s second-ns)) (look! (* s second-ns)) [(raised linux) @!logged])]
       (sign-up !state (show 2))
       (is (= [4 0] (at 0)))
       (testing "busy, but it waits"
         (doseq [t (range 0 5000 100)] (run-on! linux :clock 60 1) (look! (* t ms)))
         (is (= [4 0] (at 6))))
       (testing "the watchdog sees it run on"
         (run-on-ms! linux look! :clock 100 (* 6 second-ns))
         (is (= [0 1] [(raised linux) @!logged]))
         (is (= [[0 1] false] [(at 65) (:up? @!state)]))
         (is (= [4 1] (at 67)) "back after a minute, waited or not"))
       (testing "the handler acts"
         (run-on! linux :laser-1 50 0)
         (swap! !class dissoc :laser-1)
         (swap! !acted inc)
         (look! (* 67 second-ns))
         (is (= [0 2] [(raised linux) @!logged]))
         (is (= [4 2] (at 128))))
       (testing "the third"
         (run-on-ms! linux look! :clock 100 (* 128 second-ns))
         (is (= [0 3] [(raised linux) @!logged]))
         (is (every? #{[0 3]} (map at (range 200 20000 100)))))))))

(deftest a-second-thread-only-the-watchdog-stops-is-the-last-test
  (counting-warnings
   (fn [!logged]
     (let [{:keys [!state] :as linux} (fake-linux {:kernel? true})
           look! (watching linux)
           at (fn [s] (pass! linux (* s second-ns)) (look! (* s second-ns)) [(raised linux) @!logged])]
       (sign-up !state (show 2))
       (at 0)
       (run-on-ms! linux look! :clock 100 0)
       (is (= [4 1] (at 61)))
       (run-on-ms! linux look! :clock 100 (* 61 second-ns))
       (is (every? #{[0 2]} (map at (range 130 20000 100)))
           "raised again it could be past a limit that a library sets by then")))))

(deftest with-a-limit-a-thread-only-the-watchdog-stops-is-the-last-test
  (counting-warnings
   (fn [_]
     (let [{:keys [!state] :as linux} (assoc (fake-linux {:kernel? true}) :limited? (constantly true))
           look! (watching linux)]
       (sign-up !state (show 2))
       (pass! linux 0)
       (look! 0)
       (run-on-ms! linux look! :clock 100 0)
       (doseq [s (range 0 2000 50)] (pass! linux (* s second-ns)))
       (is (zero? (raised linux)))))))

(deftest what-runs-while-ordinary-counts-for-nothing-test
  (counting-warnings
   (fn [!logged]
     (let [{:keys [!state !class] :as linux} (fake-linux {:kernel? true})
           look! (watching linux)]
       (sign-up !state (show 2))
       (doseq [minute (range 600)
               :let [now (* minute 60 second-ns)]]
         (pass! linux now)
         (look! now)
         (run-on! linux :clock 60 0)
         (look! (+ now (* 60 ms)))
         (reset! !class {})
         (when (even? minute)
           (look! (+ now (* 80 ms))))
         (run-on! linux :clock 600 (if (even? minute) 0 40)))
       (pass! linux (* 36000 second-ns))
       (is (= [4 0] [(raised linux) @!logged]) "the class taken each minute, the watchdog late every other time")))))

(deftest whoever-raised-it-the-watchdog-has-it-test
  (counting-warnings
   (fn [!logged]
     (testing "it looks before, while and after a thread is given the class, and that one never waits"
       (let [{:keys [!state !class direct!] :as linux} (fake-linux {:kernel? true})
             look! (watching linux)]
         (sign-up !state (show 2))
         (pass! (assoc linux :direct! (fn [tid priority]
                                        (look! 0)
                                        (let [answer (direct! tid priority)]
                                          (look! 0)
                                          answer)))
                0)
         (is (= 4 (raised linux)))
         (run-on-ms! linux look! :clock 100 0)
         (is (= [0 1] [(raised linux) @!logged]))
         (testing "one that is real-time when none should be"
           (swap! !class assoc :laser-0 10)
           (look! second-ns)
           (is (= [0 1] [(raised linux) @!logged]) "lowered, no strike"))))
     (testing "a strike while they are asked for, and just before"
       (doseq [when-struck [:guard! :direct!]
               :let [{:keys [!state] :as linux} (fake-linux {:kernel? true})
                     f (when-struck linux)]]
         (sign-up !state (show 2))
         (pass! (assoc linux when-struck (fn [& args]
                                           (when (:up? @!state)
                                             (@#'linux/strike! linux "test," false 0))
                                           (apply f args)))
                0)
         (is (zero? (raised linux)) when-struck))))))

(def ^:private !system @#'process-priority/!system)

(defn- fake-api
  []
  (-> (fake-linux {:kernel? true})
      (dissoc :!state :warn-once!)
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
  (doseq [call [:cpu-ns :guard!]]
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
