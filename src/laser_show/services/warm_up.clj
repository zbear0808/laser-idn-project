(ns laser-show.services.warm-up
  "Warms the output at launch: SESSIONS dry sessions (services.dry-run) play
   dry-run/CUES cues, each for TICKS_PER_CUE ticks, so the JVM has compiled the
   send path before the first lit frame."
  (:require [clojure.tools.logging :as log]
            [laser-show.backend.multi-engine :as me]
            [laser-show.common.timing :as timing]
            [laser-show.output.fields :as fields]
            [laser-show.services.dry-run :as dry-run]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const SESSIONS
  "How many dry sessions play at once. The JVM compiles by how often code has run: they send 11,520
   frames in the warm-up's 120 ticks, and one of two drivers' half still passes the 5,000 calls its
   optimizing compiler waits for."
  96)

(def ^:const TICKS_PER_CUE
  "How many ticks each cue plays for."
  2)

(defn output-kinds
  "The different dry-run/laser-kinds of projectors; IDN's alone when there are none."
  [projectors]
  (or (seq (distinct (dry-run/laser-kinds projectors)))
      (dry-run/laser-kinds {:idn {:enabled? true}})))

(defn- play!
  [cues !tick going?]
  (timing/park-until (reduce (fn [due cue]
                               (if (going?)
                                 (dry-run/play-cue! cue TICKS_PER_CUE !tick due going?)
                                 (reduced due)))
                             (System/nanoTime)
                             cues)
                     going?))

(defn- warm!
  [state going?]
  (let [began (System/nanoTime)
        ids (dry-run/laser-ids "warm-up" SESSIONS)
        kinds (output-kinds (:projectors state))
        !tick (atom nil)
        provider-of (fn [id]
                      (fn [request]
                        (when-let [tick @!tick]
                          (me/projector-frame id tick request))))]
    (dry-run/stream! (dry-run/engines ids (take SESSIONS (cycle kinds)) provider-of
                                      {:lead-ms (:default fields/lead-ms) :gives-way? true})
                     going?
                     #(play! (dry-run/cues state ids) !tick going?))
    (log/info (format "Warm-up %s after %d ms: %d dry sessions of %s"
                      (if (going?) "done" "stopped")
                      (timing/nanos->ms (- (System/nanoTime) began))
                      SESSIONS
                      (pr-str (mapv (comp :id :driver) kinds))))
    {:outcome (if (going?) :done :stopped)}))

(defn start!
  "Warm the output with state's cues and the drivers of its lasers that are on, as a dry run
   (dry-run/start!), which ends by itself."
  [state]
  (dry-run/start! "warm-up" #(warm! state %)))
