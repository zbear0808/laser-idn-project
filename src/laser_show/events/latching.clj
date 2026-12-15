(ns laser-show.events.latching
  "The kill latch's dispatch side: latching wraps the app's dispatch (views and events/dispatch!), on
   the dispatching thread. An E-STOP or BLACKOUT press, or Stop streaming, engages backend.dark-latch
   before it is queued; an E-STOP release or Stream goes on stamped :dark-latch/gen. A BLACKOUT press
   goes on with :dark-latch/blackout, the generation it engaged: wrap-latch-gen writes it to state,
   and the show clock releases it once it has published a tick of that state."
  (:require [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.events.handlers.vibes :as vibes]
            [laser-show.state.core :as state]
            [laser-show.state.extractors :as ex]
            [laser-show.triggers.bindings :as bindings]
            [laser-show.vibes.library :as library]))

(defn- pressed-role
  [{:keys [event/type role] :as event}]
  (case type
    :vibe/press role
    :vibe/pointer (when (= :press (vibes/pointer-action (:fx/event event))) role)
    nil))

(defn engages
  "What event, as dispatched, engages the latch for, from state now: :estop (E-STOP on, its button's
   press), :blackout (a BLACKOUT press: a pad's or the toolbar's pointer, or an input bound to
   BLACKOUT), :stream (Stop streaming), or nil. Pure."
  [state {:keys [event/type] :as event}]
  (case type
    :vibe/estop-on :estop
    :idn/stop-multi-streaming :stream
    (:vibe/press :vibe/pointer) (#{:estop :blackout} (pressed-role event))
    :trigger/input (let [input (:input-event event)]
                     (when (and (bindings/pressed? input)
                                (library/binds-role? (bindings/configured-action state input) :blackout))
                       :blackout))
    nil))

(defn stamps?
  "Is event one that may release the latch, so stamped with the generation
   at its dispatch? An E-STOP release (its button's pointer), any input's
   release, and Stream. Pure."
  [{:keys [event/type role] :as event}]
  (case type
    :vibe/release (= :estop role)
    :vibe/pointer (and (= :estop role) (= :release (vibes/pointer-action (:fx/event event))))
    :trigger/input (bindings/released? (:input-event event))
    :idn/start-multi-streaming true
    false))

(defn latching
  "dispatch with the latch first, on the calling thread: an event that stamps?
   goes on with :dark-latch/gen; one that engages engages it, then goes on,
   a BLACKOUT press with :dark-latch/blackout."
  [dispatch]
  (fn [event]
    (if (stamps? event)
      (dispatch (assoc event :dark-latch/gen (dark-latch/generation)))
      (case (engages (state/get-raw-state) event)
        nil (dispatch event)
        :blackout (dispatch (assoc event :dark-latch/blackout (dark-latch/engage!)))
        (do (dark-latch/engage!) (dispatch event))))))

(defn wrap-latch-gen
  "handler whose :state, for an event with :dark-latch/blackout, holds that generation at [:vibe-runtime
   :latch-gen] for the show clock to release, whatever the handler did, unless E-STOP is on after it
   (its clear releases the latch). Outermost in the pipeline."
  [handler]
  (fn [{:keys [state] :as event}]
    (let [result (handler event)
          gen (:dark-latch/blackout event)
          s (if (contains? result :state) (:state result) state)]
      (if (and (int? gen) (some? s) (not (ex/estop? s)))
        (assoc result :state (assoc-in s [:vibe-runtime :latch-gen] gen))
        result))))
