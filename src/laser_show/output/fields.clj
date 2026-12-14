(ns laser-show.output.fields
  "Driver field specs the built-in drivers share (docs/OUTPUT_DRIVERS.md
   §1), and the range check that reads a spec's :min and :max. Pure data,
   so a view, a handler and a driver may each require it.")

(def port
  "A network port field: a whole number 1–65535. A driver adds its
   :default."
  {:key :port :label "Port" :type :int :min 1 :max 65535})

(defn whole-in-range
  "x when it is an integer within spec's :min and :max (each left out for
   no bound), else nil."
  [{:keys [min max]} x]
  (when (and (int? x)
             (or (nil? min) (<= min x))
             (or (nil? max) (<= x max)))
    x))
