;; Frame generation on the app's saved shows, per tick, in parts: the
;; render (show-clock/tick!), every laser's engine frame
;; (multi-engine/projector-frame for each pid of the snapshot's
;; [:routing :outputs]) and each frame's sanitize and encode (as the
;; streaming engine does, with scorecard-test's encode arguments).
;;
;; The shows: test-support.rig-shows's six fixtures on its rig, and zone-shows-test's
;; zones.edn on :legacy under each of its five maps. Each cue is played alone,
;; then all of a show's grid cues at once. A timeline cue that ends is started
;; again (:grid/activate-cell) before the next tick, so every tick plays it.
;;
;; Run from a worktree's root (the same file in both):
;;   clj -J-Dfos.tag=before -J-Dfos.out=debug-output/fos/x.edn \
;;       [-J-Dfos.digests=debug-output/fos/digests.edn] -M:mac-arm:dev -i scratch/frames_on_shows.clj
;; Options: fos.warm (3000), fos.ticks (2000), fos.prewarm (1000 ticks of
;; each all-cues case first, unrecorded), fos.only (a show name).
(ns scratch.frames-on-shows
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.animation.show-time :as show-time]
            [laser-show.animation.types :as t]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.input.store :as input-store]
            [laser-show.routing.compose :as compose]
            [laser-show.test-support.rig-shows :as legacy]
            [laser-show.routing.zone-shows-test :as zone-shows]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state])
  (:import [com.sun.management ThreadMXBean]
           [java.io Writer]
           [java.lang.management ManagementFactory]
           [java.nio ByteBuffer]
           [java.util Arrays]))

(set! *warn-on-reflection* true)

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))
(def ^:private ^:const tick-ns 16666667)

(defn- prop-long [k default] (Long/parseLong (System/getProperty k (str default))))

(defn- load-avg [] (.getSystemLoadAverage (ManagementFactory/getOperatingSystemMXBean)))

(defn- jvm-args [] (vec (.getInputArguments (ManagementFactory/getRuntimeMXBean))))


;; The cases

(defn- show-cases [show map-id opened]
  (let [cells (vec (sort (keys (get-in opened [:chains :cue-chains]))))]
    (concat (for [cell cells] {:show show :map map-id :case cell :cells [cell] :opened opened})
            [{:show show :map map-id :case :all :cells cells :opened opened}])))

(defn- cases []
  (let [only (System/getProperty "fos.only")]
    (concat
     (for [show legacy/show-names
           :when (or (nil? only) (= only show))
           c (show-cases show nil (legacy/open-show show))]
       c)
     (when (or (nil? only) (= only "zones"))
       (let [opened (zone-shows/open-on :legacy (zone-shows/fixture-files))]
         (for [m zone-shows/map-ids
               c (show-cases "zones" m (assoc-in opened [:zone-map :active] m))]
           c))))))


;; Playing one

(defn- play!
  "opened with cells pressed, as test-support.rig-shows's play starts a cue:
   fresh app state, show time, output errors and input store."
  [opened cells]
  (state/init-state! opened)
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (input-store/clear-continuous-values!)
  (doseq [[col row] cells]
    (events/event-handler {:event/type :grid/trigger-cell :col col :row row})))

(defn- restart-ended!
  "Start again each of cells whose run ended (a timeline at its end) while
   its intent is still there, as a momentary press does: how many."
  ^long [cells]
  (let [intents (get-in (state/get-raw-state) [:playback :active-cues])
        ended (for [[run-id run] (:runs @show-time/!runtime)
                    :when (and (:ended? run) (contains? cells (:cell run))
                               (= run-id (get-in intents [(:cell run) :run])))]
                (:cell run))]
    (doseq [[col row] ended]
      (events/event-handler {:event/type :grid/activate-cell :col col :row row}))
    (count ended)))

(defn- encode
  "What scorecard-test's encode does to a frame the engine sanitized."
  ^bytes [^ByteBuffer buf points]
  (hello/wrap-channel-message
   (stream/frame->packet buf points 0 1000 40040 :output-config output-config/standard-config)
   {:sequence 1}))

(defn- rendered-points [snapshot]
  (reduce + 0 (for [cue (:cues snapshot) f (vals (:zone-frames cue))] (count f))))

(defn- digest-line
  "Tick i's digests: [i [[pid composed-points composed-hash sent-points
   sent-hash packet-bytes packet-hash] …]], composed compose's frame, sent
   the engine's (test-support.rig-shows's :sent), the packet the encode made."
  [i snapshot ^objects pids ^objects frames ^objects packets n]
  [i (mapv (fn [j]
             (let [pid (aget pids j)
                   c (legacy/digest (:frame (compose/projector-frame (:cues snapshot) (:routing snapshot) pid)))
                   s (legacy/digest (aget frames j))
                   ^bytes p (aget packets j)]
               [pid (:points c) (:hash c) (:points s) (:hash s) (alength p) (Arrays/hashCode p)]))
           (range n))])

(defn- stats [^longs a]
  (let [s (Arrays/copyOf a (alength a))
        n (alength s)
        _ (Arrays/sort s)
        h (quot n 2)
        median (if (even? n) (/ (+ (aget s (dec h)) (aget s h)) 2.0) (double (aget s h)))
        pct (fn [p] (aget s (min (dec n) (long (* p n)))))]
    {:median-us (/ median 1e3) :p10-us (/ (pct 0.1) 1e3) :p90-us (/ (pct 0.9) 1e3)
     :mean-us (/ (reduce + a) (* 1e3 n))}))

(defn- mean [^longs a] (/ (double (reduce + a)) (alength a)))

(defn- run-case
  "Play the case's cells and tick warm + ticks times, recording the last
   ticks: each part's bytes (this thread's, ThreadMXBean) and nanoseconds."
  [{:keys [opened cells]} warm ticks ^Writer digests]
  (let [warm (long warm)
        ticks (long ticks)
        pf @#'multi-engine/projector-frame
        cell-set (set cells)
        frames (object-array 16)
        sent (object-array 16)
        packets (object-array 16)
        bufs (object-array (repeatedly 16 stream/create-packet-buffer))
        rb (long-array ticks) rn (long-array ticks)
        eb (long-array ticks) en (long-array ticks)
        cb (long-array ticks) cn (long-array ticks)
        tn (long-array ticks)
        p-render (long-array ticks) p-engine (long-array ticks) p-sent (long-array ticks)
        restarts (volatile! 0)
        lasers (volatile! nil)]
    (with-redefs [events/dispatch! (fn [_])]
      (try
        (play! opened cells)
        (dotimes [i (+ warm ticks)]
          (let [now (Long/valueOf (* (long i) tick-ns))
                b0 (.getCurrentThreadAllocatedBytes mx)
                t0 (System/nanoTime)
                s (show-clock/tick! now)
                t1 (System/nanoTime)
                b1 (.getCurrentThreadAllocatedBytes mx)
                ^objects pids (to-array (sort (keys (get-in s [:routing :outputs]))))
                n (alength pids)
                b2 (.getCurrentThreadAllocatedBytes mx)
                t2 (System/nanoTime)
                _ (dotimes [j n] (aset frames j (pf (aget pids j) s)))
                t3 (System/nanoTime)
                b3 (.getCurrentThreadAllocatedBytes mx)
                b4 (.getCurrentThreadAllocatedBytes mx)
                t4 (System/nanoTime)
                _ (dotimes [j n]
                    (let [points (frame-rules/sanitize-frame (or (aget frames j) (t/empty-frame)))]
                      (aset sent j points)
                      (aset packets j (encode (aget bufs j) points))))
                t5 (System/nanoTime)
                b5 (.getCurrentThreadAllocatedBytes mx)
                k (- i warm)]
            (when (>= k 0)
              (aset rb k (- b1 b0)) (aset rn k (- t1 t0))
              (aset eb k (- b3 b2)) (aset en k (- t3 t2))
              (aset cb k (- b5 b4)) (aset cn k (- t5 t4))
              (aset tn k (+ (- t1 t0) (- t3 t2) (- t5 t4)))
              (aset p-render k (long (rendered-points s)))
              (aset p-engine k (long (reduce + (map #(count (aget frames %)) (range n)))))
              (aset p-sent k (long (reduce + (map #(count (aget sent %)) (range n))))))
            (when (nil? @lasers) (vreset! lasers (vec pids)))
            (when digests
              (.write digests (pr-str (digest-line i s pids frames packets n)))
              (.write digests "\n"))
            (vswap! restarts + (restart-ended! cell-set))))
        {:lasers @lasers
         :restarts @restarts
         :errors (into (sorted-map) (map (fn [[k v]] [(pr-str k) (str v)])) (output-errors/snapshot))
         :points {:rendered (mean p-render) :engine (mean p-engine) :sent (mean p-sent)}
         :bytes {:render (mean rb) :engines (mean eb) :encode (mean cb)
                 :total (+ (mean rb) (mean eb) (mean cb))}
         :time {:render (stats rn) :engines (stats en) :encode (stats cn) :total (stats tn)}}
        (finally
          (show-time/reset-runtime!))))))

(defn -main []
  (let [tag (System/getProperty "fos.tag" "now")
        out (System/getProperty "fos.out" (str "debug-output/fos/" tag ".edn"))
        digest-file (System/getProperty "fos.digests")
        warm (prop-long "fos.warm" 3000)
        ticks (prop-long "fos.ticks" 2000)
        prewarm (prop-long "fos.prewarm" 1000)
        all (vec (cases))
        started (System/currentTimeMillis)
        load-start (load-avg)]
    (io/make-parents (io/file out))
    (println "fos" tag "args" (jvm-args) "cases" (count all) "load" load-start)
    (doseq [c all :when (= :all (:case c))]
      (run-case c prewarm 1 nil))
    (println "prewarmed in" (/ (- (System/currentTimeMillis) started) 1e3) "s")
    (let [w (when digest-file
              (io/make-parents (io/file digest-file))
              (io/writer digest-file))
          results (try
                    (when w (.write ^Writer w (str ";; frames_on_shows digests, warm " warm " ticks " ticks "\n")))
                    (vec (for [c all]
                           (let [_ (when w (.write ^Writer w (str (pr-str [:case (:show c) (:map c) (:case c)]) "\n")))
                                 r (run-case c warm ticks w)
                                 summary (merge (select-keys c [:show :map :case :cells]) r)]
                             (println (format "%-12s %-16s %-8s pts %7.1f/%7.1f  B render %,10.0f engines %,10.0f encode %,9.0f | µs render %7.1f engines %7.1f encode %7.1f%s"
                                              (:show c) (some-> (:map c) name) (pr-str (:case c))
                                              (get-in r [:points :rendered]) (get-in r [:points :sent])
                                              (get-in r [:bytes :render]) (get-in r [:bytes :engines]) (get-in r [:bytes :encode])
                                              (get-in r [:time :render :median-us]) (get-in r [:time :engines :median-us])
                                              (get-in r [:time :encode :median-us])
                                              (str (when (pos? (long (:restarts r))) (str " restarts " (:restarts r)))
                                                   (when (seq (:errors r)) (str " ERRORS " (:errors r))))))
                             (flush)
                             summary)))
                    (finally (when w (.close ^Writer w))))
          meta {:tag tag :java (System/getProperty "java.version") :args (jvm-args)
                :cores (.availableProcessors (Runtime/getRuntime))
                :warm warm :ticks ticks :prewarm prewarm
                :load-start load-start :load-end (load-avg)
                :wall-s (/ (- (System/currentTimeMillis) started) 1e3)}]
      (spit out (pr-str {:meta meta :results results}))
      (println "wrote" out "in" (:wall-s meta) "s, load" (:load-start meta) "->" (:load-end meta)))))

(-main)
(flush)
(shutdown-agents)
(System/exit 0)
