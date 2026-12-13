(ns laser-show.state.rig-load
  "What the app starts on, given what it found of this machine's rig file
   (plans/2026-11-19-zones/09@e842569c §4): whether this window writes it, its
   status, and the show with the file's rig and groups brought in. Pure:
   app/load-rig takes the lock and reads the file, then calls loaded-rig."
  (:require [laser-show.state.history :as history]
            [laser-show.state.rig-file :as rig-file]))

(defn loaded-rig
  "{:state :notice :recovered?}: state on the rig file read! found at path,
   read only (:locked) when locked? is false; a doc brings its rig and group
   copy, :written-at modified. recovered? only in the window that writes."
  [state {:keys [path locked? found modified]}]
  (let [{:keys [status doc notice]} found
        read-only? (not locked?)
        rigged (-> (cond-> state doc (rig-file/apply-rig-document doc))
                   (update :rig-file merge {:path path
                                            :status (if locked? status :locked)
                                            :read-only? read-only?
                                            :written-at (when doc modified)}))
        join-groups #(update % :zone-groups merge (get-in rigged [:rig-file :group-copy]))]
    {:state (-> rigged join-groups (history/backfill-baseline join-groups))
     :notice notice
     :recovered? (and (= :recovered status) (not read-only?))}))
