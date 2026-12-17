(ns laser-show.latency-bench
  "Output latency on loopback, through the real streaming engine and drivers,
   to each device's fake or mock: IDN, ILW, FB4 (native TCP), FB3 (USB/IP).
   A marker in each frame's first point finds its arrival; its play time is
   the device's queue at arrival (plans/2026-12-17-latency-bench/report.md).
   clj -M:mac-arm:dev:latency-bench [seconds] [reps] [path ...]"
  (:require [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.string :as str]
            [flashback-mock.fb3.device :as fb3-device-model]
            [flashback-mock.fb3.unit :as fb3-unit]
            [flashback-mock.fb3.usbip-backend :as usbip-backend]
            [flashback-mock.fb4.table :as fb4-table]
            [flashback-mock.fb4.unit :as fb4-unit]
            [flashback-mock.usbip :as usbip]
            [idn-mock.kinds :as kinds]
            [idn-mock.receiver :as idn-rx]
            [idn-mock.units :as units]
            [ildawave.ilw.driver :as ilw]
            [ildawave.ilw.fake-board :as ilw-board]
            [laser-show.animation.point-budget :as point-budget]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.output.driver :as driver]
            [laser-show.test-support.machine :as machine]
            [pangolin.flashback.fb3.driver :as fb3]
            [pangolin.flashback.fb4.driver :as fb4]
            [pangolin.flashback.pacing :as fb-pacing])
  (:import [java.io File]
           [java.lang ProcessHandle]
           [java.net URL URLClassLoader]
           [java.util ArrayList Arrays]))

(set! *warn-on-reflection* true)

(def ^:const scan-rate 30000)

(def ^:const fps 60)

(def ^:const marker-y -0.96)

(def ^:const warm-ms 3000)

(defn- marker-x ^double [^long residue]
  (+ -0.9 (* 1.8 (/ (double residue) 255.0))))

(defn- residue-of [[x y]]
  (when (and x y (< (Math/abs (- (double y) marker-y)) 0.01))
    (Math/round (* 255.0 (/ (+ (double x) 0.9) 1.8)))))

(defn- found-marks
  [points scale]
  (let [scale (double scale)]
    (loop [i 0 last-r nil out (transient [])]
      (if (< i (count points))
        (let [[x y] (nth points i)
              r (when (and x y) (residue-of [(/ (double x) scale) (/ (double y) scale)]))]
          (recur (inc i) (or r last-r) (if (and r (not= r last-r)) (conj! out [i r]) out)))
        (persistent! out)))))

(defn- chunk-of
  [ns points scale rate]
  {:ns ns :n (count points) :rate rate :marks (found-marks points scale)})

(defn- circle [n]
  (vec (for [i (range (dec (long n)))]
         (let [a (/ (* 2 Math/PI i) (dec (long n)))]
           [(* 0.7 (Math/cos a)) (* 0.7 (Math/sin a)) 0.0 1.0 0.0]))))

(defn- clock!
  [running]
  (let [interval (timing/fps->interval-nanos fps)
        keep? (fn [] @running)
        thread (worker/daemon-thread
                "bench-show-clock"
                (fn []
                  (loop [deadline (System/nanoTime)]
                    (when @running
                      (timing/park-until deadline keep?)
                      (let [now (System/nanoTime)]
                        (show-time/publish! {:at-ns now :engine-inputs {:wall-ms (System/currentTimeMillis)}})
                        (recur (timing/next-deadline deadline now interval)))))))]
    (show-time/set-clock-running! true)
    (.start thread)
    thread))

(defn- provider
  [points ^longs tick-at last-seq]
  (let [base (circle points)
        seqs (volatile! -1)]
    (fn provide
      ([] (provide nil))
      ([request]
       (let [k (long (vswap! seqs inc))
             snapshot (show-time/latest)
             frame (into [[(marker-x (mod k 256)) marker-y 0.0 0.0 0.0]] base)
             frame (point-budget/fill frame (:point-budget request) (:max-points request))]
         (when (< k (alength tick-at))
           (aset tick-at k (long (:at-ns snapshot 0))))
         (vreset! last-seq k)
         (with-meta frame (merge (select-keys snapshot [:tick :at-ns])
                                 (select-keys request [:present-at-ns :point-budget]))))))))

(defn- recording
  [drv ^ArrayList sends last-seq]
  (let [send! (:send-frame! drv)
        loader (URLClassLoader. (make-array URL 0) (.getContextClassLoader (Thread/currentThread)))]
    (assoc drv
           ::driver/loader loader
           :send-frame! (fn [session frame ctx]
                          (let [call (System/nanoTime)
                                r (send! session frame ctx)
                                ret (System/nanoTime)]
                            (.add sends {:seq (when (seq frame) @last-seq)
                                         :residue (residue-of (first frame))
                                         :n (count frame)
                                         :call call :ret ret
                                         :rendered (:rendered-at-ns ctx)
                                         :present (:present-at-ns ctx)
                                         :budget (:point-budget ctx)})
                            r)))))

(defn- field-defaults [drv]
  (into {} (keep (fn [f] (when (contains? f :default) [(:key f) (:default f)]))) (:fields drv)))

(defn- stream-watch! [streams ^ArrayList chunks with-pps?]
  (add-watch streams ::bench
             (fn [_ _ old new]
               (doseq [[k s] new
                       :let [o (get old k)]
                       :when (and (:points s) (not= (:frames s) (:frames o)))]
                 (.add chunks (chunk-of (:last-ns s) (:points s) 1.0
                                        (if (and with-pps? (:pps s)) (:pps s) scan-rate)))))))

(defn- idn-device []
  (let [rx (idn-rx/start! {})
        [_ config] (driver/projector-config {:host "127.0.0.1" :port (:port rx) :service-id 0
                                             :output-config {:color-bit-depth 8 :xy-bit-depth 16}})]
    {:driver idn-driver/driver
     :config config
     :model :frame
     :chunks (fn []
               (vec (for [m (idn-rx/messages rx) :when (:frame? m)]
                      (chunk-of (:ns m) (:samples m) 32767.0 scan-rate))))
     :stop! (fn [] (idn-rx/stop! rx))}))

(defn- ilw-device []
  (let [board (ilw-board/start! {})
        log (ArrayList.)]
    (add-watch (:state board) ::bench
               (fn [_ _ old new]
                 (when (> (long (:points-packets new)) (long (:points-packets old)))
                   (let [cnt (- (long (:accepted new)) (long (:accepted old)))
                         samples (:samples new)
                         pts (subvec samples (- (count samples) cnt))]
                     (.add log (assoc (chunk-of (:last-points-ns new) pts 32767.0 scan-rate)
                                      :device-queued (when (:started? old) (- (double (:queued new)) cnt))))))))
    {:driver ilw/driver
     :config (merge (field-defaults ilw/driver) {:host "127.0.0.1" :port (ilw-board/port board) :web-api? false})
     :model :fifo
     :chunks (fn [] (vec log))
     :trim! (fn [] (swap! (:state board) assoc :samples []))
     :queues (fn [session now]
               (let [{:keys [started? queued pps at-ns]} @(:state board)
                     {:keys [fill] est-at :at-ns} @(:state (:pacer session))]
                 [(if (and started? at-ns)
                    (max 0.0 (- (double queued) (* (double pps) (/ (- (long now) (long at-ns)) 1e9))))
                    0.0)
                  (if est-at
                    (max 0.0 (- (double fill) (* (double scan-rate) (/ (- (long now) (long est-at)) 1e9))))
                    0.0)]))
     :stats (fn [] (select-keys @(:state board) [:dropped-full :underruns :ignored :lost :starts :stops]))
     :stop! (fn [] (ilw-board/stop! board))}))

(defn- fb4-device []
  (kinds/register! fb4-unit/kind :bench)
  (let [table (doto (File/createTempFile "fb4-bench-table" ".bin") (.deleteOnExit))
        _ (fb4-table/write! (.getAbsolutePath table))
        rig (units/start! [{:kind :pangolin/fb4 :name "Bench" :host "127.0.0.1" :port 0
                            :discovery-port 0 :display-port 0}])
        u (first (:units rig))
        chunks (ArrayList.)]
    (stream-watch! (:streams u) chunks false)
    {:driver fb4/driver
     :config (merge (field-defaults fb4/driver)
                    {:host "127.0.0.1" :port (:port u) :connection :tcp :key-table (.getAbsolutePath table)})
     :model :fifo
     :chunks (fn [] (vec chunks))
     :stop! (fn [] (units/stop! rig) (kinds/unregister! :pangolin/fb4))}))

(defn- fb3-device []
  (kinds/register! fb3-unit/kind :bench)
  (let [rig (units/start! [{:kind :pangolin/fb3 :name "Desk" :host "127.0.0.1" :port 0}])
        u (first (:units rig))
        conn (usbip-backend/attach! "127.0.0.1" (:port u) "1-1")
        drv (fb3/make-driver (constantly (usbip-backend/backend conn)) {})
        chunks (ArrayList.)]
    (stream-watch! (:streams u) chunks true)
    {:driver drv
     :config (field-defaults drv)
     :model :fifo
     :chunks (fn [] (vec chunks))
     :queues (fn [session now]
               [(double (:fifo-points (:state (fb3-device-model/tick (usbip/device-state (:server (:rx u))) now))))
                (fb-pacing/estimate (:pacer session) now)])
     :stats (fn [] {:problems (frequencies (map :rule (mapcat (comp :problems val) @(:streams u))))})
     :stop! (fn []
              (usbip-backend/detach! conn)
              (units/stop! rig)
              (kinds/unregister! :pangolin/fb3))}))

(def ^:private devices
  {:idn idn-device :ilw ilw-device :fb4 fb4-device :fb3 fb3-device})

(defn- marks
  [chunks]
  (loop [ci 0 last-r nil out (transient [])]
    (if (< ci (count chunks))
      (let [found (:marks (nth chunks ci))
            [last-r out] (reduce (fn [[lr o] [i r]]
                                   (if (= r lr) [lr o] [r (conj! o {:ci ci :index i :residue r})]))
                                 [last-r out] found)]
        (recur (inc ci) last-r out))
      (persistent! out))))

(defn- fifo-play
  [chunks]
  (loop [cs (seq chunks) end 0.0 out (transient [])]
    (if-let [c (first cs)]
      (let [t (double (:ns c))
            per (/ 1e9 (double (:rate c)))
            start (max t end)]
        (recur (next cs) (+ start (* per (long (:n c)))) (conj! out [start per (when (> t end) t)])))
      (persistent! out))))

(defn- fifo-end-before
  ^double [chunks plays ci]
  (if (pos? (long ci))
    (let [[start per] (nth plays (dec (long ci)))]
      (+ (double start) (* (double per) (long (:n (nth chunks (dec (long ci))))))))
    0.0))

(defn- boundary
  ^double [{:keys [start dur]} at]
  (if (pos? (double dur))
    (+ (double start) (* (double dur) (Math/ceil (/ (- (double at) (double start)) (double dur)))))
    (double at)))

(defn- frame-play
  [chunks]
  (let [starts (object-array (count chunks))
        promote (fn [cur pending upto]
                  (if (and pending (or (nil? cur) (<= (boundary cur (:at pending)) (double upto))))
                    (let [b (if cur (boundary cur (:at pending)) (double (:at pending)))]
                      (aset starts (long (:ci pending)) [b 0.0])
                      [{:start b :dur (:dur pending)} nil])
                    [cur pending]))]
    (loop [ci 0 cur nil pending nil]
      (if (< ci (count chunks))
        (let [c (nth chunks ci)
              t (double (:ns c))
              [cur _] (promote cur pending t)
              pending' {:ci ci :at t :dur (/ (* 1e9 (long (:n c))) (double (:rate c)))}
              [cur pending] (if cur [cur pending'] (promote nil pending' t))]
          (recur (inc ci) cur pending))
        (do (promote cur pending Double/MAX_VALUE)
            (vec starts))))))

(defn- match
  [sends found]
  (let [sends (vec (filter :seq sends))]
    (loop [i 0 fs (seq found) out (transient [])]
      (if-let [{:keys [residue] :as f} (first fs)]
        (let [j (loop [j i] (cond (>= j (min (count sends) (+ i 300))) nil
                                  (= residue (:residue (nth sends j))) j
                                  :else (recur (inc j))))]
          (if j
            (recur (inc (long j)) (next fs) (conj! out (assoc f :send (nth sends j))))
            (recur i (next fs) out)))
        (persistent! out)))))

(defn- pct [xs]
  (when (seq xs)
    (let [a (double-array xs)
          _ (Arrays/sort a)
          n (alength a)
          at (fn [q] (aget a (int (min (dec n) (max 0 (dec (long (Math/ceil (* (double q) n)))))))))]
      {:n n :p50 (at 0.5) :p95 (at 0.95) :p99 (at 0.99) :max (aget a (dec n))
       :mean (/ (areduce a i s 0.0 (+ s (aget a i))) n)})))

(defn- ms [ns] (/ (double ns) 1e6))

(defn- analyse
  [{:keys [model]} sends chunks ^longs tick-at t0]
  (let [chunks (vec chunks)
        plays (if (= :frame model) (frame-play chunks) (fifo-play chunks))
        matched (match sends (marks chunks))
        warm (+ (long t0) (timing/ms->nanos warm-ms))
        rows (for [{:keys [ci index send]} matched
                   :when (> (long (:rendered send)) warm)
                   :let [chunk (nth chunks ci)
                         arr (double (:ns chunk))
                         [start per] (nth plays ci)
                         model-play (when start (+ (double start) (* (double per) (long index))))
                         device-play (when-let [q (:device-queued chunk)]
                                       (+ arr (* (/ 1e9 (double (:rate chunk))) (+ (double q) (long index)))))
                         play (or device-play model-play)
                         tick (aget tick-at (long (:seq send)))]
                   :when play]
               {:render->wire (ms (- arr (double (:rendered send))))
                :render->call (ms (- (long (:call send)) (long (:rendered send))))
                :call (ms (- (long (:ret send)) (long (:call send))))
                :queue (ms (- (double play) arr))
                :m2p (ms (- (double play) (double (:rendered send))))
                :tick->photon (when (pos? tick) (ms (- (double play) tick)))
                :predict-err (when (:present send) (ms (- (double play) (double (:present send)))))
                :model-gap (when (and device-play model-play) (ms (- (double device-play) (double model-play))))})
        live (filterv #(> (long (:call %)) warm) sends)
        lit (filterv :seq live)
        gaps (map (fn [a b] (ms (- (long (:call b)) (long (:call a))))) live (rest live))
        secs (when (< 1 (count live)) (/ (ms (- (long (:call (peek live))) (long (:call (first live))))) 1000.0))]
    (merge
     (into {} (for [k [:render->wire :render->call :call :queue :m2p :tick->photon :predict-err :model-gap]]
                [k (pct (keep k rows))]))
     {:sends (count live)
      :sends-per-s (when (and secs (pos? (double secs))) (/ (dec (count live)) (double secs)))
      :send-gap (pct gaps)
      :points-per-send (pct (map :n lit))
      :frames-arrived (count (filter #(> (long (:rendered (:send %))) warm) matched))
      :frames-played (count rows)
      :fifo-underruns (when (not= :frame model) (count (filter (fn [[_ _ dry]] (and dry (> (double dry) warm))) plays)))
      :fifo-dry (when (not= :frame model)
                  (pct (keep (fn [[c [start _ dry]]]
                               (when (and dry (> (double dry) warm))
                                 (ms (- (double start) (fifo-end-before chunks plays c)))))
                             (map-indexed vector plays))))
      :first-call-ms (when-let [f (first (filter :seq sends))] (ms (- (long (:ret f)) (long (:call f)))))
      :frames-sent (count (filter #(> (long (:rendered %)) warm) lit))})))

(defn run-one
  "One run of path (:idn :ilw :fb4 :fb3) for secs with frames of points
   points and lead-ms (buffered drivers): the measured percentiles in ms."
  [path points lead-ms secs]
  (let [dev ((devices path))
        sends (ArrayList.)
        last-seq (volatile! 0)
        tick-at (long-array 200000)
        queue-gaps (ArrayList.)
        running (atom true)
        _ (clock! running)
        drv (recording (:driver dev) sends last-seq)
        engine (se/create-driver-engine drv (:config dev) (provider points tick-at last-seq)
                                        :id :bench :fps fps :scan-rate scan-rate
                                        :frame-signal show-time/frame-signal
                                        :lead-ms-of (constantly lead-ms))
        t0 (System/nanoTime)]
    (try
      (se/start! engine)
      (let [end (+ t0 (timing/ms->nanos (* 1000 (long secs))))
            warm (+ t0 (timing/ms->nanos warm-ms))]
        (loop []
          (let [now (System/nanoTime)]
            (when (< now end)
              (when-let [trim! (:trim! dev)] (trim!))
              (when-let [session (and (:queues dev) (> now warm) @(:session engine))]
                (let [[device estimate] ((:queues dev) session now)]
                  (.add queue-gaps (/ (* 1000.0 (- (double device) (double estimate))) scan-rate))))
              (timing/park-until (min end (+ now (timing/ms->nanos 10))) (constantly true))
              (recur)))))
      (let [stats (se/get-stats engine)]
        (se/stop-all! [engine])
        (timing/park-until (+ (System/nanoTime) (timing/ms->nanos 300)) (constantly true))
        (merge {:path path :points points :lead-ms (when (:buffer-state drv) lead-ms) :secs secs}
               (analyse dev (vec sends) ((:chunks dev)) tick-at t0)
               {:device-minus-estimate (pct (vec queue-gaps))}
               {:engine (select-keys stats [:underruns :frames-sent :frames-skipped :send-fps :scan-limited?])}
               (when-let [s (:stats dev)] {:device (s)})))
      (finally
        (se/stop-all! [engine])
        (reset! running false)
        (show-time/set-clock-running! false)
        ((:stop! dev))))))

(def configs
  "Every [path points lead-ms] the bench runs: IDN (no lead) and each
   buffered driver at 15, 30 and 60 ms, with frames of 500 and 1500 points."
  (vec (concat (for [p [500 1500]] [:idn p nil])
               (for [path [:ilw :fb4 :fb3] p [500 1500] lead [15 30 60]] [path p lead]))))

(defn- f1 [x] (if x (format "%.1f" (double x)) "–"))
(defn- f2 [x] (if x (format "%.2f" (double x)) "–"))

(defn- cell [m k] (let [{:keys [p50 p95 p99 max]} (get m k)] (str/join " / " (map f1 [p50 p95 p99 max]))))

(defn table
  "Markdown tables of results, ms as p50 / p95 / p99 / max: the latencies,
   then where they come from."
  [results]
  (let [row (fn [r cells] (str "| " (name (:path r)) " | " (:points r) " | " (or (:lead-ms r) "–") " | "
                               (str/join " | " cells) " |"))]
    (str/join
     "\n"
     (concat
      ["| Path | pts | lead | render→wire | queue (play) | motion-to-photon | tick→photon | send gap | sends/s | played/arrived/sent |"
       "|---|---|---|---|---|---|---|---|---|---|"]
      (for [r results]
        (row r [(cell r :render->wire) (cell r :queue) (cell r :m2p) (cell r :tick->photon) (cell r :send-gap)
                (f1 (:sends-per-s r)) (str (:frames-played r) "/" (:frames-arrived r) "/" (:frames-sent r))]))
      ["" "| Path | pts | lead | render→call | send-frame! call | play − present-at | device − driver estimate | underruns engine / ideal FIFO |"
       "|---|---|---|---|---|---|---|---|"]
      (for [r results]
        (row r [(cell r :render->call) (cell r :call) (cell r :predict-err) (cell r :device-minus-estimate)
                (str (:engine-underruns r) " / " (or (:fifo-underruns r) "–"))]))))))

(defn- merge-reps
  [runs]
  (let [ks [:render->wire :render->call :call :queue :m2p :tick->photon :predict-err :model-gap :send-gap :points-per-send
            :device-minus-estimate]]
    (merge (select-keys (first runs) [:path :points :lead-ms :secs])
           (into {} (for [k ks]
                      [k (let [xs (keep k runs)]
                           (when (seq xs)
                             {:p50 (pct (map :p50 xs)) :p95 (apply max (map :p95 xs)) :p99 (apply max (map :p99 xs))
                              :max (apply max (map :max xs)) :mean (/ (reduce + (map :mean xs)) (count xs))}))]))
           {:sends-per-s (/ (reduce + (keep :sends-per-s runs)) (max 1 (count (keep :sends-per-s runs))))
            :frames-arrived (reduce + (map :frames-arrived runs))
            :frames-played (reduce + (map :frames-played runs))
            :fifo-underruns (when (:fifo-underruns (first runs)) (reduce + (keep :fifo-underruns runs)))
            :engine-underruns (reduce + (keep (comp :underruns :engine) runs))
            :busy-samples (reduce + (keep :busy-samples runs))
            :frames-sent (reduce + (map :frames-sent runs))
            :reps (count runs)})))

(defn- flatten-p50 [m]
  (into {} (for [[k v] m] [k (if (and (map? v) (map? (:p50 v))) (assoc v :p50 (:p50 (:p50 v))) v)])))

(defonce ^:private busy-at (atom []))

(def ^:const other-cpu-limit
  "The most %CPU every other process together may use, by ps, while a run
   still counts as alone."
  150.0)

(defn- others-cpu []
  (let [me (str (.pid (ProcessHandle/current)))]
    (reduce + 0.0 (for [line (machine/ps-lines)
                        :let [[pid cpu] (str/split (str/trim line) #"\s+" 3)
                              cpu (some-> cpu parse-double)]
                        :when (and cpu (not= me pid))]
                    cpu))))

(defn- watch-machine! []
  (.start (worker/daemon-thread
           "bench-machine-watch"
           (fn []
             (loop []
               (when (or (seq (machine/other-busy-jvms)) (< other-cpu-limit (others-cpu)))
                 (swap! busy-at conj (System/currentTimeMillis)))
               (timing/park-until (+ (System/nanoTime) (timing/ms->nanos 1000)) (constantly true))
               (recur))))))

(defn- contended [started ended]
  (count (filter #(<= (- (long started) 1000) (long %) (+ (long ended) 1000)) @busy-at)))

(defn- run-alone
  [path points lead secs]
  (loop [attempt 1]
    (let [started (System/currentTimeMillis)
          r (run-one path points lead secs)
          ended (System/currentTimeMillis)
          busy (contended started ended)
          r (assoc r :started-ms started :ended-ms ended :busy-samples busy :attempt attempt)]
      (if (and (pos? busy) (< attempt 6))
        (do (println (format "  %s %d %s: the machine was busy during the run, again in 30 s" (name path) points (or lead "–")))
            (timing/park-until (+ (System/nanoTime) (timing/ms->nanos 30000)) (constantly true))
            (recur (inc attempt)))
        r))))

(defn -main
  "Run each config (or the named paths') reps times for seconds, reps
   interleaved, again when the machine was busy; print tables of the merged
   runs, and write them to test-results/latency-bench/results.edn."
  [& args]
  (let [[secs reps & paths] args
        secs (if secs (parse-long secs) 15)
        reps (if reps (parse-long reps) 3)
        wanted (set (map keyword paths))
        chosen (filterv (fn [[p]] (or (empty? wanted) (wanted p))) configs)]
    (println (str "Machine: " (machine/describe)))
    (watch-machine!)
    (doseq [path (distinct (map first chosen))]
      (run-one path 500 30 5)
      (println "warmed" (name path)))
    (let [runs (vec (for [rep (range reps) [path points lead] chosen]
                      (let [r (run-alone path points lead secs)]
                        (println (format "rep %d %s %d pts lead %s: m2p p50 %s ms, played %d/%d, busy %d, %s %s"
                                         rep (name path) points (or lead "–") (f2 (:p50 (:m2p r)))
                                         (:frames-played r) (:frames-sent r) (:busy-samples r)
                                         (pr-str (:engine r)) (pr-str (:device r))))
                        (flush)
                        (assoc r :rep rep))))
          groups (group-by (juxt :path :points :lead-ms) runs)
          merged (mapv #(flatten-p50 (merge-reps (get groups %))) (filter groups chosen))]
      (println (str "Machine: " (machine/describe)))
      (println (table merged))
      (io/make-parents "test-results/latency-bench/results.edn")
      (spit "test-results/latency-bench/results.edn"
            (with-out-str (pprint/pprint {:machine (machine/describe) :secs secs :reps reps
                                          :runs runs :merged merged})))
      (shutdown-agents)
      (System/exit 0))))
