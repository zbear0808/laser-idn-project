(ns laser-show.default-show
  "Ship a show made in the app as the default show or an example
   (plans/2026-12-04-default-project.md): (export!) writes the open show into
   resources/default-show/, which start and File > New open, and
   (export-example! id) into the example's folder, which File > Open Example
   opens, in a checkout and from the jar. Dev only: the jar never writes its
   own resources."
  (:require [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.state.core :as state]
            [laser-show.state.examples :as examples]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.serialization :as ser]))

(def dir
  "Where the default show's members are written: the checkout's copy of the
   classpath folder persistent/default-show-resource."
  (str "resources/" persistent/default-show-resource))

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

(defn- write!
  [state to file-header]
  (when (get-in state [:project :dirty?])
    (throw (ex-info "Save the show first: it has unsaved changes" {})))
  (let [files (persistent/default-show-files state)
        groups (keys (get-in files ["hardware.edn" :zone-groups]))]
    (log/warn "The show defines the groups" (vec (sort groups)) "- remove any that are this rig's own")
    (.mkdirs (io/file to))
    (vec (for [[member data] (sort-by key files)
               :let [f (io/file to member)]]
           (do (spit f (str file-header (binding [*print-length* nil *print-level* nil *print-meta* false]
                                          (ser/serialize data :pretty? true))))
               (log/info "Wrote" (str f))
               (str f))))))

(defn export!
  "Write state's show (default the running app's) to dir as the default show
   (persistent/default-show-files), refusing unsaved changes and logging the
   custom groups it ships. Returns the paths written."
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
