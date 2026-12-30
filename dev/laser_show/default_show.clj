(ns laser-show.default-show
  "Ship a show made in the app (plans/2026-12-04-default-project.md@94b9a40d):
   (export!) writes the open show into resources/default-show/, which start
   and File > New open; (export-example! id) into an example's folder, which
   File > Open Example opens. Dev only: the jar never writes its own
   resources."
  (:require [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.state.grid :as grid]
            [laser-show.state.core :as state]
            [laser-show.state.examples :as examples]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.serialization :as ser]))

(def dir
  "Where the default show's members are written: the checkout's copy of the
   classpath folder persistent/default-show-resource."
  (str "resources/" persistent/default-show-resource))

(defn slot-id
  "The id a show this namespace writes gives the cell at [col row] of grid
   (:cues or :effects): the same for the same slot, so the vibes and bindings
   of a show made by slot keep naming it."
  [grid [col row]]
  (java.util.UUID. (if (= :cues grid) 0x6375650000000000 0x6678000000000000) (+ (* 1000 (long col)) (long row))))

(defn with-slot-ids
  "contents ({member data}, as read-project gives) whose :cue-chains and
   :effect-chains are {[col row] chain}, made {id chain} (slot-id) with the
   layouts in project-metadata.edn's [:grid]."
  [contents]
  (reduce (fn [contents grid]
            (let [chains-path (into ["content.edn"] (grid/chains-path grid))
                  by-slot (get-in contents chains-path)]
              (-> contents
                  (assoc-in chains-path (into {} (map (fn [[slot chain]] [(slot-id grid slot) chain])) by-slot))
                  (assoc-in (into ["project-metadata.edn"] (grid/layout-path grid))
                            (into {} (map (fn [[slot]] [slot (slot-id grid slot)])) by-slot)))))
          contents
          [:cues :effects]))

(def ^:private header
  ";; The default show: what start and File > New open (state.persistent/default-show).
;; Written by (laser-show.default-show/export!) from a show made in the app.
;; laser-show.state.persistent-test/default-show-round-trips-test fails when
;; it differs from what this build writes: export it again then.
")

(def ^:private example-header
  ";; An example show: what File > Open Example opens (state.examples).
;; Written by (laser-show.default-show/export-example! id) from a show made in the app.
;; laser-show.state.examples-test/examples-round-trip-test fails when
;; it differs from what this build writes: export it again then.
")

(defn- write-ilda!
  [files to]
  (let [refs (persistent/referenced-ilda files)
        folder (io/file to "ilda")]
    (run! io/delete-file (.listFiles folder))
    (if (seq refs)
      (vec (for [[sha data] (ilda-store/bytes-of (keys refs))
                 :let [f (io/file to (ilda-files/zip-member sha))]]
             (do (io/make-parents f)
                 (io/copy data f)
                 (str f))))
      (do (io/delete-file folder true) []))))

(defn- write!
  [state to file-header]
  (when (get-in state [:project :dirty?])
    (throw (ex-info "Save the show first: it has unsaved changes" {})))
  (when-let [problem (persistent/save-problem (persistent/default-show-files state))]
    (throw (ex-info problem {})))
  (let [files (persistent/default-show-files state)
        groups (keys (get-in files ["hardware.edn" :zone-groups]))]
    (log/warn "The show defines the groups" (vec (sort groups)) "- remove any that are this rig's own")
    (.mkdirs (io/file to))
    (into (write-ilda! files to)
          (for [[member data] (sort-by key files)
                :let [f (io/file to member)]]
            (do (spit f (str file-header (binding [*print-length* nil *print-level* nil *print-meta* false]
                                          (ser/serialize data :pretty? true))))
                (log/info "Wrote" (str f))
                (str f))))))

(defn export!
  "Write state's show (default the running app's) to dir as the default show
   (persistent/default-show-files), with the ILDA files its clips name in
   ilda/, refusing unsaved changes and logging the custom groups it ships. Returns the paths written."
  ([] (export! (state/get-raw-state) dir))
  ([state to] (write! state to header)))

(defn export-example!
  "Write state's show (default the running app's) as example id, one of
   examples/examples, the way export! writes the default show. Returns the
   paths written."
  ([id] (export-example! id (state/get-raw-state)))
  ([id state]
   (when-not (examples/example id)
     (throw (ex-info (str "No example " id " in laser-show.state.examples/examples") {:id id})))
   (write! state (str "resources/" (examples/folder id)) example-header)))
