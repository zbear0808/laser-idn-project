(ns laser-show.events.latching
  "The kill latch's dispatch side: latching wraps the app's dispatch (views and events/dispatch!), on
   the dispatching thread. An E-STOP or BLACKOUT press, or Stop streaming, engages backend.dark-latch
   before it is queued; an E-STOP release or Stream goes on stamped :dark-latch/gen. A BLACKOUT press
   goes on with :dark-latch/blackout, the generation it engaged: wrap-latch-gen writes it to the last
   state of its chain, and the show clock releases it once it has published a tick of that state."
  (:require [laser-show.backend.dark-latch :as dark-latch]
            [laser-show.input.pointer :as pointer]
            [laser-show.state.core :as state]
            [laser-show.triggers.bindings :as bindings]
            [laser-show.vibes.library :as library]))

(defn- pressed-role
  [{:keys [event/type role] :as event}]
  (case type
    :vibe/press role
    :vibe/pointer (when (= :press (pointer/action (:fx/event event))) role)
    nil))

(defn engages
  "What event, as dispatched, engages the latch for, from state now: :estop (E-STOP on, its button's
   press), :blackout (a BLACKOUT press: Escape's, the Transport menu's, a pad's, a toolbar
   button's pointer, or an input bound to BLACKOUT), :stream (Stop streaming), or nil. Pure."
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
   at its dispatch? An E-STOP release (its button's pointer) and Stream. Pure."
  [{:keys [event/type role] :as event}]
  (case type
    :vibe/release (= :estop role)
    :vibe/pointer (and (= :estop role) (= :release (pointer/action (:fx/event event))))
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

(defn- carry-blackout
  [result gen]
  (cond-> result
    (:dispatch result) (assoc-in [:dispatch :dark-latch/blackout] gen)
    (seq (:dispatch-n result)) (update :dispatch-n #(conj (pop (vec %)) (assoc (peek (vec %)) :dark-latch/blackout gen)))))

(defn wrap-latch-gen
  "handler whose result, for an event with :dark-latch/blackout, passes the generation on to what it dispatches, or
   else keeps it at [:vibe-runtime :latch-gen], unless a newer one is there, for the show clock to release once
   E-STOP is off: the chain's last state has it, whatever its handlers did. Outermost in the pipeline."
  [handler]
  (fn [{:keys [state] :as event}]
    (let [result (handler event)
          gen (:dark-latch/blackout event)
          s (if (contains? result :state) (:state result) state)]
      (cond
        (not (int? gen)) result
        (or (:dispatch result) (seq (:dispatch-n result))) (carry-blackout result gen)
        (some? s) (assoc result :state (update-in s [:vibe-runtime :latch-gen] (fnil max gen) gen))
        :else result))))
