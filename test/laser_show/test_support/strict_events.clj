(ns laser-show.test-support.strict-events
  "Strict events: while the laser-show.strict-events property is true, a
   handler's or effect's throw goes on to whoever runs the event instead of a
   notice. The runner turns it on before loading tests; with-strict-events sets
   it for a body (a test of the notice)."
  (:require [laser-show.test-support.isolation :as isolation]))

(def property
  "The JVM property strict events read."
  "laser-show.strict-events")

(defn with-strict-events
  "(f) with strict events on? (the JVM property laser-show.strict-events),
   then the property as it was."
  [on? f]
  (isolation/with-system-properties {property (str (boolean on?))} f))
