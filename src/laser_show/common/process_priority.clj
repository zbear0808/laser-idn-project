(ns laser-show.common.process-priority
  "This process's standing with the system's scheduler, so another program's
   burst of work, or a hidden window, doesn't hold up the lasers' frames:
   raise! for the whole app, once, real-time! for each thread that ticks or sends,
   and give-way! for one that can wait. With no admin rights."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.process-priority.linux :as linux]
            [laser-show.common.process-priority.macos :as macos]
            [laser-show.common.process-priority.windows :as windows]))

(def ^:private systems
  {:windows {:os-name "Windows" :system windows/system}
   :macos {:os-name "macOS" :system macos/system}
   :linux {:os-name "Linux" :system linux/system}})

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
  "Puts the whole app above other programs and logs how: on Windows the process, {:raised? :unthrottled?}; on
   macOS each thread, later ones as they start, {:raised?}; on Linux nobody yet, nil. nil too when it can't.
   real-time! works from then on."
  []
  (when-let [{:keys [os-name] :as found} (systems (:os (app-dirs/platform)))]
    (try
      (start-system! found)
      (catch Throwable t
        (log/warn t os-name "priority: couldn't be set; other programs can hold up the lasers")
        nil))))

(defn real-time!
  "Puts the calling thread, a :clock or a :sender by role, before every ordinary program's once raise! has run; on
   Linux after real-time-after!'s promise, and all such threads or none. For one that waits after each few ms of
   work: one that runs on loses it, on macOS after 1 s, on Linux with all the others after 50 to 100 ms. Never throws."
  [role]
  (when-let [real-time! (:real-time! @!system)]
    (real-time! role))
  nil)

(defn real-time-after!
  "On Linux, lets real-time!'s threads be raised once ended, a promise, is delivered: the warm-up's, whose
   first frames run too long for it. Until this is called none is. Else does nothing."
  [ended]
  (when-let [real-time-after! (:real-time-after! @!system)]
    (real-time-after! ended))
  nil)

(defn wait-if-late!
  "For a :clock whose next tick is due at deadline (System/nanoTime): on Linux, real-time and with that tick due already,
   waits 0.1 ms, since ticks that follow each other without a wait lose the class. Else returns at once."
  [deadline]
  (when-let [wait-if-late! (:wait-if-late! @!system)]
    (wait-if-late! deadline))
  nil)

(defn give-way!
  "Leaves the calling thread behind the app's other ones, on macOS once raise! has run; else does
   nothing. For work that can wait, such as the warm-up's senders. Never throws; a refusal is logged once."
  []
  (when-let [give-way! (:give-way! @!system)]
    (give-way!))
  nil)
