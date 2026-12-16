(ns laser-show.animation.abstraction
  "The Abstraction preset: BEYOND's TAbsList generator as the proj-beyond-fb
   probe measured it (native-measurements §8). Point i of :num-points N sits
   at s = i/N, so the figure doesn't close. Three banks run in order on a
   running point, each with an X, Y and Z generator and a MOD oscillator;
   then the point turns in 3-D, mirror copies follow, and it is drawn as x, y.
   Times are the cue's clock seconds."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.types :as t]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const two-pi (* 2.0 Math/PI))

(def waves
  "A generator's wave shapes, BEYOND's Formula 0, 1, 2, 3, 4 and 6 in order."
  [:sine :single-saw :saw :triangle :square :step])

(def modes
  "A generator's interaction modes, BEYOND's Action 0–4 in order."
  [:off :add :fixed-multiplier :multiplier :modulator])

(def ^:private blanks [:none :rising :falling])

(def ^:private wave-labels
  {:sine "Sine" :single-saw "Single-phase sawtooth" :saw "Sawtooth" :triangle "Triangle"
   :square "Square" :step "Step"})

(def ^:private mode-labels
  {:off "Off" :add "Add" :fixed-multiplier "Fixed multiplier" :multiplier "Multiplier" :modulator "Modulator"})

(def ^:private blank-labels
  {:none "None" :rising "Where MOD rises" :falling "Where MOD falls"})

(def ^:private axes [["x" "X"] ["y" "Y"] ["z" "Z"] ["m" "MOD"]])

(def ^:private cue-45
  {:b1-x-per 2.0 :b1-x-amp 0.731 :b1-x-speed 0.1 :b1-y-per 1.0 :b1-y-amp 0.731 :b1-y-speed 0.44})

(defn- gen-key [bank axis field]
  (keyword (str "b" bank "-" axis "-" field)))

(defn- number-spec [k label default lo hi]
  {:key k :label label :type :float :default default :min lo :max hi})

(defn- choice-spec [k label choices labels default]
  {:key k :label label :type :choice :choices choices :labels labels :default default})

(defn- always-adds? [bank axis]
  (and (= 1 bank) (contains? #{"x" "y"} axis)))

(defn- generator-specs [bank [axis axis-label]]
  (let [k (partial gen-key bank axis)
        label #(str "Bank " bank " " axis-label " " %)
        default (fn [field fallback] (get cue-45 (k field) fallback))
        mod? (= "m" axis)]
    (cond-> [(choice-spec (k "wave") (label "Wave") waves wave-labels :sine)]
      (not (or mod? (always-adds? bank axis)))
      (conj (choice-spec (k "mode") (label "Mode") modes mode-labels :add))
      true
      (into [(number-spec (k "per") (label "Periods") (default "per" 1.0) 0.0 100.0)
             (number-spec (k "phase") (label "Phase") (if (= "y" axis) 0.25 0.0) 0.0 1.0)
             (number-spec (k "speed") (label "Speed (turns/s)") (default "speed" 0.0) -2.0 2.0)
             (number-spec (k "amp") (label "Amplitude") (default "amp" 0.0) -1.0 (if mod? 2.0 1.0))
             (number-spec (k "ofs") (label "Offset") 0.0 -1.0 1.0)]))))

(def ^:private mirror-flags
  [[:mirror-x? "Mirror −X"] [:mirror-y? "Mirror −Y"] [:mirror-xy? "Mirror −X −Y"]
   [:swap-xz? "Copy X↔Z"] [:swap-yz? "Copy Y↔Z"] [:swap-xy? "Copy X↔Y"]])

(def parameters
  "The Abstraction preset's params but its colour, as preset :parameters
   specs: the one table of their ranges and defaults, which draw Abstracts 1
   cue 45. Bank b's generator on axis a (x, y, z, or m for its MOD) is
   :b<b>-<a>-wave, -mode, -per (cycles across the points), -phase (turns),
   -speed (turns per second), -amp and -ofs (field units; a MOD's are a
   fraction); bank 1's X and Y always add, and a MOD has no mode."
  (-> []
      (into (for [bank [1 2 3]
                  spec (conj (into [] (mapcat #(generator-specs bank %)) axes)
                             (choice-spec (keyword (str "b" bank "-blank")) (str "Bank " bank " Blank") blanks blank-labels :none))]
              spec))
      (conj {:key :use-z? :label "Z oscillators" :type :bool :default false})
      (into (for [[axis label] [["x" "X"] ["y" "Y"] ["z" "Z"]]
                  spec [(number-spec (keyword (str "rot-" axis)) (str "Rotation " label " (°)") 0.0 -360.0 360.0)
                        (number-spec (keyword (str "rot-" axis "-speed")) (str "Rotation " label " speed (°/s)") 0.0 -360.0 360.0)]]
              spec))
      (into (for [[k label] mirror-flags] {:key k :label label :type :bool :default false}))
      (conj {:key :num-points :label "Point Count" :type :int :default 100 :min 4 :max 1000})))

(def ^:private specs
  (u/map-into :key parameters))

(defn- number
  ^double [params k]
  (cue-timing/finite-in-spec (get params k) (specs k)))

(defn- choice-index
  ^long [params k choices fallback]
  (let [^java.util.List cs choices
        i (.indexOf cs (get params k))]
    (if (neg? i)
      (if-let [spec (specs k)] (.indexOf cs (:default spec)) (long fallback))
      i)))

(defn- flag? [params k]
  (let [v (get params k)]
    (if (boolean? v) v (boolean (:default (specs k))))))

(def ^:private slots
  (vec (for [bank [1 2 3] [axis] axes]
         {:wave (gen-key bank axis "wave") :per (gen-key bank axis "per")
          :mode (when-not (or (= "m" axis) (always-adds? bank axis)) (gen-key bank axis "mode"))
          :phase (gen-key bank axis "phase") :speed (gen-key bank axis "speed")
          :amp (gen-key bank axis "amp") :ofs (gen-key bank axis "ofs")})))

(def ^:private ^:const stride 7)

(def ^:private ^:const tail (* 7 12))

(defn- wave
  ^double [^long w ^double u ^double s]
  (let [a (Math/abs u)
        q (- a (Math/floor a))]
    (cond
      (== w 0) (Math/sin (* two-pi u))
      (== w 1) (- (* 2.0 s) 1.0)
      (== w 2) (- (* 2.0 q) 1.0)
      (== w 3) (if (< q 0.5) (- (* 4.0 q) 1.0) (- 3.0 (* 4.0 q)))
      (== w 4) (cond
                 (<= q 0.25) 1.0
                 (<= q 0.5) (- (* 8.0 (- 0.5 q)) 1.0)
                 (<= q 0.75) -1.0
                 :else (- (* 8.0 (- q 0.75)) 1.0))
      :else (if (< q 0.5) -1.0 1.0))))

(defn- generators
  ^doubles [params ^double seconds]
  (let [g (double-array (+ tail 4))]
    (dotimes [bank 3]
      (aset g (+ tail bank) (double (choice-index params (keyword (str "b" (inc bank) "-blank")) blanks 0))))
    (aset g (+ tail 3) (if (flag? params :use-z?) 3.0 2.0))
    (dotimes [slot (count slots)]
      (let [{:keys [mode per phase speed amp ofs] wave-key :wave} (slots slot)
            w (choice-index params wave-key waves 0)
            per' (number params per)
            u0 (+ (number params phase) (* (number params speed) seconds))
            ofs' (number params ofs)
            base (* stride slot)]
        (aset g base (double w))
        (aset g (+ base 1) per')
        (aset g (+ base 2) u0)
        (aset g (+ base 3) (number params amp))
        (aset g (+ base 4) ofs')
        (aset g (+ base 5) (if mode (double (choice-index params mode modes 1)) 1.0))
        (aset g (+ base 6) (if (zero? w)
                             (Math/sin (* two-pi (+ u0 per')))
                             (+ (* 32767.0 ofs') (wave w (+ u0 per') 1.0))))))
    g))

(defn- unit-wave
  ^double [^doubles g ^long base ^double s]
  (wave (long (aget g base)) (+ (aget g (+ base 2)) (* (aget g (+ base 1)) s)) s))

(defn- value
  ^double [^doubles g ^long base ^double s]
  (let [amp (aget g (+ base 3))
        ofs (aget g (+ base 4))]
    (if (and (zero? amp) (zero? ofs))
      0.0
      (+ ofs (* amp (unit-wave g base s))))))

(defn- run-banks!
  [^doubles g ^doubles acc ^doubles prev ^double s]
  (aset acc 0 0.0)
  (aset acc 1 0.0)
  (aset acc 2 0.0)
  (loop [b 0 dark? false]
    (if (< b 3)
      (let [m (* stride (+ (* b 4) 3))
            k (- 1.0 (+ (aget g (+ m 3)) (value g m s)))
            p (aget prev b)
            bl (aget g (+ tail b))
            dark? (or dark? (and (== bl 1) (> k p)) (and (== bl 2) (< k p)))]
        (aset prev b k)
        (dotimes [a (long (aget g (+ tail 3)))]
          (let [base (* stride (+ (* b 4) a))
                mode (long (aget g (+ base 5)))
                v (aget acc a)]
            (cond
              (== mode 1) (aset acc a (+ v (* (value g base s) k)))
              (== mode 2) (aset acc a (* v (aget g (+ base 6))))
              (== mode 3) (aset acc a (* v (+ (* 32767.0 (aget g (+ base 4))) (unit-wave g base s)) k))
              (== mode 4) (aset acc a (* v k)))))
        (recur (inc b) dark?))
      dark?)))

(defn- angle
  ^double [params ^String axis ^double seconds]
  (Math/toRadians (+ (number params (keyword (str "rot-" axis)))
                     (* (number params (keyword (str "rot-" axis "-speed"))) seconds))))

(defn- rotation
  ^doubles [params ^double seconds]
  (let [a (angle params "x" seconds)
        b (angle params "y" seconds)
        c (angle params "z" seconds)
        ca (Math/cos a) sa (Math/sin a)
        cb (Math/cos b) sb (Math/sin b)
        cc (Math/cos c) sc (Math/sin c)]
    (double-array [(* cc cb) (- (* cc sb sa) (* sc ca)) (+ (* cc sb ca) (* sc sa))
                   (* sc cb) (+ (* sc sb sa) (* cc ca)) (- (* sc sb ca) (* cc sa))
                   (- sb) (* cb sa) (* cb ca)])))

(defn- copy-x
  ^double [^long copy ^double x ^double y ^double z]
  (case copy
    (1 3) (- x)
    4 z
    6 y
    x))

(defn- copy-y
  ^double [^long copy ^double x ^double y ^double z]
  (case copy
    (2 3) (- y)
    5 z
    6 x
    y))

(defn- point
  [^doubles rgb ^double x ^double y lit?]
  (if lit?
    (t/make-point x y (aget rgb 0) (aget rgb 1) (aget rgb 2))
    (t/blanked-point x y)))

(defn abstraction-frame
  "The Abstraction preset's frame at the cue's clock (:time-ms) for params
   (parameters, and :red :green :blue): N points of the banks, turned by
   Rz·Ry·Rx of each :rot-a + :rot-a-speed·t degrees. Without a mirror a
   blanked point at point 0 leads; with any, the frame is closed dark at both
   ends and a copy of it follows per mirror, in parameters' order. A point
   whose bank's :b<b>-blank sees its MOD's k rise (or fall) from the last
   point's is dark. Bad numbers read as defaults."
  [params timing-ctx]
  (let [seconds (/ (cue-timing/finite-or (:time-ms timing-ctx) 0.0) 1000.0)
        n (long (Math/rint (number params :num-points)))
        g (generators params seconds)
        acc (double-array 3)
        prev (double-array 3)
        xs (double-array n)
        ys (double-array n)
        zs (double-array n)
        lit (boolean-array n)
        ^doubles m (rotation params seconds)
        rgb (double-array (for [k [:red :green :blue]] (cue-timing/finite-in (get params k) 0.0 1.0 1.0)))
        copies (into [0] (keep-indexed (fn [i [k]] (when (flag? params k) (inc (long i))))) mirror-flags)]
    (dotimes [i n]
      (let [dark? (run-banks! g acc prev (/ (double i) (double n)))
            x (aget acc 0) y (aget acc 1) z (aget acc 2)]
        (aset xs i (+ (* (aget m 0) x) (* (aget m 1) y) (* (aget m 2) z)))
        (aset ys i (+ (* (aget m 3) x) (* (aget m 4) y) (* (aget m 5) z)))
        (aset zs i (+ (* (aget m 6) x) (* (aget m 7) y) (* (aget m 8) z)))
        (aset lit i (not dark?))))
    (if (= [0] copies)
      (loop [i 0 out (transient [(t/blanked-point (aget xs 0) (aget ys 0))])]
        (if (< i n)
          (recur (inc i) (conj! out (point rgb (aget xs i) (aget ys i) (aget lit i))))
          (persistent! out)))
      (persistent!
       (reduce (fn [out copy]
                 (let [c (long copy)]
                   (loop [i 0 out out]
                     (if (<= i n)
                       (let [j (min i (dec n))
                             x (aget xs j) y (aget ys j) z (aget zs j)]
                         (recur (inc i)
                                (conj! out (point rgb (copy-x c x y z) (copy-y c x y z)
                                                  (and (< 0 i n) (aget lit j))))))
                       out))))
               (transient [])
               copies)))))
