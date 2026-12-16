(ns laser-show.animation.point-budget
  "Lengthening a frame to the points a buffered driver asked for
   (docs/OUTPUT_DRIVERS.md §1.6a): the frame repeated whole, so it adds no
   position or colour and keeps the content's draw speed. Pure.")

(defn fill
  "frame repeated whole k ≥ 1 times: the fewest copies with at least budget
   points, but no more copies than fit in cap. A nil budget or cap is none;
   an empty frame stays empty, and a frame over cap is left as it is."
  [frame budget cap]
  (let [n (count frame)]
    (if (or (zero? n) (nil? budget) (<= (long budget) n))
      frame
      (let [wanted (quot (+ (long budget) (dec n)) n)
            k (if cap (min wanted (quot (long cap) n)) wanted)]
        (if (<= k 1)
          frame
          (into [] (comp (take k) cat) (repeat frame)))))))
