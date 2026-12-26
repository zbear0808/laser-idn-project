(ns laser-show.dmx.edges
  "A universe's bytes as the node's input events: a control change per
   channel that moved, and a press or release on the hysteresis's edges (on
   at press-level or more, off at release-level or less). Pure. Channels
   are 1-based outside byte arrays."
  (:require [laser-show.dmx.bytes :refer [u8]]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def press-level
  "A channel at this byte value or more is pressed."
  128)

(def release-level
  "A pressed channel at this byte value or less is released."
  64)

(defn step
  "{:changed [[ch value] …] :presses :releases :pressed} from the previous
   bytes (nil: all changed) to these, pressed the channels held; value is
   0.0 to 1.0; each list in channel order."
  [prev ^bytes bytes pressed]
  (let [^bytes prev prev
        n (alength bytes)
        press (long press-level)
        release (long release-level)]
    (loop [i 0 changed (transient []) presses (transient []) releases (transient []) held (transient pressed)]
      (if (= i n)
        {:changed (persistent! changed)
         :presses (persistent! presses)
         :releases (persistent! releases)
         :pressed (persistent! held)}
        (let [v (u8 bytes i)
              ch (inc i)
              moved? (or (nil? prev) (not= v (u8 prev i)))
              held? (contains? held ch)
              press? (and (not held?) (>= v press))
              release? (and held? (<= v release))]
          (recur (inc i)
                 (if moved? (conj! changed [ch (/ (double v) 255.0)]) changed)
                 (if press? (conj! presses ch) presses)
                 (if release? (conj! releases ch) releases)
                 (cond
                   press? (conj! held ch)
                   release? (disj! held ch)
                   :else held)))))))

(defn release-all
  "{:releases [ch …] :pressed #{}}: every held channel let go, in channel
   order, as data loss or a stop does."
  [pressed]
  {:releases (vec (sort pressed)) :pressed #{}})
