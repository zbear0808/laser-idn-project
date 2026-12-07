(ns laser-show.views.components.status-dot-test
  "The status dot's colour for each status its callers send: the rig cards
   (:online :occupied :offline :connected :connecting), Link and Carabiner
   (:connected :partial :syncing :disconnected), the OSC server (:running
   :stopped) and a MIDI device (:connected :disconnected)."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.status-dot :as status-dot]))

(def ^:private hr-views-expected-fills
  {:online "#3D8B40" :connected "#3D8B40" :running "#3D8B40"
   :occupied "#FF9800" :partial "#FF9800"
   :offline "#fd3636"
   :connecting "#4992db" :syncing "#4992db"
   :disconnected "#808080" :stopped "#808080" nil "#808080"})

(deftest each-status-has-its-colour-test
  (doseq [[status fill] hr-views-expected-fills]
    (is (= {:fx/type :circle :radius 4 :fill fill}
           (status-dot/status-indicator {:status status :size 8}))
        (str status))))

(deftest the-id-is-passed-on-test
  (is (= "projector-dot-a" (:id (status-dot/status-indicator {:id "projector-dot-a" :status :online :size 8}))))
  (is (not (contains? (status-dot/status-indicator {:status :online :size 10}) :id))))
