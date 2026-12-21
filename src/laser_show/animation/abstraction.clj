(ns laser-show.animation.abstraction
  "The Abstraction preset: BEYOND's TAbsList generator as the proj-beyond-fb
   probe measured it. Point i of N at s = i/N runs
   three banks of X, Y, Z generators and a MOD oscillator, then turns in 3-D
   and gains mirror copies, drawn as x, y; times are clock seconds."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]
            [laser-show.common.util :as u])
  (:import [laser_show.animation.frame Builder]))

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

(def ^:private axes [["x" "X"] ["y" "Y"] ["z" "Z"] ["m" "M"]])

(def ^:private cue-45
  {:b1-x-per 2.0 :b1-x-amp 0.731 :b1-x-speed 0.1 :b1-y-per 1.0 :b1-y-amp 0.731 :b1-y-speed 0.44})

(defn- gen-key [bank axis field]
  (keyword (str "b" bank "-" axis "-" field)))

(defn- number-spec [k label default lo hi]
  {:key k :label label :type :float :default default :min lo :max hi})

(defn- choice-spec [k label choices labels default]
  {:key k :label label :type :choice :choices choices :labels labels :default default})

(defn- moded? [bank axis]
  (not (or (= "m" axis) (and (= 1 bank) (contains? #{"x" "y"} axis)))))

(defn- blank-key [bank]
  (keyword (str "b" bank "-blank")))

(defn- rot-keys [axis]
  [(keyword (str "rot-" axis)) (keyword (str "rot-" axis "-speed"))])

(defn- generator-specs [bank [axis axis-label]]
  (let [k (partial gen-key bank axis)
        label #(str "Bank " bank " " axis-label " " %)
        default (fn [field fallback] (get cue-45 (k field) fallback))
        mod? (= "m" axis)]
    (cond-> [(choice-spec (k "wave") (label "Wave") waves wave-labels :sine)]
      (moded? bank axis)
      (conj (choice-spec (k "mode") (label "Mode") modes mode-labels :add))
      true
      (into [(number-spec (k "per") (label "Periods") (default "per" 1.0) 0.0 100.0)
             (number-spec (k "phase") (label "Phase") (if (= "y" axis) 0.25 0.0) 0.0 1.0)
             (number-spec (k "speed") (label "Speed/s") (default "speed" 0.0) -2.0 2.0)
             (number-spec (k "amp") (label "Amplitude") (default "amp" 0.0) -1.0 (if mod? 2.0 1.0))
             (number-spec (k "ofs") (label "Offset") 0.0 -1.0 1.0)]))))

(def ^:private mirror-flags
  [[:mirror-x? "Mirror −X"] [:mirror-y? "Mirror −Y"] [:mirror-xy? "Mirror −X −Y"]
   [:swap-xz? "Copy X↔Z"] [:swap-yz? "Copy Y↔Z"] [:swap-xy? "Copy X↔Y"]])

(def parameters
  "The preset's params but its colour, as :parameters specs drawing Abstracts 1
   cue 45: bank b's axis a (x y z, m its MOD) is :b<b>-<a>-wave, -mode (none on
   b1 x and y, or m), -per, -phase (turns), -speed (turns/s), -amp and -ofs."
  (-> []
      (into (for [bank [1 2 3]
                  spec (conj (into [] (mapcat #(generator-specs bank %)) axes)
                             (choice-spec (blank-key bank) (str "Bank " bank " Blank") blanks blank-labels :none))]
              spec))
      (conj {:key :use-z? :label "Z oscillators" :type :bool :default false})
      (into (for [[axis label] [["x" "X"] ["y" "Y"] ["z" "Z"]]
                  :let [[at speed] (rot-keys axis)]
                  spec [(number-spec at (str "Rotation " label " °") 0.0 -360.0 360.0)
                        (number-spec speed (str "Rotation " label " °/s") 0.0 -360.0 360.0)]]
              spec))
      (into (for [[k label] mirror-flags] {:key k :label label :type :bool :default false}))
      (conj {:key :num-points :label "Point Count" :type :int :default 100 :min 4 :max 1000})))

(def ^:private specs
  (u/map-into :key parameters))

(defn- number
  ^double [params k]
  (cue-timing/finite-in-spec (get params k) (specs k)))

(defn- choice-index
  ^long [params k choices]
  (let [^java.util.List cs choices
        i (.indexOf cs (get params k))]
    (if (neg? i) (.indexOf cs (:default (specs k))) i)))

(defn- flag? [params k]
  (let [v (get params k)]
    (if (boolean? v) v (boolean (:default (specs k))))))

(def ^:private slots
  (vec (for [bank [1 2 3] [axis] axes]
         {:wave (gen-key bank axis "wave") :per (gen-key bank axis "per")
          :mode (when (moded? bank axis) (gen-key bank axis "mode"))
          :phase (gen-key bank axis "phase") :speed (gen-key bank axis "speed")
          :amp (gen-key bank axis "amp") :ofs (gen-key bank axis "ofs")})))

(def ^:private blank-keys
  (mapv blank-key [1 2 3]))

(def ^:private ^:const stride 7)

(def ^:private ^:const tail (* stride 12))

(defn- wave
  ^double [^long w ^double u ^double s]
  (let [a (Math/abs u)
        q (- a (Math/floor a))]
    (case w
      0 (Math/sin (* two-pi u))
      1 (- (* 2.0 s) 1.0)
      2 (- (* 2.0 q) 1.0)
      3 (if (< q 0.5) (- (* 4.0 q) 1.0) (- 3.0 (* 4.0 q)))
      4 (if (<= q 0.25)
          1.0
          (if (<= q 0.5)
            (- (* 8.0 (- 0.5 q)) 1.0)
            (if (<= q 0.75) -1.0 (- (* 8.0 (- q 0.75)) 1.0))))
      (if (< q 0.5) -1.0 1.0))))

(defn- generators
  ^doubles [params ^double seconds]
  (let [g (double-array (+ tail 4))]
    (dotimes [bank 3]
      (aset g (+ tail bank) (double (choice-index params (blank-keys bank) blanks))))
    (aset g (+ tail 3) (if (flag? params :use-z?) 3.0 2.0))
    (dotimes [slot (count slots)]
      (let [{:keys [mode per phase speed amp ofs] wave-key :wave} (slots slot)
            w (choice-index params wave-key waves)
            per' (number params per)
            u0 (+ (number params phase) (* (number params speed) seconds))
            ofs' (number params ofs)
            base (* stride slot)]
        (aset g base (double w))
        (aset g (+ base 1) per')
        (aset g (+ base 2) u0)
        (aset g (+ base 3) (number params amp))
        (aset g (+ base 4) ofs')
        (aset g (+ base 5) (if mode (double (choice-index params mode modes)) 1.0))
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
            (aset acc a (case mode
                          1 (+ v (* (value g base s) k))
                          2 (* v (aget g (+ base 6)))
                          3 (* v (+ (* 32767.0 (aget g (+ base 4))) (unit-wave g base s)) k)
                          4 (* v k)
                          v))))
        (recur (inc b) dark?))
      dark?)))

(def ^:private rotation-keys
  (mapv rot-keys ["x" "y" "z"]))

(defn- angle
  ^double [params ^long axis ^double seconds]
  (let [[at speed] (rotation-keys axis)]
    (Math/toRadians (+ (number params at) (* (number params speed) seconds)))))

(defn- rotation
  ^doubles [params ^double seconds]
  (let [a (angle params 0 seconds)
        b (angle params 1 seconds)
        c (angle params 2 seconds)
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

(defmacro ^:private add-point!
  [bld rgb x y lit?]
  `(let [^Builder bld# ~bld
         x# (t/clamp-coord ~x)
         y# (t/clamp-coord ~y)]
     (if ~lit?
       (.add bld# x# y# (aget ~rgb 0) (aget ~rgb 1) (aget ~rgb 2))
       (.add bld# x# y# 0.0 0.0 0.0))))

(defn abstraction-frame
  "The Abstraction frame of params at the cue's :time-ms: a blanked lead, then
   the N points; with a mirror, the frame closed dark at both ends and a copy
   per mirror instead. Bad numbers read as defaults."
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
        rgb (double-array (for [k [:red :green :blue]] (t/clamp-unit (cue-timing/finite-in (get params k) 0.0 1.0 1.0))))
        copies (into [0] (keep-indexed (fn [i [k]] (when (flag? params k) (inc (long i))))) mirror-flags)]
    (dotimes [i n]
      (let [dark? (run-banks! g acc prev (/ (double i) (double n)))
            x (aget acc 0) y (aget acc 1) z (aget acc 2)]
        (aset xs i (+ (* (aget m 0) x) (* (aget m 1) y) (* (aget m 2) z)))
        (aset ys i (+ (* (aget m 3) x) (* (aget m 4) y) (* (aget m 5) z)))
        (aset zs i (+ (* (aget m 6) x) (* (aget m 7) y) (* (aget m 8) z)))
        (aset lit i (not dark?))))
    (if (= [0] copies)
      (let [bld (frame/builder (inc n))]
        (add-point! bld rgb (aget xs 0) (aget ys 0) false)
        (dotimes [i n]
          (add-point! bld rgb (aget xs i) (aget ys i) (aget lit i)))
        (.build bld))
      (let [bld (frame/builder (* (count copies) (inc n)))]
        (doseq [copy copies]
          (let [c (long copy)]
            (loop [i 0]
              (when (<= i n)
                (let [j (min i (dec n))
                      x (aget xs j) y (aget ys j) z (aget zs j)]
                  (add-point! bld rgb (copy-x c x y z) (copy-y c x y z) (and (< 0 i n) (aget lit j)))
                  (recur (inc i)))))))
        (.build bld)))))
