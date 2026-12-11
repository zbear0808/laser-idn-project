;; EVIDENCE for plans/2026-12-02-performance-recording/04-replay-and-automation.md@e842569c
;; (PR-P), §7.6. Not part of the test suite and not on any classpath.
;;
;; What the replay would add to one show clock tick (60 Hz, the show-clock
;; thread), counted as the allocation scorecard counts (test/laser_show/perf/
;; scorecard_test.clj): bytes this thread allocates per call, the mean of 500
;; calls after 3,000 to warm up, in a JVM with escape analysis off. The
;; functions marked PROTOTYPE are stand-ins written here to have something to
;; count; they are not the plan's implementation (the plan names the NEW
;; functions and their contracts). Times are printed too, but they are noisy:
;; other planners' JVMs share the machine.
;;
;; Run from the repo root (macOS Apple silicon; :win, :linux or :mac elsewhere):
;;
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx1g \
;;       -J-Djavafx.enablePreview=true -J-Djavafx.suppressPreviewWarning=true \
;;       -J--enable-native-access=ALL-UNNAMED -J-Dglass.platform=headless \
;;       -J-Dprism.order=sw -J-Djava.awt.headless=true \
;;       -M:mac-arm plans/2026-12-02-performance-recording/probes/pr-p_tick_cost.clj

(ns probes.pr-p-tick-cost
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.pulses :as pulses]
            [laser-show.services.frame-service :as frame-service])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]
           [java.util Arrays]))

(set! *warn-on-reflection* true)

(def ^:const warm-up 3000)
(def ^:const measured 500)

(defn- allocated-bytes ^long []
  (.getCurrentThreadAllocatedBytes ^ThreadMXBean (ManagementFactory/getThreadMXBean)))

(defn- measure
  "[bytes-per-call ns-per-call] of (f i)."
  [f]
  (dotimes [i warm-up] (f i))
  (let [b0 (allocated-bytes)
        t0 (System/nanoTime)]
    (dotimes [i measured] (f (+ warm-up i)))
    [(/ (- (allocated-bytes) b0) (double measured))
     (/ (- (System/nanoTime) t0) (double measured))]))

(defn- say [label [bytes ns]]
  (println (format "PROBE %-58s %,10d bytes/call  %,9.1f µs/call" label (Math/round (double bytes)) (/ (double ns) 1000.0))))


;; PROTOTYPE: a show's presses as a pulse view at its position

(defn- press-index
  "{source {:starts double[] :ends double[]}} from press items, sorted by start."
  [items]
  (into {}
        (map (fn [[source ps]]
               (let [ps (sort-by :timeline/start ps)]
                 [source {:starts (double-array (map :timeline/start ps))
                          :ends (double-array (map #(+ (double (:timeline/start %)) (double (:timeline/duration %))) ps))}])))
        (group-by :role items)))

(defn- last-at-or-before
  "Index of the last start <= p, or -1."
  ^long [^doubles starts ^double p]
  (let [i (Arrays/binarySearch starts p)]
    (if (>= i 0)
      ;; equal starts: the last of them
      (loop [i (long i)] (if (and (< (inc i) (alength starts)) (== (aget starts (inc i)) p)) (recur (inc i)) i))
      (dec (- (inc i))))))

(def ^:private released? #{:hit :accent :flash})

(defn- source-view [source {:keys [^doubles starts ^doubles ends]} ^double p ^double ms-per-beat]
  (let [i (last-at-or-before starts p)]
    (when (>= i 0)
      (let [beats (- p (aget starts i))
            end (aget ends i)
            held? (and (released? source) (< p end))]
        {:count (inc i)
         :beats beats
         :ms (* beats ms-per-beat)
         :held? held?
         :since-release (when (and (released? source) (not held?)) (- p end))
         :recent (loop [j i acc (transient [])]
                   (if (or (< j 0) (>= (count acc) pulses/max-recent))
                     (persistent! acc)
                     (recur (dec j) (conj! acc (- p (aget starts j))))))}))))

(defn- show-view
  "The show's own view at position p (beats) and bpm: as pulses/view's shape."
  [index ^double p ^double bpm]
  (let [ms-per-beat (/ 60000.0 bpm)
        v (reduce-kv (fn [acc source idx]
                       (if-let [s (source-view source idx p ms-per-beat)] (assoc acc source s) acc))
                     {}
                     index)]
    v))

(defn- newer [a b] (if (<= (double (:beats a)) (double (:beats b))) a b))

(defn- join
  "A source's live and show views together: the newer press's ages, the
   counts summed, the recent ages merged (as pulses/view's :any)."
  [a b]
  (cond
    (nil? a) b
    (nil? b) a
    :else (assoc (select-keys (newer a b) [:beats :ms :held? :since-release])
                 :count (+ (long (:count a)) (long (:count b)))
                 :recent (into [] (take pulses/max-recent) (sort (concat (:recent a) (:recent b)))))))

(defn- merged-view
  "live (pulses/view) with show's presses joined in, :any made again."
  [live show]
  (if (empty? show)
    live
    (let [v (reduce-kv (fn [acc source s] (assoc acc source (join (get acc source) s)))
                       (dissoc live :any)
                       show)
          roles (keep v [:hit :accent :flash])]
      (cond-> v
        (seq roles) (assoc :any (assoc (select-keys (reduce newer roles) [:beats :ms :held? :since-release])
                                       :count (transduce (map :count) + roles)
                                       :recent (into [] (take pulses/max-recent) (sort (mapcat :recent roles)))))))))


;; PROTOTYPE: an automation item's value at its own beat

(defn- automation-index [points]
  {:beats (double-array (map first points)) :values (double-array (map second points))})

(defn- value-at ^double [{:keys [^doubles beats ^doubles values]} ^double b]
  (let [n (alength beats)
        i (last-at-or-before beats b)]
    (cond
      (< i 0) (aget values 0)
      (>= i (dec n)) (aget values (dec n))
      :else (let [b0 (aget beats i) b1 (aget beats (inc i))
                  v0 (aget values i) v1 (aget values (inc i))]
              (+ v0 (* (- v1 v0) (/ (- b b0) (- b1 b0))))))))


;; Inputs

(defn- circle-frame [n]
  (vec (for [i (range n)]
         (let [a (* 2.0 Math/PI (/ i (double n)))]
           [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) 1.0 0.6 0.2]))))

(defn- effect [n effect-id params]
  {:id (java.util.UUID. 0 n) :effect-id effect-id :enabled? true :params params})

(defn- punch [source lo hi] {:type :envelope :active? true :source source :min lo :max hi :attack 0.0 :release 0.5 :curve :exp :hold? false})

(def ^:private four-effects
  ;; a vibe's look: two tap reactions and two plain effects
  [(effect 1 :scale {:x-scale (punch :hit 1.0 1.25) :y-scale (punch :hit 1.0 1.25)})
   (effect 2 :hue-shift {:degrees {:type :step :active? true :source :accent :min 0.0 :max 180.0 :steps 4 :order :up :wrap? false :glide 0.0 :values []}})
   (effect 3 :rotation {:angle 15.0})
   (effect 4 :intensity {:amount 0.9})])

(defn- presses [role n every hold]
  (mapv (fn [i] {:type :press :role role :timeline/start (* (double i) every) :timeline/duration hold}) (range n)))

(defn -main []
  (let [index (press-index (concat (presses :hit 64 0.5 0.1) (presses :accent 32 1.0 0.2) (presses :flash 8 4.0 1.0)
                                   (presses :vibe 4 8.0 0.0625) (presses :cue 64 0.5 0.0625)))
        live (pulses/view {:hit {:id 3 :count 40 :press-beat 10.0 :press-ms 5000.0 :held? false :release-beat 10.1
                                 :recent (vec (range 10.0 2.0 -0.5))}
                           :vibe {:id 1 :count 1 :press-beat 2.0 :press-ms 1000.0 :held? false :recent [2.0]}}
                          {:accumulated-beats 12.0 :accumulated-ms 6000.0})
        frame (circle-frame 1000)
        by-key {:all frame}
        ctx (-> (cue-timing/get-global-timing-context {} 120.0)
                (assoc :input-values {} :pulses (merged-view live (show-view index 17.3 120.0))))
        four {:effects four-effects}
        look {:effects (subvec four-effects 0 2)}
        rest-of-grid {:effects (subvec four-effects 2 4)}
        auto (automation-index (map (fn [i] [(* 0.25 i) (/ (mod i 40) 40.0)]) (range 256)))]
    (println "PROBE machine:" (System/getProperty "os.name") (System/getProperty "os.arch")
             "JDK" (.feature (Runtime/version)) "cores" (.availableProcessors (Runtime/getRuntime))
             "load" (.getSystemLoadAverage (ManagementFactory/getOperatingSystemMXBean)))
    (say "show-view: 5 sources, 172 presses, at a beat" (measure (fn [i] (show-view index (+ 16.0 (* 0.001 (mod i 100))) 120.0))))
    (say "merged-view: that joined with a live view (hit, vibe)"
         (let [sv (show-view index 17.3 120.0)] (measure (fn [_] (merged-view live sv)))))
    (say "show-view + merged-view (one show, one tick)"
         (measure (fn [i] (merged-view live (show-view index (+ 16.0 (* 0.001 (mod i 100))) 120.0)))))
    (say "automation value-at, 256 points" (measure (fn [i] (value-at auto (* 0.01 (mod i 6000))))))
    (say "look and grid as ONE chain: 4 effects, 1,000 points"
         (measure (fn [_] (frame-service/apply-global-effects-once by-key four ctx))))
    (say "look then grid as TWO chains: 2 + 2 effects, 1,000 points"
         (measure (fn [_] (-> by-key
                              (frame-service/apply-global-effects-once look ctx)
                              (frame-service/apply-global-effects-once rest-of-grid ctx)))))
    (say "look alone: 2 effects, 1,000 points"
         (measure (fn [_] (frame-service/apply-global-effects-once by-key look ctx))))
    (say "press-index: build from 172 presses (once per show edit, not per tick)"
         (measure (fn [_] (press-index (concat (presses :hit 64 0.5 0.1) (presses :accent 32 1.0 0.2) (presses :flash 8 4.0 1.0)
                                               (presses :vibe 4 8.0 0.0625) (presses :cue 64 0.5 0.0625))))))
    (let [sv (show-view index 17.3 120.0)]
      (println "PROBE show view at 17.3:" (pr-str (update-vals sv #(dissoc % :recent))))
      (println "PROBE merged :hit:" (pr-str (dissoc (:hit (merged-view live sv)) :recent))))))

(-main)
(shutdown-agents)
(System/exit 0)
