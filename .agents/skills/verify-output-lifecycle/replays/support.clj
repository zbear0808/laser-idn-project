(ns replays.support
  "What the replays of verify-output-lifecycle's findings share: holds at the
   app's own steps, named threads, a log with times, and the recording
   driver's verdict."
  (:require [laser-show.animation.frame :as frame]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd])
  (:import [java.util.concurrent.locks LockSupport]))

(def lit-frame (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [0.5 0.5 1.0 1.0 1.0]]))

(defn pause! [ms]
  (let [end (+ (System/nanoTime) (* 1000000 (long ms)))]
    (loop []
      (let [left (- end (System/nanoTime))]
        (when (pos? left)
          (LockSupport/parkNanos left)
          (recur))))))

(defn until! [pred ms]
  (let [end (+ (System/currentTimeMillis) (long ms))]
    (loop []
      (cond (pred) true
            (> (System/currentTimeMillis) end) (throw (ex-info "until! timed out" {}))
            :else (do (pause! 1) (recur))))))

(defn hold [] {:entered (promise) :release (promise) :armed (atom true)})

(defn hold! [h]
  (when (compare-and-set! (:armed h) true false)
    (deliver (:entered h) (System/nanoTime))
    (let [interrupted (atom false)]
      (loop []
        (when (= ::again (try (deref (:release h) 20000 nil) nil
                              (catch InterruptedException _ (reset! interrupted true) ::again)))
          (recur)))
      (when @interrupted (.interrupt (Thread/currentThread))))))

(defn release! [h] (deliver (:release h) true))

(defn entered! [h] (deref (:entered h) 20000 nil))

(defn named-thread ^Thread [nm f]
  (doto (Thread. ^Runnable f ^String nm) (.setDaemon true) (.start)))

(defn log [t0 & xs]
  (println (format "%6d ms" (long (/ (- (System/nanoTime) (long t0)) 1e6))) (apply str (interpose " " xs))))

(defn closed? [rec] (boolean (some #(= :close (first %)) @(:calls rec))))

(defn sends [rec] (filterv #(= :send (first %)) @(:calls rec)))

(defn compact [rec]
  (->> @(:calls rec)
       (remove #(#{:status :ready?} (first %)))
       (map (fn [c] (let [s (:session (meta c))]
                      (if (= :send (first c)) [s (if (zero? (long (second c))) :dark :lit)] [s (first c)]))))
       (partition-by identity)
       (mapv (fn [run] (if (next run) (conj (first run) (count run)) (first run))))))

(defn report [t0 rec e]
  (log t0 "calls (session, call, xN):" (pr-str (compact rec)))
  (log t0 "violations:" (pr-str (rd/violations rec)))
  (log t0 "running?" (se/running? e)))

(defn engine [rec provider fps]
  (se/create-driver-engine (:driver rec) {} provider :id :test/recording :fps fps))

(defn streaming! [rec n]
  (until! #(<= (long n) (count (sends rec))) 5000))

(defn stopper! [e]
  (named-thread "output-lifecycle" #(se/stop-all! [e])))
