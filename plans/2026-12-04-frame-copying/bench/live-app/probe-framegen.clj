;; Frame generation in the running app (test mode), for phase 1 of
;; plans/2026-12-04-frame-copying before and after. A probe script (the
;; app-repl skill): from the worktree root,
;;
;;   clj -J-XX:+UseZGC -J-XX:NewRatio=1 -J-Dframegen.tag=<tag> \
;;       -M:mac-arm:dev:test-ui-headless:probe scratch/probe-framegen.clj
;;
;; For each show (zones.edn, then starter.edn), opened as File > Open does on
;; test-support.rig-shows's rig: start the show clock, play its cues, warm up 6 s
;; (streaming Laser 1, then Laser 2, 3 s each, to watch!'s loopback DAC), then
;;   - :render-only, 8 s with nothing streaming (the show's own routing);
;;   - watch! of :p1 and of :p2, 10 s each, measured over 8 s inside it.
;; watch! disables every other projector while it streams, so each watch is
;; that laser alone: a one-laser rig's routing.
;; Each window: the frame profiler's render and IDN samples inside it, the
;; whole JVM's allocated bytes (ThreadMXBean/getTotalThreadAllocatedBytes),
;; process CPU, per-thread allocation and CPU (show-clock, the engine, the FX
;; thread, the event thread), and the GC beans' counts and times.
;; Prints FRAMEGEN lines and spits the whole result to
;; debug-output/framegen-<tag>.edn.

(require '[clojure.pprint :as pp]
         '[clojure.string :as str]
         '[laser-show.backend.output-runtime :as output-runtime]
         '[laser-show.events.core :as events]
         '[laser-show.output-watch :as watch]
         '[laser-show.profiling.frame-profiler :as profiler]
         '[laser-show.test-support.rig-shows :as legacy]
         '[laser-show.routing.zone-shows-test :as zone-shows]
         '[laser-show.services.show-clock :as show-clock]
         '[laser-show.animation.show-time :as show-time]
         '[laser-show.state.core :as state]
         '[laser-show.state.persistent :as persistent])

(import '[java.lang.management ManagementFactory GarbageCollectorMXBean ThreadInfo])

(def ^com.sun.management.ThreadMXBean fg-tmx (ManagementFactory/getThreadMXBean))
(def ^com.sun.management.OperatingSystemMXBean fg-osmx (ManagementFactory/getOperatingSystemMXBean))

(def fg-tag (System/getProperty "framegen.tag" "untagged"))

(defn fg-jvm-snapshot []
  (let [ids (.getAllThreadIds fg-tmx)
        allocs (.getThreadAllocatedBytes fg-tmx ids)
        cpus (.getThreadCpuTime fg-tmx ids)
        infos (.getThreadInfo fg-tmx ids)
        n (alength ids)]
    {:ns (System/nanoTime)
     :wall-ms (System/currentTimeMillis)
     :alloc (.getTotalThreadAllocatedBytes fg-tmx)
     :cpu-ns (.getProcessCpuTime fg-osmx)
     :gc (into (sorted-map)
               (map (fn [^GarbageCollectorMXBean b] [(.getName b) [(.getCollectionCount b) (.getCollectionTime b)]]))
               (ManagementFactory/getGarbageCollectorMXBeans))
     :threads (loop [i 0 acc {}]
                (if (< i n)
                  (let [^ThreadInfo ti (aget infos i)]
                    (recur (inc i)
                           (if ti
                             (assoc acc (aget ids i) {:name (.getThreadName ti)
                                                      :alloc (aget allocs i)
                                                      :cpu (aget cpus i)})
                             acc)))
                  acc))}))

(defn fg-category [^String thread-name]
  (cond
    (= thread-name "show-clock") :show-clock
    (str/starts-with? thread-name "idn-streaming-") :engine
    (= thread-name "JavaFX Application Thread") :fx
    (= thread-name "laser-show-events") :events
    :else :other))

(defn fg-r1 [x] (when x (/ (Math/round (* 10.0 (double x))) 10.0)))

(defn fg-dist [xs]
  (when (seq xs)
    (let [v (vec (sort (map double xs)))
          n (count v)
          q (fn [p] (nth v (long (* p (dec n)))))]
      {:n n :avg (fg-r1 (/ (reduce + v) n)) :p50 (fg-r1 (q 0.5)) :p95 (fg-r1 (q 0.95))
       :p99 (fg-r1 (q 0.99)) :max (fg-r1 (peek v))})))

(defn fg-window
  "What happened between JVM snapshots a and b (b later)."
  [a b]
  (let [secs (/ (- (long (:ns b)) (long (:ns a))) 1e9)
        me (.getId (Thread/currentThread))
        per-thread (for [[id tb] (:threads b)
                         :let [ta (get-in a [:threads id])]
                         :when (and ta (not= id me))]
                     {:cat (fg-category (:name tb))
                      :name (:name tb)
                      :alloc (- (long (:alloc tb)) (long (:alloc ta)))
                      :cpu (- (long (:cpu tb)) (long (:cpu ta)))})
        by-cat (reduce (fn [m {:keys [cat alloc cpu]}]
                         (-> m (update-in [cat :alloc] (fnil + 0) alloc) (update-in [cat :cpu] (fnil + 0) cpu)))
                       {} per-thread)
        mine (- (long (get-in b [:threads me :alloc] 0)) (long (get-in a [:threads me :alloc] 0)))
        in? #(<= (long (:wall-ms a)) (long (:timestamp-ms %)) (long (:wall-ms b)))
        render (filter in? (profiler/get-samples))
        idn (filter in? (profiler/get-idn-samples))
        gc (into (sorted-map)
                 (map (fn [[k [c t]]]
                        (let [[c0 t0] (get-in a [:gc k])]
                          [k {:count (- (long c) (long c0)) :ms (- (long t) (long t0))}])))
                 (:gc b))]
    {:secs (fg-r1 secs)
     :render-us (fg-dist (map :base-time-us render))
     :idn-us (fg-dist (map :idn-time-us idn))
     :alloc-mb-s (fg-r1 (/ (- (long (:alloc b)) (long (:alloc a)) mine) secs 1e6))
     :alloc-mb-s-without-fx (fg-r1 (/ (- (long (:alloc b)) (long (:alloc a)) mine (long (get-in by-cat [:fx :alloc] 0)))
                                      secs 1e6))
     :cpu-cores (/ (Math/round (* 100.0 (/ (- (long (:cpu-ns b)) (long (:cpu-ns a))) 1e9 secs))) 100.0)
     :threads (into (sorted-map)
                    (map (fn [[cat {:keys [alloc cpu]}]]
                           [cat {:alloc-mb-s (fg-r1 (/ alloc secs 1e6))
                                 :cpu-pct (fg-r1 (/ (* 100.0 cpu) 1e9 secs))}]))
                    by-cat)
     ;; Bytes and CPU a render tick on the clock thread, a frame on the engine thread
     :clock-kb-per-tick (when (seq render) (fg-r1 (/ (get-in by-cat [:show-clock :alloc] 0) (count render) 1e3)))
     :clock-cpu-us-per-tick (when (seq render) (fg-r1 (/ (get-in by-cat [:show-clock :cpu] 0) (count render) 1e3)))
     :engine-kb-per-frame (when (seq idn) (fg-r1 (/ (get-in by-cat [:engine :alloc] 0) (count idn) 1e3)))
     :engine-cpu-us-per-frame (when (seq idn) (fg-r1 (/ (get-in by-cat [:engine :cpu] 0) (count idn) 1e3)))
     :gc gc}))

(defn fg-status-of [pid]
  (get-in (state/get-raw-state) (conj output-runtime/status-path :projectors pid)))

(defn fg-wait-streaming! [pid f]
  (let [t0 (System/nanoTime)]
    (loop []
      (when (and (not= :streaming (:state (fg-status-of pid)))
                 (not (realized? f))
                 (< (- (System/nanoTime) t0) 5000000000))
        (Thread/sleep 10)
        (recur)))
    (/ (- (System/nanoTime) t0) 1e6)))

(defn fg-measured-watch
  "watch! pid for ms, with a window of window-ms that starts 750 ms after its
   engine first says :streaming."
  [pid ms window-ms]
  (let [f (future (watch/watch! {:projector-id pid :ms ms}))
        waited-ms (fg-wait-streaming! pid f)
        _ (Thread/sleep 750)
        a (fg-jvm-snapshot)
        _ (Thread/sleep (long window-ms))
        b (fg-jvm-snapshot)
        streaming-at-b? (= :streaming (:state (fg-status-of pid)))
        engines-at-b (count (output-runtime/registry))
        w @f
        recent (profiler/get-recent-stats 600)]
    (merge {:kind :watch :projector-id pid :waited-ms (fg-r1 waited-ms)
            :streaming-at-b? streaming-at-b? :engines-at-b engines-at-b}
           (fg-window a b)
           {:watch (-> (select-keys w [:frames :points :fps :close-arrived? :dropped])
                       (assoc :violations (count (:violations w))
                              :violation-sample (vec (take 3 (:violations w)))
                              :status (select-keys (:status w) [:state :fps :scan-limited? :low? :load])))
            :recent-600 (-> recent
                            (select-keys [:sample-count :avg-base-us :p95-total-us :max-total-us
                                          :avg-idn-us :p95-idn-us :max-idn-us])
                            (update-vals #(if (and (number? %) (not (integer? %))) (fg-r1 %) %)))})))

(defn fg-render-only
  "window-ms with nothing streaming: the render, the preview and the UI."
  [window-ms]
  (let [a (fg-jvm-snapshot)
        _ (Thread/sleep (long window-ms))
        b (fg-jvm-snapshot)]
    (merge {:kind :render-only :engines (count (output-runtime/registry))} (fg-window a b))))

(def fg-rig (select-keys (legacy/rig-state) [:projectors :virtual-projectors :rig]))

(defn fg-open-show!
  "File > Open of files on test-support.rig-shows's rig (this machine's rig, which
   apply-loaded-project keeps), into the running app's state."
  [files zip-name]
  (events/write-state! (fn [s] (persistent/apply-loaded-project (merge s fg-rig) files zip-name))))

(defn fg-run-show! [label files zip-name cells]
  (fg-open-show! files zip-name)
  (show-clock/start!)
  (doseq [[c r] cells]
    (events/dispatch! {:event/type :grid/trigger-cell :col c :row r}))
  (events/flush!)
  (Thread/sleep 300)
  (let [s (state/get-raw-state)
        snap (show-time/latest)
        active (vec (sort (keys (get-in s [:playback :active-cues]))))
        lasers (vec (sort (keys (get-in snap [:routing :outputs]))))
        ;; 6 s of warm-up, streaming each laser the windows watch
        warm (mapv #(select-keys (watch/watch! {:projector-id % :ms 3000}) [:projector-id :frames :fps :points])
                   [:p1 :p2])
        _ (println "FRAMEGEN-INFO" fg-tag label {:active active :routing-lasers lasers :warm-up warm})
        windows [(fg-render-only 8000)
                 (fg-measured-watch :p1 10000 8000)
                 (fg-measured-watch :p2 10000 8000)]]
    (doseq [w windows]
      (println "FRAMEGEN" fg-tag label (pr-str (dissoc w :gc :threads :watch :recent-600)))
      (println "FRAMEGEN-THREADS" fg-tag label (:kind w) (:projector-id w) (pr-str (:threads w)))
      (println "FRAMEGEN-GC" fg-tag label (:kind w) (:projector-id w) (pr-str (:gc w)))
      (when (:watch w)
        (println "FRAMEGEN-WATCH" fg-tag label (:projector-id w) (pr-str (:watch w)))
        (println "FRAMEGEN-RECENT" fg-tag label (:projector-id w) (pr-str (:recent-600 w)))))
    {:show label :active active :routing-lasers lasers :windows windows}))

(let [rt (ManagementFactory/getRuntimeMXBean)
      jvm {:java (System/getProperty "java.runtime.version")
           :gcs (mapv #(.getName ^GarbageCollectorMXBean %) (ManagementFactory/getGarbageCollectorMXBeans))
           :flags (vec (filter #(str/starts-with? % "-XX") (.getInputArguments rt)))
           :cpus (.availableProcessors (Runtime/getRuntime))
           :max-heap-mb (quot (.maxMemory (Runtime/getRuntime)) 1048576)
           :uptime-s-at-start (fg-r1 (/ (.getUptime rt) 1000.0))}
      _ (println "FRAMEGEN-JVM" fg-tag (pr-str jvm))
      results [(fg-run-show! "zones" (zone-shows/fixture-files) "zones.zip" [[0 0] [1 0] [2 0] [3 0]])
               (fg-run-show! "starter" (legacy/show-file "starter") "starter.zip"
                             [[0 0] [1 0] [2 0] [3 0] [4 0] [5 0] [6 0] [7 0]])]]
  (show-clock/stop!)
  (let [out (java.io.File. (str "debug-output/framegen-" fg-tag ".edn"))]
    (.mkdirs (.getParentFile out))
    (spit out (with-out-str (pp/pprint {:tag fg-tag :jvm jvm :results results})))
    (println "FRAMEGEN-FILE" (.getAbsolutePath out))))
