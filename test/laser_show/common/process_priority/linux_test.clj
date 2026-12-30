(ns laser-show.common.process-priority.linux-test
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.tools.logging :as log]
            [laser-show.common.process-priority.linux :as linux]))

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
           [thread {:tid thread :name (name thread)
                    :role ({:watchdog :watchdog :clock :clock} thread :sender)}])))

(defn- fake-linux
  [answers]
  (let [{:keys [kernel? rtkit-room rtkit guarded?]}
        (merge {:kernel? false :guarded? true :rtkit-room 25 :rtkit :full} answers)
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
     :warn-once! (fn [_ message] (swap! !warned conj message))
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
           ["RealtimeKit refuses" {:rtkit-room 5 :rtkit :refused} 4 0 1]
           ["no handler for its limit" {:guarded? false} 4 0 1]
           ["no handler for the limit the app inherited" {:guarded? false :kernel? true} 4 0 1]
           ["no libsystemd" {:rtkit (IllegalArgumentException. "test: no library")} 4 0 1]]
          :let [{:keys [!state !warned !asks] :as linux} (fake-linux answers)]]
    (testing what
      (sign-up !state (show n))
      (pass! linux 0)
      (is (= expected (raised linux)))
      (let [asks (count @!asks)]
        (doseq [s (range 1 60)] (pass! linux (* s 10 second-ns)))
        (is (= asks (count @!asks)) "a refused set isn't asked for again"))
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

(deftest a-laser-past-the-room-puts-all-back-until-some-go-test
  (let [{:keys [!state !dead !warned] :as linux} (fake-linux {:rtkit-room 18})]
    (sign-up !state (show 15))
    (pass! linux 0)
    (is (= 17 (raised linux)))
    (sign-up !state [:one :two])
    (pass! linux (* 30 second-ns))
    (is (zero? (raised linux)))
    (sign-up !state [:three])
    (pass! linux (* 60 second-ns))
    (is (= [0 1] [(raised linux) (count @!warned)]))
    (reset! !dead #{:one :two})
    (pass! linux (* 90 second-ns))
    (is (= 18 (raised linux)))))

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
    (is (= [16 []] [(raised linux) @!warned]))
    (testing "refused what they had, they ask once more after 5 minutes"
      (lose!)
      (let [refuses (assoc linux :with-rtkit (fn [f] (f (fn [tid _] (swap! !asks conj tid) :refused))))
            asks (count @!asks)]
        (doseq [s (range 600 660)] (pass! refuses (* s second-ns)))
        (is (= [0 (inc asks)] [(raised linux) (count @!asks)]))
        (pass! linux (* 901 second-ns))
        (is (= 16 (raised linux)))))))

(deftest no-answer-from-realtimekit-is-asked-again-three-times-test
  (let [{:keys [!state !class !asks !warned] :as linux} (fake-linux {})
        silent (assoc linux :with-rtkit (fn [f] (f (fn [tid _] (swap! !asks conj tid) :no-answer))))]
    (sign-up !state (show 2))
    (pass! linux 0)
    (reset! !class {})
    (pass! silent (* 60 second-ns))
    (is (= [0 5] [(raised linux) (count @!asks)]))
    (pass! linux (* 61 second-ns))
    (is (= [4 []] [(raised linux) @!warned]) "it was started again")
    (reset! !class {})
    (doseq [s (range 90 150)] (pass! silent (* s second-ns)))
    (is (= [0 12 1] [(raised linux) (count @!asks) (count @!warned)]))))

(defn- run-on!
  [{:keys [!cpu !waits]} thread cpu-ms waits]
  (swap! !cpu update thread (fnil + 0) (* cpu-ms ms))
  (swap! !waits update thread (fnil + 0) waits))

(deftest a-thread-that-runs-on-puts-all-back-to-ordinary-test
  (let [{:keys [!state !acted] :as linux} (fake-linux {:kernel? true})
        !logged (atom 0)
        !seen (atom {:acted 0})
        look! #(reset! !seen (watch! linux @!seen %))
        raise! (fn [now] (run! (fn [thread] (run-on! linux thread 0 1)) (show 2)) (pass! linux now) (raised linux))]
    (with-redefs [log/log* (fn [_ level _ _] (when (= :warn level) (swap! !logged inc)))]
      (sign-up !state (show 2))
      (is (= 4 (raise! 0)))
      (look! 0)
      (testing "busy, but it waits"
        (dotimes [_ 50] (run-on! linux :clock 40 1) (look! 0))
        (is (= 4 (raised linux))))
      (testing "no wait"
        (dotimes [_ 6] (run-on! linux :clock 10 0) (look! 0))
        (is (= [0 1] [(raised linux) @!logged])))
      (testing "it rests, then waits for the thread's first wait"
        (pass! linux (* 9 second-ns))
        (pass! linux (* 11 second-ns))
        (is (zero? (raised linux)))
        (is (= 4 (raise! (* 12 second-ns)))))
      (testing "the handler acted: the second rest is twice as long"
        (look! (* 12 second-ns))
        (swap! !acted inc)
        (look! (* 12 second-ns))
        (is (zero? (raised linux)))
        (is (zero? (raise! (* 31 second-ns))))
        (is (= 4 (raise! (* 33 second-ns)))))
      (testing "it acts while they are being asked for"
        (let [direct! (:direct! linux)
              acts (assoc linux :direct! (fn [tid priority]
                                           (when (= :laser-0 tid)
                                             (@#'linux/all-ordinary! linux "test" 0))
                                           (direct! tid priority)))]
          (reset! (:!class linux) {})
          (pass! acts (* 34 second-ns))
          (is (zero? (raised linux))))))))
