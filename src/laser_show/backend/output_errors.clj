(ns laser-show.backend.output-errors
  "Errors on the output path (engine threads, the show clock, effect chains),
   logged without flooding the log.

   report! logs a WARN with the stack the first time a key fails, then at most
   once every 10 s per key: with the stack again if the message changed, else
   with how often it failed meanwhile. ok! clears a key and logs its recovery.
   Inside without-reports (an .ild export's render) both do nothing.

   Keys: [:engine id], [:provider projector-id], [:projector-effects
   projector-id], [:calibration projector-id] (a calibration effect was
   skipped: the message names it), [:item-effects item-id],
   [:global-effects], [:show-look cells] (a playing show's recorded look
   chain on its frames, named by its effect cells: the frames stay as they
   were), [:effect instance-id], [:effect-params instance-id]
   (a parameter is NaN: the effect runs, its points go dark), [:render
   cell], [:run cell] (a cue the show clock couldn't step, or a follower it
   couldn't chase, reported while its source runs: :show-clock/run-failed;
   forgotten when the clock starts), [:routing] (the show clock's resolver, routing.rig),
   [:show-clock-status] (its status step), [:vibe-step] (auto-advance and
   the stuck-key watchdog), [:show-clock], [:live-edit source-id] (a
   visual editor's drag that the render couldn't apply: it is dropped, and
   the drag's press aborted).

   Only the next success of what a key names clears it, so the keys of an
   effect or a cue whose code stops running, [:effect id], [:effect-params
   id], [:item-effects id], [:show-look cells] and [:render cell] (an
   effect switched off or deleted, its cue or show stopped), stay failing
   until the app restarts: failing? stays true, and the log never says
   they recovered."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]))

(def ^:const LOG_INTERVAL_MS 10000)

(defonce ^:private errors (atom {}))

(def ^:dynamic *reporting?*
  "False on a thread rendering away from the live output (an .ild export,
   without-reports): report!, ok! and forget! change nothing there, so the
   render neither clears a live laser's failing key nor shows its own
   failures as the live laser's. failing? and snapshot still read the live
   map."
  true)

(defmacro without-reports
  "Run body with report!, ok! and forget! doing nothing on this thread
   (*reporting?* false)."
  [& body]
  `(binding [*reporting?* false] ~@body))

(defn- now-ms [] (System/currentTimeMillis))

(defn message
  "A failure's message, as a projector's status shows it: an ex-info's
   message as it is (it is written for people, as a driver's \"E-stop
   active\" is), any other Throwable's class and message (the class says
   what failed: \"java.net.SocketException: …\"), a string as it is. A
   Throwable with no message is its class."
  [e]
  (cond
    (string? e) e
    (str/blank? (.getMessage ^Throwable e)) (.getName (class e))
    (instance? clojure.lang.ExceptionInfo e) (.getMessage ^Throwable e)
    :else (str (.getName (class e)) ": " (.getMessage ^Throwable e))))

(defn- record
  [entry now message]
  (cond
    (nil? entry)
    {:message message :count 1 :first-ms now :last-ms now
     :logged-ms now :logged-count 1 :logged-message message :log :stack}

    (>= (- now (:logged-ms entry)) LOG_INTERVAL_MS)
    (assoc entry :message message :count (inc (:count entry)) :last-ms now
           :logged-ms now :logged-count (inc (:count entry)) :logged-message message
           :log (if (= message (:logged-message entry)) :count :stack)
           :since-log (- (inc (:count entry)) (:logged-count entry))
           :log-interval-ms (- now (:logged-ms entry)))

    :else
    (assoc entry :message message :count (inc (:count entry)) :last-ms now :log nil)))

(defn report!
  "Record a failure of key: a Throwable, or a message string. Logs at most
   once per 10 s per key."
  [key e]
  (when *reporting?*
    (let [now (now-ms)
          message (message e)
          entry (get (swap! errors update key record now message) key)]
      (case (:log entry)
        :stack (if (string? e)
                 (log/warn (str "Output error " (pr-str key) ":") message)
                 (log/warn e (str "Output error " (pr-str key) ":") message))
        :count (log/warn (format "Output error %s still failing: %d times in the last %d s (%s)"
                                 (pr-str key) (:since-log entry)
                                 (quot (:log-interval-ms entry) 1000) message))
        nil))))

(defn ok!
  "Key worked. If it was failing, clear it and log the recovery."
  [key]
  (when (and *reporting?* (contains? @errors key))
    (let [[old _] (swap-vals! errors dissoc key)]
      (when-let [entry (get old key)]
        (log/info (format "Output error %s recovered after %d %s"
                          (pr-str key) (:count entry)
                          (if (= 1 (:count entry)) "failure" "failures")))))))

(defn forget!
  "Forget key's failure without logging: what failed is gone, and the key
   isn't its any more (a streaming engine's next run takes [:engine id]
   over). Nothing for a key that isn't failing."
  [key]
  (when (and *reporting?* (contains? @errors key))
    (swap! errors dissoc key))
  nil)

(defn failing?
  "True if any key is failing."
  []
  (boolean (seq @errors)))

(defn snapshot
  "{key {:message :count :first-ms :last-ms :logged-ms}} of every failing key."
  []
  (update-vals @errors #(select-keys % [:message :count :first-ms :last-ms :logged-ms])))

(defn clear!
  "Forget every error without logging (for tests)."
  []
  (reset! errors {}))
