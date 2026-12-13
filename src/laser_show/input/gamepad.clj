(ns laser-show.input.gamepad
  "Gamepad input through Jamepad: a daemon thread polls the controllers at
   ~60 Hz and sends the differences to the input router, buttons as
   :trigger / :trigger-release, axes as :control-change once past a small
   threshold from the value last sent."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.worker :as worker]
            [laser-show.input.events :as input-events])
  (:import [com.studiohartman.jamepad ControllerManager ControllerIndex ControllerButton ControllerAxis]))

(def buttons
  {:a ControllerButton/A
   :b ControllerButton/B
   :x ControllerButton/X
   :y ControllerButton/Y
   :back ControllerButton/BACK
   :guide ControllerButton/GUIDE
   :start ControllerButton/START
   :left-stick ControllerButton/LEFTSTICK
   :right-stick ControllerButton/RIGHTSTICK
   :left-shoulder ControllerButton/LEFTBUMPER
   :right-shoulder ControllerButton/RIGHTBUMPER
   :dpad-up ControllerButton/DPAD_UP
   :dpad-down ControllerButton/DPAD_DOWN
   :dpad-left ControllerButton/DPAD_LEFT
   :dpad-right ControllerButton/DPAD_RIGHT})

(def axes
  {:left-x ControllerAxis/LEFTX
   :left-y ControllerAxis/LEFTY
   :right-x ControllerAxis/RIGHTX
   :right-y ControllerAxis/RIGHTY
   :trigger-left ControllerAxis/TRIGGERLEFT
   :trigger-right ControllerAxis/TRIGGERRIGHT})

(def ^:private axis-threshold 0.005)

(def ^:private poll-interval-ms 16)

(def ^:private disabled-poll-interval-ms 100)

(defn- normalize-axis [axis-kw value]
  (if (or (= axis-kw :trigger-left) (= axis-kw :trigger-right))
    value
    (/ (+ value 1.0) 2.0)))

(defn diff-controller-states
  "The input events from prev to next, each {controller-id {:buttons
   :axes}}: a trigger per press and release, releases for a vanished
   controller's held buttons, a control-change per axis past the threshold."
  [prev next]
  (let [button-event (fn [ctrl-id btn-kw pressed?]
                       (input-events/trigger :gamepad [ctrl-id btn-kw]
                                             (if pressed? :pressed :released)))]
    (vec
     (concat
      (for [[ctrl-id ctrl-state] next
            :let [prev-ctrl (get prev ctrl-id)]
            event (concat
                   (for [[btn-kw pressed?] (:buttons ctrl-state)
                         :let [prev-pressed? (boolean (get-in prev-ctrl [:buttons btn-kw]))]
                         :when (not= (boolean pressed?) prev-pressed?)]
                     (button-event ctrl-id btn-kw pressed?))
                   (for [[axis-kw value] (:axes ctrl-state)
                         :let [prev-value (get-in prev-ctrl [:axes axis-kw] 0.5)]
                         :when (> (Math/abs (- (double value) (double prev-value))) axis-threshold)]
                     (input-events/control-change :gamepad ctrl-id axis-kw value)))]
        event)
      (for [[ctrl-id prev-ctrl] prev
            :when (not (contains? next ctrl-id))
            [btn-kw pressed?] (:buttons prev-ctrl)
            :when pressed?]
        (button-event ctrl-id btn-kw false))))))

(defn- next-poll-baseline
  [prev sample emitted]
  (reduce (fn [baseline {:keys [channel control value] :as event}]
            (if (input-events/control-change? event)
              (assoc-in baseline [channel :axes control] value)
              baseline))
          (reduce-kv (fn [baseline ctrl-id {:keys [buttons axes]}]
                       (assoc baseline ctrl-id {:buttons buttons
                                                :axes (select-keys (get-in prev [ctrl-id :axes]) (keys axes))}))
                     {}
                     sample)
          emitted))

(defn- read-controllers [^ControllerManager manager]
  (.update manager)
  (reduce
   (fn [acc i]
     (let [^ControllerIndex controller (.getControllerIndex manager (int i))]
       (if (.isConnected controller)
         (assoc acc i
                {:buttons (reduce-kv (fn [m k v] (assoc m k (.isButtonPressed controller ^ControllerButton v))) {} buttons)
                 :axes (reduce-kv (fn [m k v] (assoc m k (normalize-axis k (.getAxisState controller ^ControllerAxis v)))) {} axes)})
         acc)))
   {}
   (range (.getNumControllers manager))))

(defn- poll-loop
  [manager dispatch-fn enabled-fn running]
  (loop [baseline {}]
    (when @running
      (let [next-baseline
            (try
              (let [enabled? (enabled-fn)
                    sample (if enabled? (read-controllers manager) {})
                    emitted (diff-controller-states baseline sample)]
                (run! dispatch-fn emitted)
                (Thread/sleep (long (if enabled? poll-interval-ms disabled-poll-interval-ms)))
                (next-poll-baseline baseline sample emitted))
              (catch InterruptedException _
                (log/info "Gamepad polling loop interrupted")
                ::stop)
              (catch Exception e
                (log/error "Error in gamepad polling loop:" (.getMessage e))
                (try
                  (Thread/sleep 1000)
                  baseline
                  (catch InterruptedException _
                    ::stop))))]
        (when-not (= ::stop next-baseline)
          (recur next-baseline))))))

(defonce ^:private !instance (atom nil))

(defn stop!
  "Stop the polling thread, wait up to 1 s, then shut SDL down, even on an
   interrupted thread (its flag set again). With no argument, the instance
   start! started. Idempotent."
  ([]
   (when-let [instance (first (reset-vals! !instance nil))]
     (stop! instance)))
  ([{:keys [^Thread thread ^ControllerManager manager running]}]
   (when running
     (reset! running false))
   (let [stopped? (if thread
                    (do (.interrupt thread)
                        (worker/join-fully thread 1000)
                        (not (.isAlive thread)))
                    true)]
     (if (and manager stopped?)
       (try
         (.quitSDLGamepad manager)
         (catch Throwable t
           (log/warn "Error shutting down SDL gamepad:" (.getMessage t))))
       (when manager
         (log/warn "Gamepad poll thread did not stop in time; skipping SDL shutdown"))))
   (log/info "Stopped Gamepad input manager")
   nil))

(defn start!
  "Poll gamepads on a daemon thread, sending events to dispatch-fn; while
   (enabled-fn) is false nothing is read and held buttons release. Stops the
   last instance first. The instance, or nil when the native library fails."
  ([dispatch-fn]
   (start! dispatch-fn (constantly true)))
  ([dispatch-fn enabled-fn]
   (stop!)
   (log/info "Starting Gamepad input manager")
   (try
     (let [manager (ControllerManager.)
           _ (.initSDLGamepad manager)
           running (atom true)
           thread (doto (worker/daemon-thread "gamepad-poll" #(poll-loop manager dispatch-fn enabled-fn running))
                    (.start))
           instance {:manager manager :thread thread :running running}]
       (reset! !instance instance)
       instance)
     (catch Throwable t
       (log/error "Gamepad input unavailable:" (.getMessage t))
       nil))))
