(ns laser-show.events.latching
  "The kill latch's dispatch side: latching wraps the app's dispatch, which
   views and events/dispatch! both go through, on the dispatching thread. A
   BLACKOUT press or Stop streaming engages backend.dark-latch before it is
   queued; a release or Stream goes on stamped :dark-latch/gen."
  (:require [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.events.handlers.vibes :as vibes]
            [laser-show.state.core :as state]
            [laser-show.triggers.bindings :as bindings]
            [laser-show.vibes.library :as library]))

(defn engages?
  "Does event, as dispatched, engage the latch? BLACKOUT on, a BLACKOUT press
   (a pad's pointer, or an input bound to BLACKOUT in state now), and Stop
   streaming. Pure."
  [state {:keys [event/type role] :as event}]
  (case type
    (:vibe/blackout-on :idn/stop-multi-streaming) true
    :vibe/press (= :blackout role)
    :vibe/pointer (and (= :blackout role) (= :press (vibes/pointer-action (:fx/event event))))
    :trigger/input (let [input (:input-event event)]
                     (and (bindings/pressed? input)
                          (library/binds-role? (bindings/configured-action state input) :blackout)))
    false))

(defn stamps?
  "Is event one that may release the latch, so stamped with the generation
   at its dispatch? A BLACKOUT release (a pad's pointer, or any input's
   release), and Stream. Pure."
  [{:keys [event/type role] :as event}]
  (case type
    :vibe/release (= :blackout role)
    :vibe/pointer (and (= :blackout role) (= :release (vibes/pointer-action (:fx/event event))))
    :trigger/input (bindings/released? (:input-event event))
    :idn/start-multi-streaming true
    false))

(defn latching
  "dispatch with the latch first, on the calling thread: an event that stamps?
   goes on with :dark-latch/gen; one that engages? engages it, then goes on."
  [dispatch]
  (fn [event]
    (cond
      (stamps? event) (dispatch (assoc event :dark-latch/gen (dark-latch/generation)))
      (engages? (state/get-raw-state) event) (do (dark-latch/engage!) (dispatch event))
      :else (dispatch event))))
