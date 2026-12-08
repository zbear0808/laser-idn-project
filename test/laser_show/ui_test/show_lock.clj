(ns laser-show.ui-test.show-lock
  "The show lock in UI tests: lock or unlock it, and act on a locked control
   until the lock refuses the edit with its notice."
  (:require [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.testfx :as ui]))

(defn notice-id
  "The id of the notice the app shows, or nil."
  []
  (get-in (state/get-raw-state) [:ui :notice :id]))

(defn lock!
  "Lock (true) or unlock (false) the show, and wait until it is."
  [locked?]
  (events/dispatch! {:event/type :vibe/set-show-lock :locked? locked?})
  (ui/wait-for! #(= locked? (true? (get-in (state/get-raw-state) [:ui :show-lock?])))))

(defn refused!
  "Wait for a notice newer than the one whose id was before, the show lock's
   refusal of an event of type, and return its id."
  [before type]
  (ui/wait-for! #(and (some? (notice-id)) (not= before (notice-id))
                      (= type (get-in (state/get-raw-state) [:ui :show-lock-notice :event]))))
  (notice-id))

(defn attempt!
  "Run act! and wait for the show lock to refuse its event of type (refused!)."
  [type act!]
  (let [before (notice-id)]
    (act!)
    (refused! before type)))
