(ns laser-show.backend.output-errors
  "Errors on the output path, logged without flooding: report! logs a WARN
   with the stack the first time a key fails, then at most once every 10 s
   per key; ok! clears a key and logs its recovery. Keys name what failed:
   [:engine id], [:provider id], [:effect id], [:render cell], [:show-clock] …
   Only the next success of what a key names clears it."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const LOG_INTERVAL_MS 10000)

(defonce ^:private errors (atom {}))

(def ^:dynamic *reporting?*
  "False on a thread rendering away from the live output (an .ild export,
   without-reports): report!, ok! and forget! change nothing there. failing?,
   failures and snapshot still read the live map."
  true)

(defmacro without-reports
  "Run body with report!, ok! and forget! doing nothing on this thread
   (*reporting?* false)."
  [& body]
  `(binding [*reporting?* false] ~@body))

(defn- now-ms [] (System/currentTimeMillis))

(defn message
  "A failure's message, as a projector's status shows it: an ex-info's
   message as it is, any other Throwable's class and message (its class
   alone with no message), a string as it is."
  [e]
  (cond
    (string? e) e
    (str/blank? (.getMessage ^Throwable e)) (.getName (class e))
    (instance? clojure.lang.ExceptionInfo e) (.getMessage ^Throwable e)
    :else (str (.getName (class e)) ": " (.getMessage ^Throwable e))))

(def ^:private ^:const MAX_CAUSES 10)

(defn- network-cause
  [e]
  (->> (iterate ex-cause e)
       (take-while some?)
       (take MAX_CAUSES)
       (u/seek #(str/starts-with? (.getName (class %)) "java.net."))))

(defn failure
  "A failure as a projector's status has it: {:message}, with :cause {:class
   :message} when a java.net exception is in e's chain (at most 10 deep): the
   first one, whose own message says which failure of the network it is."
  [e]
  (let [cause (when-not (string? e) (network-cause e))]
    (cond-> {:message (message e)}
      cause (assoc :cause {:class (.getName (class cause)) :message (str (ex-message cause))}))))

(defn- record
  [entry ^long now {:keys [message] :as failure}]
  (if (nil? entry)
    (assoc failure
           :count 1 :first-ms now :last-ms now
           :logged-ms now :logged-count 1 :logged-message message :log :stack)
    (let [entry (merge (dissoc entry :cause) failure)
          count' (inc (long (:count entry)))
          since-logged (- now (long (:logged-ms entry)))]
      (if (>= since-logged LOG_INTERVAL_MS)
        (assoc entry :count count' :last-ms now
               :logged-ms now :logged-count count' :logged-message message
               :log (if (= message (:logged-message entry)) :count :stack)
               :since-log (- count' (long (:logged-count entry)))
               :log-interval-ms since-logged)
        (assoc entry :count count' :last-ms now :log nil)))))

(defn report!
  "Record a failure of key: a Throwable, or a message string. Logs at most
   once per 10 s per key."
  [key e]
  (when *reporting?*
    (let [now (long (now-ms))
          {:keys [message] :as failure} (failure e)
          entry (get (swap! errors update key record now failure) key)]
      (case (:log entry)
        :stack (if (string? e)
                 (log/warn (str "Output error " (pr-str key) ":") message)
                 (log/warn e (str "Output error " (pr-str key) ":") message))
        :count (log/warn (format "Output error %s still failing: %d times in the last %d s (%s)"
                                 (pr-str key) (:since-log entry)
                                 (quot (long (:log-interval-ms entry)) 1000) message))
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

(defn failures
  "The map of every failing key as it was when read, a value that never
   changes, for asking which keys fail with no copy on every frame. Its
   entries are internal: read them through snapshot."
  []
  @errors)

(defn snapshot
  "{key {:message :cause :count :first-ms :last-ms :logged-ms}} of every failing
   key, :message and :cause as failure gives them."
  []
  (update-vals @errors #(select-keys % [:message :cause :count :first-ms :last-ms :logged-ms])))

(defn clear!
  "Forget every error without logging (for tests)."
  []
  (reset! errors {}))
