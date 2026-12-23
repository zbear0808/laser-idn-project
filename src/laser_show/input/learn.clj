(ns laser-show.input.learn
  "The runtime side of a learn attempt: its listener in the router's learn
   slot, the gate a capture goes to, the waiter on it and a fader learn's
   first values. handlers/input.clj owns the attempt as data; its
   :input/sync-learn effect runs sync!. The waiter dispatches
   :input/learn-captured or :input/learn-ended; retired, it sends nothing."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.util :as u]
            [laser-show.input.store :as store]
            [laser-show.input.events :as input-events]
            [laser-show.input.router :as router]))

(def deadline-ms
  "How long an attempt waits for its input: then it ends (:reason :timeout)."
  30000)

(def ^:private fader-travel
  0.08)

(defonce ^{:private true}
  !waiting
  (atom #{}))

(defn waiting
  "The ids of the attempts whose waiter still waits."
  []
  @!waiting)

(defn deliver-capture!
  "The one place a listener hands on what it took: event to gate, as
   {:captured event}, once (a gate already delivered keeps what it has)."
  [gate event]
  (deliver gate {:captured event}))

(defn wait-for-capture
  "The waiter's wait: what gate gets within ms ({:captured event}, or
   ::cancelled once retired), else ::timeout."
  [gate ms]
  (deref gate ms ::timeout))

(defn- fader-press?
  [{:keys [source value velocity]}]
  (let [level (or velocity value)]
    (and (= :osc source) (some? level) (< 0.0 (double level) 1.0))))

(defn takes?
  "Whether a role's or pad's learn attempt takes event: :observe anything
   from its :source, :press a note on or a button press, never a CC or an OSC
   value between 0 and 1 (a fader's). A fader's learn goes by fader-step."
  [{:keys [capture source]} event]
  (case capture
    :observe (= source (:source event))
    :press (and (or (input-events/note-on? event) (input-events/trigger? event))
                (not (fader-press? event)))
    false))

(defn fader-step
  "One event offered to a fader's learn: {:seen :store-key}, seen each
   store key's first value (0..1), store-key the first that moved
   fader-travel from it, else nil."
  [seen event]
  (let [ks (store/store-keys event)]
    (if (empty? ks)
      {:seen seen :store-key nil}
      (let [v (Math/clamp (double (:value event)) 0.0 1.0)
            seen (reduce #(cond-> %1 (not (contains? %1 %2)) (assoc %2 v)) seen ks)]
        {:seen seen
         :store-key (u/seek #(>= (Math/abs (- v (double (get seen %)))) fader-travel) ks)}))))

(defn- fader-offer
  [gate]
  (let [!step (atom {:seen {}})]
    (fn [event]
      (when-let [k (:store-key (swap! !step #(fader-step (:seen %) event)))]
        (deliver-capture! gate (assoc event :store-key k))))))

(defn- listener
  [{:keys [learn-id capture] :as attempt}]
  (let [gate (promise)]
    {:learn-id learn-id
     :binding? (not= :observe capture)
     :offer (if (= :continuous capture)
              (fader-offer gate)
              (fn [event]
                (when (takes? attempt event)
                  (deliver-capture! gate event))))
     :gate gate
     :attempt attempt}))

(defn- outcome
  [{:keys [learn-id document-id]} result]
  (let [identity (cond-> {:learn-id learn-id} (some? document-id) (assoc :document-id document-id))]
    (cond
      (= ::cancelled result) nil
      (= ::timeout result) (assoc identity :event/type :input/learn-ended :reason :timeout)
      (and (map? result) (map? (:captured result))) (assoc identity :event/type :input/learn-captured
                                                           :input-event (:captured result))
      :else (assoc identity :event/type :input/learn-ended :reason :failed))))

(defn- start-waiter!
  [{:keys [gate attempt]} dispatch]
  (let [id (:learn-id attempt)]
    (swap! !waiting conj id)
    (future
      (try
        (let [result (try
                       (wait-for-capture gate deadline-ms)
                       (catch Throwable t
                         (log/error t "Input learn: the wait failed")
                         ::failed))]
          (deliver gate ::cancelled)
          (when-let [event (outcome attempt result)]
            (dispatch event)))
        (catch Throwable t
          (log/error t "Input learn: could not dispatch the attempt's outcome"))
        (finally
          (swap! !waiting disj id))))))

(defn sync!
  "The :input/sync-learn effect {:retire L :arm A}: put A's listener in the
   learn slot only if L's is still there, waking L's waiter silently and
   starting A's on dispatch. true when it exchanged."
  [{:keys [retire arm]} dispatch]
  (let [next-listener (when arm (listener arm))]
    (if-let [{:keys [displaced]} (router/replace-learn-listener! retire next-listener)]
      (do (some-> displaced :gate (deliver ::cancelled))
          (when next-listener
            (start-waiter! next-listener dispatch))
          true)
      (do (log/debug "Input learn: the slot isn't" retire "'s; nothing exchanged")
          false))))

(defn retire!
  "Retire the attempt in the learn slot, if any (app/stop!, a test): its
   listener goes, and its waiter wakes and sends nothing. The same exchange
   as sync!'s, to none; nothing waits for an event."
  []
  (when-let [id (router/learn-listener-id)]
    (sync! {:retire id} nil)))
