(require '[laser-show.events.core :as events]
         '[laser-show.services.show-clock :as clock]
         '[laser-show.animation.cue-chains :as cc]
         '[laser-show.idn.fake-dac :as fake-dac])

(size! (main-window) 1440 900)
(clock/start!)

(doseq [n ["Stage Left" "Truss Center" "Stage Right"]]
  (events/dispatch! {:event/type :projectors/add-manual :name n :host (str "10.0.0." (count n)) :port 7255})
  (events/flush!)
  (Thread/sleep 5))

(defn m [type min max period] {:type type :active? true :min min :max max :period period})
(defn e [id params] {:effect-id id :enabled? true :id (random-uuid) :params params})
(defn pr*
  ([id params] (pr* id params []))
  ([id params effects] (cc/create-preset-instance id {:params params :effects effects})))
(defn cue [name target & items]
  (cond-> {:items (vec items)}
    name (assoc :name name)
    target (assoc :target target)))

(def demo-cues
  {[0 1] (cue "Rainbow ring" nil
              (pr* :circle {:radius 0.6 :num-points 96}
                   [(e :set-hue {:hue (m :sawtooth 0.0 360.0 4.0)})]))
   [1 1] (cue "Spin star" nil
              (pr* :star {:red 1.0 :green 0.2 :blue 0.8 :outer-radius 0.7 :inner-radius 0.3}
                   [(e :rotation {:angle (m :sawtooth 0.0 360.0 2.0)})]))
   [2 1] (cue "Pulse square" nil
              (pr* :square {:red 0.1 :green 0.9 :blue 1.0}
                   [(e :scale {:x-scale (m :sine 0.4 1.2 1.0) :y-scale (m :sine 0.4 1.2 1.0)})]))
   [3 1] (cue "Comet spiral" nil
              (pr* :spiral {:red 1.0 :green 0.6 :blue 0.0}
                   [(e :trace-fade {:period 1.0 :tail-length 0.4})
                    (e :rotation {:angle (m :sawtooth 0.0 -360.0 4.0)})]))
   [4 1] (cue "Fan sweep" nil
              (pr* :beam-fan {:red 0.2 :green 1.0 :blue 0.3}
                   [(e :rotation {:angle (m :sine -30.0 30.0 2.0)})]))
   [5 1] (cue "Wave colours" nil
              (pr* :wave {:amplitude 0.4 :frequency 3}
                   [(e :set-hue {:hue (m :triangle 180.0 320.0 2.0)})]))
   [0 2] (cue "Left / Right" nil
              (assoc (pr* :triangle {:red 1.0 :green 0.1 :blue 0.1}) :target :auto/left)
              (assoc (pr* :circle {:red 0.1 :green 0.3 :blue 1.0 :radius 0.4}) :target :auto/right))
   [1 2] (cue "Odd / Even" nil
              (assoc (pr* :horizontal-line {:red 1.0 :green 1.0 :blue 0.0}
                          [(e :translate {:y (m :sine -0.5 0.5 1.0)})]) :target :auto/odd)
              (assoc (pr* :beam-fan {:red 0.0 :green 1.0 :blue 1.0}) :target :auto/even))
   [2 2] (cue "Double star" nil
              (pr* :star {:red 1.0 :green 1.0 :blue 1.0 :outer-radius 0.8}
                   [(e :rotation {:angle (m :sawtooth 0.0 360.0 8.0)})])
              (pr* :circle {:red 1.0 :green 0.0 :blue 0.6 :radius 0.3}))})

(doseq [[cell chain] demo-cues]
  (events/write-state! assoc-in [:chains :cue-chains cell] chain))

(def pids (vec (sort (keys (state [:projectors])))))
(events/write-state! assoc-in [:config :preview :grid-cells]
                     [{:target nil}
                      {:target (keyword "auto.laser" (name (pids 0)))}
                      {:target (keyword "auto.laser" (name (pids 1)))}
                      {:target (keyword "auto.laser" (name (pids 2)))}])

(def dacs (into {} (for [id pids] [id (fake-dac/start! {:keep 30})])))
(doseq [[id d] dacs]
  (events/write-state! update-in [:projectors id] assoc :host "127.0.0.1" :port (:port d)))
(events/dispatch! {:event/type :idn/start-multi-streaming})
(events/flush!)
(Thread/sleep 1500)

(events/dispatch! {:event/type :vibe/make-from-rows})
(events/flush!)

(click! "#grid-tab")
(doseq [[c r] [[1 1] [0 2]]]
  (events/dispatch! {:event/type :grid/trigger-cell :col c :row r}))
(events/flush!)
(Thread/sleep 1200)
[(mapv (fn [id] (state [:projectors id :name])) pids)
 (keys (state [:backend :streaming :status :projectors]))
 (count (state [:vibes]))]
