(ns laser-show.perf.scorecard-test
  "The allocation scorecard: bytes this thread allocates per call on the hot
   path (a count, not a timing), each metric warmed 3,000 calls then averaged
   over 500, in a JVM of its own with escape analysis off, against
   scorecard.edn. A metric fails above its baseline × 1.15 and below × 0.85.
   Run it alone: clj -M:<platform>:test scorecard"
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.animation.presets :as presets]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.projector :as projector-handlers]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.input.store :as store]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.alloc :as alloc]
            [laser-show.test-support.rigs :as rigs]
            [laser-show.timeline.model :as model])
  (:import [java.io File]
           [java.util Map]
           [java.util.concurrent TimeUnit]))

(def ^:private baseline-file "test/laser_show/perf/scorecard.edn")

(def ^:private ^:const warm-up 3000)
(def ^:private ^:const measured 500)

(def ^:private counting-jvm-opts
  ["-XX:-DoEscapeAnalysis" "-XX:+UseSerialGC" "-Xmx1g"
   "-Djavafx.enablePreview=true" "-Djavafx.suppressPreviewWarning=true" "--enable-native-access=ALL-UNNAMED"
   "-Dglass.platform=headless" "-Dprism.order=sw" "-Djava.awt.headless=true"])

(defn- bytes-per-call
  ^double [f]
  (dotimes [i warm-up] (f i))
  (let [before (alloc/allocated-bytes)]
    (dotimes [i measured] (f (+ warm-up i)))
    (/ (- (alloc/allocated-bytes) before) (double measured))))

(defn- circle-frame
  [n]
  (frame/from-vectors
   (for [i (range n)]
     (let [a (* 2.0 Math/PI (/ i (double n)))]
       [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) 1.0 0.6 0.2]))))

(defn- dark-start
  [f]
  (frame/from-vectors (update (frame/->vectors f) 0 #(into (subvec % 0 2) [0.0 0.0 0.0]))))

(defn- drive
  [lo hi]
  {:type :midi :channel 1 :cc 7 :min lo :max hi})

(def ^:private input-values {[:midi 0 7] 0.7})

(defn- effect [n effect-id params]
  {:id (java.util.UUID. 0 n) :effect-id effect-id :enabled? true :params params})

(def ^:private four-effects
  [(effect 1 :intensity {:amount (drive 1.0 2.0)})
   (effect 2 :scale {:x-scale (drive 1.0 1.3) :y-scale (drive 1.0 1.3)})
   (effect 3 :rotation {:angle (drive 0.0 25.0)})
   (effect 4 :hue-shift {:degrees (drive 0.0 40.0)})])

(defn- points-floor
  [n]
  {:bytes (* 40 n) :what (format "%,d points × 5 doubles" n)})

(defn- chain [fx]
  (output-errors/clear!)
  (let [frame (circle-frame 1000)
        chain {:effects fx}
        ctx (assoc (cue-timing/get-global-timing-context (cue-timing/reset-global-clock {}) 120.0) :input-values input-values)
        out (effects/apply-effect-chain frame chain ctx)]
    {:bytes (bytes-per-call (fn [_] (effects/apply-effect-chain frame chain ctx)))
     :floor (points-floor (count out))
     :changed? (not= frame out)
     :frame? (frame/frame? out)
     :errors (output-errors/snapshot)}))

(defn- encode []
  (let [frame (dark-start (circle-frame 1000))
        enc (stream/encoder output-config/standard-config 0 stream/DEFAULT_SERVICE_ID stream/SERVICE_MODE_GRAPHIC_DISCRETE)
        buf (stream/create-packet-buffer hello/HEADER_SIZE)
        sanitized? (identical? frame (frame-rules/sanitize-frame frame))
        encode (fn [_]
                 (stream/write-message! buf enc (frame-rules/sanitize-frame frame) hello/HEADER_SIZE 1000 40040 false false false)
                 (hello/put-packet-header! buf hello/CMD_RT_CHANNEL_MESSAGE 0 1))]
    {:bytes (bytes-per-call encode)
     :floor {:bytes 0 :what "nothing: the session's buffer is written in place"}
     :kept? sanitized?}))

(defn- cue
  [n]
  {:items [{:id (java.util.UUID. 1 n) :type :preset :preset-id :circle :enabled? true
            :params {:num-points 999}
            :effects [(effect (+ 100 n) :rotation {:angle {:type :sine :min 0.0 :max 360.0 :period 1.0}})]}]})

(def ^:private ^:const tick-ns 16666667)

(defn- tick
  []
  (state/init-state! (-> (domains/build-initial-state)
                         (tg/set-cues (into {} (for [col (range 4)] [[col 0] (cue col)])))
                         (tg/set-fxs {[0 3] {:name "FX set" :active? true :items four-effects}})
                         (assoc-in [:timing :bpm] 120.0)))
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (store/clear-continuous-values!)
  (try
    (doseq [[k v] input-values] (store/set-continuous-value! k v))
    (doseq [col (range 4)]
      (events/event-handler {:event/type :grid/trigger-cell :col col :row 0}))
    (with-redefs [events/dispatch! (fn [_])]
      (let [per-call (bytes-per-call (fn [i] (show-clock/tick! (* (long i) tick-ns))))
            frames (mapcat (comp vals :zone-frames) (:cues (show-clock/tick! (* (+ warm-up measured) tick-ns))))]
        {:bytes per-call
         :floor (points-floor (reduce + (map count frames)))
         :points (mapv count frames)
         :radius (reduce max 0.0 (for [frame frames [x y] (frame/->vectors frame)] (Math/hypot x y)))
         :errors (output-errors/snapshot)}))
    (finally
      (store/clear-continuous-values!)
      (show-time/reset-runtime!)
      (output-errors/clear!)
      (state/init-state! (domains/build-initial-state)))))

(def ^:private plain-show-id #uuid "00000000-0000-4000-8000-0000000005c0")

(defn- plain-show
  []
  (let [track-ids (mapv #(java.util.UUID. 2 %) (range 4))]
    {:name "Plain" :editor-type :timeline
     :loop {:enabled? true :start 0.0 :duration 50.0}
     :tracks (mapv (fn [id] {:id id :type :track :name "Track" :collapsed? false}) track-ids)
     :items (vec (for [t (range 4) i (range 50)
                       :let [n (+ (* 50 t) i)]]
                   {:id (java.util.UUID. 3 n) :type :preset :preset-id :circle :enabled? true
                    :params {:num-points 99}
                    :track-id (track-ids t) :timeline/start (double i) :timeline/duration 1.0
                    :effects [(effect (+ 1000 n) :rotation {:angle {:type :sine :min 0.0 :max 360.0 :period 1.0}})]}))}))

(defn- takes-show
  []
  (let [show (plain-show)
        take-ids (fn [t] (mapv #(java.util.UUID. 4 (+ (* 10 t) %)) (range 3)))]
    (-> show
        (update :tracks (fn [ts] (vec (map-indexed (fn [t track]
                                                      (assoc track :takes (mapv (fn [k] {:id k :name "Take" :spans [[0.0 50.0]]})
                                                                                (take-ids t))))
                                                    ts))))
        (update :items into (for [[n item] (map-indexed vector (:items show))
                                  :let [t (quot n 50)]
                                  [j k] (map-indexed vector (take-ids t))]
                              (assoc item :id (java.util.UUID. 5 (+ (* 3 n) j)) :take-id k))))))

(defn- param-curves-show
  []
  (let [show (plain-show)
        [t0 t1] (map :id (:tracks show))
        scale {:id (java.util.UUID. 6 1) :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
               :automation {:x-scale (mapv (fn [i] [(double i) (+ 0.6 (* 0.05 (Math/sin (double i))))]) (range 51))}}
        envelope {:angle [[0.0 0.25] [0.5 0.75] [1.0 0.25]]}]
    (-> show
        (update :tracks (fn [ts] (assoc-in ts [2 :effects] [scale])))
        (update :items (fn [items]
                         (mapv #(cond-> % (#{t0 t1} (:track-id %)) (assoc-in [:effects 0 :automation] envelope)) items))))))

(defn- tick-show
  [show]
  (state/init-state! (-> (domains/build-initial-state)
                         (assoc-in [:chains :shows plain-show-id] show)
                         (assoc-in [:timing :bpm] 120.0)))
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (try
    (events/event-handler {:event/type :shows/play :show-id plain-show-id})
    (with-redefs [events/dispatch! (fn [_])]
      (let [per-call (bytes-per-call (fn [i] (show-clock/tick! (* (long i) tick-ns))))
            frames (mapcat (comp vals :zone-frames) (:cues (show-clock/tick! (* (+ warm-up measured) tick-ns))))]
        {:bytes per-call
         :floor (points-floor (reduce + (map count frames)))
         :points (reduce + (map count frames))
         :errors (output-errors/snapshot)}))
    (finally
      (show-time/reset-runtime!)
      (output-errors/clear!)
      (state/init-state! (domains/build-initial-state)))))

(defn- replay-show
  []
  (let [track (java.util.UUID. 7 1)
        rec {:session (java.util.UUID. 7 2) :pass 1}]
    {:name "Replay" :editor-type :timeline
     :loop {:enabled? true :start 0.0 :duration 64.0}
     :tracks [{:id track :type :track :name "Track" :collapsed? false}]
     :master {:automation {:slider-1 (mapv (fn [i] [(* 0.25 i) (+ 0.5 (* 0.25 (Math/sin (* 0.1 i))))]) (range 256))
                           :slider-2 [[0.0 0.2] [32.0 0.9] [64.0 0.2]]}}
     :items (into [(assoc (get-in (cue 0) [:items 0]) :track-id track :timeline/start 0.0 :timeline/duration 64.0)
                   {:id (java.util.UUID. 7 3) :type :fx :name "Punch" :fx/cell (tg/fk 1 1) :fx/beat-offset 0.0 :track-id track
                    :effects [(effect 7 :scale {:x-scale {:type :envelope :active? true :source :hit :min 1.0 :max 1.25
                                                          :attack 0.0 :release 0.5 :curve :exp :hold? false}
                                                :y-scale 1.0})]
                    :timeline/start 0.0 :timeline/duration 64.0 :recorded (assoc rec :vibe :v :by :set)}
                   {:id (java.util.UUID. 7 4) :type :fx :name "Hue" :fx/cell (tg/fk 2 1) :fx/beat-offset 0.0 :track-id track
                    :effects [(effect 8 :hue-shift {:degrees 30.0})]
                    :timeline/start 0.0 :timeline/duration 64.0 :recorded (assoc rec :vibe :v :by :set)}]
                  (for [i (range 64)]
                    {:id (java.util.UUID. 8 i) :type :press :role :hit :track-id track :press {:src :input}
                     :timeline/start (double i) :timeline/duration 0.25 :recorded rec}))}))

(defn- tick-replay
  []
  (state/init-state! (-> (domains/build-initial-state)
                         (assoc-in [:chains :shows plain-show-id] (replay-show))
                         (tg/set-fxs {[0 3] {:name "FX set" :active? true :items four-effects}})
                         (assoc-in [:vibe-runtime :fx-on] [(tg/fk 0 3)])
                         (assoc-in [:timing :bpm] 120.0)))
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (try
    (events/event-handler {:event/type :shows/play :show-id plain-show-id})
    (with-redefs [events/dispatch! (fn [_])]
      (let [per-call (bytes-per-call (fn [i] (show-clock/tick! (* (long i) tick-ns))))
            snapshot (show-clock/tick! (* (+ warm-up measured) tick-ns))
            frames (mapcat (comp vals :zone-frames) (:cues snapshot))]
        {:bytes per-call
         :floor (points-floor (reduce + (map count frames)))
         :points (reduce + (map count frames))
         :replays? (some? (get-in @show-time/!runtime [:replay [:show plain-show-id] :index]))
         :errors (output-errors/snapshot)}))
    (finally
      (show-time/reset-runtime!)
      (output-errors/clear!)
      (state/init-state! (domains/build-initial-state)))))

(defn- tick-recording
  []
  (let [show (assoc-in (plain-show) [:tracks 0 :record :input] #{:hit :fader-1})
        track (get-in show [:tracks 0 :id])
        k [:show plain-show-id]
        hit-run (java.util.UUID. 6 1)
        session {:id (java.util.UUID. 6 2) :show-id plain-show-id :key k :run (java.util.UUID. 6 3) :mode :replace
                 :routes {:hit #{track} :fader-1 #{track}} :start {:t 0 :mode :playing} :live {hit-run (tg/ck 0 0)}
                 :open {} :open-press {} :next-pass 1 :seq0 1 :master-cell (tg/fk 0 3)}
        fader-key [:midi 0 1]
        report {:event/type :recording/pass-ended :session (:id session) :show-id plain-show-id :pass 1
                :span [0.0 16.0] :ended :wrap :last? false :loop? false :offsets {} :samples {}
                :stamps (into {} (map (fn [i] [i (* 0.016 i)])) (range 1000))}]
    (state/init-state! (-> (domains/build-initial-state)
                           (assoc-in [:chains :shows plain-show-id] show)
                           (tg/with-cue [0 0] (cue 0))
                           (tg/with-fx [0 3] {:name "Master" :active? true :items []})
                           (assoc-in [:timing :bpm] 120.0)
                           (assoc-in [:config :input :macro-map] {fader-key :slider-1})
                           (assoc-in [:playback :active-cues] {k {:run (:run session) :timeline? true :start-beat 0.0}
                                                               (tg/ck 0 0) {:run hit-run}})
                           (assoc-in [:playback :playing?] true)
                           (assoc-in [:vibe-runtime :voices :hit] {:cell (tg/ck 0 0) :run hit-run :mode :decay})
                           (assoc-in [:recording :session] session)
                           (assoc-in [:recording :log] [])))
    (show-time/reset-runtime!)
    (swap! show-time/!runtime assoc :recording {:session (:id session) :key k :passes {} :next 2 :stamped-to 0
                                                :closed-ms [[0.0 1.0]] :reports {1 report} :nil-stamps {}})
    (output-errors/clear!)
    (store/clear-continuous-values!)
    (try
      (with-redefs [events/dispatch! (fn [_])]
        (let [per-call (bytes-per-call (fn [i]
                                         (store/set-continuous-value! fader-key (* 0.001 (double (mod (long i) 1000))))
                                         (show-clock/tick! (* (long i) tick-ns))))
              snapshot (show-clock/tick! (* (+ warm-up measured) tick-ns))
              frames (mapcat (comp vals :zone-frames) (:cues snapshot))]
          {:bytes per-call
           :floor (points-floor (reduce + (map count frames)))
           :points (reduce + (map count frames))
           :pass-open? (some? (get-in snapshot [:recording :current]))
           :samples (count (get-in snapshot [:recording :passes (get-in snapshot [:recording :current]) :samples :slider-1]))
           :errors (output-errors/snapshot)}))
      (finally
        (store/clear-continuous-values!)
        (show-time/reset-runtime!)
        (output-errors/clear!)
        (state/init-state! (domains/build-initial-state))))))

(defn- tick-capture
  []
  (let [log (mapv (fn [i] {:seq (inc i) :t 0 :kind :press :role :hit :src :input}) (range 2000))]
    (state/init-state! (-> (domains/build-initial-state)
                           (assoc-in [:chains :shows plain-show-id] (plain-show))
                           (assoc-in [:timing :bpm] 120.0)
                           (assoc-in [:recording :log] log)
                           (assoc-in [:recording :next-seq] 2001)))
    (show-time/reset-runtime!)
    (output-errors/clear!)
    (try
      (events/event-handler {:event/type :shows/play :show-id plain-show-id})
      (with-redefs [events/dispatch! (fn [_])]
        (let [per-call (bytes-per-call (fn [i] (show-clock/tick! (* (long i) tick-ns))))
              frames (mapcat (comp vals :zone-frames) (:cues (show-clock/tick! (* (+ warm-up measured) tick-ns))))]
          {:bytes per-call
           :floor (points-floor (reduce + (map count frames)))
           :points (reduce + (map count frames))
           :stamped-to (get-in @show-time/!runtime [:capture :stamped-to])
           :errors (output-errors/snapshot)}))
      (finally
        (show-time/reset-runtime!)
        (output-errors/clear!)
        (state/init-state! (domains/build-initial-state))))))

(def ^:private b-blocked-zone
  {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.3 -1.0 0.3 -0.5]]})

(def ^:private b-limit-zone
  {:limit [-0.7 -0.7 0.7 0.7] :blocked []})

(def ^:private b-corner-pin
  (effect 5 :corner-pin {:tl-x -0.8 :tl-y 0.9 :tr-x 0.8 :tr-y 0.9 :bl-x -1.0 :bl-y -1.0 :br-x 1.0 :br-y -1.0}))

(defn- b-projector-frame
  [zone chain]
  (output-errors/clear!)
  (let [frame (circle-frame 1000)
        state (cond-> (assoc (domains/build-initial-state)
                             :projectors {:p (cond-> {:name "P" :host "10.0.0.5" :enabled? true}
                                               zone (assoc :safety zone))})
                chain (assoc-in [:chains :projector-effects :p :items] chain))
        tick {:tick 1 :at-ns 0 :playing? true
              :cues [{:cell [0 0] :zone-frames {:all frame}}]
              :projector-ctx (cue-timing/get-global-timing-context (cue-timing/reset-global-clock {}) 120.0)
              :routing (rig/routing (rig/routing-inputs state))
              :engine-inputs (me/engine-inputs state 0)}
        out (#'me/projector-frame :p tick)]
    {:bytes (bytes-per-call (fn [_] (#'me/projector-frame :p tick)))
     :floor (points-floor (count out))
     :points (count out)
     :frame? (frame/frame? out)
     :dark (count (filter (fn [[_ _ r g b]] (and (< (double r) 1e-6) (< (double g) 1e-6) (< (double b) 1e-6))) (frame/->vectors out)))
     :moved? (not= (mapv #(subvec % 0 2) (frame/->vectors frame)) (mapv #(subvec % 0 2) (frame/->vectors out)))
     :errors (output-errors/snapshot)}))

(defn- scorecard-ghost []
  (let [file (ilda-support/load-fixture! "GHOST.ild")
        {:keys [bytes index]} (ilda-store/entry (:sha file))]
    {:data bytes :index index :file file}))

(defn- ilda-decode []
  (let [{:keys [data index]} (scorecard-ghost)
        biggest (apply max-key :records (:frames index))
        frame (ilda/decode-frame data biggest)]
    {:bytes (bytes-per-call (fn [_] (ilda/decode-frame data biggest)))
     :floor (points-floor (count frame))
     :points (count frame)}))

(defn- ilda-frame-hit []
  (let [{:keys [file]} (scorecard-ghost)
        params {:file file :playback :loop :timing :fps :fps 30.0}
        ctx {:time-ms 1000.0 :effective-beats 2.0}
        frame (ilda/ilda-frame params ctx)]
    {:bytes (bytes-per-call (fn [_] (ilda/ilda-frame params ctx)))
     :floor (assoc (points-floor (count frame)) :what (format "a decoded frame's %,d points, which a hit doesn't make" (count frame)))
     :points (count frame)
     :kept? (identical? frame (ilda/ilda-frame params ctx))}))

(defn- tick-ilda []
  (let [{:keys [file]} (scorecard-ghost)]
    (state/init-state! (-> (domains/build-initial-state)
                           (tg/set-cues {[0 0] {:items [{:id (java.util.UUID. 5 1) :type :preset :preset-id :ilda
                                                                            :enabled? true :effects []
                                                                            :params {:file file :playback :loop :timing :fps :fps 30.0}}]}})
                           (assoc-in [:timing :bpm] 120.0)))
    (show-time/reset-runtime!)
    (output-errors/clear!)
    (store/clear-continuous-values!)
    (try
      (events/event-handler {:event/type :grid/trigger-cell :col 0 :row 0})
      (with-redefs [events/dispatch! (fn [_])]
        (let [per-call (bytes-per-call (fn [i] (show-clock/tick! (* (long i) tick-ns))))
              frames (mapcat (comp vals :zone-frames) (:cues (show-clock/tick! (* (+ warm-up measured) tick-ns))))]
          {:bytes per-call
           :floor (points-floor (reduce + (map count frames)))
           :points (mapv count frames)
           :errors (output-errors/snapshot)}))
      (finally
        (show-time/reset-runtime!)
        (output-errors/clear!)
        (state/init-state! (domains/build-initial-state))))))

(defn- text-still-hit []
  (let [params {:text "HELLO WORLD" :motion :still}
        ctx {:time-ms 0.0 :effective-beats 0.0}
        frame (presets/generate-frame-with-params :text params ctx)]
    {:bytes (bytes-per-call (fn [_] (presets/generate-frame-with-params :text params ctx)))
     :floor (assoc (points-floor (count frame)) :what (format "the frame's %,d points, which a hit doesn't make" (count frame)))
     :points (count frame)
     :kept? (identical? frame (presets/generate-frame-with-params :text params ctx))}))

(defn- text-scroll []
  (let [params {:text "HELLO WORLD" :motion :scroll}
        at (fn [i] {:time-ms 0.0 :effective-beats (+ 2.0 (* 0.01 (double (mod (long i) 100))))})
        frame (presets/generate-frame-with-params :text params (at 0))]
    {:bytes (bytes-per-call (fn [i] (presets/generate-frame-with-params :text params (at i))))
     :floor (points-floor (count frame))
     :points (count frame)}))

(defn- zone-params []
  (let [reroute {:id (java.util.UUID. 9 1) :effect-id :reroute :enabled? true
                 :params {:table {:auto/left :auto/right :auto/right :auto/left}}}
        ctx (cue-timing/get-global-timing-context (cue-timing/reset-global-clock {}) 120.0)
        resolve (fn [_] (effects/resolve-effect-params reroute ctx))]
    {:bytes (bytes-per-call resolve)
     :floor {:bytes 0 :what "nothing: the instance's params over their defaults"}
     :table (:table (resolve 0))}))

(defn- tick-pictures-200 []
  (let [n 200
        state (rigs/stress-rig n)
        routing (rigs/routing-on state)
        frame (circle-frame 10)
        cues [{:cell [0 0] :zone-frames (into {} (map (fn [k] [(rigs/stress-group k) frame])) (range 1 (inc n)))}]
        pids (mapv rigs/pid (range 1 (inc n)))
        run (fn [_]
              (let [pictures (compose/cue-pictures cues routing)]
                (reduce (fn [c pid]
                          (if (compose/projector-frame cues pictures routing pid) (inc c) c))
                        0
                        pids)))]
    {:bytes (bytes-per-call run)
     :floor {:bytes 0 :what "200 single-laser contributions"}
     :lasers (run 0)}))

(defn- tick-stress
  [n items]
  (let [rig (rigs/stress-rig n)]
    (state/init-state! (-> (domains/build-initial-state)
                           (assoc :projectors (:projectors rig) :rig (:rig rig) :zone-groups (:zone-groups rig))
                           (tg/set-cues {[0 0] {:items items}})
                           (assoc-in [:timing :bpm] 120.0))))
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (store/clear-continuous-values!)
  (try
    (events/event-handler {:event/type :grid/trigger-cell :col 0 :row 0})
    (with-redefs [events/dispatch! (fn [_])]
      (let [per-call (bytes-per-call (fn [i] (show-clock/tick! (* (long i) tick-ns))))
            frames (mapcat (comp vals :zone-frames) (:cues (show-clock/tick! (* (+ warm-up measured) tick-ns))))]
        {:bytes per-call
         :floor (points-floor (reduce + (map count frames)))
         :points (mapv count frames)
         :errors (output-errors/snapshot)}))
    (finally
      (show-time/reset-runtime!)
      (output-errors/clear!)
      (state/init-state! (domains/build-initial-state)))))

(defn- layers
  [n]
  (mapv #(assoc % :target (rigs/stress-group 1)) (rigs/stress-items n 200)))

(defn- still-group
  [n]
  [{:id (java.util.UUID. 11 1) :type :group :enabled? true :target (rigs/stress-group 1)
    :effects [(effect 909 :scale {:x-scale 0.8 :y-scale 0.8})]
    :items (mapv #(assoc-in % [:effects 0 :params :angle] 30.0) (layers n))}])

(defn- clip-drag []
  (let [curve (mapv (fn [i] [(* 0.05 (double i)) (/ (double (mod (* 37 (long i)) 100)) 100.0)]) (range 1000))
        automated (fn [t track]
                    (assoc track :effects [(assoc (effect (+ 2000 (long t)) :scale {:x-scale 1.0 :y-scale 1.0})
                                                  :automation {:x-scale curve})]))
        show (model/normalize-timeline-cue (update (plain-show) :tracks #(vec (map-indexed automated %))))
        clip-id (:id (first (:items show)))
        moved (fn [i] (model/apply-op show {:op :move-clips :clip-ids #{clip-id} :delta (* 0.25 (double (inc (mod (long i) 40))))}))
        after (moved 3)]
    {:bytes (bytes-per-call moved)
     :floor {:bytes 0 :what "a show of 200 clips and 4 lanes of 1,000 points, one clip moved"}
     :moved? (not= (:items show) (:items after))
     :curve-kept? (identical? (get-in show [:tracks 1 :effects 0 :automation :x-scale])
                              (get-in after [:tracks 1 :effects 0 :automation :x-scale]))}))

(defn- count-metrics []
  [[:chain-1fx (chain (subvec four-effects 0 1))]
   [:chain-4fx (chain four-effects)]
   [:reveal (chain [(effect 901 :reveal {:end 0.5})])]
   [:clip (chain [(effect 905 :clip {:x-min -0.5 :x-max 0.5})])]
   [:chain-recount (chain [(effect 905 :clip {:x-min -0.5 :x-max 0.5})
                           (effect 909 :intensity {:amount {:type :point-index :min 0.0 :max 1.0}})])]
   [:chain-spread (chain [(effect 902 :intensity {:amount {:type :sine :min 0.0 :max 1.0 :period 1.0 :spread 1.0}})
                          (effect 903 :translate {:x 0.0 :y {:type :sine :min -0.2 :max 0.2 :period 2.0 :spread 1.0}})])]
   [:chain-knob (chain [(effect 904 :scale {:x-scale {:type :sine :min 0.5 :period 1.0 :max (drive 1.0 1.5)} :y-scale 1.0})])]
   [:calibration (chain projector-handlers/DEFAULT_PROJECTOR_EFFECTS)]
   [:chain-3fx-identity (chain [(effect 906 :scale {:x-scale 1.0 :y-scale 1.0})
                                (effect 907 :rotation {:angle 0.0})
                                (effect 908 :intensity {:amount 1.0})])]
   [:encode (encode)]
   [:tick (tick)]
   [:tick-show-plain (tick-show (plain-show))]
   [:tick-show-param-curves (tick-show (param-curves-show))]
   [:tick-show-takes (tick-show (takes-show))]
   [:tick-recording (tick-recording)]
   [:tick-show (tick-replay)]
   [:tick-capture (tick-capture)]
   [:projector-frame (b-projector-frame nil nil)]
   [:projector-frame-blocked (b-projector-frame b-blocked-zone nil)]
   [:projector-frame-pin (b-projector-frame nil [b-corner-pin])]
   [:projector-frame-limit (b-projector-frame b-limit-zone nil)]
   [:ilda-decode (ilda-decode)]
   [:ilda-frame-hit (ilda-frame-hit)]
   [:tick-ilda (tick-ilda)]
   [:text-still-hit (text-still-hit)]
   [:text-scroll (text-scroll)]
   [:zone-params (zone-params)]
   [:tick-pictures-200 (tick-pictures-200)]
   [:tick-stress-10 (tick-stress 10 (rigs/stress-items 10 500))]
   [:tick-static-200 (tick-stress 200 (rigs/static-stress-items 200 500 30.0))]
   [:tick-layers (tick-stress 1 (layers 6))]
   [:tick-group-still (tick-stress 1 (still-group 6))]
   [:clip-drag (clip-drag)]])

(defn write-counts!
  "Count every metric and write them to file as EDN: what the counting JVM
   runs."
  [file]
  (spit file (pr-str (count-metrics))))

(defn- tail [s n]
  (str/join "\n" (take-last n (str/split-lines s))))

(defn- count-in-own-jvm
  []
  (let [results (File/createTempFile "scorecard" ".edn")
        output (File/createTempFile "scorecard" ".log")
        props (for [p ["laser-show.app-dir" "laser-show.addons-dir" "laser-show.strict-events"]
                    :let [v (System/getProperty p)]
                    :when v]
                (str "-D" p "=" v))
        form (format "(require 'laser-show.perf.scorecard-test) (laser-show.perf.scorecard-test/write-counts! %s) (System/exit 0)"
                     (pr-str (str results)))
        pb (doto (ProcessBuilder. ^java.util.List (-> [(str (io/file (System/getProperty "java.home") "bin" "java"))]
                                                      (into counting-jvm-opts)
                                                      (into props)
                                                      (into ["-cp" (System/getProperty "java.class.path") "clojure.main" "-e" form])))
             (.redirectErrorStream true)
             (.redirectOutput output))]
    (doto ^Map (.environment pb)
      (.remove "JAVA_TOOL_OPTIONS")
      (.remove "JDK_JAVA_OPTIONS")
      (.remove "_JAVA_OPTIONS"))
    (try
      (let [process (.start pb)]
        (cond
          (not (.waitFor process 5 TimeUnit/MINUTES))
          (do (.destroyForcibly process)
              {:failure (str "no counts after 5 minutes:\n" (tail (slurp output) 60))})

          (not (zero? (.exitValue process)))
          {:failure (str "exit " (.exitValue process) ":\n" (tail (slurp output) 60))}

          :else
          {:results (edn/read-string (slurp results))}))
      (finally
        (.delete results)
        (.delete output)))))

(defn- jdk [] (.feature (Runtime/version)))

(defn- check
  [metric bytes baseline]
  (let [n (Math/round (double bytes))]
    (is (<= bytes (* 1.15 baseline))
        (format "%s allocates %,d bytes per call, more than its baseline of %,d × 1.15. Find what allocates more; if it's meant, raise the baseline in %s to %d and say why in the commit."
                (name metric) n baseline baseline-file n))
    (is (>= bytes (* 0.85 baseline))
        (format "%s allocates %,d bytes per call, less than its baseline of %,d × 0.85: lower the baseline to %d in %s, in the commit that claims the gain."
                (name metric) n baseline n baseline-file))))

(defn- report [results baselines recorded-on]
  (println (format "Allocation scorecard, bytes per call with escape analysis off (JDK %d, %s %s), against %s (%s):"
                   (jdk) (System/getProperty "os.name") (System/getProperty "os.arch") baseline-file recorded-on))
  (let [width (reduce max 0 (map (comp count name first) results))]
    (doseq [[metric {:keys [bytes floor]}] results
            :let [baseline (get baselines metric)]]
      (println (format (str "  %-" width "s %,11d   %s   floor %,9d (%s): %s")
                       (name metric) (Math/round (double bytes))
                       (if baseline
                         (format "baseline %,11d %+6.1f %%" baseline (* 100.0 (/ (- bytes baseline) baseline)))
                         (format "%-29s" "no baseline"))
                       (:bytes floor) (:what floor)
                       (if (pos? (:bytes floor)) (format "%.1f×" (/ bytes (:bytes floor))) "-"))))))

(deftest allocation-scorecard-test
  (let [{baselines :bytes-per-call baseline-jdk :jdk recorded-on :recorded-on}
        (edn/read-string (slurp (io/resource "laser_show/perf/scorecard.edn")))]
    (cond
      (not (alloc/counts-allocations?))
      (println "Allocation scorecard skipped: this JVM doesn't count the bytes a thread allocates.")

      (not= baseline-jdk (jdk))
      (println (str "Allocation scorecard skipped: " baseline-file " has counts from JDK " baseline-jdk
                    ", this is JDK " (jdk) ", and counts differ between JDKs. To move it, set :jdk to "
                    (jdk) " and take the numbers the failures then give."))

      :else
      (let [{:keys [results failure]} (count-in-own-jvm)
            by-metric (into {} results)]
        (is (nil? failure) (str "The counting JVM failed: " failure))
        (when results
          (report results baselines (str "recorded on " recorded-on))
          (testing "the inputs are what the metrics say"
            (is (every? (comp effects/get-effect :effect-id) four-effects) "every effect is registered")
            (is (every? (comp effects/get-effect :effect-id) projector-handlers/DEFAULT_PROJECTOR_EFFECTS) "and the calibration chain's")
            (is (every? :changed? (map by-metric [:chain-1fx :chain-4fx])) "each chain changes the frame")
            (is (every? :frame? (map by-metric [:chain-1fx :chain-4fx :reveal :clip :chain-recount :chain-spread :chain-knob :calibration :chain-3fx-identity]))
                "each chain takes a packed Frame and gives one, as a preset's frame is")
            (is (zero? (get-in by-metric [:encode :floor :bytes])) "encode writes the session's buffer in place")
            (is (true? (get-in by-metric [:encode :kept?])) "encode's frame starts dark, as every preset's does, so the sanitizer hands it back")
            (is (= [1000 1000 1000 1000] (get-in by-metric [:tick :points])) "the tick: four cues of 1,000 points, in one zone each")
            (is (< 0.604 (get-in by-metric [:tick :radius]) 0.606) "the FX set's Scale reached them: 0.5 × 1.21 at CC 7's 0.7")
            (is (= 406 (get-in by-metric [:tick-show-plain :points])) "the show: four 100-point circles in one frame, joined by blanking")
            (is (= 406 (get-in by-metric [:tick-show-takes :points])) "with takes, the same: lanes don't play")
            (is (true? (get-in by-metric [:tick-recording :pass-open?])) "recording: a pass open")
            (is (= 2000 (get-in by-metric [:tick-capture :stamped-to])) "capture: the first tick passed the whole log")
            (is (= 406 (get-in by-metric [:tick-capture :points])) "and the show plays as it does without it")
            (is (< 100 (get-in by-metric [:tick-recording :samples])) "fader 1 sampled as it moves")
            (is (= (+ 1000 304) (get-in by-metric [:tick-recording :points])) "the armed track quiet (three circles left), the HIT voice's drawn")
            (is (true? (get-in by-metric [:tick-show :replays?])) "the recorded show replays")
            (is (= 1000 (get-in by-metric [:tick-show :points])) "its one circle")
            (let [frame-of #(select-keys (get by-metric %) [:points :dark :moved?])]
              (is (every? :frame? (map by-metric [:projector-frame :projector-frame-blocked :projector-frame-pin :projector-frame-limit]))
                  "projector-frame takes the cue's packed Frame and gives one")
              (is (= {:points 1000 :dark 0 :moved? false} (frame-of :projector-frame))
                  "projector-frame: the cue's 1,000 lit points, as they are")
              (is (pos? (:dark (frame-of :projector-frame-blocked))) "the blocked area cuts the circle: dark points")
              (is (= {:points 1000 :dark 0 :moved? true} (frame-of :projector-frame-pin)) "the Corner Pin moves them")
              (is (pos? (:dark (frame-of :projector-frame-limit))) "the limit clips the circle: dark points"))
            (is (= 1545 (get-in by-metric [:ilda-decode :points])) "ilda-decode: GHOST.ild's largest frame")
            (is (true? (get-in by-metric [:ilda-frame-hit :kept?])) "ilda-frame-hit: a kept frame, the same each call")
            (is (true? (get-in by-metric [:text-still-hit :kept?])) "text-still-hit: a kept frame, the same each call")
            (is (< 100 (get-in by-metric [:text-scroll :points])) "text-scroll: part of the banner is in the window")
            (is (= 1 (count (get-in by-metric [:tick-ilda :points]))) "tick-ilda: the one ILDA cue drew")
            (is (= {:auto/left :auto/right :auto/right :auto/left} (get-in by-metric [:zone-params :table]))
                "zone-params: the Reroute's table, its own")
            (is (= (repeat 10 501) (get-in by-metric [:tick-stress-10 :points])) "tick-stress-10: each of the 10 circles drew")
            (is (= (repeat 200 501) (get-in by-metric [:tick-static-200 :points])) "tick-static-200: each of the 200 circles drew")
            (is (= [(+ (* 6 201) 10)] (get-in by-metric [:tick-layers :points]) (get-in by-metric [:tick-group-still :points]))
                "tick-layers and tick-group-still: six circles in one zone, joined by blanking")
            (is (= [true true] ((juxt :moved? :curve-kept?) (:clip-drag by-metric)))
                "clip-drag: the clip moved, and another track's curve is the same object")
            (is (= 200 (get-in by-metric [:tick-pictures-200 :lasers]))
                "tick-pictures-200: every one of the 200 lasers gets a frame")
            (is (= {} (into {} (mapcat :errors) (vals by-metric))) "nothing failed while counting"))
          (is (= (set (keys by-metric)) (set (keys baselines))) (str "one baseline for each metric in " baseline-file))
          (doseq [[metric {:keys [bytes]}] results
                  :let [baseline (get baselines metric)]
                  :when baseline]
            (testing (name metric)
              (check metric bytes baseline))))))))
