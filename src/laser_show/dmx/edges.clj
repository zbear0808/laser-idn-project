(ns laser-show.dmx.edges
  "A universe's bytes as the input events the node dispatches: a control
   change for each channel that moved, and a press or release when a
   channel crosses the hysteresis (on at press-level or more, off at
   release-level or less; Q-PR-3-b ★), sent only on the edge. Pure.
   Channels are 1-based here and everywhere outside dmx/; byte arrays are
   0-based, channel 1 at index 0.")

(def press-level
  "A channel at this byte value or more is pressed."
  128)

(def release-level
  "A pressed channel at this byte value or less is released."
  64)

(defn step
  "{:changed [[ch value] …] :presses [ch …] :releases [ch …] :pressed
   pressed'}, from the universe's previous bytes (nil: none yet, so every
   channel has changed) to these, with pressed the set of channels held.
   value is the byte over 255, 0.0 to 1.0; each list is in channel order."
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
        (let [v (bit-and (long (aget bytes i)) 0xFF)
              ch (inc i)
              moved? (or (nil? prev) (not= v (bit-and (long (aget prev i)) 0xFF)))
              held? (contains? held ch)]
          (recur (inc i)
                 (if moved? (conj! changed [ch (/ (double v) 255.0)]) changed)
                 (if (and (not held?) (>= v press)) (conj! presses ch) presses)
                 (if (and held? (<= v release)) (conj! releases ch) releases)
                 (cond
                   (and (not held?) (>= v press)) (conj! held ch)
                   (and held? (<= v release)) (disj! held ch)
                   :else held)))))))

(defn release-all
  "{:releases [ch …] :pressed #{}}: every held channel let go, in channel
   order, as data loss or a stop does."
  [pressed]
  {:releases (vec (sort pressed)) :pressed #{}})
