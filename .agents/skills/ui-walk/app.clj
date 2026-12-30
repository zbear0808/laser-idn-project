(ns app
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.app :as app]
            [laser-show.common.timing :as timing]
            [laser-show.events.core :as events]
            [laser-show.input.mapper :as input-mapper]
            [laser-show.probe :as probe]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]))

(def wait-until (probe/helper 'wait-for))
(def app-window (probe/helper 'main-window))
(def app-state (probe/helper 'state))

(def ctl (System/getProperty "ui-walk.ctl"))

(defn ctl-file [name] (io/file ctl name))

(def start (System/getProperty "ui-walk.start"))

(def lasers (remove str/blank? (map str/trim (str/split (System/getProperty "ui-walk.lasers") #","))))

(defn begin []
  (let [state (domains/build-initial-state)]
    (case start
      "first-light" (persistent/default-show-state state)
      "blank" (persistent/default-show-state state nil)
      (persistent/apply-loaded-project
       state
       (or (persistent/read-project start) (throw (ex-info (str "No project in " start) {})))
       nil))))

(defn add-lasers! []
  (doseq [[n name] (map-indexed vector lasers)]
    (events/dispatch! {:event/type :projectors/add-manual :name name :host (str "10.0.0." (inc n)) :port 7255})
    (wait-until #(some (fn [p] (= name (:name p))) (vals (app-state [:projectors]))) 5000))
  (events/write-state! update :projectors update-vals #(assoc % :enabled? true))
  (events/write-state! assoc-in [:project :dirty?] false))

(defn fresh! []
  (app/start-test! (begin))
  (wait-until app-window 30000)
  (add-lasers!)
  (show-clock/start!)
  (input-mapper/set-dispatch-fn! events/dispatch!)
  (input-mapper/start-mapper!)
  (events/flush!))

(defn dump! [name]
  (spit (ctl-file name)
        (binding [*print-length* nil *print-level* nil]
          (pr-str (into {:playback (app-state [:playback])}
                        (map (fn [{:keys [path]}] [(peek path) (app-state path)]))
                        domains/document-paths)))))

(defn answer! [request f]
  (let [file (ctl-file request)]
    (when (.exists file)
      (let [arg (slurp file)]
        (io/delete-file file)
        (spit (ctl-file (str request "-done"))
              (try (f arg) "ok"
                   (catch Throwable t (.printStackTrace t) (str "failed: " (ex-message t)))))))))

(fresh!)
(dump! "start.edn")
(spit (ctl-file "ready") "ok")
(while (not (.exists (ctl-file "quit")))
  (answer! "dump" dump!)
  (answer! "reset" (fn [_] (fresh!)))
  (timing/park-until (+ (System/nanoTime) 200000000) (constantly true)))
