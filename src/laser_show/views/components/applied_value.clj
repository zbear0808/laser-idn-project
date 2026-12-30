(ns laser-show.views.components.applied-value
  "A native control that shows the value that applies, even after an edit the app
   refused (the show lock), which renders nothing new. applied-control sends each change
   once (:on-change), then settle-ms after the newest one shows what applies if the
   control still shows its own change; setting itself back sends nothing. Its listener
   reads :user-data, updated by each render."
  (:require [cljfx.api :as fx]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [laser-show.events.core :as events]
            [laser-show.views.components.gesture :as gesture])
  (:import [javafx.animation PauseTransition]
           [javafx.beans.value ChangeListener ObservableValue WritableValue]
           [javafx.collections ObservableMap]
           [javafx.event EventHandler]
           [javafx.scene Node]
           [javafx.scene.control CheckBox CheckMenuItem ChoiceBox ColorPicker ComboBoxBase MenuItem RadioMenuItem Slider
            Spinner SpinnerValueFactory SpinnerValueFactory$DoubleSpinnerValueFactory
            SpinnerValueFactory$IntegerSpinnerValueFactory TextInputControl ToggleButton]
           [javafx.util Duration]))

(def settle-ms
  "How long after a change a control waits for the value that applies to
   come back before it shows it again (commit-field's wait too)."
  300)

(def ^:private ^:dynamic *showing-applied?*
  false)

(defonce ^:private !attached
  (atom 0))

(defn attached-count
  "How many controls have their listener and timer (for tests: they go when
   their instance does)."
  []
  @!attached)

(defn- properties ^ObservableMap [owner]
  (if (instance? MenuItem owner) (.getProperties ^MenuItem owner) (.getProperties ^Node owner)))

(defn- binding-of
  [owner]
  (if (instance? MenuItem owner) (.getUserData ^MenuItem owner) (.getUserData ^Node owner)))

(defn- instance-of
  [owner]
  (.get (properties owner) ::instance))

(defn- native-property
  ^ObservableValue [owner property]
  (case property
    :selected (cond
                (instance? CheckBox owner) (.selectedProperty ^CheckBox owner)
                (instance? ToggleButton owner) (.selectedProperty ^ToggleButton owner)
                (instance? CheckMenuItem owner) (.selectedProperty ^CheckMenuItem owner)
                (instance? RadioMenuItem owner) (.selectedProperty ^RadioMenuItem owner))
    :value (cond
             (instance? ComboBoxBase owner) (.valueProperty ^ComboBoxBase owner)
             (instance? ChoiceBox owner) (.valueProperty ^ChoiceBox owner)
             (instance? Slider owner) (.valueProperty ^Slider owner)
             (instance? Spinner owner) (.valueProperty ^Spinner owner))
    :text (when (instance? TextInputControl owner)
            (.textProperty ^TextInputControl owner))
    nil))

(defn- set-native!
  [owner ^ObservableValue property value]
  (if (instance? Spinner owner)
    (when-let [^SpinnerValueFactory factory (.getValueFactory ^Spinner owner)]
      (when (some? value)
        (.setValue factory (cond
                             (instance? SpinnerValueFactory$IntegerSpinnerValueFactory factory) (int value)
                             (instance? SpinnerValueFactory$DoubleSpinnerValueFactory factory) (double value)
                             :else value))))
    (.setValue ^WritableValue property value)))

(defn- rendered
  [property value]
  (if (= :selected property) (boolean value) value))

(defn- same? [a b]
  (if (and (number? a) (number? b)) (== a b) (= a b)))

(defn- pressed?
  [owner]
  (or (and (instance? Node owner) (some? (gesture/capture owner)))
      (and (instance? ColorPicker owner) (.isShowing ^ColorPicker owner))))

(defn- show-applied!
  [owner]
  (when-let [{:keys [^ObservableValue property]} (instance-of owner)]
    (let [{:keys [value]} (binding-of owner)]
      (when-not (or (same? value (.getValue property)) (pressed? owner))
        (binding [*showing-applied?* true]
          (set-native! owner property value)
          (when (instance? TextInputControl owner)
            (.end ^TextInputControl owner)))))))

(defn- changed!
  [owner v]
  (let [{:keys [address on-change]} (binding-of owner)
        {:keys [^PauseTransition timer attempt]} (instance-of owner)
        event (when on-change (on-change v))]
    (if (or event (nil? on-change))
      (do (vreset! attempt {:address address :value v})
          (when event (events/dispatch! event))
          (.playFromStart timer))
      (do (vreset! attempt nil)
          (.stop timer)
          (show-applied! owner)))))

(defn- settled!
  [owner]
  (when-let [{:keys [^ObservableValue property ^PauseTransition timer attempt]} (instance-of owner)]
    (if (pressed? owner)
      (.playFromStart timer)
      (when-let [{:keys [address value]} @attempt]
        (vreset! attempt nil)
        (when (and (= address (:address (binding-of owner)))
                   (same? value (.getValue property)))
          (show-applied! owner))))))

(defn- rebound!
  [owner _address]
  (when-let [{:keys [^PauseTransition timer attempt]} (instance-of owner)]
    (.stop timer)
    (vreset! attempt nil)
    (show-applied! owner)
    (when (instance? Spinner owner)
      (.cancelEdit ^Spinner owner))))

(defn- attach!
  [owner property]
  (let [^ObservableValue p (or (native-property owner property)
                               (throw (ex-info "applied-control: the control has no such property"
                                               {:property property :control (class owner)})))
        timer (PauseTransition. (Duration/millis settle-ms))
        listener (reify ChangeListener
                   (changed [_ _ _ v]
                     (when-not (or lifecycle/*in-progress?* *showing-applied?*)
                       (changed! owner v))))]
    (.setOnFinished timer (reify EventHandler (handle [_ _] (settled! owner))))
    (.put (properties owner) ::instance {:property p :listener listener :timer timer :attempt (volatile! nil)})
    (.addListener p ^ChangeListener listener)
    (swap! !attached inc)))

(defn- detach! [owner]
  (when-let [{:keys [^ObservableValue property listener ^PauseTransition timer]} (.remove (properties owner) ::instance)]
    (.stop timer)
    (.removeListener property ^ChangeListener listener)
    (swap! !attached dec)))

(def ^:private ext-with-address
  (fx/make-ext-with-props
   {:address (prop/make (mutator/setter rebound!) lifecycle/scalar)}))

(defn applied-control
  "The native control :desc (its :user-data, a map, kept) showing :value (its :property,
   at :address) and sending (:on-change v) of what its user changes, nil for no edit;
   without :on-change (a gesture/slider, a colour picker) it only shows what applies."
  [{:keys [desc property address value on-change]}]
  (let [value (rendered property value)]
    {:fx/type fx/ext-on-instance-lifecycle
     :on-created #(attach! % property)
     :on-advanced (fn [old new]
                    (detach! old)
                    (attach! new property))
     :on-deleted detach!
     :desc {:fx/type ext-with-address
            :props {:address address}
            :desc (-> (if (= :spinner (:fx/type desc))
                        (cond-> desc (some? value) (assoc-in [:value-factory :value] value))
                        (assoc desc property value))
                      (update :user-data assoc :address address :value value :on-change on-change))}}))
