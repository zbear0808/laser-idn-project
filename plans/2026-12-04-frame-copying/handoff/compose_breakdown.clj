;; What a tick's routing costs at 100 lasers, part by part, on the zones
;; revisions' code (zones-revisions/zv4). Run from that worktree's root:
;;   clj -M:mac-arm:dev -i <this file>
(ns perf.compose-breakdown
  (:require [clj-async-profiler.core :as prof]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.animation.frames :as frames]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.scale-timing-test :as st]
            [laser-show.routing.targets :as targets]
            [laser-show.test-support.rigs :as rigs])
  (:import [java.lang.management ManagementFactory]))

(def cues-fn @#'st/cues)
(def machine @#'st/machine)
(def pictures @#'compose/pictures)
(def plan-of @#'compose/plan-of)

(defn micros [f warm runs]
  (dotimes [_ warm] (f))
  (let [ns (vec (sort (for [_ (range runs)]
                        (let [t0 (System/nanoTime)] (f) (- (System/nanoTime) t0)))))]
    (/ (nth ns (quot runs 2)) 1e3)))

(defn alloc-bytes [f n]
  (let [mx ^com.sun.management.ThreadMXBean (ManagementFactory/getThreadMXBean)
        tid (.getId (Thread/currentThread))]
    (dotimes [_ 5] (f))
    (let [b0 (.getThreadAllocatedBytes mx tid)]
      (dotimes [_ n] (f))
      (/ (- (.getThreadAllocatedBytes mx tid) b0) (double n)))))

(defn setup [state map-id zone-of]
  (let [r (rig/routing (rig/routing-inputs state map-id))]
    {:r r
     :pids (vec (sort-by #(get-in r [:outputs % :index]) (keys (:outputs r))))
     :cs (cues-fn zone-of)}))

(defn counts [{:keys [r pids cs]}]
  (let [scanned (reduce + (for [c cs [k _] (:zone-frames c) ref (rig/key-refs k)]
                            (count (rig/resolve-ref r ref))))
        per (for [p pids]
              {:points (count (:frame (compose/projector-frame cs r p)))
               :pictures (count (mapcat #(pictures (:zone-frames %) r p) cs))
               :matched (reduce + (for [c cs [k _] (:zone-frames c) ref (rig/key-refs k)]
                                    (count (filter #(= p (nth % 0)) (rig/resolve-ref r ref)))))})
        rng (fn [k] (let [xs (map k per)] [(apply min xs) (apply max xs) (long (/ (reduce + xs) (count xs)))]))]
    {:lasers (count pids)
     :entries-scanned-per-laser-per-tick scanned
     :entries-matched-per-laser [:min-max-mean (rng :matched)]
     :frames-joined-per-laser [:min-max-mean (rng :pictures)]
     :points-composed-per-laser [:min-max-mean (rng :points)]}))

(defn breakdown [{:keys [r pids cs]}]
  (let [regions (fn [p] (get-in r [:outputs p :regions]))
        plans (into {} (for [p pids]
                         [p (into [] (comp (map #(pictures (:zone-frames %) r p)) (filter seq)
                                           (map #(plan-of % (regions p) false)))
                                  cs)]))
        builts (into {} (for [p pids] [p (into [] (keep #(compose/build % (regions p))) (plans p))]))
        full #(doseq [p pids] (compose/projector-frame cs r p))
        scan #(doseq [p pids c cs [k _] (:zone-frames c)]
                (into [] (comp (mapcat (fn [ref] (rig/resolve-ref r ref)))
                               (filter (fn [e] (= p (nth e 0)))))
                      (rig/key-refs k)))
        pics #(doseq [p pids] (mapv (fn [c] (pictures (:zone-frames c) r p)) cs))
        build #(doseq [p pids] (into [] (keep (fn [pl] (compose/build pl (regions p)))) (plans p)))
        join #(doseq [p pids] (frames/concatenate-frames (builts p)))
        warn #(compose/cue-warnings cs r)
        warn-points #(doseq [c cs p pids] (compose/cue-points (:zone-frames c) r p))]
    {:us-per-tick-all-lasers
     {:projector-frame (micros full 10 40)
      :a-scan-entries (micros scan 10 40)
      :b-pictures-incl-scan (micros pics 10 40)
      :c-build-each-cue (micros build 10 40)
      :d-join-the-cues (micros join 10 40)}
     :us-per-cue-warnings-run
     {:cue-warnings (micros warn 10 40)
      :cue-points-only (micros warn-points 10 40)}
     :bytes-allocated
     {:projector-frame-per-tick (long (alloc-bytes full 10))
      :cue-warnings-per-run (long (alloc-bytes warn 10))}}))

(defn newest-collapsed []
  (->> (file-seq (io/file "profiling-results"))
       (filter #(str/ends-with? (.getName ^java.io.File %) ".txt"))
       (sort-by #(.lastModified ^java.io.File %))
       last))

(defn norm [frame]
  (-> frame
      (str/replace #"\$fn__\d+" "")
      (str/replace #"__\d+" "")
      (str/replace #"\.(invoke|invokeStatic|invokePrim|doInvoke|applyTo|applyToHelper)$" "")))

(defn top-frames [^java.io.File txt n]
  (let [parsed (keep (fn [^String l]
                       (let [i (.lastIndexOf l " ")]
                         (when (pos? i) [(str/split (subs l 0 i) #";") (Long/parseLong (str/trim (subs l (inc i))))])))
                     (str/split-lines (slurp txt)))
        total (double (reduce + (map second parsed)))
        self (reduce (fn [m [stack c]] (update m (norm (peek stack)) (fnil + 0) c)) {} parsed)
        incl (reduce (fn [m [stack c]] (reduce #(update %1 %2 (fnil + 0) c) m (distinct (map norm stack)))) {} parsed)
        pct (fn [[k v]] (format "%5.1f%%  %s" (* 100 (/ v total)) k))]
    {:samples (long total)
     :self-top (mapv pct (take n (sort-by (comp - val) self)))
     :inclusive-laser-show (mapv pct (take n (sort-by (comp - val) (filter #(re-find #"laser.show" (key %)) incl))))}))

(defn profile! [label f secs]
  (let [t-end (+ (System/nanoTime) (long (* secs 1e9)))]
    (prof/start {:event :cpu})
    (loop [] (f) (when (< (System/nanoTime) t-end) (recur)))
    (prof/stop {})
    (println (str "\n== CPU profile: " label " =="))
    (let [{:keys [samples self-top inclusive-laser-show]} (top-frames (newest-collapsed) 14)]
      (println "samples" samples)
      (println "-- self (where the CPU is when sampled):")
      (run! println self-top)
      (println "-- inclusive, this app's frames:")
      (run! println inclusive-laser-show))))

(defn run-one [label s]
  (println (str "\n######## " label))
  (println (machine))
  (prn (counts s))
  (prn (breakdown s))
  (let [{:keys [r pids cs]} s]
    (profile! (str label ": every laser's projector-frame") #(doseq [p pids] (compose/projector-frame cs r p)) 8)
    (profile! (str label ": cue-warnings") #(compose/cue-warnings cs r) 8)))

(run-one "SHARED 100-laser rig (Front 1-45, Mid 41-70, Back 71-100)"
         (setup (rigs/shared-rig) rigs/shared-map-id #(targets/zone-ref (mod % 3))))
(run-one "EACH LASER map, 100 lasers"
         (setup (rigs/rig-state 100) :map/each-laser #(targets/zone-ref (mod (* 11 %) 100))))
(flush)
(shutdown-agents)
(System/exit 0)
