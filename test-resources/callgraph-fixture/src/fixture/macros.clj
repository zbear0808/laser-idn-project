(ns fixture.macros)

(defmacro defthing [nm v]
  `(def ~nm ~v))

(defmacro defslot [slot-name v]
  `(def ~(symbol (str slot-name "-initial")) ~v))

(defmacro defslot-named [slot-name v]
  `(def ~(symbol (str slot-name "-initial")) ~v))
