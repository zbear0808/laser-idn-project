(ns laser-show.views.components.text
  "Text the views share: ids and refs as part of a node id, a label hidden
   while it has none (optional-label), and a combo-box's items as text (combo).
   Counts and numbers as text are in laser-show.common.text."
  (:require [cljfx.api :as fx]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [clojure.string :as str])
  (:import [java.util ArrayList Collection]
           [javafx.collections FXCollections]
           [javafx.scene.control ComboBox]
           [javafx.util StringConverter]))

(def mixed
  "What a control shows for a value the items it edits don't share (its :mixed?)."
  "Mixed")

(defn id-text
  "An id as part of a node id: a keyword's name, else the id as text."
  [id]
  (if (keyword? id) (name id) (str id)))

(defn ref-text
  "A ref as part of a node id: :all is all, :auto/left auto-left, :graphics
   graphics, :auto.laser/p1 auto-laser-p1."
  [ref]
  (if (keyword? ref)
    (str/replace (str (when-let [space (namespace ref)] (str space "-")) (name ref)) "." "-")
    (str ref)))

(defn optional-label
  "A :label showing text that takes no space while text is nil; props (its
   :id, :style-class …) are merged in."
  [text props]
  (merge {:fx/type :label
          :text (or text "")
          :visible (some? text)
          :managed (some? text)}
         props))

(defn call-spec
  "(spec x), or (f & args x) for a spec [f & args]: a fn of x that is equal from one
   render to the next, where a closure isn't."
  [spec x]
  (if (vector? spec)
    (apply (first spec) (conj (subvec spec 1) x))
    (spec x)))

(defn- converter
  [text-of]
  (proxy [StringConverter] []
    (toString [item] (or (call-spec text-of item) (str item)))
    (fromString [_] nil)))

(defn- with-value
  ^ArrayList [items value]
  (let [listed (ArrayList. ^Collection items)]
    (when (and (some? value) (not (.contains listed value)))
      (.add listed value))
    listed))

(defn- show-choice!
  [^ComboBox combo {:keys [items value text-of]}]
  (let [listed (with-value items value)]
    (when-not (= listed (.getItems combo))
      (.setItems combo (FXCollections/observableArrayList listed)))
    (.setValue combo value)
    (.setConverter combo (converter text-of))))

(def ^:private ext-with-choice
  (fx/make-ext-with-props {:choice (prop/make (mutator/setter show-choice!) lifecycle/scalar)}))

(defn- with-choice
  [desc]
  {:fx/type ext-with-choice
   :props {:choice (select-keys desc [:items :value :text-of])}
   :desc (assoc (dissoc desc :items :value :text-of) :fx/type :combo-box)})

(def combo-box
  "The lifecycle of a combo's description: a :combo-box whose items, value and text are set
   in that order when one of them changes. JavaFX shows a value blank that it got before
   the items it is in."
  (lifecycle/annotate
   (reify lifecycle/Lifecycle
     (create [_ desc opts] (lifecycle/create ext-with-choice (with-choice desc) opts))
     (advance [_ component desc opts] (lifecycle/advance ext-with-choice component (with-choice desc) opts))
     (delete [_ component opts] (lifecycle/delete ext-with-choice component opts)))
   `combo-box))

(defn combo
  "desc, a :combo-box, showing each item, and its value, as text-of (call-spec) says, one
   it has no text for as (str item). A value that isn't among the :items is listed after
   them; a nil one shows the :prompt-text, or nothing."
  [desc text-of]
  (assoc desc :fx/type combo-box :text-of text-of))
