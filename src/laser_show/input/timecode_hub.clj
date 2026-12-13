(ns laser-show.input.timecode-hub
  "The one place a timecode position comes from. Each source (MIDI
   timecode, input.mtc) keeps a decoder whose anchor model is shared: a
   decoder is synced once it has a full time value, :anchor-seconds is the
   time at :anchor-ns (System/nanoTime), and :heard-ns is when the last
   frame or quarter-frame arrived. position reads any of them the same way,
   and status and mirror-status make the throttled readout app state
   holds."
  (:require [laser-show.timeline.timecode :as tc]))

(def ^:private running-ms
  100.0)

(defn stopped-seconds
  "Where decoder's timecode stopped: its anchor extrapolated to the last
   time it heard anything, or nil before it has an anchor."
  [{:keys [anchor-seconds anchor-ns heard-ns direction]}]
  (when anchor-seconds
    (let [run-ns (max 0.0 (- (double (or heard-ns 0)) (double anchor-ns)))]
      (max 0.0 (+ (double anchor-seconds)
                  (* (if (= :reverse direction) -1.0 1.0) (/ run-ns 1e9)))))))

(defn position
  "Where decoder's timecode is at now-ns: {:state :seconds :fps :tc}.
   :state is :running (heard within 100 ms), :freewheel (up to
   freewheel-ms, still extrapolating at nominal speed) or :stopped.
   :seconds is nil until a full time value arrived; when stopped it's
   where timecode stopped (or was located to)."
  [{:keys [synced? heard-ns anchor-ns anchor-seconds direction fps] :as decoder} now-ns
   {:keys [freewheel-ms]}]
  (let [age-ms (when heard-ns (/ (- (double now-ns) (double heard-ns)) 1e6))
        state (cond
                (or (not synced?) (nil? age-ms)) :stopped
                (< age-ms running-ms) :running
                (< age-ms (double freewheel-ms)) :freewheel
                :else :stopped)
        seconds (cond
                  (nil? anchor-seconds) nil
                  (not synced?) (double anchor-seconds)
                  (= :stopped state) (stopped-seconds decoder)
                  :else (max 0.0 (+ (double anchor-seconds)
                                    (* (if (= :reverse direction) -1.0 1.0)
                                       (/ (- (double now-ns) (double anchor-ns)) 1e9)))))]
    {:state state
     :seconds seconds
     :fps fps
     :tc (when seconds (tc/seconds->tc seconds fps))}))

(defn- status
  [{:keys [state fps tc]}]
  {:state state
   :fps fps
   :text (when (and tc (not= :stopped state)) (tc/format-tc tc))})

(defn mirror-status
  "The status map to store, given the stored one (or nil). Returns `old`
   itself when nothing needs writing."
  [old pos now-ms]
  (let [new (status pos)]
    (cond
      (= (dissoc old :at-ms) new) old
      (or (not= (:state old) (:state new))
          (not= (:fps old) (:fps new))
          (>= (- (long now-ms) (long (:at-ms old 0))) 100)) (assoc new :at-ms now-ms)
      :else old)))

(defn current
  "Position right now of the MIDI timecode decoder in decoders ({:mtc d})."
  [decoders]
  (position (:mtc decoders) (System/nanoTime) {:freewheel-ms 500.0}))
