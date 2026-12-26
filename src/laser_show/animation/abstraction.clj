(ns laser-show.animation.abstraction
  "The Abstraction preset: BEYOND's TAbsList generator as the proj-beyond-fb
   probe measured it. Point i of N at s = i/N runs
   three banks of X, Y, Z generators and a MOD oscillator, then turns in 3-D
   and gains mirror copies, drawn as x, y; times are clock seconds."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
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
  {:sine "Smooth" :single-saw "Straight sweep" :saw "Ramp" :triangle "Zigzag"
   :square "Soft square" :step "Jump"})

(def ^:private mode-labels
  {:off "Off" :add "Adds to it" :fixed-multiplier "Scales it all together"
   :multiplier "Shapes it along the line" :modulator "Only pinches it"})

(def ^:private blank-labels
  {:none "None" :rising "Dark where it widens" :falling "Dark where it narrows"})

(def ^:private axes ["x" "y" "z" "m"])

(def ^:private axis-words
  {"x" {:heading "Side to side" :amount "Width"}
   "y" {:heading "Up and down" :amount "Height"}
   "z" {:heading "Depth" :amount "Depth"}
   "m" {:heading "Pinch" :amount "Pinch amount"}})

(def ^:private cue-45
  {:b1-x-per 2.0 :b1-x-amp 0.731 :b1-x-speed 0.1 :b1-y-per 1.0 :b1-y-amp 0.731 :b1-y-speed 0.44})

(defn- gen-key [bank axis field]
  (keyword (str "b" bank "-" axis "-" field)))

(defn- number-spec [k label hint default lo hi]
  {:key k :label label :hint hint :type :float :default default :min lo :max hi})

(defn- choice-spec [k label hint choices labels default]
  {:key k :label label :hint hint :type :choice :choices choices :labels labels :default default})

(defn- flag-spec [k label hint]
  {:key k :label label :hint hint :type :boolean :default false})

(defn- moded? [bank axis]
  (not (or (= "m" axis) (and (= 1 bank) (contains? #{"x" "y"} axis)))))

(defn- blank-key [bank]
  (keyword (str "b" bank "-blank")))

(defn- layer-section [bank]
  (keyword (str "layer-" bank)))

(defn- rot-keys [axis]
  [(keyword (str "rot-" axis)) (keyword (str "rot-" axis "-speed"))])

(defn- generator-specs [bank axis]
  (let [k (partial gen-key bank axis)
        default (fn [field fallback] (get cue-45 (k field) fallback))
        {:keys [heading amount]} (axis-words axis)
        pinch? (= "m" axis)]
    (mapv #(assoc % :section (layer-section bank) :heading heading)
          (concat
           (when pinch?
             [(choice-spec (blank-key bank) "Gaps" "Leaves parts of the line dark, where this layer's pinch widens or narrows it"
                           blanks blank-labels :none)])
           (when (moded? bank axis)
             [(choice-spec (k "mode") "How it joins" "What this layer does to the layers before it" modes mode-labels :add)])
           [(number-spec (k "amp") amount
                         (if pinch?
                           "Squeezes and stretches this layer along the line. 0 is off, 0.5 closes it at its narrowest"
                           "How far it moves the line. 0 is off")
                         (default "amp" 0.0) -1.0 (if pinch? 2.0 1.0))
            (choice-spec (k "wave") "Wave" "The shape of the movement" waves wave-labels :sine)
            (number-spec (k "per") "Waves" "How many waves fit along the line" (default "per" 1.0) 0.0 100.0)
            (number-spec (k "phase") "Start" "Where in the wave the line begins" (if (= "y" axis) 0.25 0.0) 0.0 1.0)
            (number-spec (k "speed") "Drift (per second)" "Makes the waves travel. Below zero they go the other way"
                         (default "speed" 0.0) -2.0 2.0)
            (if pinch?
              (number-spec (k "ofs") "Always pinch" "Squeezes this layer evenly, without a wave" 0.0 -1.0 1.0)
              (number-spec (k "ofs") "Position" "Moves this layer without waving it" 0.0 -1.0 1.0))]))))

(def ^:private turns
  [["x" "Tip" "Tips it away from you"]
   ["y" "Swing" "Swings it like a door"]
   ["z" "Spin" "Spins it like a wheel"]])

(def ^:private mirror-flags
  [[:mirror-x? "Mirror left and right" "Adds a copy flipped left to right"]
   [:mirror-y? "Mirror top and bottom" "Adds a copy flipped top to bottom"]
   [:mirror-xy? "Upside-down copy" "Adds a copy turned half way round"]
   [:swap-xz? "Side view" "Adds a copy seen from the side, which needs depth or a turn to show"]
   [:swap-yz? "Top view" "Adds a copy seen from the top, which needs depth or a turn to show"]
   [:swap-xy? "Diagonal mirror" "Adds a copy with side to side and up and down swapped"]])

(def sections
  "The groups the editors show parameters in: :open? starts open, and an
   :optional? one says whether it is in use."
  [{:id :layer-1 :label "Layer 1" :open? true}
   {:id :layer-2 :label "Layer 2" :optional? true}
   {:id :layer-3 :label "Layer 3" :optional? true}
   {:id :turn :label "3D" :optional? true}
   {:id :copies :label "Copies" :optional? true}
   {:id :finish :label "Finish"}])

(def parameters
  "The preset's params but its colour, as :parameters specs drawing Abstracts 1
   cue 45: bank b's axis a (x y z, m its MOD) is :b<b>-<a>-wave, -mode (none on
   b1 x and y, or m), -per, -phase (turns), -speed (turns/s), -amp and -ofs."
  (-> []
      (into (for [bank [1 2 3]
                  axis axes
                  spec (generator-specs bank axis)]
              spec))
      (conj (assoc (flag-spec :use-z? "Use depth waves" "Lets the layers move the line towards you and away. It shows once the figure is turned")
                   :section :turn))
      (into (for [[axis label hint] turns
                  :let [[at speed] (rot-keys axis)]
                  spec [(number-spec at (str label " (°)") hint 0.0 -360.0 360.0)
                        (number-spec speed (str label " speed (° per second)") (str hint ", and keeps turning")
                                     0.0 -360.0 360.0)]]
              (assoc spec :section :turn)))
      (into (for [[k label hint] mirror-flags]
              (assoc (flag-spec k label hint) :section :copies)))
      (conj {:key :num-points :label "Smoothness (points)" :hint "More is smoother, but slower for the laser to draw"
             :type :int :default 100 :min 4 :max 1000 :section :finish})))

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
  (vec (for [bank [1 2 3] axis axes]
         {:wave (gen-key bank axis "wave") :per (gen-key bank axis "per")
          :mode (when (moded? bank axis) (gen-key bank axis "mode"))
          :phase (gen-key bank axis "phase") :speed (gen-key bank axis "speed")
          :amp (gen-key bank axis "amp") :ofs (gen-key bank axis "ofs")})))

(def ^:private blank-keys
  (mapv blank-key [1 2 3]))

(defn- choice [params k choices]
  (nth choices (choice-index params k choices)))

(defn- wave-idle-keys
  [params {:keys [wave per phase speed]}]
  (when (= :single-saw (choice params wave waves))
    [per phase speed]))

(defn- generator-idle-keys
  [params {mode-key :mode :keys [wave per phase speed amp ofs] :as slot}]
  (let [mode (if mode-key (choice params mode-key modes) :add)
        still? (zero? (number params ofs))]
    (case mode
      :add (if (zero? (number params amp))
             [wave per phase speed]
             (wave-idle-keys params slot))
      (:multiplier :fixed-multiplier)
      (cond-> (into [amp] (wave-idle-keys params slot))
        (or still? (and (= :fixed-multiplier mode) (= :sine (choice params wave waves)))) (conj ofs))
      [wave per phase speed amp ofs])))

(defn- pinched?
  [params {mode-key :mode :keys [amp ofs]}]
  (case (if mode-key (choice params mode-key modes) :add)
    :add (not (and (zero? (number params amp)) (zero? (number params ofs))))
    (:multiplier :modulator) true
    false))

(defn idle-keys
  "The set of params that change nothing in params' frame, whatever their value,
   which the editors hide. A multiplier's :ofs at 0 is among them: any other
   value throws the figure to the edge."
  [params]
  (let [depth? (flag? params :use-z?)]
    (into #{}
          cat
          (for [bank [0 1 2]
                :let [[x y z pinch] (subvec slots (* 4 (long bank)) (* 4 (inc (long bank))))
                      drawn (if depth? [x y z] [x y])
                      pinch-keys ((juxt :wave :per :phase :speed :amp :ofs) pinch)]
                hidden [(mapcat #(generator-idle-keys params %) drawn)
                        (when-not depth? (vals z))
                        (if (or (some #(pinched? params %) drawn)
                                (not= :none (choice params (blank-keys bank) blanks)))
                          (generator-idle-keys params pinch)
                          pinch-keys)]]
            hidden))))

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
        dark (double-array 3)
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
        (.addClamped bld (aget xs 0) (aget ys 0) 0.0 0.0 0.0)
        (dotimes [i n]
          (let [^doubles c (if (aget lit i) rgb dark)]
            (.addClamped bld (aget xs i) (aget ys i) (aget c 0) (aget c 1) (aget c 2))))
        (.build bld))
      (let [bld (frame/builder (* (count copies) (inc n)))]
        (doseq [copy copies]
          (let [c (long copy)]
            (loop [i 0]
              (when (<= i n)
                (let [j (min i (dec n))
                      x (aget xs j) y (aget ys j) z (aget zs j)
                      ^doubles col (if (and (< 0 i n) (aget lit j)) rgb dark)]
                  (.addClamped bld (copy-x c x y z) (copy-y c x y z) (aget col 0) (aget col 1) (aget col 2))
                  (recur (inc i)))))))
        (.build bld)))))

(def ^:private ring
  {:b1-x-per 1.01 :b1-y-per 1.01 :b1-x-amp 0.6 :b1-y-amp 0.6 :b1-x-speed 0.0 :b1-y-speed 0.0})

(def ^:private line
  {:b1-x-wave :single-saw :b1-x-amp 0.9 :b1-y-phase 0.0})

(def looks
  "Starting points, each its params over the defaults."
  [{:id :loop :name "Loop" :params {}}
   {:id :ribbon :name "Ribbon" :params (merge line {:b1-y-per 2.0 :b1-y-amp 0.4 :b1-y-speed 0.3})}
   {:id :zigzag :name "Zigzag"
    :params (merge line {:b1-y-wave :triangle :b1-y-per 6.0 :b1-y-amp 0.4 :b1-y-speed 0.3 :num-points 200})}
   {:id :pulse :name "Pulse"
    :params (merge line {:b1-y-amp 0.0 :b2-y-amp 0.6 :b2-y-per 12.0 :b2-y-speed 0.5
                         :b2-m-amp 0.5 :b2-m-per 1.0 :b2-m-phase 0.25 :num-points 250})}
   {:id :spring :name "Spring"
    :params {:b1-x-per 8.0 :b1-y-per 8.0 :b1-x-amp 0.25 :b1-y-amp 0.4 :b1-x-speed 0.3 :b1-y-speed 0.3
             :b2-x-wave :single-saw :b2-x-amp 0.7 :num-points 250}}
   {:id :ringlets :name "Ringlets"
    :params (merge ring {:b2-x-per 8.0 :b2-y-per 8.0 :b2-x-amp 0.2 :b2-y-amp 0.2
                         :b2-x-speed 0.2 :b2-y-speed 0.2 :num-points 300})}
   {:id :tumbling-ring :name "Tumbling ring" :params (merge ring {:rot-x-speed 60.0 :rot-y-speed 40.0})}
   {:id :broken-ring :name "Broken ring"
    :params (merge ring {:b1-m-amp 0.05 :b1-m-per 8.0 :b1-m-speed 0.2 :b1-blank :falling :num-points 200})}
   {:id :braid :name "Braid"
    :params (merge line {:b1-x-amp 0.8 :b1-y-per 1.5 :b1-y-amp 0.6 :b1-y-speed 0.2
                         :mirror-x? true :mirror-y? true :mirror-xy? true})}])
