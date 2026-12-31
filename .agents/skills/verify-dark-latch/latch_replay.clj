(ns latch-replay
  "Replays verify-dark-latch's findings on the real code: presses through
   latching, each queued and handled in the trace's order by event-handler,
   ticks by show-clock/tick!, frames by the projector's own frame provider.
   No engine, socket or device. The command is in the skill's SKILL.md."
  (:require [laser-show.animation.frame :as frame]
            [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.events.core :as events]
            [laser-show.events.latching :as latching]
            [laser-show.input.midi-clock :as midi-clock]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.vibes.engine :as engine]))

(def ^:private !hand (atom {}))
(def ^:private !queue (atom clojure.lang.PersistentQueue/EMPTY))
(def ^:private !jobs (atom []))

(def ^:private estop {:event/type :vibe/press :role :estop})
(def ^:private clear {:event/type :vibe/release :role :estop})
(def ^:private blackout {:event/type :vibe/press :role :blackout})
(def ^:private start {:event/type :transport/play})
(def ^:private stream {:event/type :idn/start-multi-streaming})
(def ^:private stop {:event/type :idn/stop-multi-streaming})

(defn- press! [thread event at-ms]
  ((latching/latching #(swap! !hand assoc thread %)) (assoc event :input-time at-ms)))

(defn- queue! [thread]
  (swap! !queue conj (get @!hand thread))
  (swap! !hand dissoc thread))

(defn- press-and-queue! [thread event at-ms]
  (press! thread event at-ms)
  (queue! thread))

(defn- handle-all! []
  (while (peek @!queue)
    (let [event (peek @!queue)]
      (swap! !queue pop)
      (events/event-handler event))))

(defn- tick! []
  (show-clock/tick! (System/nanoTime)))

(defn- say [provider label]
  (let [out (provider)
        {:keys [estop? blackout?]} (:vibe-runtime (state/get-raw-state))]
    (println (format "  %-58s lit points: %4d  latch %-3s E-STOP %-3s BLACKOUT %-3s playing %s"
                     label
                     (count (remove #(frame/blanked-at? out %) (range (frame/n out))))
                     (if (dark-latch/engaged?) "on" "off") (if estop? "on" "off") (if blackout? "on" "off")
                     (get-in (state/get-raw-state) [:playback :playing?])))))

(defn- fresh! []
  (dark-latch/release! (dark-latch/generation))
  (reset! !hand {})
  (reset! !queue clojure.lang.PersistentQueue/EMPTY)
  (reset! !jobs [])
  (state/init-state! (-> (persistent/default-show-state (domains/build-initial-state))
                         (assoc :projectors {:p {:name "P" :enabled? true :zone-groups [:all]}})
                         (assoc-in [:backend :streaming :running?] true)))
  (events/event-handler {:event/type :grid/trigger-cell :col 0 :row 0})
  (dotimes [_ 3] (tick!))
  (#'me/create-projector-frame-provider :p))

(defn- fl1 []
  (println "FL1, DarkFromEstop: a BLACKOUT on another thread is queued between E-STOP's latch and its event")
  (let [p (fresh!)]
    (say p "the show plays")
    (press! :fx estop 1000)
    (say p "PressEstop (engaged, its event not queued yet)")
    (press-and-queue! :input blackout 1001)
    (press-and-queue! :input start 1002)
    (handle-all!)
    (say p "PressBlackout, PressStart: queued and handled")
    (tick!)
    (say p "TickReads … TickReleases: AskLatch, ReadLatest")
    (queue! :fx)
    (handle-all!)
    (say p "E-STOP's event, queued and handled")
    (tick!)
    (say p "the next tick")))

(defn- fl2 []
  (println "FL2, DarkAfterClear: E-STOP, and its hold, wait in a busy event queue and are handled together")
  (let [p (fresh!)]
    (press-and-queue! :fx estop 1000)
    (press-and-queue! :fx estop 2000)
    (tick!)
    (press-and-queue! :fx clear (+ 2000 engine/clear-hold-ms))
    (say p "all three queued, a tick of the old state published")
    (handle-all!)
    (say p "HandleClear, EventReleases: AskLatch, ReadLatest")
    (tick!)
    (say p "the next tick")))

(defn- fl3 []
  (println "FL3, DarkFromBlackoutInOrder: BLACKOUT, then Stream, before a tick")
  (let [p (fresh!)]
    (press-and-queue! :fx stop 900)
    (handle-all!)
    (tick!)
    (press-and-queue! :fx blackout 1000)
    (press-and-queue! :fx stream 1010)
    (handle-all!)
    (say p "HandleStream, EventReleases: AskLatch, ReadLatest")
    (tick!)
    (say p "the next tick")))

(defn- fl4 []
  (println "FL4, DarkFromStop: Stop streaming, BLACKOUT and a start, before the output runtime stops the engines")
  (let [p (fresh!)]
    (press-and-queue! :fx stop 1000)
    (handle-all!)
    (say p "Stop streaming handled")
    (press-and-queue! :input blackout 1100)
    (press-and-queue! :input start 1200)
    (handle-all!)
    (tick!)
    (say p (str "AskLatch, ReadLatest, with the engines' " (pr-str @!jobs) " not run yet"))))

(defn- fl5 []
  (println "FL5, LightComesBack: two BLACKOUTs at once, queued in the other order")
  (let [p (fresh!)]
    (press! :fx blackout 1000)
    (press! :input blackout 1000)
    (queue! :input)
    (queue! :fx)
    (press-and-queue! :fx start 2000)
    (handle-all!)
    (dotimes [_ 100] (tick!))
    (say p "Play, 100 ticks later")
    (press-and-queue! :fx blackout 3000)
    (press-and-queue! :fx start 4000)
    (handle-all!)
    (tick!)
    (say p "one more BLACKOUT, then Play")))

(defn- fl6 []
  (println "FL6, BlackoutHoldsShow: an MMC Play that came just before BLACKOUT")
  (let [p (fresh!)]
    (events/event-handler {:event/type :timing/midi-clock-sync :setting :mmc? :enabled? true})
    (events/event-handler {:event/type :transport/stop})
    (dotimes [_ 3] (tick!))
    (say p "stopped")
    (midi-clock/on-mmc! :play)
    (press-and-queue! :fx blackout 1000)
    (handle-all!)
    (say p "MMC Play, then BLACKOUT handled")
    (tick!)
    (say p "TickReports, HandleStart")
    (tick!)
    (say p "the next tick")))

(defn -main []
  (with-redefs [output-runtime/submit-sync! (fn [& _] (swap! !jobs conj :sync))
                output-runtime/submit-stop! (fn [& _] (swap! !jobs conj :stop))]
    (fl1) (fl2) (fl3) (fl4) (fl5) (fl6))
  (dark-latch/release! (dark-latch/generation))
  (System/exit 0))
