(ns laser-show.output.lead-advice
  "What lead a computer needs, from how much of a lead the sends of a test on it
   used up (used-ms). Pure. It says what the computer needed during the test, with
   a margin: a stall rarer than the test is long can still be worse."
  (:require [laser-show.output.fields :as fields]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const STEP_MS
  "Advice is a multiple of this."
  5)

(def ^:const MARGIN_MS
  "The least margin over the worst send. A driver may count points it still
   holds back as queued, a few ms that used-ms can't see."
  10)

(def ^:const STALL_GAP_MS
  "Readings over the least lead this close together are one stall."
  1000)

(defn used-ms
  "How many ms of lead-ms a send (a frame-profiler SendSample with :queued-us)
   had used when it returned: what the queue was short of the lead when its
   engine asked, and the time since. At lead-ms or more the queue ran dry."
  ^double [lead-ms {:keys [queued-us taken-ns sent-ns]}]
  (+ (- (double lead-ms) (/ (double queued-us) 1000.0))
     (/ (double (- (long sent-ns) (long taken-ns))) 1e6)))

(defn- needs-ms
  ^long [^double worst-ms]
  (let [with-margin (+ worst-ms (max (double MARGIN_MS) (/ worst-ms 2.0)))]
    (* STEP_MS (long (Math/ceil (/ with-margin (double STEP_MS)))))))

(defn- stalls
  [readings ^long least-ms]
  (let [late (into [] (comp (filter #(>= (double (:used-ms %)) least-ms)) (map :at-ms)) readings)]
    (count (filter (fn [[before at]] (or (nil? before) (> (- (long at) (long before)) STALL_GAP_MS)))
                   (map vector (cons nil late) late)))))

(defn advice
  "The lead for readings, [{:at-ms :used-ms} …] in time order: {:verdict :lead-ms :needs-ms :worst-ms
   :worst-at-ms :stalls}, nil for none. :verdict is :enough (least-ms will do), :longer, or :too-slow
   (it needs more than most-ms, which :lead-ms then is); :stalls, how often least-ms would have run dry."
  [readings {:keys [least-ms most-ms]}]
  (when (seq readings)
    (let [{:keys [at-ms used-ms]} (apply max-key :used-ms readings)
          least (long least-ms)
          most (long most-ms)
          needs (needs-ms used-ms)]
      {:verdict (cond
                  (> needs most) :too-slow
                  (> needs least) :longer
                  :else :enough)
       :lead-ms (-> needs (max least) (min most))
       :needs-ms needs
       :worst-ms used-ms
       :worst-at-ms at-ms
       :stalls (stalls readings least)})))

(def limits
  "The least and the most ms advice gives: the default lead, and a cap, since a
   DAC that can't drop its queue draws a whole lead after E-STOP or BLACKOUT."
  {:least-ms (:default fields/lead-ms) :most-ms 60})
