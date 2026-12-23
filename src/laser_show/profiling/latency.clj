(ns laser-show.profiling.latency
  "Frame latency from the profiler's samples, as data: each tick's render
   time, and for each output driver the total of its sends (the render of
   the tick a send drew, the projector's frame, and the driver's send),
   with the parts, the wait and a buffered driver's device queue beside it.
   Pure.")

(set! *warn-on-reflection* true)

(defn ms-text
  "Microseconds as milliseconds with one decimal: 1234.0 → \"1.2\"."
  [us]
  (format "%.1f" (/ (double us) 1000.0)))

(defn- spread
  [^doubles values ^long n]
  (when (pos? n)
    (java.util.Arrays/sort values 0 (int n))
    (let [sum (loop [i 0 acc 0.0]
                (if (< i n) (recur (inc i) (+ acc (aget values i))) acc))]
      {:avg-us (/ sum n)
       :p95-us (aget values (int (long (* 0.95 (dec n)))))
       :max-us (aget values (int (dec n)))})))

(defn- ns->us
  ^double [x]
  (/ (double x) 1000.0))

(def ^:private ^:const RENDER 0)
(def ^:private ^:const FRAME 1)
(def ^:private ^:const SEND 2)
(def ^:private ^:const WAIT 3)
(def ^:private ^:const QUEUED 4)
(def ^:private ^:const QUEUED_N 5)

(defn- add! [^doubles sums ^long k ^double x]
  (aset sums k (+ (aget sums k) x)))

(defn- output-row
  [by-tick ^long from-ns window-ns [[driver-id label] rings]]
  (let [totals (double-array (transduce (map (comp count :samples)) + rings))
        sums (double-array 6)
        [n projectors]
        (reduce (fn [[^long n ^long projectors] {:keys [samples]}]
                  (let [n' (long (reduce (fn [^long n {:keys [tick taken-ns frame-ns send-ns sent-ns queued-us]}]
                                           (if-let [{:keys [at-ns render-ns]} (and tick (>= (long sent-ns) from-ns) (get by-tick tick))]
                                             (let [render (ns->us render-ns)
                                                   frame (ns->us frame-ns)
                                                   send (ns->us send-ns)]
                                               (aset totals n (+ render frame send))
                                               (add! sums RENDER render)
                                               (add! sums FRAME frame)
                                               (add! sums SEND send)
                                               (add! sums WAIT (ns->us (max 0 (- (long taken-ns) (long at-ns)))))
                                               (when queued-us
                                                 (add! sums QUEUED (double queued-us))
                                                 (add! sums QUEUED_N 1.0))
                                               (inc n))
                                             n))
                                         n samples))]
                    [n' (if (> n' n) (inc projectors) projectors)]))
                [0 0]
                rings)
        n (long n)]
    (when (pos? n)
      {:driver-id driver-id
       :label label
       :projectors projectors
       :sends-per-s (/ n (/ (double window-ns) 1e9))
       :total (spread totals n)
       :render-us (/ (aget sums RENDER) n)
       :frame-us (/ (aget sums FRAME) n)
       :send-us (/ (aget sums SEND) n)
       :wait-us (/ (aget sums WAIT) n)
       :queued-us (when (pos? (aget sums QUEUED_N)) (/ (aget sums QUEUED) (aget sums QUEUED_N)))})))

(defn summarize
  "{:render spread :outputs [row]} of ticks and rings (frame-profiler's
   samples) over window-ns before now-ns: a row a driver with a send whose
   tick is among ticks, by label; nil with no tick in the window."
  [ticks rings now-ns window-ns]
  (let [from-ns (- (long now-ns) (long window-ns))
        renders (double-array (count ticks))
        n (long (reduce (fn [^long n {:keys [at-ns render-ns]}]
                          (if (>= (long at-ns) from-ns)
                            (do (aset renders n (ns->us render-ns)) (inc n))
                            n))
                        0 ticks))]
    (when (pos? n)
      (let [by-tick (persistent! (reduce (fn [m t] (assoc! m (:tick t) t)) (transient {}) ticks))]
        {:render (spread renders n)
         :outputs (->> (group-by (juxt :driver-id :label) rings)
                       (keep #(output-row by-tick from-ns window-ns %))
                       (sort-by :label)
                       vec)}))))
