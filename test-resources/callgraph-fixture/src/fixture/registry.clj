(ns fixture.registry)

(def ^:private !entries (atom {}))

(defn register! [k f]
  (swap! !entries assoc k f))
