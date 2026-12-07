(ns laser-show.input.djlink-test
  "The CDJ network owner (laser-show.input.djlink, rekordbox plan R4). No
   CDJ and no socket is real: the beat-link seam (start-device-finder! …
   stop-finders!) is stubbed with with-redefs, and what beat-link would
   report goes in through the listeners' own fns."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.djlink.decks :as decks]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.djlink-fixtures :as fx])
  (:import [java.net BindException]
           [java.util.concurrent CountDownLatch]))

(use-fixtures :each
  (fn [t]
    (djlink/open!)
    (djlink/set-simulated! false)
    (fx/reset-positions!)
    (try (t)
         (finally
           (djlink/release! 2000)
           (djlink/open!)
           (fx/reset-positions!)))))

(defn- eventually?
  "Does (pred) become true within ms (default 3 s)?"
  ([pred] (eventually? pred 3000))
  ([pred ms]
   (let [deadline (+ (System/currentTimeMillis) ms)]
     (loop []
       (cond
         (pred) true
         (> (System/currentTimeMillis) deadline) false
         :else (do (Thread/sleep 10) (recur)))))))

(defn- recorder []
  (let [sent (atom [])]
    [sent (fn [e] (swap! sent conj e))]))

(defn- of-type [sent type]
  (filterv #(= type (:event/type %)) @sent))

(defn- statuses [sent] (of-type sent :djlink/status))

(defmacro ^:private with-fake-beat-link
  "Run body with the beat-link seam stubbed: one device on the network,
   player 5 joined, one interface. calls records each stub's name."
  [calls & body]
  `(with-redefs [djlink/start-device-finder! #(swap! ~calls conj :device-finder)
                 djlink/device-count (constantly 1)
                 djlink/start-virtual-cdj! #(do (swap! ~calls conj :virtual-cdj) 5)
                 djlink/matching-interfaces (constantly ["en0"])
                 djlink/start-finders! #(swap! ~calls conj :finders)
                 djlink/stop-finders! #(swap! ~calls conj :stop)
                 djlink/add-listeners! (fn [_#] (swap! ~calls conj :add-listeners))
                 djlink/remove-listeners! (fn [_#] (swap! ~calls conj :remove-listeners))]
     ~@body))

(defn- online? [sent session]
  (some #(and (= session (:session %)) (= :online (:connection %))) (statuses sent)))

(deftest start-order-and-online-status-test
  (let [calls (atom [])
        [sent dispatch] (recorder)]
    (with-fake-beat-link calls
      (djlink/submit! {:op :start :session :s1} dispatch)
      (is (eventually? #(online? sent :s1)))
      (is (= [:add-listeners :device-finder :virtual-cdj :finders] @calls)
          "listeners first, so nothing found while starting is missed")
      (is (= {:event/type :djlink/status :session :s1 :connection :online :error nil :warning nil :player-number 5}
             (first (filter #(= :online (:connection %)) (statuses sent)))))
      (is (djlink/active?)))))

(deftest coalescer-sends-only-changes-test
  (testing "changes, pure"
    (let [snapshot (decks/step-status decks/empty-snapshot (fx/status 1) 0)
          [events sent] (djlink/changes nil snapshot {})]
      (is (= [:djlink/status :djlink/decks] (mapv :event/type events)) "the first tick sends both")
      (is (= [] (first (djlink/changes sent snapshot {}))) "nothing changed")
      (is (= [] (first (djlink/changes sent snapshot {1 (fx/position :ms 5000 :at-ns 9 :precise? false)})))
          "a position moving changes no deck")
      (let [[events] (djlink/changes sent (decks/step-status snapshot (fx/status 1 :playing? true) 1) {})]
        (is (= [:djlink/decks] (mapv :event/type events)) "the deck started playing"))))
  (testing "running: a change is sent once, at most every coalesce-ms"
    (let [calls (atom [])
          [sent dispatch] (recorder)
          decks-sent #(of-type sent :djlink/decks)]
      (with-fake-beat-link calls
        (djlink/submit! {:op :start :session :s1} dispatch)
        (is (eventually? #(online? sent :s1)))
        (#'djlink/heard-device! {:number 2 :name "CDJ-3000"})
        (#'djlink/heard-status! (fx/status 2))
        (#'djlink/heard-metadata! 2 fx/strobe-metadata)
        (is (eventually? #(= fx/strobe (:track (get (:decks (peek (decks-sent))) 2)))))
        (let [n (count (decks-sent))]
          (dotimes [i 20]
            (djlink/put-position! 2 (fx/position :ms (* i 30) :at-ns i :precise? false))
            (#'djlink/heard-flag! 2 :beats? decks/step-beat))
          (Thread/sleep (* 3 djlink/coalesce-ms))
          (is (= (inc n) (count (decks-sent))) "beats seen once, positions never")
          (#'djlink/heard-status! (fx/status 2 :playing? true))
          (is (eventually? #(true? (:playing? (get (:decks (peek (decks-sent))) 2)))))
          (is (= (+ 2 n) (count (decks-sent)))))
        (is (every? #(= :s1 (:session %)) @sent))
        (is (= [{:number 2 :name "CDJ-3000"}]
               (:devices (peek (filterv :devices (statuses sent))))))))))

(deftest release-stops-finders-once-test
  (let [calls (atom [])
        [sent dispatch] (recorder)
        stops #(count (filter #{:stop} @calls))]
    (with-fake-beat-link calls
      (djlink/submit! {:op :start :session :s1} dispatch)
      (is (eventually? #(online? sent :s1)))
      (djlink/put-position! 1 (fx/position :ms 100))
      (djlink/release! 2000)
      (djlink/release! 2000)
      (is (= 1 (stops)))
      (is (= 1 (count (filter #{:remove-listeners} @calls))))
      (is (not (djlink/active?)))
      (is (= {} (djlink/positions)) "what was heard is forgotten")
      (testing "after release!, requests are dropped until open!"
        (is (false? (djlink/submit! {:op :start :session :s2} dispatch)))
        (djlink/open!)
        (is (djlink/submit! {:op :stop :session :s2} dispatch))
        (is (eventually? #(some #{:s2} (map :session (statuses sent)))))
        (is (= 1 (stops)) "a stop with nothing running stops nothing")))))

(defn- input-clock-on-interrupted-thread
  "Call f on a new thread whose interrupt flag is set first: what it
   returned or threw, and whether the flag was still set after it (cleared
   then, so the thread ends clean)."
  [f]
  (let [done (promise)]
    (doto (Thread. ^Runnable
                   (fn []
                     (.interrupt (Thread/currentThread))
                     (let [r (try {:value (f)} (catch Throwable e {:thrown e}))]
                       (deliver done (assoc r :interrupted? (Thread/interrupted))))))
      (.start))
    (deref done 5000 ::timed-out)))

(deftest release-on-an-interrupted-thread-still-shuts-down-test
  (let [calls (atom [])
        [sent dispatch] (recorder)
        seen-interrupt (atom [])]
    (with-fake-beat-link calls
      (with-redefs [djlink/remove-listeners! (fn [_]
                                               (swap! seen-interrupt conj (.isInterrupted (Thread/currentThread)))
                                               (swap! calls conj :remove-listeners))]
        (djlink/submit! {:op :start :session :s1} dispatch)
        (is (eventually? #(online? sent :s1)))
        (djlink/put-position! 1 (fx/position :ms 100))
        (let [r (input-clock-on-interrupted-thread #(djlink/release! 2000))]
          (is (not= ::timed-out r))
          (is (nil? (:thrown r)) "release! doesn't throw")
          (is (true? (:interrupted? r)) "and leaves the interrupt for its caller"))
        (is (= [true] @seen-interrupt) "the listeners are removed with the flag set")
        (is (= 1 (count (filter #{:stop} @calls))) "the finders are stopped")
        (is (not (djlink/active?)))
        (is (= {} (djlink/positions)) "what was heard is forgotten")))))

(deftest interrupted-start-leaves-the-interrupt-set-test
  (testing "a start that release! interrupts while it waits for devices undoes
            itself with its worker thread's interrupt still set"
    (let [calls (atom [])
          [_ dispatch] (recorder)
          entered (promise)
          seen-interrupt (promise)]
      (with-fake-beat-link calls
        (with-redefs [djlink/device-count (fn []
                                            (deliver entered true)
                                            (.await (CountDownLatch. 1))
                                            0)
                      djlink/remove-listeners! (fn [_]
                                                 (deliver seen-interrupt (.isInterrupted (Thread/currentThread)))
                                                 (swap! calls conj :remove-listeners))]
          (djlink/submit! {:op :start :session :s1} dispatch)
          (is (deref entered 2000 false))
          (djlink/release! 50)
          (is (true? (deref seen-interrupt 2000 ::none)))
          (is (eventually? #(some #{:stop} @calls)) "what started is undone")
          (is (not (djlink/active?))))))))

(deftest stop-request-stops-once-test
  (let [calls (atom [])
        [sent dispatch] (recorder)]
    (with-fake-beat-link calls
      (djlink/submit! {:op :start :session :s1} dispatch)
      (is (eventually? #(online? sent :s1)))
      (djlink/submit! {:op :stop :session :s1} dispatch)
      (is (eventually? #(some (fn [e] (= :offline (:connection e))) (statuses sent))))
      (is (not (djlink/active?)))
      (djlink/release! 2000)
      (is (= 1 (count (filter #{:stop} @calls)))))))

(deftest bind-exception-becomes-sentence-test
  (is (= djlink/port-in-use (djlink/error-sentence (BindException. "Address already in use"))))
  (is (= djlink/port-in-use (djlink/error-sentence (RuntimeException. "wrapped" (BindException. "in use")))))
  (is (re-find #"^Couldn't connect to the CDJ network: boom" (djlink/error-sentence (Exception. "boom"))))
  (testing "starting with rekordbox on this computer"
    (let [calls (atom [])
          [sent dispatch] (recorder)]
      (with-fake-beat-link calls
        (with-redefs [djlink/start-device-finder! #(throw (BindException. "Address already in use (a test's fake)"))]
          (djlink/submit! {:op :start :session :s1} dispatch)
          (is (eventually? #(seq (statuses sent))))
          (is (= {:event/type :djlink/status :session :s1 :connection :error :error djlink/port-in-use}
                 (first (statuses sent))))
          (is (not (djlink/active?)))
          (is (= [:add-listeners :remove-listeners :stop] @calls) "what started is undone"))))))

(deftest no-devices-becomes-sentence-test
  (let [calls (atom [])
        [sent dispatch] (recorder)]
    (with-fake-beat-link calls
      (with-redefs [djlink/device-count (constantly 0)
                    djlink/device-wait-ms 200]
        (djlink/submit! {:op :start :session :s1} dispatch)
        (is (eventually? #(seq (statuses sent))))
        (is (= djlink/no-devices (:error (first (statuses sent)))))
        (is (not (some #{:virtual-cdj} @calls)))))))

(deftest stop-while-waiting-for-devices-test
  (let [calls (atom [])
        [sent dispatch] (recorder)]
    (with-fake-beat-link calls
      (with-redefs [djlink/device-count (constantly 0)]
        (djlink/submit! {:op :start :session :s1} dispatch)
        (Thread/sleep 150)
        (djlink/submit! {:op :stop :session :s1} dispatch)
        (is (eventually? #(seq (statuses sent)) 1500) "gives up at once, not after device-wait-ms")
        (is (= [:offline] (mapv :connection (statuses sent))) "a cancelled start sends no error")
        (is (not (some #{:virtual-cdj} @calls)))))))

(deftest interfaces-warning-test
  (is (nil? (djlink/interfaces-warning ["en0"])))
  (is (re-find #"\(en0, en7\)" (djlink/interfaces-warning ["en0" "en7"])))
  (let [calls (atom [])
        [sent dispatch] (recorder)]
    (with-fake-beat-link calls
      (with-redefs [djlink/matching-interfaces (constantly ["en0" "en7"])]
        (djlink/submit! {:op :start :session :s1} dispatch)
        (is (eventually? #(online? sent :s1)))
        (is (some? (:warning (first (statuses sent)))))))))

(deftest lost-network-test
  (let [calls (atom [])
        [sent dispatch] (recorder)]
    (with-fake-beat-link calls
      (djlink/submit! {:op :start :session :s1} dispatch)
      (is (eventually? #(online? sent :s1)))
      (djlink/submit! {:op :lost :session :s1} dispatch)
      (is (eventually? #(some (fn [e] (= :error (:connection e))) (statuses sent))))
      (is (= djlink/lost-network (:error (last (statuses sent)))))
      (is (not (djlink/active?))))))

(deftest simulation-and-real-exclude-each-other-test
  (let [calls (atom [])
        [sent dispatch] (recorder)]
    (with-fake-beat-link calls
      (djlink/set-simulated! true)
      (is (false? (djlink/submit! {:op :start :session :s1} dispatch)))
      (is (= djlink/simulation-running (:error (first (statuses sent)))))
      (is (empty? @calls))
      (djlink/set-simulated! false)
      (djlink/submit! {:op :start :session :s2} dispatch)
      (is (eventually? #(online? sent :s2)))
      (is (thrown? clojure.lang.ExceptionInfo (djlink/set-simulated! true))))))
