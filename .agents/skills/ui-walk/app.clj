(require '[clojure.java.io :as io]
         '[laser-show.app :as app]
         '[laser-show.common.timing :as timing]
         '[laser-show.events.core :as events]
         '[laser-show.input.mapper :as input-mapper]
         '[laser-show.probe :as probe]
         '[laser-show.services.show-clock :as show-clock])

(def wait-until (probe/helper 'wait-for))
(def app-window (probe/helper 'main-window))
(def app-state (probe/helper 'state))

(def ctl (System/getProperty "ui-walk.ctl"))

(defn ctl-file [name] (io/file ctl name))

(defn add-lasers! []
  (doseq [[name host] [["Stage Left" "10.0.0.1"] ["Stage Right" "10.0.0.2"]]]
    (events/dispatch! {:event/type :projectors/add-manual :name name :host host :port 7255})
    (wait-until #(some (fn [p] (= name (:name p))) (vals (app-state [:projectors]))) 5000))
  (events/write-state! update :projectors update-vals #(assoc % :enabled? true))
  (events/write-state! assoc-in [:project :dirty?] false))

(defn fresh! []
  (app/start-test!)
  (wait-until app-window 30000)
  (add-lasers!)
  (show-clock/start!)
  (input-mapper/set-dispatch-fn! events/dispatch!)
  (input-mapper/start-mapper!)
  (events/flush!))

(defn dump! [name]
  (spit (ctl-file name)
        (binding [*print-length* nil *print-level* nil]
          (pr-str {:shows (app-state [:chains :shows])
                   :grid (app-state [:grid])
                   :cues (app-state [:chains :cue-chains])
                   :playback (app-state [:playback])
                   :projectors (app-state [:projectors])}))))

(defn answer! [request f]
  (let [file (ctl-file request)]
    (when (.exists file)
      (let [arg (slurp file)]
        (io/delete-file file)
        (try (f arg)
             (catch Throwable t (.printStackTrace t)))
        (spit (ctl-file (str request "-done")) "ok")))))

(fresh!)
(spit (ctl-file "ready") "ok")
(while (not (.exists (ctl-file "quit")))
  (answer! "dump" dump!)
  (answer! "reset" (fn [_] (fresh!)))
  (timing/park-until (+ (System/nanoTime) 200000000) (constantly true)))
