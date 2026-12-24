(ns laser-show.input.link-test
  "Tests for Ableton Link synchronization service. Carabiner is stood in
   for at beat-carabiner's functions, and on a loopback port of the test's
   own for the beat queries; one test asks a real Carabiner, run from
   lib-carabiner's binary on a port of its own."
  (:require [beat-carabiner.core :as bc]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.tools.logging.test :as log-test]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.timing :as timing]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.link :as link]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.devices-kit :as devices-kit]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.wait :as wait]))

(deftest test-bpm-changed
  (testing "BPM change detection with threshold"
    (let [bpm-changed? @#'link/bpm-changed?]
      (is (true? (bpm-changed? nil 120.0)))
      (doseq [invalid [nil 0 -1 "128" ##NaN ##Inf]]
        (is (false? (bpm-changed? 120.0 invalid))))
      
      (is (false? (bpm-changed? 120.0 120.005)))
      
      (is (true? (bpm-changed? 120.0 120.02)))
      (is (true? (bpm-changed? 120.0 119.98)))
      
      (is (true? (bpm-changed? 120.0 120.01))))))

(def ^:private following
  {:timing {:bpm 128.0}
   :backend {:link (assoc (get-in (domains/build-initial-state) [:backend :link]) :carabiner-connected? true :link-enabled? true
                          :sync-enabled? true :link-bpm 128.0 :link-peers 1)}})

(defn- apply-event [s e] (:state (timing/handle (assoc e :state s))))

(deftest stable-status-is-quiet-but-corrects-app-tempo-drift-test
  (let [s (atom following)
        sent (atom [])
        listener (link/create-status-listener #(do (swap! sent conj %) (swap! s apply-event %)) #(deref s))
        status {:link-bpm 128.0 :link-peers 1 :sync-mode :off}]
    (listener status)
    (listener (assoc status :link-bpm 128.005))
    (is (empty? @sent) "steady tempo and sub-threshold jitter generate no events")
    (listener (assoc status :link-peers 2))
    (is (= [{:event/type :timing/link-peers-changed :peers 2}] @sent))
    (reset! sent [])
    (swap! s assoc-in [:timing :bpm] 120.0)
    (dotimes [_ 3] (listener (assoc status :link-peers 2)))
    (is (= 128.0 (get-in @s [:timing :bpm])) "compare the report with the app, not just the display cache")
    (is (= 1 (count @sent)) "one correction, then silence")))

(deftest queued-status-respects-the-current-sync-controls-test
  (doseq [flag [:link-enabled? :sync-enabled?]]
    (let [queued (atom [])
          listener (link/create-status-listener #(swap! queued conj %) (constantly following))]
      (listener {:link-bpm 132.0 :link-peers 1})
      (let [off (assoc-in following [:backend :link flag] false)
            result (reduce apply-event off @queued)]
        (is (= 132.0 (get-in result [:backend :link :link-bpm])) "still display the peer tempo")
        (is (= 128.0 (get-in result [:timing :bpm])) (str flag " off before processing"))))))

(deftest consecutive-reports-can-return-to-the-last-applied-values-test
  (let [queued (atom [])
        listener (link/create-status-listener #(swap! queued conj %) (constantly following))]
    (dotimes [_ 3] (listener {:link-bpm 135.0 :link-peers 2}))
    (is (= 2 (count @queued)) "only one BPM and one peer event, even with the event thread behind")
    (listener {:link-bpm 128.0 :link-peers 1})
    (is (= following (reduce apply-event following @queued)))))

(defn- with-carabiner
  ([f] (with-carabiner {} f))
  ([opts f]
   (state/init-state! (domains/build-initial-state))
   (input-fixtures/with-carabiner opts f)))

(def ^:private report! input-fixtures/report-status!)

(def ^:private calls input-fixtures/carabiner-calls)

(def ^:private connected {:event/type :timing/carabiner-connected :connected? true})

(deftest connect-registers-one-listener-test
  (with-carabiner {:status {:link-bpm 140.0}}
    (fn [carabiner]
      (let [sent (atom [])]
        (is (true? (link/connect! {} #(swap! sent conj %))))
        (is (wait/until #(= 1 (count (filter #{connected} @sent)))))
        (is (= [{:event/type :timing/link-bpm-changed :bpm 140.0} connected] @sent)
            "a tempo that came before the listener was registered is picked up, then the connection reported")
        (is (= 1 (count (:status-listeners @carabiner))))
        (is (= 1 (count (:disconnection-listeners @carabiner))) "and one to hear the connection close")
        (is (link/holds-connection?))
        (testing "connected again: nothing new opens, no second listener"
          (link/connect! {} #(swap! sent conj %))
          (is (wait/until #(= 2 (count (filter #{connected} @sent)))))
          (is (= 1 (calls carabiner :connect)))
          (is (= 1 (calls carabiner :add-listener)))
          (is (= 1 (calls carabiner :add-closed-listener))))
        (testing "one report, one event"
          (report! carabiner {:link-bpm 140.0 :link-peers 2})
          (is (= [{:event/type :timing/link-peers-changed :peers 2}] (drop 3 @sent))))))))

(deftest failed-connection-registers-no-listener-test
  (with-carabiner {:refuse? true}
    (fn [carabiner]
      (let [sent (atom [])]
        (link/connect! {} #(swap! sent conj %))
        (is (wait/until #(seq @sent)))
        (is (= [{:event/type :timing/carabiner-connected :connected? false}] @sent))
        (is (empty? (:status-listeners @carabiner)))
        (is (empty? (:disconnection-listeners @carabiner)))
        (is (not (link/holds-connection?)))
        (link/release! 1000)
        (is (zero? (calls carabiner :disconnect)) "nothing to disconnect")))))

(deftest release-closes-the-connection-once-test
  (with-carabiner
    (fn [carabiner]
      (let [sent (atom [])
            closes #(mapv (partial calls carabiner) [:remove-closed-listener :remove-listener :disconnect])]
        (link/connect! {} #(swap! sent conj %))
        (is (wait/until link/holds-connection?))
        (link/release! 1000)
        (is (= [1 1 1] (closes)) "its listeners removed, and disconnected")
        (is (empty? (:status-listeners @carabiner)))
        (is (empty? (:disconnection-listeners @carabiner)))
        (is (= [connected] @sent) "its own close isn't reported: the app it belongs to is stopping")
        (is (not (link/holds-connection?)))
        (testing "again: nothing more to close"
          (link/release! 1000)
          (is (= [1 1 1] (closes))))
        (testing "a connect after it is dropped, until open!"
          (is (false? (link/connect! {} #(swap! sent conj %))))
          (is (wait/holds-for 50 #(= 1 (calls carabiner :connect))))
          (link/open!)
          (is (true? (link/connect! {} #(swap! sent conj %))))
          (is (wait/until link/holds-connection?))
          (is (= 2 (calls carabiner :connect))))))))

(deftest a-connect-that-finishes-after-release-is-undone-test
  (with-carabiner
    (fn [carabiner]
      (let [entered (promise)
            gate (promise)
            sent (atom [])
            connect bc/connect]
        (with-redefs [bc/connect (fn [] (deliver entered true) (deref gate 5000 nil) (connect))]
          (link/connect! {} #(swap! sent conj %))
          (is (deref entered 2000 false))
          (let [released (future (link/release! 3000))]
            (is (wait/until #(= :closed (:state @@#'link/!runtime))))
            (deliver gate true)
            (is (nil? (deref released 5000 ::timeout)))
            (is (= 1 (calls carabiner :connect)) "it connected")
            (is (= 1 (calls carabiner :disconnect)) "and was disconnected at once, once")
            (is (zero? (calls carabiner :add-listener)) "with no listener")
            (is (not (link/holds-connection?)))
            (is (= [{:event/type :timing/carabiner-connected :connected? false}] @sent)
                "its result says it isn't connected")))))))

(deftest release-during-a-repeated-connect-disconnects-once-test
  (with-carabiner
    (fn [carabiner]
      (let [sent (atom [])]
        (link/connect! {} #(swap! sent conj %))
        (is (wait/until link/holds-connection?))
        (let [entered (promise)
              gate (promise)
              active? bc/active?]
          (with-redefs [bc/active? (fn [] (deliver entered true) (deref gate 5000 nil) (active?))]
            (link/connect! {} #(swap! sent conj %))
            (is (deref entered 2000 false))
            (let [released (future (link/release! 3000))]
              (is (wait/until #(= :closed (:state @@#'link/!runtime))))
              (deliver gate true)
              (is (nil? (deref released 5000 ::timeout)))
              (is (= [1 1] (mapv (partial calls carabiner) [:remove-listener :disconnect]))
                  "release! removed its listener and disconnected, once")
              (is (not (link/holds-connection?))))))))))

(deftest app-state-holds-no-link-objects-test
  (with-carabiner {:status {:link-bpm 128.0 :link-peers 1}}
    (fn [carabiner]
      (try
        (let [dispatch (input-fixtures/app-dispatcher)
              link-state #(get-in (state/get-raw-state) [:backend :link])]
          (dispatch {:event/type :timing/carabiner-auto-connect})
          (is (wait/until #(= [true 128.0 1] ((juxt :carabiner-connected? :link-bpm :link-peers) (link-state))))
              "the connection and the listener's first report, by events")
          (is (= 1 (count (:status-listeners @carabiner))))
          (is (not (contains? (link-state) :listener)))
          (is (every? #(or (nil? %) (boolean? %) (number? %)) (vals (link-state)))
              (str "no listener, fn or connection in app state: " (pr-str (link-state)))))
        (finally (events/retire!))))))

(deftest a-stopped-apps-link-reports-are-dropped-test
  (log-test/with-log
    (with-carabiner
      (fn [carabiner]
        (try
          (let [old (input-fixtures/app-dispatcher)]
            (old {:event/type :timing/carabiner-auto-connect})
            (is (wait/until #(true? (get-in (state/get-raw-state) [:backend :link :carabiner-connected?]))))
            (let [successor (input-fixtures/app-dispatcher)
                  before (get-in (state/get-raw-state) [:backend :link])]
              (report! carabiner {:link-bpm 133.0 :link-peers 3})
              (is (wait/until #(log-test/logged? 'laser-show.events.core :info #"dropped :timing/link-bpm-changed"))
                  "its report came back to the stopped app")
              (is (input-fixtures/handled? successor 2000))
              (is (= before (get-in (state/get-raw-state) [:backend :link])) "and changed nothing")))
          (finally (events/retire!)))))))

(def ^:private disconnected {:event/type :timing/carabiner-connected :connected? false})

(deftest a-dropped-connection-is-reported-test
  (doseq [[why unexpected?] [["Carabiner closed it" true]
                             ["beat-carabiner's own check found no status" false]]]
    (testing why
      (with-carabiner
        (fn [carabiner]
          (let [sent (atom [])]
            (link/connect! {} #(swap! sent conj %))
            (is (wait/until #(= [connected] @sent)))
            (input-fixtures/drop-carabiner! carabiner unexpected?)
            (is (= [connected disconnected] @sent) "through the dispatcher that asked")
            (is (not (link/holds-connection?)))
            (is (empty? (:status-listeners @carabiner)) "its listeners are removed")
            (is (empty? (:disconnection-listeners @carabiner)))
            (testing "it is over: nothing comes through it, its close isn't heard twice, release! has nothing to close"
              (report! carabiner {:link-bpm 133.0})
              (input-fixtures/drop-carabiner! carabiner true)
              (link/release! 1000)
              (is (= [connected disconnected] @sent))
              (is (zero? (calls carabiner :disconnect))))))))))

(deftest a-connect-after-a-drop-connects-again-test
  (with-carabiner {:status {:link-bpm 128.0 :link-peers 1}}
    (fn [carabiner]
      (let [sent (atom [])]
        (link/connect! {} #(swap! sent conj %))
        (is (wait/until link/holds-connection?))
        (input-fixtures/drop-carabiner! carabiner)
        (reset! sent [])
        (is (true? (link/connect! {} #(swap! sent conj %))) "as start-up's auto-connect asks")
        (is (wait/until #(= connected (last @sent))))
        (is (= 2 (calls carabiner :connect)) "a new connection")
        (is (link/holds-connection?))
        (is (= [1 1] [(count (:status-listeners @carabiner)) (count (:disconnection-listeners @carabiner))])
            "with its own listeners, and only those")
        (testing "its listener reports"
          (report! carabiner {:link-bpm 131.0})
          (is (= {:event/type :timing/link-bpm-changed :bpm 131.0} (last @sent))))
        (testing "and its close is heard too"
          (input-fixtures/drop-carabiner! carabiner)
          (is (= disconnected (last @sent)))
          (is (not (link/holds-connection?))))))))

(deftest a-close-before-its-listener-is-in-is-reported-test
  (with-carabiner
    (fn [carabiner]
      (let [sent (atom [])
            add bc/add-disconnection-listener]
        (with-redefs [bc/add-disconnection-listener (fn [l] (swap! carabiner assoc :connected? false) (add l))]
          (link/connect! {} #(swap! sent conj %))
          (is (wait/until #(seq @sent))))
        (is (= [disconnected] @sent) "not connected")
        (is (not (link/holds-connection?)))
        (is (empty? (:status-listeners @carabiner)))
        (is (empty? (:disconnection-listeners @carabiner)))))))

(deftest a-close-heard-after-a-reconnect-changes-nothing-test
  (with-carabiner
    (fn [carabiner]
      (let [sent (atom [])]
        (link/connect! {} #(swap! sent conj %))
        (is (wait/until link/holds-connection?))
        (let [[on-closed] (seq (:disconnection-listeners @carabiner))]
          (swap! carabiner assoc :connected? false)
          (link/connect! {} #(swap! sent conj %))
          (is (wait/until #(= [connected connected] @sent)) "connected again")
          (is (= 2 (calls carabiner :connect)))
          (on-closed true)
          (is (= [connected connected] @sent) "the late word of the drop changes nothing")
          (is (link/holds-connection?))
          (is (= 1 (calls carabiner :add-listener)) "the listeners it had serve the new connection")
          (testing "and the next drop is heard"
            (input-fixtures/drop-carabiner! carabiner)
            (is (= [connected connected disconnected] @sent))))))))

(deftest a-drop-turns-link-off-and-a-reconnect-brings-it-back-test
  (with-carabiner {:status {:link-bpm 128.0 :link-peers 1}}
    (fn [carabiner]
      (try
        (let [dispatch (input-fixtures/app-dispatcher)
              link-state #(get-in (state/get-raw-state) [:backend :link])
              bpm #(get-in (state/get-raw-state) [:timing :bpm])]
          (dispatch {:event/type :timing/carabiner-auto-connect})
          (is (wait/until #(= [true 128.0 1] ((juxt :carabiner-connected? :link-bpm :link-peers) (link-state)))))
          (dispatch {:event/type :timing/link-toggle})
          (dispatch {:event/type :timing/link-set-sync-enabled :fx/event true})
          (is (wait/until #(= 128.0 (bpm))) "Link on, its tempo followed")
          (input-fixtures/drop-carabiner! carabiner)
          (is (wait/until #(false? (:carabiner-connected? (link-state)))))
          (is (= {:link-enabled? false :link-bpm nil :link-peers 0 :sync-enabled? true}
                 (select-keys (link-state) [:link-enabled? :link-bpm :link-peers :sync-enabled?]))
              "Link is off, its tempo and peers forgotten; following its tempo stays selected")
          (is (= 128.0 (bpm)) "the app keeps the tempo it has")
          (testing "connected again: Link can be enabled again, and its tempo is followed again"
            (swap! carabiner assoc-in [:status :link-bpm] 131.0)
            (dispatch {:event/type :timing/carabiner-auto-connect})
            (is (wait/until #(= [true 131.0] ((juxt :carabiner-connected? :link-bpm) (link-state)))))
            (dispatch {:event/type :timing/link-toggle})
            (is (wait/until #(= 131.0 (bpm))))))
        (finally (events/retire!))))))

(defn- close? [a b] (< (Math/abs (- (double a) (double b))) 1e-9))

(deftest beat-correction-test
  (testing "the shorter way round, from the phase now"
    (is (close? 0.3 (link/beat-correction 0.3 {:current 10.0 :settled 10.0})))
    (is (close? -0.2 (link/beat-correction 0.8 {:current 10.0 :settled 10.0})))
    (is (close? 0.03 (link/beat-correction 0.02 {:current 9.99 :settled 9.99})) "across the beat"))
  (testing "within the deadband: nothing"
    (is (nil? (link/beat-correction 0.01 {:current 10.0 :settled 10.0})))
    (is (nil? (link/beat-correction 0.99 {:current 10.0 :settled 10.0}))))
  (testing "gliding onto Link's beat already: nothing"
    (is (nil? (link/beat-correction 0.3 {:current 10.1 :settled 10.3}))))
  (testing "gliding elsewhere: the correction from where the phase is now, as :shift moves the target from there"
    (is (close? 0.2 (link/beat-correction 0.3 {:current 10.1 :settled 10.6})))))

(defn- aligning-state
  [link]
  (update-in (domains/build-initial-state) [:backend :link] merge
             {:carabiner-connected? true :link-enabled? true :sync-enabled? true :beat-sync? true :latency-ms 0}
             link))

(deftest aligning-needs-all-three-test
  (doseq [[why link expected] [["connected, Link on, its tempo followed, Align beats on" {} true]
                               ["Align beats unset is on" {:beat-sync? nil} true]
                               ["Carabiner not connected" {:carabiner-connected? false} false]
                               ["Link disabled" {:link-enabled? false} false]
                               ["its tempo not followed" {:sync-enabled? false} false]
                               ["Align beats with Link off" {:beat-sync? false} false]]]
    (is (= expected (link/aligning? (aligning-state link))) why)))

(deftest phase-query-runs-the-latency-ahead-test
  (is (= 5000 (link/phase-query (aligning-state {}) 5000000)) "the instant, in Link's microseconds")
  (is (= 105000 (link/phase-query (aligning-state {:latency-ms 100}) 5000000))
      "output 100 ms late: Link is asked about 100 ms on")
  (is (nil? (link/phase-query (aligning-state {:beat-sync? false}) 5000000)) "not aligning: no query"))

(deftest beat-offset-is-link-s-phase-against-the-app-s-beats-test
  (let [state (assoc-in (aligning-state {}) [:timing :bpm] 120.0)
        runtime {:t0-ns 0 :global {:accumulated-beats 10.0 :phase-offset 0.0 :phase-offset-target 0.0
                                   :last-frame-time 0.0}}]
    (is (close? 0.3 (link/beat-offset state runtime 0 0.3)))
    (is (close? -0.2 (link/beat-offset state runtime 0 0.8)) "the shorter way round")
    (is (close? 0.3 (link/beat-offset state runtime 100000000 0.5))
        "100 ms on at 120 BPM, the app is at 10.2 beats")
    (is (nil? (link/beat-offset state runtime 0 0.01)) "within the deadband")
    (is (nil? (link/beat-offset state runtime 0 nil)) "no phase from Carabiner (a NaN read as nil)")
    (is (nil? (link/beat-offset state {} 0 0.3)) "the show clock hasn't ticked")))

(deftest read-phase-answer-test
  (is (= {:phase 0.25} (link/read-phase-answer "phase-at-time { :when 5000 :quantum 2.000000 :phase 0.25 }" 5000)))
  (is (= {:phase 0.25} (link/read-phase-answer "phase-at-time { :when 5000 :quantum 2.000000 :phase 1.25 }" 5000))
      "the second beat of the two-beat quantum: the beat's phase is the same")
  (is (= {:phase nil} (link/read-phase-answer "phase-at-time { :when 5000 :quantum 2.000000 :phase ##NaN }" 5000))
      "a NaN phase is no phase, so no correction")
  (is (= :skip (link/read-phase-answer "phase-at-time { :when 4000 :quantum 2.000000 :phase 0.25 }" 5000))
      "an answer to another query")
  (is (= :skip (link/read-phase-answer "status { :peers 1 :bpm 120.0 }" 5000)) "a status line between")
  (doseq [at ["##Inf" "##-Inf" "##NaN" "1e300" "\"5000\""]]
    (is (= :skip (link/read-phase-answer (str "phase-at-time { :when " at " :quantum 2.000000 :phase 0.25 }") 5000))
        (str "a :when of " at " answers no query of ours")))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Carabiner refused the query: bad-quantum"
                        (link/read-phase-answer "bad-quantum" 5000))))

(deftest ^:os-specific the-real-carabiner-answers-the-beat-query-test
  (input-fixtures/with-real-carabiner
    (fn [port]
      (input-fixtures/with-carabiner {:status {:port port}}
        (fn [_]
          (let [{:keys [^java.net.Socket socket] :as q} (#'link/open-query! (Object.))]
            (try
              (is (some? q) "the query connection opens")
              (let [phase (#'link/query-phase! q (quot (System/nanoTime) 1000))]
                (is (some? phase) "Carabiner answers the query rather than refusing it")
                (is (and phase (<= 0.0 phase) (< phase 1.0)) (str "a beat's phase: " phase)))
              (finally (some-> socket .close)))))))))

(defn- with-ticking-clock
  [f]
  (let [t0 (System/nanoTime)
        running (atom true)]
    (reset! show-time/!runtime (-> show-time/initial-runtime
                                   (assoc :t0-ns t0)
                                   (assoc-in [:global :last-frame-time] 0.0)))
    (let [ticker (future
                   (while @running
                     (let [now-ms (/ (- (System/nanoTime) t0) 1e6)]
                       (swap! show-time/!runtime #(:runtime (show-time/step % (state/get-raw-state) nil now-ms))))
                     (Thread/sleep 5)))]
      (try
        (f t0)
        (finally
          (reset! running false)
          (deref ticker 1000 nil)
          (show-time/reset-runtime!))))))

(defn- link-ahead
  [t0 ahead]
  (fn [t-us]
    (+ (* (/ (- (* 1000.0 t-us) t0) 1e9) 2.0) ahead)))

(defn- with-link-beats
  [{:keys [ahead link hold? interval-ms]} f]
  (input-fixtures/with-phase-server
          (fn [server]
            (state/init-state! (update-in (domains/build-initial-state) [:backend :link] merge
                                          {:carabiner-connected? true :link-enabled? true :sync-enabled? true
                                           :beat-sync? true :link-bpm 120.0}
                                          link))
            (with-redefs [link/alignment-interval-ms (or interval-ms 50)]
              (input-fixtures/with-carabiner {:status {:port (:port @server) :link-bpm 120.0 :link-peers 1}}
                      (fn [carabiner]
                        (with-ticking-clock
                          (fn [t0]
                            (swap! server assoc :phase-at (link-ahead t0 (or ahead 0.0)) :hold (when hold? (promise)))
                            (let [app (input-fixtures/app-dispatcher)
                                  sent (atom [])]
                              (try
                                (link/connect! {} (fn [event] (swap! sent conj event) (app event)))
                                (f {:server server :carabiner carabiner :sent sent :app app})
                                (finally
                                  (some-> (:hold @server) (deliver true))
                                  (events/retire!))))))))))))

(defn- corrections [sent] (filterv #(= :timing/align-to-link-beat (:event/type %)) @sent))

(defn- shift-asked [] (get-in (state/get-raw-state) [:playback :requests :shift :offset]))

(deftest a-beat-error-beyond-the-deadband-is-corrected-once-the-short-way-test
  (testing "Link's beats 0.8 of a beat ahead of the app's"
    (with-link-beats {:ahead 0.8}
      (fn [{:keys [server carabiner sent]}]
        (is (wait/until #(seq (corrections sent))) "corrected")
        (is (wait/holds-for 500 #(= 1 (count (corrections sent))))
            "once: the show clock is gliding onto Link's beat, so the checks after it find it settled")
        (let [[{:keys [offset]}] (corrections sent)]
          (is (< (Math/abs (- -0.2 offset)) 0.01) (str "the shorter way round: " offset)))
        (is (< (Math/abs (- -0.2 (or (shift-asked) 0.0))) 0.01) "the show clock moves its phase targets by it (:shift)")
        (is (< 5 (count (:received @server))) "checked all along")
        (is (every? #(str/starts-with? % "phase-at-time ") (:received @server))
            "nothing but queries asked of Carabiner: nothing that changes the session")
        (is (zero? (calls carabiner :beat-at-time)) "nor beat-carabiner's beat-at-time")))))

(deftest a-link-correction-keeps-a-new-cues-glide-test
  (testing "a cue half a beat off, gliding to the beat, when Link's correction comes: both end on Link's beat"
    (with-link-beats {:ahead 0.0}
      (fn [{:keys [server app]}]
        (let [in-step (:phase-at @server)
              off (fn [a b] (let [d (- (double a) (double b))] (Math/abs (- d (Math/rint d)))))
              settles-at (fn [{:keys [accumulated-beats phase-offset-target]}] (+ accumulated-beats phase-offset-target))
              half-a-beat-off (fn [{:keys [global] :as runtime}]
                                (update-in runtime [:runs :r] assoc
                                           :accumulated-beats (- (settles-at global) 0.5)
                                           :phase-offset 0.0
                                           :phase-offset-target 0.5
                                           :last-frame-time (:last-frame-time global)))]
          (app {:event/type :dev/write-state
                :f #(-> %
                        (tg/set-cues {[0 0] {:items [{:type :preset :preset-id :circle :enabled? true}]}})
                        (assoc-in [:playback :active-cues (tg/ck 0 0)] {:run :r}))
                :args []})
          (is (wait/until #(get-in @show-time/!runtime [:runs :r])))
          (swap! show-time/!runtime half-a-beat-off)
          (swap! server assoc :phase-at #(+ (in-step %) 0.7))
          (is (wait/until #(let [{:keys [global runs]} @show-time/!runtime
                                 link-beats (+ 0.7 (* 0.002 (:last-frame-time global)))]
                             (and (< (off (settles-at global) link-beats) 0.03)
                                  (< (off (settles-at (:r runs)) link-beats) 0.03))))
              "the global clock and the cue"))))))

(deftest the-latency-compensation-runs-the-beats-ahead-test
  (with-link-beats {:ahead 0.0 :link {:latency-ms 100}}
    (fn [{:keys [sent]}]
      (is (wait/until #(seq (corrections sent))))
      (is (< (Math/abs (- 0.2 (:offset (first (corrections sent))))) 0.01)
          "output 100 ms late, at 120 BPM: check-beat! asks phase-query's instant, so the beats run 0.2 of a beat ahead of Link's"))))

(deftest no-beat-check-while-the-app-doesnt-align-test
  (testing "Link disabled: aligning-needs-all-three-test has the other gates"
    (with-link-beats {:ahead 0.3 :link {:link-enabled? false}}
      (fn [{:keys [server sent]}]
        (is (wait/holds-for 300 #(and (empty? (:received @server)) (empty? (corrections sent))))
            "nothing asked of Carabiner, and no correction")))))

(deftest a-dropped-connection-stops-the-beat-checks-test
  (with-link-beats {:ahead 0.0}
    (fn [{:keys [server carabiner]}]
      (is (wait/until #(seq (:received @server))) "a query connection, asked on")
      (input-fixtures/drop-carabiner! carabiner)
      (is (wait/until #(= (:clients @server) (:closed @server))) "closed with the connection")
      (let [asked (count (:received @server))]
        (is (wait/holds-for 250 #(= asked (count (:received @server)))) "and no check after it")))))

(deftest release-closes-the-query-connection-test
  (with-link-beats {:ahead 0.0}
    (fn [{:keys [server]}]
      (is (wait/until #(seq (:received @server))))
      (link/release! 1000)
      (is (wait/until #(= (:clients @server) (:closed @server))) "closed by release!")
      (let [asked (count (:received @server))]
        (is (wait/holds-for 250 #(= asked (count (:received @server)))) "and no check runs after it")))))

(deftest release-on-an-interrupted-thread-still-closes-everything-test
  (testing "with a beat check waiting on Carabiner's answer, the thread that releases is interrupted"
    (with-link-beats {:ahead 0.0 :hold? true}
      (fn [{:keys [server carabiner]}]
        (is (wait/until #(seq (:received @server))) "a check's query, its answer held")
        (let [r (devices-kit/on-interrupted-thread #(link/release! 1000) :before 5000)]
          (is (not= :timed-out r))
          (is (nil? (:thrown r)) "release! doesn't throw")
          (is (true? (:interrupted? r)) "and leaves the interrupt for its caller"))
        (is (= [1 1 1] (mapv (partial calls carabiner) [:remove-closed-listener :remove-listener :disconnect]))
            "its listeners removed, and disconnected")
        (is (not (link/holds-connection?)))
        (is (nil? @@#'link/!query) "the query connection is taken out")
        (deliver (:hold @server) true)
        (is (wait/until #(= (:clients @server) (:closed @server))) "and closed")
        (let [asked (count (:received @server))]
          (is (wait/holds-for 250 #(= asked (count (:received @server)))) "and no check runs after it"))))))

(deftest a-stopped-apps-late-beat-correction-is-dropped-test
  (log-test/with-log
    (with-link-beats {:ahead 0.3 :hold? true}
      (fn [{:keys [server]}]
        (is (wait/until #(seq (:received @server))) "a check's query, its answer held")
        (let [successor (input-fixtures/app-dispatcher)]
          (deliver (:hold @server) true)
          (is (wait/until #(log-test/logged? 'laser-show.events.core :info #"dropped :timing/align-to-link-beat"))
              "its correction came back to the stopped app")
          (is (input-fixtures/handled? successor 2000))
          (is (nil? (shift-asked)) "and asked nothing of the show clock"))))))

(deftest a-tempo-change-brings-a-check-soon-test
  (with-link-beats {:ahead 0.0 :interval-ms 60000}
    (fn [{:keys [server carabiner]}]
      (is (wait/holds-for 300 #(empty? (:received @server))) "no check yet: the next is a minute away")
      (input-fixtures/report-status! carabiner {:link-bpm 121.0})
      (is (wait/until #(seq (:received @server))) "Link's tempo changed: checked soon after"))))
