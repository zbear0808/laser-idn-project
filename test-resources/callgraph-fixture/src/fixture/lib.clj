(ns fixture.lib
  (:require [fixture.registry :as registry]))

(defn helper [x]
  (inc x))

(defn used [x]
  (helper x))

(defn resolved []
  :resolved)

(defn registered []
  :registered)

(registry/register! ::thing registered)

(defn kept-helper []
  :kept)

(declare ->Box)

(defn- in-type [v]
  (inc v))

(deftype Box [v]
  clojure.lang.IDeref
  (deref [_] (in-type v)))

(defn- in-reify []
  :reified)

(defn- reified []
  (reify clojure.lang.IDeref
    (deref [_] (in-reify))))

(defn kept []
  (helper (kept-helper))
  [(->Box 1) (reified)])

(defn test-only []
  :test)

(defn dev-only []
  :dev)

(defn dead-helper []
  :dead)

(defn dead-root []
  (dead-helper))

(defn expanded []
  :expanded)

(defmacro expanding []
  `(expanded))

(defn countdown [n]
  (when (pos? n)
    (countdown (dec n))))

(defrecord Point [x y])

(def ^:const SPEC_VALUE 0x10)

(def ^:private ^:const PRIVATE_VALUE 0x11)
