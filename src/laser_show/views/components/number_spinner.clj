(ns laser-show.views.components.number-spinner
  "A spinner you can type in: its text applies on Enter or when the spinner loses focus,
   only if it changes the number, and text that isn't a number goes back to what applies."
  (:require [cljfx.api :as fx]
            [laser-show.common.text :as phrases]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.keys :as keys])
  (:import [javafx.beans.value ChangeListener]
           [javafx.event EventHandler]
           [javafx.scene.control Spinner SpinnerValueFactory SpinnerValueFactory$DoubleSpinnerValueFactory
            SpinnerValueFactory$IntegerSpinnerValueFactory]
           [javafx.scene.input KeyCode KeyEvent]
           [javafx.util StringConverter]))

(defn- shown-text
  [value]
  (if (some? value) (phrases/number-text value) ""))

(defn- parsed
  [text ^SpinnerValueFactory factory]
  (if (instance? SpinnerValueFactory$IntegerSpinnerValueFactory factory)
    (let [^SpinnerValueFactory$IntegerSpinnerValueFactory factory factory]
      (when-let [n (phrases/parse-number-text text (.getMin factory) (.getMax factory) true)]
        (Integer/valueOf (int n))))
    (let [^SpinnerValueFactory$DoubleSpinnerValueFactory factory factory]
      (phrases/parse-number-text text (.getMin factory) (.getMax factory) false))))

(defn- typed-value
  [text ^SpinnerValueFactory factory]
  (let [shown (.getValue factory)]
    (or (when-not (= text (shown-text shown)) (parsed text factory))
        shown)))

(defn- converter
  ^StringConverter [^SpinnerValueFactory factory]
  (proxy [StringConverter] []
    (toString
      ([] "number-spinner's converter")
      ([value] (shown-text value)))
    (fromString [text] (typed-value text factory))))

(defn- convert!
  [^Spinner spinner ^SpinnerValueFactory factory]
  (.setConverter factory (converter factory))
  (.cancelEdit spinner))

(defn- unedited?
  [^Spinner spinner]
  (= (.getText (.getEditor spinner)) (shown-text (.getValue spinner))))

(defn- make-typable!
  [^Spinner spinner]
  (convert! spinner (.getValueFactory spinner))
  (.addListener (.valueFactoryProperty spinner)
                (reify ChangeListener
                  (changed [_ _ _ factory] (convert! spinner factory))))
  (.addListener (.focusedProperty spinner)
                (reify ChangeListener
                  (changed [_ _ _ focused?]
                    (when-not focused? (.cancelEdit spinner)))))
  (.addEventHandler spinner KeyEvent/KEY_PRESSED
                    (reify EventHandler
                      (handle [_ e]
                        (when (and (= KeyCode/ESCAPE (.getCode ^KeyEvent e)) (keys/home spinner))
                          (.consume ^KeyEvent e)
                          (.cancelEdit spinner)
                          (keys/go-home! spinner)))))
  (doto (.getEditor spinner)
    (.setOnAction (reify EventHandler
                    (handle [_ _]
                      (.commitValue spinner)
                      (.cancelEdit spinner)
                      (keys/go-home! spinner))))
    (.addEventFilter KeyEvent/KEY_PRESSED (commit-field/undo-filter (fn [_] (unedited? spinner))))))

(defn number-spinner
  "A spinner showing :value (at :address, as applied-control's), stepped by its arrows or
   typed into, held to :min to :max and whole when :whole?: (:on-change n) is the event.
   ⌘Z / ⇧⌘Z are the app's Undo and Redo while nothing is half typed. In a window with a home
   (keys/home) Enter and Escape go there, Escape with the number put back."
  [{:keys [id address value min max step whole? pref-width disable on-change]}]
  {:fx/type fx/ext-on-instance-lifecycle
   :on-created make-typable!
   :desc {:fx/type applied-value/applied-control
          :property :value
          :address address
          :value value
          :on-change on-change
          :desc {:fx/type :spinner
                 :id id
                 :editable true
                 :pref-width pref-width
                 :disable (boolean disable)
                 :value-factory {:fx/type (if whole? :integer-spinner-value-factory :double-spinner-value-factory)
                                 :min min
                                 :max max
                                 :amount-to-step-by step}}}})
