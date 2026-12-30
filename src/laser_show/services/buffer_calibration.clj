(ns laser-show.services.buffer-calibration
  "Measures how much of its lead the sends of a rig use up on this computer: a
   dry run (services.dry-run) of as many lasers as are on, through their own
   drivers and at a show's priority, whose worst send after a warm-up gives a
   lead (output.lead-advice). Changes no laser and saves nothing."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.frame :as frame]
            [laser-show.backend.multi-engine :as me]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.common.timing :as timing]
            [laser-show.output.lead-advice :as lead-advice]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.routing.rig :as rig]
            [laser-show.services.dry-run :as dry-run]
            [laser-show.state.extractors :as ex]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const TICKS_PER_CUE
  "How many ticks each cue plays for: half a second, so an engine's send ring
   still holds all of its sends when they are read after it."
  30)

(def ^:const PROGRESS_SECS
  "The least time between two progress reports."
  5)

(defn- lit-provider
  [!tick id]
  (let [!lit (volatile! nil)]
    (fn [request]
      (let [tick @!tick
            drawn (when tick (me/projector-frame id tick request))]
        (if (frame/any-points? drawn)
          (do (vreset! !lit tick)
              drawn)
          (when-let [lit @!lit]
            (me/projector-frame id lit request)))))))

(defn- play-for!
  [cues secs !tick going? after-cue!]
  (let [end (+ (System/nanoTime) (timing/ms->nanos (* 1000 (long secs))))]
    (loop [[cue & more :as left] cues
           due (System/nanoTime)]
      (if (and (going?) (< (System/nanoTime) end))
        (let [due (long (dry-run/play-cue! cue TICKS_PER_CUE !tick due going?))]
          (timing/park-until due going?)
          (after-cue!)
          (recur more due))
        left))))

(defn- queued-sends
  [engine from-ns]
  (filter :queued-us (profiler/sends-since (:latency engine) from-ns)))

(defn- worst-send
  [engines from-ns]
  (transduce (comp (mapcat #(queued-sends % from-ns))
                   (map (fn [send] {:sent-ns (:sent-ns send)
                                    :used-ms (lead-advice/used-ms (:most-ms lead-advice/limits) send)})))
             (completing (fn [worst send]
                           (if (and worst (>= (double (:used-ms worst)) (double (:used-ms send)))) worst send)))
             nil
             engines))

(defn- wall-ms
  [sent-ns]
  (- (System/currentTimeMillis) (timing/nanos->ms (- (System/nanoTime) (long sent-ns)))))

(defn- measure!
  [engines cues secs !tick going? after-cue!]
  (let [!from (volatile! (System/nanoTime))
        !readings (volatile! [])]
    (play-for! cues secs !tick going?
               (fn []
                 (let [from @!from]
                   (vreset! !from (System/nanoTime))
                   (when-let [{:keys [sent-ns used-ms]} (worst-send engines from)]
                     (vswap! !readings conj {:at-ms (wall-ms sent-ns) :used-ms used-ms})))
                 (after-cue!)))
    @!readings))

(defn- test-streaming!
  [engines cues {:keys [warm-secs secs current-ms]} !tick going? after-cue!]
  (let [began (System/nanoTime)
        cues (play-for! cues warm-secs !tick going? after-cue!)
        queued (filterv #(seq (queued-sends % began)) engines)
        readings (when (seq queued) (measure! queued cues secs !tick going? after-cue!))]
    (if-let [advice (lead-advice/advice readings lead-advice/limits current-ms)]
      (assoc advice :outcome :measured :measured (count queued) :secs secs)
      {:outcome :no-queue})))

(defn- progress-reporter
  [{:keys [warm-secs secs]} on-progress]
  (let [total (+ (long warm-secs) (long secs))
        began (System/nanoTime)
        !next (volatile! 0)]
    (fn []
      (let [done (min total (quot (- (System/nanoTime) began) 1000000000))]
        (when (>= done (long @!next))
          (vreset! !next (+ done PROGRESS_SECS))
          (on-progress {:done-secs done :total-secs total}))))))

(defn- calibrate!
  [{:keys [projectors] :as state} times on-progress going?]
  (let [kinds (dry-run/laser-kinds projectors)]
    (if-not (some (comp :buffer-state :driver) kinds)
      {:outcome :no-queue}
      (let [ids (dry-run/laser-ids "buffer-calibration" (count kinds))
            !tick (atom nil)
            engines (dry-run/engines ids kinds #(lit-provider !tick %)
                                     {:lead-ms (:most-ms lead-advice/limits) :gives-way? false})
            result (dry-run/stream! engines going?
                                    #(let [cues (cycle (dry-run/cues state ids))]
                                       (process-priority/real-time! :clock)
                                       (test-streaming! engines cues
                                                        (assoc times :current-ms (ex/computer-lead-ms state))
                                                        !tick going? (progress-reporter times on-progress))))
            result (if (going?)
                     (assoc result
                            :lasers (count kinds)
                            :left-out (- (count (filter rig/enabled? (vals projectors))) (count kinds)))
                     {:outcome :stopped})]
        (log/info "Buffer calibration:" (pr-str result))
        result))))

(defn start!
  "Measure the lead this computer needs for state's lasers that are on, playing its cues for times
   (lead-advice/standard-times), as a dry run; (on-progress {:done-secs :total-secs}) comes on its thread. A promise of
   {:outcome :measured} with advice's keys and what was played, or :no-queue, :stopped, :streaming or :failed."
  [state times on-progress]
  (dry-run/start! "buffer-calibration" #(calibrate! state times on-progress %)))
