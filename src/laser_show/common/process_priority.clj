(ns laser-show.common.process-priority
  "This process's standing with the system's scheduler, so another program's
   burst of work, or a hidden window, doesn't hold up the lasers' frames:
   raise! for the whole app, once, real-time! for each thread that ticks or sends,
   and give-way! for one that can wait. With no admin rights; Linux is left alone."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.process-priority.macos :as macos]
            [laser-show.common.process-priority.windows :as windows]))

(def ^:private systems
  {:windows {:os-name "Windows" :system windows/system}
   :macos {:os-name "macOS" :system macos/system}})

(defonce ^:private !system (atom nil))

(defn- warn-once!
  [os-name warned t message]
  (let [[before _] (swap-vals! warned conj message)]
    (when-not (contains? before message)
      (log/log :warn t (str os-name " priority: " message)))))

(defn- start-system!
  [{:keys [os-name system]}]
  (let [id (Object.)
        started (system {:warn-once! (partial warn-once! os-name (atom #{}))
                         :current? #(identical? id (:id @!system))})]
    (reset! !system (assoc started :id id))
    ((:raise! started))))

(defn raise!
  "Puts the whole app (E-STOP and the compiler too) above other programs: on Windows the process, its
   timers exact with the window hidden, {:raised? :unthrottled?}; on macOS each thread, later ones as they
   start, {:raised?}, and real-time! works from then on. nil elsewhere or when it can't. Logs which."
  []
  (when-let [{:keys [os-name] :as found} (systems (:os (app-dirs/platform)))]
    (try
      (start-system! found)
      (catch Throwable t
        (log/warn t os-name "priority: couldn't be set; other programs can hold up the lasers")
        nil))))

(defn real-time!
  "Puts the calling thread before every ordinary program's, on macOS once raise! has run; else does
   nothing. For a thread that works a few ms each frame and then waits: after about 1 s of work
   without a wait macOS drops it to the lowest priority for 2 s. Never throws; a refusal is logged once."
  []
  (when-let [real-time! (:real-time! @!system)]
    (real-time!))
  nil)

(defn give-way!
  "Leaves the calling thread behind the app's other ones, on macOS once raise! has run; else does
   nothing. For work that can wait, such as the warm-up's senders. Never throws; a refusal is logged once."
  []
  (when-let [give-way! (:give-way! @!system)]
    (give-way!))
  nil)
