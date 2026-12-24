(ns laser-show.views.components.gesture
  "A pointer press as one gesture, one undo step: capture! gives it a fresh
   :history/gesture-id that its begin, edits and end carry. It ends once (finish!): on
   release, focus or window loss, or the node leaving; an end or edit from an older
   press can't touch a newer one. The capture lives in the node's properties, FX thread
   only, never in app state."
  (:require [cljfx.api :as fx]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [laser-show.events.core :as events])
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener ObservableValue]
           [javafx.event EventHandler]
           [javafx.scene Node Scene]
           [javafx.scene.control Slider]
           [javafx.scene.input KeyEvent MouseButton MouseEvent]
           [javafx.stage Window]))

(def ^:private capture-key ::capture)

(defn capture
  "node's press: {:gesture-id :address …}, or nil."
  [^Node node]
  (.get (.getProperties node) capture-key))

(declare finish!)

(defn- listen!
  [^ObservableValue observable ^ChangeListener listener]
  (.addListener observable listener)
  #(.removeListener observable listener))

(defn- end-listeners!
  [^Node node id]
  (let [end! (fn [reason] (finish! node id reason))
        on-false (fn [reason] (reify ChangeListener
                                (changed [_ _ _ v] (when-not v (end! reason)))))
        on-change (fn [reason] (reify ChangeListener
                                 (changed [_ _ _ _] (end! reason))))
        ^Scene scene (.getScene node)
        ^Window window (some-> scene .getWindow)
        removers (cond-> [(listen! (.focusedProperty node) (on-false :blur))
                          (listen! (.sceneProperty node) (on-change :detach))]
                   scene (conj (listen! (.windowProperty scene) (on-change :detach)))
                   window (conj (listen! (.focusedProperty window) (on-false :window-blur))
                                (listen! (.showingProperty window) (on-false :detach))))]
    #(run! (fn [remove!] (remove!)) removers)))

(defn capture!
  "A new press on node: its capture {:gesture-id :address} with extra, and the listeners
   that end it; (on-end capture reason) is called once. A press still captured ends
   first (:replaced). FX thread only."
  [^Node node address on-end & {:as extra}]
  (finish! node nil :replaced)
  (let [id (random-uuid)
        captured (merge extra {:gesture-id id :address address})]
    (.put (.getProperties node) capture-key (assoc captured ::on-end on-end))
    (.put (.getProperties node) [capture-key id] (end-listeners! node id))
    captured))

(defn update-capture!
  "node's press with (apply f capture args), while it is still press id's."
  [^Node node id f & args]
  (let [c (capture node)]
    (when (and c (= id (:gesture-id c)))
      (.put (.getProperties node) capture-key (apply f c args)))))

(defn finish!
  "End node's press when it is expected-id's (any press, for nil): clear
   it, take its listeners away and call its on-end with reason. Nothing for
   another press or none, so ending twice is harmless. FX thread only."
  [^Node node expected-id reason]
  (let [props (.getProperties node)
        c (.get props capture-key)]
    (when (and c (or (nil? expected-id) (= expected-id (:gesture-id c))))
      (let [id (:gesture-id c)]
        (.remove props capture-key)
        (when-let [remove! (.remove props [capture-key id])]
          (remove!))
        ((::on-end c) (dissoc c ::on-end) reason)))))

(defn dispatch-as-one!
  "Dispatches edits as one undo step named label: one press of source-id, begun and
   ended here. For a click that edits through several events."
  [label source-id edits]
  (let [press {:source-id source-id :history/gesture-id (random-uuid)}]
    (events/dispatch! (assoc press :event/type :history/begin-transaction :label label))
    (run! #(events/dispatch! (assoc % :history/gesture-id (:history/gesture-id press))) edits)
    (events/dispatch! (assoc press :event/type :history/commit-transaction))))

(defn wrap-owner
  "desc, whose node's press ends (:dispose) when the node is deleted or
   replaced; on-created (fn [node]) runs for each new node."
  [desc {:keys [on-created]}]
  {:fx/type fx/ext-on-instance-lifecycle
   :on-created (fn [node] (when on-created (on-created node)))
   :on-advanced (fn [old new]
                  (finish! old nil :dispose)
                  (when on-created (on-created new)))
   :on-deleted (fn [node] (finish! node nil :dispose))
   :desc desc})

(defn- primary? [^MouseEvent e] (= MouseButton/PRIMARY (.getButton e)))

(defn- declared
  [^Slider slider]
  (.get (.getProperties slider) ::gesture))

(defn- address-of [{:keys [label source-id]}] {:label label :source-id source-id})

(defn- slider-press!
  [^Slider slider ^MouseEvent e]
  (when (primary? e)
    (let [{:keys [label source-id] :as address} (address-of (declared slider))
          {:keys [gesture-id]} (capture! slider address
                                         (fn [{:keys [gesture-id address]} _reason]
                                           (events/dispatch! {:event/type :history/commit-transaction
                                                              :source-id (:source-id address)
                                                              :history/gesture-id gesture-id})))]
      (events/dispatch! {:event/type :history/begin-transaction
                         :label label
                         :source-id source-id
                         :history/gesture-id gesture-id}))))

(defn- slider-release!
  [^Slider slider ^MouseEvent e]
  (when (primary? e)
    (when-let [{:keys [gesture-id]} (capture slider)]
      (Platform/runLater #(finish! slider gesture-id :release)))))

(defn- slider-value!
  [^Slider slider value]
  (when-not (.get (.getProperties slider) ::echo)
    (when-let [{:keys [gesture-id]} (capture slider)]
      (when-let [template (:on-value-changed (declared slider))]
        (events/dispatch! (assoc template :fx/event value :history/gesture-id gesture-id))))))

(defn- slider-key!
  [^Slider slider]
  (when-not (capture slider)
    (let [before (.getValue slider)]
      (Platform/runLater
       #(let [after (.getValue slider)]
          (when (and (not= before after) (nil? (capture slider)))
            (when-let [template (:on-value-changed (declared slider))]
              (events/dispatch! (assoc template :fx/event after)))))))))

(defn- set-model-value!
  [^Slider slider value]
  (when (some? value)
    (let [props (.getProperties slider)]
      (.put props ::echo true)
      (try (.setValue slider (double value))
           (finally (.remove props ::echo))))))

(defn- set-gesture!
  [^Slider slider gesture]
  (.put (.getProperties slider) ::gesture gesture)
  (when-let [{:keys [gesture-id address]} (capture slider)]
    (when (not= address (address-of gesture))
      (finish! slider gesture-id :retarget))))

(def ^:private with-slider-props
  (fx/make-ext-with-props
   {:gesture (prop/make (mutator/setter set-gesture!) lifecycle/scalar)
    :model-value (prop/make (mutator/setter set-model-value!) lifecycle/scalar)}))

(defn- install-slider!
  [^Slider slider]
  (.addEventFilter slider MouseEvent/MOUSE_PRESSED (reify EventHandler (handle [_ e] (slider-press! slider e))))
  (.addEventFilter slider MouseEvent/MOUSE_RELEASED (reify EventHandler (handle [_ e] (slider-release! slider e))))
  (.addEventFilter slider KeyEvent/KEY_PRESSED (reify EventHandler (handle [_ _] (slider-key! slider))))
  (.addListener (.valueProperty slider) (reify ChangeListener (changed [_ _ _ v] (slider-value! slider v)))))

(defn slider
  "A :slider whose drag is one gesture, one undo step, ended by release, focus or window
   loss, or its :gesture :label or :source-id changing; a key's change is a discrete edit,
   the model's value coming back none."
  [{:keys [gesture value] :as props}]
  (wrap-owner {:fx/type with-slider-props
               :props {:gesture gesture :model-value value}
               :desc (-> props
                         (dissoc :gesture :value :fx/context)
                         (assoc :fx/type :slider))}
              {:on-created install-slider!}))
