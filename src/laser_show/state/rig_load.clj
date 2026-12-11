(ns laser-show.state.rig-load
  "What the app starts on, given what it found of this machine's rig file
   (plans/2026-11-19-zones/09@e842569c §4): whether this window writes it, its
   status, and the show with the file's rig and groups brought in. Pure:
   app/load-rig takes the lock and reads the file, then calls loaded-rig."
  (:require [laser-show.state.history :as history]
            [laser-show.state.rig-file :as rig-file]))

(defn loaded-rig
  "state on the rig file at path, given locked? (this window took its lock),
   found (rig-store/read!'s {:status :doc :notice}) and modified (the file's
   last-modified ms, nil when it isn't there). Another window's lock makes
   the status :locked, and that or a :newer file makes it read only; a doc
   brings its rig, its group copy joins :zone-groups and the saved
   baseline, and :written-at is modified. Returns {:state :notice
   :recovered?}: recovered? (the backup's rig was read) only in the window
   that writes the file."
  [state {:keys [path locked? found modified]}]
  (let [{:keys [status doc notice]} found
        read-only? (or (not locked?) (= :newer status))
        rigged (-> (cond-> state doc (rig-file/apply-rig-document doc))
                   (update :rig-file merge {:path path
                                            :status (if locked? status :locked)
                                            :read-only? read-only?
                                            :written-at (when doc modified)}))
        join-groups #(update % :zone-groups merge (get-in rigged [:rig-file :group-copy]))]
    {:state (-> rigged join-groups (history/backfill-baseline join-groups))
     :notice notice
     :recovered? (and (= :recovered status) (not read-only?))}))
