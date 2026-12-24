(ns laser-show.vibes.watchdog-test
  "A role held :max-hold-secs (60 s here) or longer is let go of as stuck:
   HIT, ACCENT and FLASH by the show clock's pulse view, VIBE by the wall
   clock."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.alloc :as alloc]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.vibes.engine :as engine]
            [laser-show.vibes.watchdog :as watchdog]))

(defn- starter []
  (assoc-in (vibe-starter/state) [:config :vibes :settings :hit-taps-tempo?] false))

(defn- press [state role t] (:state (engine/press state {:role role :time t})))
(defn- release [state role t] (:state (engine/release state {:role role :time t})))

(defn- report [role] {:event/type :vibe/release :role role :reason :watchdog})

(defn- c-report
  [state role]
  (assoc (report role) :pulse (get-in state [:playback :pulses role :id])))

(defn- c-aged
  [role ms]
  {role {:held? true :ms (double ms)}})

(defn- handle
  [state rep t]
  (:state (engine/release state (assoc rep :time t))))

(defn- rt [state & ks] (get-in state (into [:vibe-runtime] ks)))
(defn- intent [state cell] (get-in state [:playback :active-cues cell]))

(deftest stuck-hold-is-released-test
  (let [held (press (starter) :hit 1000)
        {:keys [cell run]} (rt held :voices :hit)]
    (testing "HIT (:decay) held 59 s: nothing"
      (is (nil? (watchdog/due held 60000 (c-aged :hit 59000)))))
    (testing "held 60 s or more: one report"
      (is (= [(c-report held :hit)] (watchdog/due held 61000 (c-aged :hit 60000))))
      (is (= [(c-report held :hit)] (watchdog/due held 62000 (c-aged :hit 61000))) "every tick, until app state has heard it"))
    (testing "handled: the hold ends as a cut, and the pad says why"
      (let [s (handle held (c-report held :hit) 61000)]
        (is (nil? (rt s :held :hit)))
        (is (nil? (intent s cell)) "held a minute: the cue stops, as a long hold's release does")
        (is (not= run (get-in s [:playback :active-cues cell :run])))
        (is (false? (get-in s [:playback :pulses :hit :held?])) "its pulse is let go")
        (is (= {:role :hit :why :stuck-key} (rt s :problem)))
        (is (nil? (watchdog/due s 70000 (c-aged :hit 69000))) "nothing more to report")))
    (testing "FLASH held 61 s: the flash ends, and what its solo flash stepped aside comes back"
      (let [s (-> (starter)
                  (assoc-in [:config :vibes :library :vibe-1 :hit :mode] :sustain)
                  (press :hit 1000) (release :hit 1050)
                  (press :flash 2000))
            hit-cell (get-in s [:vibe-runtime :duck :hit :cell])]
        (is (some? hit-cell) "the solo flash stepped the HIT aside")
        (is (= [(c-report s :flash)] (watchdog/due s 62000 (c-aged :flash 60000))))
        (let [s' (handle s (c-report s :flash) 62000)]
          (is (nil? (rt s' :voices :flash)))
          (is (nil? (intent s' [6 0])) "the flash cue stops")
          (is (some? (intent s' hit-cell)) "the HIT it stepped aside plays again")
          (is (= {:role :flash :why :stuck-key} (rt s' :problem))))))
    (testing "VIBE held 61 s: let go of without a lock or a switch"
      (let [s (press (starter) :vibe 1000)
            s' (handle s (report :vibe) 62000)]
        (is (= [(report :vibe)] (watchdog/due s 62000 nil)))
        (is (nil? (rt s' :held :vibe)))
        (is (= :active (rt s' :rotation)) "a minute is a hold, but a stuck key doesn't lock")
        (is (= (rt s :current) (rt s' :current)) "nor switch")
        (is (= {:role :vibe :why :stuck-key} (rt s' :problem)))))
    (testing "the limit is the project's :max-hold-secs; one that is no finite positive number is 60"
      (let [at (fn [secs] (assoc-in held [:config :vibes :settings :max-hold-secs] secs))]
        (is (= [(c-report held :hit)] (watchdog/due (at 10) 11000 (c-aged :hit 10000))))
        (is (nil? (watchdog/due (at 10) 11000 (c-aged :hit 9999))))
        (is (nil? (watchdog/due (at "10") 11000 (c-aged :hit 10000))))
        (is (nil? (watchdog/due (at 0) 11000 (c-aged :hit 10000))))
        (doseq [bad [##Inf ##NaN]]
          (is (= [(c-report held :hit)] (watchdog/due (at bad) 61000 (c-aged :hit 60000)))
              (str bad " from a hand-edited file is no limit: the default")))
        (is (= [(c-report held :hit)] (watchdog/due (update-in held [:config :vibes :settings] dissoc :max-hold-secs) 61000 (c-aged :hit 60000)))
            "a project without the setting")))))

(deftest sustain-is-not-a-hold-test
  (testing "a :sustain HIT let go of plays for 5 minutes: no key is down"
    (let [s (-> (starter)
                (assoc-in [:config :vibes :library :vibe-1 :hit :mode] :sustain)
                (press :hit 1000) (release :hit 1050))]
      (is (some? (intent s (rt s :voices :hit :cell))))
      (is (nil? (watchdog/due s (+ 1000 (* 5 60000)) {:hit {:held? false :ms 300000.0}}))))))

(deftest released-once-test
  (let [held (press (starter) :hit 1000)
        rep (c-report held :hit)
        s (handle held rep 61000)]
    (is (nil? (rt s :held :hit)))
    (testing "the same report again, as the clock sends it after 250 ms while the agent is behind"
      (is (= s (handle s rep 61300))))
    (testing "a late one, for a hold that ended and began again since: the new hold stays"
      (let [again (-> held (release :hit 61000) (press :hit 61100))]
        (is (= again (handle again rep 61200)))))
    (testing "one that names no press, as before the pulse view timed HIT: nothing"
      (is (= held (handle held (report :hit) 61000))))))

(deftest other-roles-untouched-test
  (let [s (-> (starter) (press :hit 1000) (press :accent 52000))
        accent (rt s :voices :accent)]
    (is (= [(c-report s :hit)] (watchdog/due s 61000 (merge (c-aged :hit 60000) (c-aged :accent 9000))))
        "ACCENT, held 9 s, isn't reported")
    (let [s' (handle s (c-report s :hit) 61000)]
      (is (nil? (rt s' :held :hit)))
      (is (= {:at 52000 :src :input} (rt s' :held :accent)) "ACCENT's hold stays")
      (is (= accent (rt s' :voices :accent)))
      (is (some? (intent s' (:cell accent))) "and its cue plays on"))))

(deftest a-press-that-played-nothing-is-a-hold-too-test
  (testing "an effects-only HIT holds its pulse only: the clock's pulse view says how long"
    (let [s (-> (starter)
                (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [])
                (press :hit 1000))
          id (get-in s [:playback :pulses :hit :id])
          rep (assoc (report :hit) :pulse id)]
      (is (nil? (rt s :held :hit)) "the engine holds nothing")
      (is (true? (get-in s [:playback :pulses :hit :held?])))
      (is (nil? (watchdog/due s 61000 {:hit {:held? true :ms 59000.0}})))
      (is (= [rep] (watchdog/due s 61000 {:hit {:held? true :ms 60000.0}})))
      (is (nil? (watchdog/due s 61000 nil)) "no pulse view, no pulses judged")
      (let [s' (handle s rep 61000)]
        (is (false? (get-in s' [:playback :pulses :hit :held?])))
        (is (= {:role :hit :why :stuck-key} (rt s' :problem))))
      (testing "a report for an earlier press of the same key changes nothing"
        (let [again (-> s (release :hit 2000) (press :hit 2100))]
          (is (= again (handle again rep 61000))))))))

(deftest a-wall-clock-step-neither-hides-nor-hastens-a-stuck-key-test
  (testing "HIT, ACCENT and FLASH: their press's age on the show clock (the pulse view), whatever the wall clock says"
    (doseq [role [:hit :accent :flash]]
      (testing (name role)
        (let [held (press (starter) role 1000)
              rep (assoc (report role) :pulse (get-in held [:playback :pulses role :id]))
              back (- 62000 (* 3600 1000))]
          (is (= :input (rt held :held role :src)))
          (is (= [rep] (watchdog/due held back {role {:held? true :ms 61000.0}}))
              "the wall clock stepped back an hour, the press 61 s old: due")
          (is (nil? (watchdog/due held (+ 1000 120000) {role {:held? true :ms 59000.0}}))
              "stepped on two minutes, the press 59 s old: not yet")
          (is (nil? (watchdog/due held 62000 nil)) "no pulse view, nothing judged")
          (is (watchdog/stuck? held rep back) "the report's press, still held, is stuck at any time")
          (let [s (handle held rep back)]
            (is (nil? (rt s :held role)))
            (is (= {:role role :why :stuck-key} (rt s :problem)))
            (is (false? (get-in s [:playback :pulses role :held?]))))))))
  (testing "VIBE, which lights nothing, keeps the wall clock: its :at"
    (let [held (press (starter) :vibe 1000)]
      (is (= [(report :vibe)] (watchdog/due held 62000 {:vibe {:held? true :ms 1.0}})))
      (is (nil? (watchdog/due held (- 62000 (* 3600 1000)) nil))))))

(deftest a-hold-is-timed-whoever-pressed-its-role-last-test
  (testing "a pad holds HIT; an input's press then plays nothing (Effects only), so its pulse is the input's"
    (let [held (:state (engine/press (starter) {:role :hit :time 1000 :src :pad}))
          pressed (-> held
                      (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [])
                      (engine/press {:role :hit :time 2000 :src :input})
                      :state)]
      (is (= :pad (rt pressed :held :hit :src)))
      (is (= {:held? true :src :input} (select-keys (get-in pressed [:playback :pulses :hit]) [:held? :src])))
      (doseq [[what s] [["the input's keys retired" (:state (engine/release-all pressed {:only :input :roles #{:hit} :time 3000}))]
                        ["the input's key's binding gone" (engine/release-unbound pressed {{:source :midi :channel 0 :note 36} {:type :vibe :role :hit}} 3000)]]]
        (testing (str what ": the pad holds HIT still, and so its pulse is held, which the watchdog times")
          (is (= :pad (rt s :held :hit :src)))
          (is (true? (get-in s [:playback :pulses :hit :held?])))
          (is (= [(c-report s :hit)] (watchdog/due s 62000 (c-aged :hit 60000))))
          (testing "and the pad's release lets go of both"
            (let [s' (:state (engine/release s {:role :hit :time 4000 :src :pad}))]
              (is (nil? (rt s' :held :hit)))
              (is (false? (get-in s' [:playback :pulses :hit :held?]))))))))))

(deftest a-while-held-cell-is-timed-from-the-tick-that-saw-its-press-test
  (let [k {:source :osc :id "/push"}
        toggled {:source :osc :id "/toggle"}
        held (-> (starter)
                 (assoc-in [:trigger-runtime :activations]
                           {k {:type :trigger-cue :target [:cue 1] :behavior :momentary :at 5000}
                            toggled {:type :trigger-cue :target [:cue 2]}}))
        seen (watchdog/held-since nil held 100.0)
        report {:event/type :trigger/expire :key k :at 5000}]
    (is (= {k {:at 5000 :ms 100.0}} seen) "a toggled cue's key holds nothing")
    (is (= seen (watchdog/held-since seen held 40000.0)) "the same press keeps its first tick")
    (is (nil? (watchdog/due-holds held seen 60099.0)))
    (is (= [report] (watchdog/due-holds held seen 60100.0)) "60 s on the show clock, whatever the press's own stamp")
    (testing "released and pressed again: a new hold"
      (let [again (assoc-in held [:trigger-runtime :activations k :at] 9000)]
        (is (= {k {:at 9000 :ms 50000.0}} (watchdog/held-since seen again 50000.0)))))
    (is (= {} (watchdog/held-since seen (starter) 50000.0)))
    (testing "the limit is the vibe keys' setting; a bad one is the default"
      (is (= [report] (watchdog/due-holds (assoc-in held [:config :vibes :settings :max-hold-secs] 10) seen 10100.0)))
      (doseq [bad [##NaN "10" 0 nil]]
        (is (nil? (watchdog/due-holds (assoc-in held [:config :vibes :settings :max-hold-secs] bad) seen 60099.0)) (pr-str bad))))))

(deftest due-allocates-nothing-when-idle-test
  (testing "the clock asks on every tick: while no key is down, the check allocates nothing
            (bytes this thread allocated over 10,000 calls, a count, not a timing)"
    (doseq [[what state] [["a new project" (starter)]
                          ["a :sustain HIT playing, let go of" (-> (starter)
                                                                   (assoc-in [:config :vibes :library :vibe-1 :hit :mode] :sustain)
                                                                   (press :hit 1000) (release :hit 1050))]
                          ["presses let go of" (-> (starter) (press :hit 1000) (release :hit 1050) (press :flash 2000) (release :flash 2050))]]]
      (is (nil? (watchdog/due state 1000000 {:hit {:held? false :ms 1.0}})) what)
      (dotimes [_ 100]
        (watchdog/due state 1000000 nil)
        (watchdog/due-holds state (watchdog/held-since {} state 1000.0) 1000.0))
      (alloc/allocated-bytes)
      (let [before (alloc/allocated-bytes)]
        (dotimes [_ 10000]
          (watchdog/due state 1000000 nil)
          (watchdog/due-holds state (watchdog/held-since {} state 1000.0) 1000.0))
        (let [bytes (- (alloc/allocated-bytes) before)]
          (is (< bytes 4096) (str what ": " bytes " bytes")))))))
