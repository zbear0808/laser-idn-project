;; The copy map (plans/2026-12-04-frame-copying/00-overview.md §1): for each
;; stage a frame passes through, from the preset generators to the wire, how
;; many points it reads and writes, how many of those are new point objects,
;; how many vector slots it writes, and the bytes it allocates, at the
;; realistic load and at the stress load (probes/scenarios.clj). Run from
;; the worktree's root:
;;   clj -M:mac-arm:dev -i plans/2026-12-04-frame-copying/probes/copy_map.clj
;; and for the counts the allocation scorecard's way (escape analysis off):
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx1g -M:mac-arm:dev -i …
;; The bytes are this thread's (ThreadMXBean), exclusive of the stages a
;; stage calls, per tick; each stage is wrapped through its var.
(ns perf.copy-map
  (:require [clojure.string :as str]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.safety :as safety]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.services.show-clock :as show-clock])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]
           [java.util HashMap IdentityHashMap]))

(load-file "scratch/scenarios.clj")
(alias 'sc 'perf.scenarios)

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))
(defn- bytes-now ^long [] (.getCurrentThreadAllocatedBytes mx))


;; Where a call is: the outer stage it runs in, for the joins

(def ^:private where (object-array [:other]))
(defn- here [] (aget ^objects where 0))


;; Bytes and time, exclusive of the wrapped stages a stage calls

(def ^:private ^"[J" child (long-array 64))
(def ^:private ^"[J" child-ns (long-array 64))
(def ^:private ^"[I" depth (int-array 1))
(def ^:private ^HashMap acc (HashMap.))

(defn- cell ^longs [k]
  (or (.get acc k) (let [a (long-array 4)] (.put acc k a) a)))

(defn- record! [k ^long total ^long excl ^long excl-ns]
  (let [a (cell k)]
    (aset a 0 (inc (aget a 0)))
    (aset a 1 (+ (aget a 1) excl))
    (aset a 2 (+ (aget a 2) total))
    (aset a 3 (+ (aget a 3) excl-ns))))

(defn- measured
  "Run (f) as stage k: its exclusive bytes and nanoseconds recorded under k."
  [k f]
  (let [d (aget depth 0)
        d1 (inc d)]
    (aset child d1 0)
    (aset child-ns d1 0)
    (aset depth 0 d1)
    (let [t0 (System/nanoTime)
          b0 (bytes-now)
          r (f)
          total (- (bytes-now) b0)
          ns (- (System/nanoTime) t0)]
      (aset depth 0 d)
      (aset child d (+ (aget child d) total))
      (aset child-ns d (+ (aget child-ns d) ns))
      (record! k total (- total (aget child d1)) (- ns (aget child-ns d1)))
      r)))


;; Points: in, out, new point objects, vector slots written

(def ^:private points-acc (HashMap.))

(def ^:private join-key
  {:3-render :3-render-join :6-compose :6-compose-join :preview :preview-join
   :cue-warnings :cue-warnings-join :other :other-join})

(defn- analyse! [k ins out slots]
  (let [seen (IdentityHashMap.)]
    (doseq [f ins p f] (.put seen p true))
    (let [out-points (reduce + 0 (map count out))
          fresh (reduce + 0 (for [f out p f :when (not (.containsKey seen p))] 1))
          prev (or (.get points-acc k) {:calls 0 :in 0 :out 0 :new-points 0 :slots 0})]
      (.put points-acc k (-> prev
                             (update :calls inc)
                             (update :in + (reduce + 0 (map count ins)))
                             (update :out + out-points)
                             (update :new-points + fresh)
                             (update :slots + slots))))))

(defn- shares-tree?
  "Is out in itself, or the same tree under other metadata (vec, with-meta)?"
  [out in]
  (or (identical? out in)
      (and (instance? clojure.lang.PersistentVector out) (instance? clojure.lang.PersistentVector in)
           (identical? (.root ^clojure.lang.PersistentVector out) (.root ^clojure.lang.PersistentVector in))
           (identical? (.tail ^clojure.lang.PersistentVector out) (.tail ^clojure.lang.PersistentVector in)))))

(defn- first-frame-count [frames]
  (count (first (filter seq frames))))


;; The stages

(defn- stages
  "{var {:k (fn [] stage key) :ins (fn [args] frames) :out (fn [result]
   frames) :slots (fn [args result] slots written) :outer? true when it sets
   where for the joins it makes}}"
  []
  (let [one (fn [i] (fn [args] [(nth args i)]))
        out1 (fn [r] (if r [r] []))
        new-vector (fn [i] (fn [args r] (if (shares-tree? r (nth args i)) 0 (count r))))]
    {#'presets/generate-frame-with-params {:k (constantly :1-generate) :ins (constantly []) :out out1 :slots (fn [_ r] (count r))}
     #'presets/generate-frame {:k (constantly :1-generate) :ins (constantly []) :out out1 :slots (fn [_ r] (count r))}
     #'frame-service/apply-item-effects {:k (constantly :2-item-effects) :ins (one 0) :out out1 :slots (new-vector 0)}
     #'frames/concatenate-frames {:k #(join-key (here)) :ins (fn [[fs]] (filterv seq fs)) :out out1
                                  :slots (fn [[fs] r] (- (count r) (first-frame-count fs)))}
     #'frame-service/concatenate-frames {:k #(join-key (here)) :ins (fn [[fs]] (filterv seq fs)) :out out1
                                         :slots (fn [[fs] r] (- (count r) (first-frame-count fs)))}
     #'zone-remap/run-pattern {:k (constantly :4-zone-stage) :ins (fn [[fs]] (vec (vals fs))) :out (fn [r] (vec (vals (:frames r))))
                               :slots (constantly 0)}
     #'frame-service/apply-global-effects-to-frame {:k (constantly :5-global-effects) :ins (one 0) :out out1 :slots (new-vector 0)}
     #'show-clock/render {:k (constantly :render-other) :outer :3-render :ins (constantly []) :out (constantly []) :slots (constantly 0)}
     #'compose/cue-warnings {:k (constantly :cue-warnings) :outer :cue-warnings :ins (constantly []) :out (constantly []) :slots (constantly 0)}
     #'frame-service/preview-data {:k (constantly :preview-other) :outer :preview :ins (constantly []) :out (fn [r] [(:points r)]) :slots (constantly 0)}
     #'compose/projector-frame {:k (constantly :6-compose-other) :outer :6-compose
                                :ins (fn [[cues _ _]] (vec (mapcat (comp vals :zone-frames) cues))) :out (fn [r] (if-let [f (:frame r)] [f] []))
                                :slots (constantly 0)}
     #'compose/fit-region {:k (constantly :6-compose-fit-region) :ins (one 0) :out out1 :slots (fn [_ r] (count r))}
     #'fit-guard/guard {:k (constantly :7-fit-guard) :ins (one 0) :out (fn [r] [(:frame r)])
                        :slots (fn [[f] r] (if (identical? f (:frame r)) 0 (count (:frame r))))}
     #'multi-engine/apply-projector-effects {:k (constantly :8-projector-effects) :ins (one 0) :out out1 :slots (new-vector 0)}
     #'safety/apply-safety {:k (constantly :9-safety) :ins (one 1) :out out1 :slots (new-vector 1)}
     #'multi-engine/stamp {:k (constantly :9-stamp) :ins (one 1) :out out1 :slots (constantly 0)}
     #'frame-rules/sanitize-frame {:k (constantly :10-sanitize) :ins (one 0) :out out1 :slots (new-vector 0)}}))

(defn- wrapper [mode {:keys [k ins out slots outer]} f]
  (fn [& args]
    (let [prev (here)]
      (when outer (aset ^objects where 0 outer))
      (try
        (case mode
          :bytes (measured (k) #(apply f args))
          :points (let [r (apply f args)]
                    (analyse! (k) (ins args) (out r) (slots args r))
                    r))
        (finally (aset ^objects where 0 prev))))))

(defn- with-stages* [mode thunk]
  (let [ss (stages)
        originals (into {} (map (fn [v] [v @v])) (keys ss))]
    (try
      (doseq [[v spec] ss] (alter-var-root v (fn [f] (wrapper mode spec f))))
      (thunk)
      (finally
        (doseq [[v f] originals] (alter-var-root v (constantly f)))))))


;; One tick of the app: the clock's render (and its cue warnings when due),
;; each laser's engine frame, its encoding, and the preview

(def ^:private packet-buf (stream/create-packet-buffer))

(defn- encode! [frame]
  (let [points (frame-rules/sanitize-frame frame)]
    (when (seq points)
      (measured :11-encode
                #(hello/wrap-channel-message
                  (stream/frame->packet packet-buf points 0 1000 40040 :output-config output-config/standard-config)
                  {:sequence 1})))))

(defn- app-tick! [i lasers]
  (let [s (sc/tick! i)]
    (doseq [p lasers]
      (some-> (#'multi-engine/projector-frame p s) encode!))
    (some-> (:preview s) deref)
    (compose/cue-warnings (:cues s) (:routing s))
    s))


;; The report

(defn- per-tick [k ticks]
  (let [a (cell k)] [(long (aget a 0)) (/ (aget a 1) (double ticks)) (/ (aget a 3) (* 1e3 ticks))]))

(defn- table [label ticks pts]
  (println (str "\n== " label " (" (sc/machine) "), " ticks " ticks"))
  (println (format "%-24s %6s %9s %9s %9s %9s %13s %8s %10s" "stage" "calls" "points in" "out" "new pts" "slots" "bytes/tick" "B/out pt" "µs/tick"))
  (let [ks (sort-by #(let [[_ n] (re-find #"^(\d+)" (name %))] [(if n (Long/parseLong n) 99) (name %)])
                    (into (set (keys acc)) (keys pts)))]
    (doseq [k ks]
      (let [[calls b us] (per-tick k ticks)
            {:keys [in out new-points slots] :as p} (get pts k)]
        (println (format "%-24s %6s %9s %9s %9s %9s %,13.0f %8s %,10.1f" (name k)
                         (if p (:calls p) (quot calls ticks)) (or in "") (or out "") (or new-points "") (or slots "")
                         b (if (and out (pos? out)) (format "%.0f" (/ b out)) "") us))))
    (println (format "%-24s %6s %9s %9s %9s %9s %,13.0f %8s %,10.1f   (all of it, per tick)" "total, inclusive" "" "" "" "" ""
                     (/ (aget (cell :tick-other) 2) (double ticks)) ""
                     (/ (reduce + (map #(aget (cell %) 3) ks)) (* 1e3 ticks))))))

(defn- results
  "{stage {:calls :bytes :us …points}} per tick, and :total-bytes and
   :total-us, for probe.out."
  [ticks pts]
  (let [ks (into (set (keys acc)) (keys pts))]
    (assoc (into (sorted-map)
                 (for [k ks]
                   (let [[calls b us] (per-tick k ticks)]
                     [k (merge {:calls (if-let [p (get pts k)] (:calls p) (quot calls ticks)) :bytes b :us us}
                               (select-keys (get pts k) [:in :out :new-points :slots]))])))
           :total-bytes (/ (aget (cell :tick-other) 2) (double ticks))
           :total-us (/ (reduce + (map #(aget (cell %) 3) ks)) (* 1e3 ticks))
           :machine (sc/machine))))

(defn run [label state cells warm ticks]
  (sc/play! state cells)
  (.clear acc)
  (.clear points-acc)
  (let [s0 (sc/tick! 0)
        lasers (sc/pids s0)]
    (dotimes [i warm] (app-tick! (inc i) lasers))
    ;; One tick's points
    (with-stages* :points #(app-tick! (inc warm) lasers))
    (let [pts (into {} points-acc)]
      (.clear acc)
      (with-stages* :bytes #(dotimes [i ticks] (measured :tick-other (fn [] (app-tick! (+ 2 warm i) lasers)))))
      (table label ticks pts)
      (when-let [out (System/getProperty "probe.out")]
        (spit out (pr-str (results ticks pts))))
      {:lasers (count lasers) :pts pts})))

(defn -main []
  (case (System/getProperty "probe.load" "busy")
    "busy" (run "BUSY: 12 lasers (rig-state 12), 7 cues (every preset, the shipped effect presets; 3,509 points rendered), Map cycle L/R and Each laser (13,005-16,250 composed)"
                (sc/busy-state) sc/busy-cells 600 360)
    "realistic" (run "REALISTIC: legacy rig (3 lasers + Crowd), 3 cues, ~750 points" (sc/realistic-state) sc/realistic-cells 600 300)
    "stress" (run "STRESS: 100 lasers (shared rig), 10 cues × 3 keys × 1,000 points" (sc/stress-state) sc/stress-cells 40 20)))

(when-not (System/getProperty "probe.repl")
  (-main)
  (flush)
  (shutdown-agents)
  (System/exit 0))
