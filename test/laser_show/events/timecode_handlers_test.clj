(ns laser-show.events.timecode-handlers-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.handlers :as handlers]
            [laser-show.state.domains :as domains]))

(defn- handle [state event] (handlers/handle-event (assoc event :state state)))

(defn- base
  ([] (base {}))
  ([timecode] (update-in (domains/build-initial-state) [:config :timecode] merge timecode)))

(defn- tc-config [effects] (get-in effects [:state :config :timecode]))

(deftest set-source-opens-and-closes-ltc-test
  (testing "picking LTC with an input saved opens it"
    (let [fx (handle (base {:ltc {:device "USB Audio" :channel 1}}) {:event/type :timecode/set-source :source :ltc})]
      (is (= :ltc (:source (tc-config fx))))
      (is (= {:device "USB Audio" :channel 1} (dissoc (:input/ltc-open fx) :request-id)))
      (is (= (get-in fx [:state :backend :input :ltc :requests :line]) (:request-id (:input/ltc-open fx))))
      (is (= (get-in fx [:state :backend :input :ltc :requests :list]) (:request-id (:input/ltc-list fx)))
          "and lists the audio inputs")))
  (testing "picking LTC with no input saved opens nothing"
    (let [fx (handle (base) {:event/type :timecode/set-source :source :ltc})]
      (is (= :ltc (:source (tc-config fx))))
      (is (nil? (:input/ltc-open fx)))))
  (testing "leaving LTC closes the line"
    (let [fx (handle (base {:source :ltc :ltc {:device "USB Audio" :channel 0}}) {:event/type :timecode/set-source :source :mtc})]
      (is (= :mtc (:source (tc-config fx))))
      (is (some? (:request-id (:input/ltc-close fx))))))
  (testing "an unknown source changes nothing"
    (is (= {} (handle (base) {:event/type :timecode/set-source :source :sacn}))))
  (testing "the LTC input and channel are saved, and reopen while LTC is the source"
    (let [fx (handle (base {:source :ltc :ltc {:device "A" :channel 0}}) {:event/type :timecode/set-ltc-device :device "B"})]
      (is (= {:device "B" :channel 0} (:ltc (tc-config fx))))
      (is (= {:device "B" :channel 0} (dissoc (:input/ltc-open fx) :request-id))))
    (let [fx (handle (base {:source :mtc :ltc {:device "A" :channel 0}}) {:event/type :timecode/set-ltc-channel :channel 1})]
      (is (= {:device "A" :channel 1} (:ltc (tc-config fx))))
      (is (nil? (:input/ltc-open fx)) "not while MTC is the source"))
    (is (= {} (handle (base) {:event/type :timecode/set-ltc-channel :channel -1})) "a channel isn't negative")
    (is (= {} (handle (base) {:event/type :timecode/set-ltc-channel :channel 1.5}))))
  (testing "the MTC input: a name, or nil for any"
    (is (= "IAC Bus 1" (:mtc-input (tc-config (handle (base) {:event/type :timecode/set-mtc-input :device "IAC Bus 1"}))))))
  (is (nil? (:mtc-input (tc-config (handle (base {:mtc-input "X"}) {:event/type :timecode/set-mtc-input :device nil})))))
  (testing "Refresh lists the inputs"
    (let [fx (handle (base) {:event/type :timecode/refresh-ltc})]
      (is (= (get-in fx [:state :backend :input :ltc :requests :list]) (:request-id (:input/ltc-list fx))))
      (is (nil? (:input/ltc-open fx)) "and opens nothing while LTC isn't the source")))
  (testing "with LTC the source, Refresh also reopens the saved line: an unplugged input comes back"
    (let [fx (handle (base {:source :ltc :ltc {:device "USB Audio" :channel 1}}) {:event/type :timecode/refresh-ltc})]
      (is (some? (:input/ltc-list fx)))
      (is (= {:device "USB Audio" :channel 1} (dissoc (:input/ltc-open fx) :request-id))))))

(deftest offset-and-freewheel-clamp-test
  (doseq [[event k expected] [[{:event/type :timecode/set-offset :value 40} :offset-ms 40]
                              [{:event/type :timecode/set-offset :value -9000} :offset-ms -500]
                              [{:event/type :timecode/set-offset :value 12.6} :offset-ms 13]
                              [{:event/type :timecode/set-freewheel :value 2000} :freewheel-ms 2000]
                              [{:event/type :timecode/set-freewheel :value 100} :freewheel-ms 500]
                              [{:event/type :timecode/set-freewheel :value 60000} :freewheel-ms 5000]]]
    (is (= expected (k (tc-config (handle (base) event)))) (pr-str event)))
  (testing "a value that isn't a finite number changes nothing"
    (doseq [bad [##NaN ##Inf "40" nil]]
      (is (= {} (handle (base) {:event/type :timecode/set-offset :value bad})) (pr-str bad))
      (is (= {} (handle (base) {:event/type :timecode/set-freewheel :value bad})) (pr-str bad)))))

(deftest sync-after-open-reopens-the-saved-line-test
  (testing "the show's LTC source and input open its line (start-up, New, Open)"
    (let [fx (handle (base {:source :ltc :ltc {:device "USB Audio" :channel 1}}) {:event/type :timecode/sync :opened? true})]
      (is (= {:device "USB Audio" :channel 1} (dissoc (:input/ltc-open fx) :request-id)))))
  (testing "any other source, or no input saved, closes the line open"
    (doseq [tc [{:source :mtc :ltc {:device "USB Audio" :channel 1}} {:source :ltc :ltc {:device nil :channel 0}}]]
      (let [fx (handle (assoc-in (base tc) [:backend :input :ltc :open] {:device "USB Audio" :channel 1}) {:event/type :timecode/sync})]
        (is (nil? (:input/ltc-open fx)))
        (is (some? (:input/ltc-close fx))))))
  (testing "with none open or asked for, it asks the worker for nothing"
    (is (= #{:state} (set (keys (handle (base) {:event/type :timecode/sync}))))))
  (testing "a saved channel that isn't a whole number from 0 opens channel 0"
    (let [fx (handle (base {:source :ltc :ltc {:device "USB Audio" :channel ##NaN}}) {:event/type :timecode/sync})]
      (is (= 0 (:channel (:input/ltc-open fx)))))))

(deftest stale-ltc-results-are-ignored-test
  (let [fx1 (handle (base {:ltc {:device "A" :channel 0}}) {:event/type :timecode/set-source :source :ltc})
        first-id (:request-id (:input/ltc-open fx1))
        fx2 (handle (:state fx1) {:event/type :timecode/set-ltc-device :device "B"})
        second-id (:request-id (:input/ltc-open fx2))
        s (:state fx2)]
    (testing "the first open's answer, after a second was asked, is dropped"
      (is (= {} (handle s {:event/type :timecode/ltc-opened :request-id first-id :device "A" :channel 0}))))
    (testing "the latest is taken: what is open, and its error"
      (let [s2 (:state (handle s {:event/type :timecode/ltc-opened :request-id second-id :device nil :channel 0
                                  :error "Could not open the audio input B"}))]
        (is (= {:open nil :error "Could not open the audio input B"}
               (select-keys (get-in s2 [:backend :input :ltc]) [:open :error])))
        (is (nil? (get-in s2 [:backend :input :ltc :requests :line])) "answered")))
    (testing "a listing answers only its own request"
      (let [fx (handle s {:event/type :timecode/refresh-ltc})
            id (:request-id (:input/ltc-list fx))]
        (is (= {} (handle (:state fx) {:event/type :timecode/ltc-listed :request-id (random-uuid) :devices [{:name "X" :channels 1}]})))
        (is (= [{:name "X" :channels 1}]
               (get-in (handle (:state fx) {:event/type :timecode/ltc-listed :request-id id :devices [{:name "X" :channels 1}]})
                       [:state :backend :input :ltc :devices])))))
    (testing "closed: nothing open"
      (let [fx (handle s {:event/type :timecode/set-source :source :mtc})
            id (:request-id (:input/ltc-close fx))]
        (is (= {:open nil :error nil}
               (select-keys (get-in (handle (:state fx) {:event/type :timecode/ltc-closed :request-id id}) [:state :backend :input :ltc])
                            [:open :error])))))))
