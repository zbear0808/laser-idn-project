(ns laser-show.default-show
  "Ship a show made in the app as the default show
   (plans/2026-12-04-default-project.md): (export!) writes the open show into
   resources/default-show/, which start and File > New open, in a checkout
   and from the jar. Dev only: the jar never writes its own resources."
  (:require [clojure.java.io :as io]
            [clojure.tools.logging :as log]
            [laser-show.state.core :as state]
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

(defn export!
  "Write state's show (default: the running app's) to dir as the default
   show (persistent/default-show-files: on an empty rig, without this
   machine's devices and learned controls), each member pretty printed.
   Logs the custom groups it ships: the rig's own may have been joined into
   the show at start. Refuses a show with unsaved changes, so what ships is a
   show someone saved and can open again. Returns the paths written."
  ([] (export! (state/get-raw-state) dir))
  ([state to]
   (when (get-in state [:project :dirty?])
     (throw (ex-info "Save the show first: it has unsaved changes" {})))
   (let [files (persistent/default-show-files state)
         groups (keys (get-in files ["hardware.edn" :zone-groups]))]
     (log/warn "The default show defines the groups" (vec (sort groups)) "- remove any that are this rig's own")
     (.mkdirs (io/file to))
     (vec (for [[member data] (sort-by key files)
                :let [f (io/file to member)]]
            (do (spit f (str header (binding [*print-length* nil *print-level* nil *print-meta* false]
                                      (ser/serialize data :pretty? true))))
                (log/info "Wrote" (str f))
                (str f)))))))
