(ns laser-show.status.lead-test
  "What Settings → Buffer says: why the buffer test can't start (why-not), how
   far it is, what it found, and what this computer keeps queued now. Pure."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.text :as phrases]
            [laser-show.output.fields :as fields]
            [laser-show.output.lead-advice :as lead-advice]
            [laser-show.routing.rig :as rig])
  (:import [java.time Instant ZoneId]
           [java.time.format DateTimeFormatter]
           [java.util Locale]))

(defn- time-text
  [pattern ms]
  (.format (DateTimeFormatter/ofPattern pattern Locale/ENGLISH)
           (.atZone (Instant/ofEpochMilli (long ms)) (ZoneId/systemDefault))))

(defn- minutes-text [secs]
  (phrases/count-text (long (Math/ceil (/ (double secs) 60.0))) "minute" "minutes"))

(defn- buffered-lasers
  [state]
  (let [drivers (get-in state [:backend :output :drivers])]
    (filterv #(and (rig/enabled? %) (:buffered? (get drivers (rig/driver-id %))))
             (vals (:projectors state)))))

(defn why-not
  "Why the buffer test can't start on state, a sentence, or nil when it can."
  [state]
  (cond
    (true? (get-in state [:backend :streaming :running?]))
    "Stop streaming to run the test: it would slow the show down."

    (empty? (buffered-lasers state))
    "Nothing to test: no laser that is on has a buffer. IDN lasers don't have one; FB3, FB4 and ILDAWave do."))

(def what-it-does
  "The test in a sentence, with how long it takes."
  (str "The test plays your cues on this computer for "
       (minutes-text (reduce + (vals lead-advice/standard-times)))
       ", as many lasers as are on, and sends nothing to them. Have the programs open that you use in a show."))

(def caveat
  "What a result can't promise."
  (str "A shorter buffer makes lasers react sooner, but they go dark for a moment if this computer stalls for longer than it did "
       "in the test. Test again after you add lasers or change what else runs on this computer."))

(defn- later-text [ms]
  (str "Lasers react " ms " ms later, and FB3 and FB4 draw for up to that much longer after E-STOP or BLACKOUT."))

(defn- headline
  [{:keys [verdict lead-ms current-ms]}]
  (case verdict
    :shorter (str "This computer can use " lead-ms " ms. Lasers react " (- current-ms lead-ms) " ms sooner.")
    :same (str lead-ms " ms is right for this computer.")
    :longer (str "This computer needs " lead-ms " ms. " (later-text (- lead-ms current-ms)))
    :too-slow (str "This computer needs more than the " lead-ms " ms allowed. Close other programs or use fewer lasers, then test again.")))

(defn- measured-text
  [{:keys [worst-ms worst-at-ms lasers stalls current-ms]}]
  (str "The slowest moment used " (format "%.1f" (double worst-ms)) " ms, at " (time-text "HH:mm:ss" worst-at-ms)
       ", with " (phrases/count-text lasers "laser" "lasers") "."
       (when (pos? stalls)
         (str " With " current-ms " ms, lasers would have gone dark " (phrases/count-text stalls "time" "times") "."))))

(defn result-texts
  "{:headline :detail :use-ms} of a buffer test's result: :use-ms, the lead to offer,
   given only when it differs from the one in use."
  [{:keys [outcome verdict lead-ms current-ms message] :as result}]
  (case outcome
    :measured (cond-> {:headline (headline result) :detail (measured-text result) :verdict verdict}
                (not= lead-ms current-ms) (assoc :use-ms lead-ms))
    :no-queue {:headline "None of the lasers could be measured: their drivers didn't say how full their buffer is."}
    :stopped {:headline "The test was stopped before its end, so it has no result."}
    :streaming {:headline "The test didn't start, since the lasers were streaming."}
    {:headline (str "The test failed" (when message (str ": " message)))}))

(defn progress
  "{:part :text} of a running test: how much is done, 0 to 1, and what is left."
  [{:keys [done-secs total-secs]}]
  (if done-secs
    {:part (/ (double done-secs) (double total-secs))
     :text (str "About " (minutes-text (max 1 (- total-secs done-secs))) " left. Streaming ends the test.")}
    {:part 0.0 :text "Starting the test…"}))

(defn- finite-long [x]
  (when-let [d (cue-timing/finite x)]
    (Math/round (double d))))

(defn- tested-text
  [{:keys [at-ms lasers]} lasers-on]
  (let [at (finite-long at-ms)
        lasers (finite-long lasers)]
    (when (and at lasers)
      (str "From a test on " (time-text "d MMM yyyy, HH:mm" at) " with " (phrases/count-text lasers "laser" "lasers") "."
           (when (> lasers-on lasers)
             (str " " lasers-on " are on now, so test again."))))))

(defn- own-text
  [lasers]
  (let [n (count (filter #(fields/clamp-lead-ms (:lead-ms %)) lasers))]
    (when (pos? n)
      (str (if (= 1 n) "1 laser keeps the Lead" (str n " lasers keep the Lead"))
           " set on its card. To follow this computer instead, press \"Use this computer's\" there."))))

(defn now-texts
  "What this computer keeps queued now, lead-ms (extractors/computer-lead-ms): {:headline :details
   :default?}, from state's [:config :output], its lasers and their drivers."
  [state lead-ms]
  (let [output (get-in state [:config :output])
        default? (nil? (fields/clamp-lead-ms (:lead-ms output)))
        lasers (buffered-lasers state)
        on (count (filter rig/enabled? (vals (:projectors state))))
        test (:lead-test output)]
    {:headline (str "This computer keeps " lead-ms " ms of light queued for each laser with a buffer"
                    (if default? " (the default)." "."))
     :default? default?
     :details (filterv #(not (str/blank? %))
                       [(when (and (not default?) (map? test)) (tested-text test on))
                        (own-text lasers)])}))
