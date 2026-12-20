(ns render-cadence.probe
  (:require [clojure.java.io :as io]
            [flashback-mock.usbip :as usbip]
            [laser-show.animation.cue-chains :as chains]
            [laser-show.animation.show-time :as time]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.events.core :as events]
            [laser-show.latency-bench :as lb]
            [laser-show.services.show-clock :as clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.machine :as machine]
            [laser-show.timeline.playback :as playback])
  (:import [java.util ArrayList Random]
           [java.util.concurrent ExecutorService]))

(set! *warn-on-reflection* true)

(defn- cue [id points]
  {:items [(chains/create-preset-instance
            :circle {:params {:radius 0.48 :num-points points :blue 1.0
                              :red (/ (quot id 16) 15.0) :green (/ (mod id 16) 15.0)}
                     :effects [{:id (random-uuid) :effect-id :rotation :enabled? true
                                :params {:angle {:type :sine :min 0.0 :max 360.0 :period 2.0}}}]})]})

(defn- start-look [st id]
  (-> st (assoc-in [:playback :active-cues] {}) (playback/start-cue (mod id 16) (quot id 16))))

(defn- stamp-chunk [ns points _ rate]
  (loop [i 0 prev -1 marks []]
    (if (= i (count points))
      {:ns ns :n i :rate rate :marks marks :duration-ns (* i (/ 1e9 (double rate)))}
      (let [[_ _ r g b] (nth points i)
            id (if (> (double b) 0.1)
                 (+ (* 16 (Math/round (* 15.0 (/ (double r) (double b)))))
                    (Math/round (* 15.0 (/ (double g) (double b))))) -1)]
        (recur (inc i) id (if (and (>= id 0) (not= id prev)) (conj marks [i id]) marks))))))

(defn- receive-chunks! [rate streams ^ArrayList chunks fb3?]
  (add-watch streams ::sweep
             (fn [_ _ old new]
               (doseq [[k s] new :when (and (:points s) (not= (:frames s) (get-in old [k :frames])))]
                 (let [chunk (stamp-chunk (:last-ns s) (:points s) nil rate)
                       decoded (* 1000.0 (double (:duration-us s)))]
                   (.add chunks (assoc chunk :duration-ns (if fb3? decoded (:duration-ns chunk))
                                      :rate-ok? (if fb3? (or (= rate (:pps s)) (= 30000 (:pps s)))
                                                    (<= (Math/abs (- decoded (double (:duration-ns chunk)))) 501.0)))))))))

(defn- playback [chunks]
  (loop [cs (seq chunks) end 0.0 out (transient [])]
    (if-let [c (first cs)]
      (let [arr (double (:ns c)) start (max arr end)]
        (recur (next cs) (+ start (double (:duration-ns c)))
               (conj! out [start (/ 1e9 (double (:rate c))) (when (> arr end) arr) (- start end)])))
      (persistent! out))))

(defn- report [chunks events t0 end]
  (let [plays (playback chunks)
        hits (reduce (fn [m [chunk [start per]]]
                       (reduce (fn [m [i id]]
                                 (if (contains? m id) m
                                     (assoc m id [(long (:ns chunk)) (long (+ (double start) (* (long i) (double per))))])))
                               m (:marks chunk))) {} (map vector chunks plays))
        rows (mapv (fn [[id at]]
                     (when-let [[arr play] (get hits id)]
                       (assert (<= at arr play) [id at arr play])
                       {:wire-ms (/ (- (long arr) (long at)) 1e6) :play-ms (/ (- (long play) (long at)) 1e6)})) events)
        live (filter #(<= t0 (:ns %) end) chunks)
        dry (for [[_ _ dry gap] plays :when (and dry (<= t0 dry end))] (/ (double gap) 1e6))]
    {:samples (vec (remove nil? rows)) :missed (count (filter nil? rows))
     :chunks (count live) :rate-errors (count (filter #(false? (:rate-ok? %)) live)) :chunk-size (#'lb/pct (map :n live))
     :fifo-gaps (vec dry) :elapsed (/ (- (long end) (long t0)) 1e9)}))

(defn- start-clock! [hz running done ticks]
  (let [interval (timing/fps->interval-nanos hz)]
    (doto (worker/daemon-thread
           "bench-render" (fn []
                            (try
                              (loop [deadline (System/nanoTime)]
                                (timing/park-until deadline #(deref running))
                                (when @running
                                  (let [at (System/nanoTime)]
                                    (clock/tick! at)
                                    (swap! ticks conj [at (System/nanoTime)])
                                    (recur (timing/next-deadline deadline (System/nanoTime) interval)))))
                              (deliver done :ok)
                              (catch Throwable t (deliver done t))))) .start)))

(defn- run-case [usb-dry rate hz n paths lead seed event-count]
  (assert (< 0 event-count 256))
  (let [rng (Random. seed)
        projectors (into {} (for [id paths] [id {:name (name id) :enabled? true :zone-groups [] :scan-rate rate}]))
        st (-> (domains/build-initial-state) (assoc :projectors projectors)
               (assoc-in [:chains :cue-chains] (into {} (for [i (range (inc event-count))] [[(mod i 16) (quot i 16)] (cue i n)])))
               (start-look 0))
        ds (atom {}) es (atom {}) sizes (atom {}) running (atom true) done (promise) ticks (atom [])]
    (state/init-state! st)
    (time/reset-runtime!)
    (try
      (events/set-dispatch-fn! (fn [event] (.execute ^ExecutorService events/event-executor ^Runnable #(events/event-handler event))))
      (doseq [path paths]
        (let [d ((get @#'lb/devices path))
              provide (#'me/create-projector-frame-provider path)]
          (swap! ds assoc path d)
          (swap! es assoc path
                 (se/create-driver-engine (:driver d) (:config d)
                                          (fn [req]
                                            (let [frame (provide req)]
                                              (swap! sizes update-in [path (count frame)] (fnil inc 0))
                                              frame))
                                          :id path :fps 60 :scan-rate rate :lead-ms-of (constantly lead)))))
      (clock/tick! (System/nanoTime))
      (doseq [path paths]
        (let [frame (me/projector-frame path (time/latest))]
          (assert (some #(> (double (nth % 4)) 0.1) frame) [path :fixture-not-lit (count frame)])))
      (let [thread (start-clock! hz running done ticks)]
        (try
          (run! se/start! (vals @es))
          (timing/park-until (+ (System/nanoTime) 2500000000) (constantly true))
          (let [stats #(update-vals @es se/get-stats)
                rates (update-vals @es #(get @(:session-info %) :scan-rate))
                _ (assert (every? #{rate} (vals rates)) [rate rates])
                before (stats)
                t0 (System/nanoTime)
                events (mapv (fn [id]
                               (timing/park-until (+ (System/nanoTime) (* 1000000 (+ 72 (.nextInt rng 64)))) (constantly true))
                               (let [at (System/nanoTime)]
                                 (events/write-state! start-look id)
                                 [id at])) (range 1 (inc event-count)))
                _ (timing/park-until (+ (System/nanoTime) 350000000) (constantly true))
                end (System/nanoTime)
                after (stats)
                device-stats (into {} (for [[path d] @ds :when (:stats d)] [path ((:stats d))]))]
            (se/stop-all! (vals @es))
            (timing/park-until (+ (System/nanoTime) 200000000) (constantly true))
            {:hz hz :n n :rate rate :paths paths :lead lead :seed seed :count event-count :device-stats device-stats
             :tick-ms (#'lb/pct (for [[a b] @ticks :when (<= t0 a end)] (/ (- (long b) (long a)) 1e6)))
             :sizes @sizes :usb-underruns (count (filter #(<= t0 % end) @usb-dry))
             :data (into {} (for [[path d] @ds]
                                           [path (assoc (report ((:chunks d)) events t0 end)
                                                        :engine-underruns (- (:underruns (after path)) (:underruns (before path))))]))})
          (finally (reset! running false) (worker/join-fully thread 2000)
                   (let [result (deref done 1000 :timeout)] (when-not (= :ok result) (throw (ex-info "Clock failed" {:result result})))))))
      (finally
        (se/stop-all! (vals @es))
        (doseq [d (vals @ds)] ((:stop! d)))
        (events/flush!) (events/set-dispatch-fn! nil)))))

(defn- quiet! []
  (let [until (+ (System/nanoTime) 180000000000)]
    (loop []
      (when-let [busy (seq (machine/other-busy-jvms))]
        (when (> (System/nanoTime) until) (throw (ex-info "Timing machine still busy" {:jvms busy})))
        (timing/park-until (+ (System/nanoTime) 3000000000) (constantly true))
        (recur)))))

(defn execute! [cases path]
  (println "Machine:" (machine/describe))
  (let [usb-dry (atom []) emit @#'usbip/emit!]
    (with-redefs-fn {#'lb/chunk-of stamp-chunk
                     #'usbip/emit! (fn [srv ev]
                                     (doseq [p (get-in ev [:result :problems]) :when (= :underrun (:rule p))]
                                       (swap! usb-dry conj (:ns ev)))
                                     (emit srv ev))}
    (fn []
      (loop [[trial & more] cases retry 0]
        (when trial
          (quiet!)
          (let [args trial
                [rate & args] (if (= 6 (count args)) (cons 30000 args) args)
              busy (atom []) watching (atom true)
              watcher (doto (worker/daemon-thread "load-watch" (fn [] (while @watching
                                                                         (when-let [js (seq (machine/other-busy-jvms))] (swap! busy conj js))
                                                                         (timing/park-until (+ (System/nanoTime) 1000000000) #(deref watching))))) .start)
              r (try (with-redefs-fn {#'lb/stream-watch! (partial receive-chunks! rate)}
                       #(apply run-case usb-dry rate args))
                     (finally (reset! watching false) (worker/join-fully watcher 2000)))
              out (assoc r :other-busy-jvms @busy)]
          (spit (io/file path) (str (pr-str out) "\n") :append true)
          (println "CASE" rate args :busy (count @busy) :sizes (:sizes r) :tick (:tick-ms r)
                   (mapv (fn [[k v]] [k (:missed v) (#'lb/pct (map :play-ms (:samples v))) (count (:fifo-gaps v))]) (:data r))) (flush)
          (if (and (seq @busy) (< retry 2))
            (recur (cons trial more) (inc retry))
            (recur more 0))))))))
  (println "Machine:" (machine/describe)))
