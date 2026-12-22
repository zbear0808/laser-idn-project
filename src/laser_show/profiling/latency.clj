(ns laser-show.profiling.latency
  "Frame latency from the profiler's samples, as data: each tick's render
   time, and for each output driver the total of its sends (the render of
   the tick a send drew, the projector's frame, and the driver's send),
   with the parts, the wait and a buffered driver's device queue beside it.
   Pure.")

(defn- percentile
  [sorted p]
  (nth sorted (long (* (double p) (dec (count sorted))))))

(defn- spread
  [values]
  (when (seq values)
    (let [sorted (vec (sort values))]
      {:avg-us (/ (double (reduce + sorted)) (count sorted))
       :p95-us (double (percentile sorted 0.95))
       :max-us (double (peek sorted))})))

(defn- mean
  [values]
  (when (seq values)
    (/ (double (reduce + values)) (count values))))

(defn- ns->us
  ^double [x]
  (/ (double x) 1000.0))

(defn- in-window?
  [^long at-ns ^long from-ns]
  (>= at-ns from-ns))

(defn- send-row
  [ticks from-ns {:keys [samples]}]
  (into []
        (keep (fn [{:keys [tick taken-ns frame-ns send-ns sent-ns queued-us]}]
                (when-let [{:keys [at-ns render-ns]} (and tick (in-window? sent-ns from-ns) (get ticks tick))]
                  {:render-us (ns->us render-ns)
                   :frame-us (ns->us frame-ns)
                   :send-us (ns->us send-ns)
                   :total-us (ns->us (+ (long render-ns) (long frame-ns) (long send-ns)))
                   :wait-us (ns->us (max 0 (- (long taken-ns) (long at-ns))))
                   :queued-us queued-us})))
        samples))

(defn- output-row
  [window-ns [[driver-id label] rings]]
  (let [per-ring (remove empty? (map :sends rings))
        sends (into [] cat per-ring)]
    (when (seq sends)
      {:driver-id driver-id
       :label label
       :projectors (count per-ring)
       :sends-per-s (/ (count sends) (/ (double window-ns) 1e9))
       :total (spread (map :total-us sends))
       :render-us (mean (map :render-us sends))
       :frame-us (mean (map :frame-us sends))
       :send-us (mean (map :send-us sends))
       :wait-us (mean (map :wait-us sends))
       :queued-us (mean (keep :queued-us sends))})))

(defn summarize
  "{:render spread :outputs [row]} of ticks and rings (frame-profiler's
   samples) over window-ns before now-ns: a row a driver with a send whose
   tick is among ticks, by label; nil with no tick in the window."
  [ticks rings now-ns window-ns]
  (let [from-ns (- (long now-ns) (long window-ns))
        recent (filterv #(in-window? (:at-ns %) from-ns) ticks)]
    (when (seq recent)
      (let [by-tick (into {} (map (juxt :tick identity)) ticks)
            rings (map #(assoc % :sends (send-row by-tick from-ns %)) rings)]
        {:render (spread (map (comp ns->us :render-ns) recent))
         :outputs (->> (group-by (juxt :driver-id :label) rings)
                       (keep #(output-row window-ns %))
                       (sort-by :label)
                       vec)}))))
