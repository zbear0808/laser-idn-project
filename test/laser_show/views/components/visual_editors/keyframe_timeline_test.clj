(ns laser-show.views.components.visual-editors.keyframe-timeline-test
  "The keyframe lane without JavaFX: where it draws, what each press, drag, key and menu
   does, and that a drag's preview is what its event stores."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.animation.keyframes :as kf]
            [laser-show.timeline.layout :as layout]
            [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline])
  (:import [javafx.scene.input KeyCode MouseButton]))

(deftest position-text-reads-any-number-test
  (is (= ["0%" "25%" "100%" "50%"] (mapv keyframe-timeline/position-text [0 0.25 1 1/2]))
      "a saved show's position can read as a long"))

(def ^:private a {:position 0.0 :params {:x-scale 1.0 :y-scale 1.0} :interpolation :linear})
(def ^:private b {:position 0.5 :params {:x-scale 3.0 :y-scale -1.0} :interpolation :exp-decay})
(def ^:private c {:position 1.0 :params {:x-scale 0.0 :y-scale 1.0} :interpolation :linear})

(def ^:private config
  {:driver :time :period 4.0 :time-unit :beats :loop-mode :loop :edge-behavior :clamp :keyframes [a b c]})

(def ^:private specs (effects/automatable-specs :scale))

(def ^:private width 420.0)

(defn- shown
  ([] (shown config :x-scale))
  ([config k] {:config config :specs (vals specs) :lane (keyframe-timeline/lane config specs k width)}))

(def ^:private events
  {:on-select {:event/type :select} :on-add {:event/type :add} :on-move {:event/type :move}
   :on-delete {:event/type :delete} :on-shape {:event/type :shape} :on-select-many {:event/type :many}})

(defn- x-of [beat] (+ 10.0 (* 100.0 beat)))

(defn- y-of [x-scale] (+ 39.0 (* 66.0 (- 1.0 (/ (+ x-scale 5.0) 10.0)))))

(defn- press
  [s x y & {:as modifiers}]
  (keyframe-timeline/on-press s events x y MouseButton/PRIMARY (merge {:click-count 1} modifiers)))

(defn- drag
  [s pressed x y & {:as modifiers}]
  (let [s (cond-> s (:preview-value pressed) (assoc-in [:config :keyframes] (:preview-value pressed)))]
    (keyframe-timeline/on-drag s events x y (merge {:drag-id (:drag-id pressed) :modifiers modifiers} (:drag-updates pressed)))))

(deftest the-lane-maps-positions-and-values-test
  (let [{:keys [lane]} (shown)]
    (is (every? #(< (abs %) 1e-9)
                (map - (flatten [[10.0 (y-of 1.0)] [210.0 (y-of 3.0)] [410.0 (y-of 0.0)]])
                     (mapcat #(keyframe-timeline/point-xy lane %) [a b c]))))
    (is (= 1 (count (:others lane))) "Y Scale moves too")
    (is (= 0.25 (get-in lane [:view :snap :value]))))
  (testing "a spatial driver's lane is 0 to 1, whatever its period"
    (is (< (abs (- 410.0 (first (keyframe-timeline/point-xy (:lane (shown (assoc config :driver :pos-x :period 16.0) :x-scale)) c)))) 1e-9))))

(deftest an-effect-with-nothing-to-draw-still-has-its-keyframes-test
  (let [s (assoc (shown) :lane (keyframe-timeline/lane config {} nil width))
        middle (second (keyframe-timeline/point-xy (:lane s) b))]
    (is (= {:idx 1 :on :point} (keyframe-timeline/hit (:lane s) 210.0 middle)))
    (is (= {:event/type :move :keyframe b :new-position 0.75}
           (:dispatch (drag s (press s 210.0 middle) (x-of 3.0) (+ middle 20.0)))) "moved in time, no value")
    (is (= {:event/type :add :position 0.25} (:dispatch (press s (x-of 1.0) 50.0 :click-count 2))))))

(deftest a-colour-lane-moves-swatches-and-never-a-value-test
  (let [kf (fn [position r g b] {:position position :params {:red r :green g :blue b} :interpolation :linear})
        frames [(kf 0.0 1.0 0.0 0.0) (kf 0.5 0.0 0.0 1.0)]
        channels (mapv (effects/automatable-specs :set-color) [:red :green :blue])
        config (assoc config :keyframes frames)
        s {:config config :specs channels
           :lane (keyframe-timeline/lane config {:color {:key :color :type :color :channels channels}} :color width)}
        middle (second (keyframe-timeline/point-xy (:lane s) (second frames)))]
    (is (keyframe-timeline/varies? frames :color))
    (is (= "#0000FF · 50%" (:text (:hover-draw (keyframe-timeline/on-hover s (x-of 2.0) middle)))))
    (is (= {:event/type :move :keyframe (second frames) :new-position 0.75}
           (:dispatch (drag s (press s (x-of 2.0) middle) (x-of 3.0) (+ middle 20.0)))))
    (let [added (press s (x-of 1.0) 50.0 :click-count 2)]
      (is (= {:event/type :add :position 0.25} (:dispatch added)))
      (is (= (kf/params-at config 0.25) (:params (nth (:preview-value added) 1))) "the colour that plays there"))))

(deftest gesture-examples-test
  (let [s (shown)
        at-b (press s (x-of 2.0) (y-of 3.0))]
    (is (= {:event/type :select :keyframe-idx 1} (:dispatch at-b)))
    (testing "dragged across and down: its time and its shown value"
      (let [{:keys [dispatch preview-value]} (drag s at-b (x-of 3.0) (y-of 2.0))]
        (is (= [b 0.75 :x-scale] ((juxt :keyframe :new-position :param-key) dispatch)))
        (is (< (abs (- 2.0 (:value dispatch))) 1e-9))
        (is (= (:params b) (assoc (:params (nth preview-value 1)) :x-scale 3.0)) "Y Scale stays")))
    (testing "sideways only: no value; and a stem never sets one"
      (is (= {:event/type :move :keyframe b :new-position 0.75} (:dispatch (drag s at-b (x-of 3.0) (y-of 3.0)))))
      (is (= {:event/type :move :keyframe b :new-position 0.75}
             (:dispatch (drag s (press s (x-of 2.0) 100.0) (x-of 3.0) 50.0)))))
    (testing "less than a click's wobble: nothing"
      (is (nil? (drag s at-b (+ 2.0 (x-of 2.0)) (y-of 3.0)))))
    (testing "a click on the line adds what plays there; dragging on moves it"
      (let [added (press s (x-of 1.0) (y-of 2.0))]
        (is (= {:event/type :add :position 0.25} (:dispatch added)))
        (is (= {:position 0.25 :params {:x-scale 2.0 :y-scale 0.0} :interpolation :linear} (nth (:preview-value added) 1)))
        (is (= 0.375 (get-in (drag s added (x-of 1.5) (y-of 2.0)) [:dispatch :new-position])))))
    (testing "away from the line: only a double-click, with the pointer's value"
      (is (nil? (:dispatch (press s (x-of 1.0) 100.0))))
      (let [{:keys [position param-key value]} (:dispatch (press s (x-of 1.0) (y-of -4.0) :click-count 2))]
        (is (= [0.25 :x-scale] [position param-key]))
        (is (< (abs (- -4.0 value)) 1e-9))))
    (testing "the ruler and the other buttons do nothing here"
      (is (nil? (press s (x-of 1.0) 10.0)))
      (is (nil? (keyframe-timeline/on-press s events (x-of 2.0) (y-of 3.0) MouseButton/SECONDARY {:click-count 1}))))))

(deftest shift-click-and-sweep-select-test
  (let [s (assoc (shown) :selected-idx 0 :marked (sorted-set 0 2))
        shift-b (press s (x-of 2.0) (y-of 3.0) :shift? true)]
    (testing "Shift-click: at the release, unless it was a drag"
      (is (nil? (:dispatch shift-b)))
      (is (= {:event/type :select :keyframe-idx 1 :toggle? true}
             (:dispatch (keyframe-timeline/on-release events (:drag-updates shift-b)))))
      (is (nil? (keyframe-timeline/on-release events (merge (:drag-updates shift-b)
                                                            (:drag-updates (drag s shift-b (x-of 3.0) (y-of 3.0) :shift? true)))))))
    (testing "the press after it forgets it"
      (doseq [[x y & more] [[(x-of 1.0) 100.0] [(x-of 1.0) 80.0 :alt? true] [(x-of 4.0) (y-of 0.0)]]
              :let [next-press (:drag-updates (apply press s x y more))]]
        (is (nil? (keyframe-timeline/on-release events (merge (:drag-updates shift-b) next-press))) (pr-str more))))
    (testing "a drag over empty lane selects those it crosses"
      (let [from (press s (x-of 1.0) 100.0)]
        (is (= {:event/type :select :keyframe-idx 0} (:dispatch from)) "the press leaves only the one edited")
        (is (= {:event/type :many :positions #{0.5 1.0}} (:dispatch (drag s from (x-of 4.0) 60.0))))
        (is (nil? (:dispatch (drag s from (x-of 1.5) 60.0))))))
    (testing "keys and the menu act on all of them"
      (is (= {:event/type :delete :keyframe-idx 0 :marked? true} (:dispatch (keyframe-timeline/on-key s events 0 KeyCode/DELETE {}))))
      (is (= {:event/type :many :positions #{0.0 0.5 1.0}}
             (:dispatch (keyframe-timeline/on-key s events 0 KeyCode/A {:modifiers {:shortcut? true}}))))
      (let [menu (fn [x] (keyframe-timeline/on-context-menu s events [[:linear "Linear"] [:step "Step"]] x 100.0))
            on-c (menu (x-of 4.0))]
        (is (= [nil "Delete 2 Keyframes"] [(:dispatch on-c) (:text (first (:menu on-c)))]))
        (is (every? :marked? (keep :event (take 4 (:menu on-c)))))
        (is (not-any? :marked? (keep :event (:menu (menu (x-of 2.0)))))) "one that isn't selected: only it"))))

(deftest the-line-is-hit-where-it-is-drawn-test
  (let [eased (assoc-in config [:keyframes 0 :interpolation] :exp-grow)
        {:keys [lane]} (shown eased :x-scale)
        eased-value (:x-scale (kf/params-at eased 0.25))]
    (is (= {:on :line} (keyframe-timeline/hit lane (x-of 1.0) (y-of eased-value))))
    (is (= {:on :lane} (keyframe-timeline/hit lane (x-of 1.0) (- (y-of 2.0) 4.0))) "not on the straight line")))

(deftest shift-and-shortcut-drags-test
  (let [s (shown)
        at-b (press s (x-of 2.0) (y-of 3.0))
        to (fn [beat x-scale & modifiers] (:dispatch (apply drag s at-b (x-of beat) (y-of x-scale) modifiers)))]
    (is (= 0.75 (:new-position (to 2.93 3.0))) "on the grid line")
    (is (< (abs (- (/ 2.93 4.0) (:new-position (to 2.93 3.0 :shortcut? true)))) 1e-9) "off the grid")
    (is (not (contains? (to 3.0 2.5 :shift? true) :value)) "Shift, mostly across: time only")
    (let [up (to 2.1 -1.0 :shift? true)]
      (is (= 0.5 (:new-position up)) "Shift, mostly down: value only")
      (is (< (abs (- 2.0 (:value up))) 1e-9) "a quarter as far"))))

(deftest alt-drag-picks-a-shape-test
  (let [s (shown)
        held (press s (x-of 1.0) 80.0 :alt? true)
        shape (fn [y] (:dispatch (drag s held (x-of 1.0) y)))]
    (is (= {:event/type :shape :keyframe-idx 0 :interpolation :exp-decay} (shape 60.0)))
    (is (= {:event/type :shape :keyframe-idx 0 :interpolation :exp-grow} (shape 100.0)))
    (is (nil? (shape 78.0)) "not far enough to change it")
    (is (= {:event/type :shape :keyframe-idx 1 :interpolation :linear}
           (:dispatch (press s (x-of 3.0) 80.0 :alt? true :click-count 2))))))

(deftest a-drag-out-and-back-restores-the-value-test
  (let [s (shown)
        at-b (press s (x-of 2.0) (y-of 3.0))
        out (drag s at-b (x-of 2.0) (y-of 1.0))
        back (keyframe-timeline/on-drag (assoc-in s [:config :keyframes] (:preview-value out)) events (x-of 2.0) (y-of 3.0)
                                        (merge {:drag-id 1 :modifiers {}} (:drag-updates at-b) (:drag-updates out)))]
    (is (= [a b c] (:preview-value back)))
    (is (= b (:keyframe (:dispatch back))))))

(deftest keys-test
  (let [s (shown)
        key (fn [s idx k] (keyframe-timeline/on-key s events idx k {}))]
    (is (= 0.5625 (get-in (key s 1 KeyCode/RIGHT) [:dispatch :new-position])))
    (is (= 0.4375 (get-in (key s 1 KeyCode/LEFT) [:dispatch :new-position])))
    (is (= 0.0 (get-in (key s 0 KeyCode/LEFT) [:dispatch :new-position])) "held at the start")
    (is (= {:event/type :delete :keyframe-idx 1} (:dispatch (key s 1 KeyCode/DELETE)) (:dispatch (key s 1 KeyCode/BACK_SPACE))))
    (is (= {:dispatch nil :consumed? true} (key (shown (assoc config :keyframes [a]) :x-scale) 0 KeyCode/DELETE))
        "never the last one, and nothing else gets the key")
    (is (nil? (key s 1 KeyCode/SPACE)))
    (is (nil? (keyframe-timeline/on-key s events 1 KeyCode/LEFT {:dragging? true})))))

(deftest menu-test
  (let [menu (fn [s x] (keyframe-timeline/on-context-menu s events [[:linear "Linear"] [:step "Step"]] x 100.0))
        ids (fn [m] (mapv #(if (map? %) (:id %) %) (:menu m)))
        on-b (menu (shown) (x-of 2.0))]
    (is (= [:keyframe-menu-delete :separator :keyframe-menu-linear :keyframe-menu-step :separator :keyframe-menu-add] (ids on-b)))
    (is (= [{:event/type :select :keyframe-idx 1}] (:dispatch on-b)))
    (is (= [:keyframe-menu-linear :keyframe-menu-step :separator :keyframe-menu-add] (ids (menu (shown) (x-of 1.0)))))
    (is (= "● Linear" (:text (first (:menu (menu (shown) (x-of 1.0)))))))
    (is (true? (:disable? (first (:menu (menu (shown (assoc config :keyframes [a]) :x-scale) (x-of 0.0)))))))))

(deftest playhead-position-test
  (let [at (fn [more beats] (keyframe-timeline/playhead-position (merge config more) beats))]
    (is (= [0.25 0.25 0.75] (mapv #(at {} %) [1.0 5.0 3.0])))
    (is (= [0.25 1.0] (mapv #(at {:loop-mode :once} %) [1.0 5.0])))
    (doseq [more [{:driver :radial} {:time-unit :seconds} {:restart-on :tap}]]
      (is (nil? (at more 1.0)) (str more)))
    (is (nil? (at {} nil)))
    (is (nil? (at {} -1.0))))
  (let [clip {:timeline/start 8.0 :timeline/duration 4.0 :timeline/offset 1.0}
        beats (fn [clip b] (keyframe-timeline/effect-beats {:loop {:enabled? true :start 0.0 :duration 16.0}} clip b))]
    (is (= [nil 1.0 3.0 nil 3.0] (mapv #(beats clip %) [7.0 8.0 10.0 12.0 26.0])) "a clip's own beats, in the show's loop")
    (is (= 26.0 (beats nil 26.0)) "a track's effect: the show's")))

(deftest a-value-that-is-no-number-is-its-default-test
  (doseq [bad ["abc" ##NaN {:type :sine}]
          driver [:time :pos-x]]
    (let [{:keys [lane]} (shown (-> config (assoc :driver driver) (assoc-in [:keyframes 1 :params :x-scale] bad)) :x-scale)]
      (is (< (abs (- 0.6 (keyframe-timeline/lane-value lane (get-in lane [:config :keyframes 1])))) 1e-9) (pr-str bad driver))
      (is (every? #(Double/isFinite (double (second %))) (:points lane))))))

(deftest adding-across-a-shape-reads-a-missing-number-as-its-default-test
  (let [km {:driver :pos-x :edge-behavior :clamp
            :keyframes [{:position 0.0 :params {:x-scale 3.0}} {:position 1.0 :params {}}]}]
    (is (= 2.0 (get-in (kf/added km (vals specs) 0.5 nil) [:keyframes 1 :params :x-scale])))))

(deftest a-huge-period-draws-no-grid-test
  (is (nil? (#'keyframe-timeline/ticks-of (:lane (shown (assoc config :period 1.0e7) :x-scale)))))
  (is (seq (:grid (#'keyframe-timeline/ticks-of (:lane (shown (assoc config :period 64.0) :x-scale)))))))

(deftest the-lane-fits-its-canvas-test
  (let [{:keys [lane]} (shown)
        bottom (+ (:ruler-h layout/metrics) (get-in lane [:row :h]))]
    (is (= keyframe-timeline/lane-height bottom))))
