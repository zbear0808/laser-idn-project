(ns laser-show.vibes.groups-test
  "Cue groups: what the default show's cues and effect cells are, by the
   slots its author laid them out in, and which kinds of effect suit a cue."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.vibes.groups :as groups]))

(def ^:private default-show
  (delay (persistent/default-show-state (domains/build-initial-state))))

(defn- traits-at [col row]
  (groups/cue-traits (tg/cue-at @default-show [col row])))

(defn- kinds-at [col row]
  (groups/fx-kinds (tg/fx-at @default-show [col row])))

(defn- cue [preset-id params & effects]
  {:items [{:type :preset :preset-id preset-id :params params :effects (vec effects)}]})

(defn- fx [effect-id params & {:as more}]
  (merge {:type :effect :effect-id effect-id :params params} more))

(def ^:private sine {:type :sine :min 0.0 :max 1.0 :period 4.0})

(def ^:private fader {:type :macro :slot :slider-1 :min 0.0 :max 1.0})

(def ^:private two-keyframes
  {:enabled? true :driver :time :period 2.0 :time-unit :beats
   :keyframes [{:position 0.0 :params {}} {:position 1.0 :params {}}]})

(deftest cue-traits-test
  (doseq [[slot traits] {[0 0] #{:angular :white :still :full}
                         [5 0] #{:round :symmetric :white :still :full}
                         [6 0] #{:line :white :still :full}
                         [4 1] #{:angular :coloured :moving}
                         [7 1] #{:mixed :coloured :moving}
                         [0 2] #{:round :coloured :moving}
                         [6 2] #{:round :coloured :moving}
                         [3 3] #{:line :white :moving :full}
                         [4 3] #{:line :coloured :moving :full}
                         [5 3] #{:line :coloured :still}}]
    (is (= traits (apply traits-at slot)) (pr-str slot)))
  (testing "all of the first row fills the picture"
    (is (every? #(contains? (traits-at % 0) :full) (range 8))))
  (testing "a disabled effect or item counts for nothing"
    (is (contains? (groups/cue-traits (cue :circle {} (fx :set-color {:red 1.0} :enabled? false))) :white))
    (is (contains? (groups/cue-traits (update (cue :circle {}) :items conj {:type :preset :preset-id :square :enabled? false})) :round)))
  (testing "a group's effects are its items'"
    (let [grouped {:items [{:type :group :items (:items (cue :circle {})) :effects [(fx :rotation {:angle sine})]}]}]
      (is (= #{:round :symmetric :white :moving} (groups/cue-traits grouped)))))
  (testing "a ring is symmetric while a turn shows nothing"
    (doseq [[want effect] [[true (fx :scale {:x-scale 0.5 :y-scale 0.5})]
                           [false (fx :scale {:x-scale 0.5 :y-scale 1.0})]
                           [false (fx :translate {:x 0.5 :y 0.0})]
                           [false (fx :warp {})]
                           [true (fx :set-color {:red 1.0})]
                           [true (fx :set-color {} :keyframe-modulator two-keyframes)]
                           [false (fx :set-color {} :keyframe-modulator (assoc two-keyframes :driver :point-index))]]]
      (is (= want (contains? (groups/cue-traits (cue :circle {} effect)) :symmetric)) (pr-str effect))))
  (testing "numbers no edit makes read as the preset's own"
    (doseq [bad [##NaN ##Inf "big" nil]]
      (is (= #{:round :symmetric :white :still}
             (groups/cue-traits (cue :circle {:radius bad} (fx :scale {:x-scale bad :y-scale bad}))))
          (pr-str bad)))
    (is (contains? (groups/cue-traits (cue :circle {:red ##NaN})) :coloured))))

(deftest cue-group-test
  (testing "the default show's rows are the groups"
    (is (= [(repeat 8 :blank) (repeat 8 :shapes) (repeat 8 :rings) (repeat 8 :lines)]
           (for [row (range 4)]
             (for [col (range 8)] (groups/cue-group (tg/cue-at @default-show [col row])))))))
  (testing "files, text and abstracts are graphics, white and still or not"
    (doseq [preset-id [:ilda :text :abstract :abstraction :from-an-add-on]]
      (is (= :graphics (groups/cue-group (cue preset-id {}))) (str preset-id))))
  (testing "a white line that warps moves"
    (is (= :lines (groups/cue-group (cue :horizontal-line {} (fx :warp {} :keyframe-modulator two-keyframes))))))
  (testing "an index in reading order, of the cells that hold something"
    (let [s (tg/with-cue @default-show [0 4] {:items []})
          index (groups/group-index s)]
      (is (= {:blank 8 :shapes 8 :rings 8 :lines 8} (update-vals index count)))
      (is (= (mapv #(tg/ck % 2) (range 8)) (:rings index)))
      (is (= (tg/ck 0 2) (last (:rings (groups/group-index (grid/move s :cues [0 2] [0 5])))))))))

(deftest override-wins-test
  (let [ring (cue :circle {:red 0.0})]
    (is (= :rings (groups/cue-group ring)))
    (is (= :lines (groups/cue-group (assoc ring :group :lines))))
    (is (= :rings (groups/drawn-group (assoc ring :group :lines))) "Auto still knows what it draws")
    (is (= :rings (groups/cue-group (assoc ring :group :gone))) "no such group: worked out")))

(deftest fx-kinds-test
  (testing "the default effects grid"
    (is (= [(repeat 8 #{:solid})
            [#{:move} #{:move} #{:turn} #{:zoom} #{:zoom :intensity} #{:move} #{:move} #{:move :turn}]
            [#{:intensity} #{:intensity} #{:intensity} #{:hue} #{:chase} #{:chase} #{:chase} #{:chase}]
            (repeat 8 #{})]
           (for [row (range 4)] (for [col (range 8)] (kinds-at col row))))
        "the Master follows a fader, so it has none"))
  (let [kinds (fn [& effects] (groups/fx-kinds {:items (vec effects)}))]
    (is (= #{} (kinds (fx :reroute {}))) "a zone effect")
    (is (= #{} (kinds (fx :set-color {:red 1.0}) (fx :reroute {}))) "nor a cell with one in it")
    (is (= #{} (kinds (fx :axis-transform {}))) "calibration")
    (is (= #{} (kinds (fx :blackout {}))) "nor one nothing says the look of")
    (is (= #{} (kinds (fx :hue-shift {:degrees fader}))))
    (is (= #{} (kinds (fx :hue-shift {:degrees {:type :midi :cc 1}}))))
    (is (= #{} (kinds (fx :scale {:x-scale 0.5}))) "a still scale moves nothing")
    (is (= #{:solid} (kinds (fx :set-color {:red 1.0}) (fx :scale {:x-scale 0.5}))))
    (is (= #{:chase} (kinds (fx :set-color {:red sine}))))
    (is (= #{:hue} (kinds (fx :oklab-hue-shift {:degrees 90.0}))))
    (is (= #{:solid} (kinds (fx :set-color {}) (fx :hue-shift {:degrees fader} :enabled? false))) "off, it counts for nothing")
    (is (= #{} (groups/fx-kinds nil)))))

(deftest fit-test
  (doseq [[kind white coloured symmetric moving full]
          [[:solid :good :spoils :good :good :good]
           [:chase :good :spoils :good :good :good]
           [:hue :no-op :good :good :good :good]
           [:turn :good :good :no-op :spoils :good]
           [:move :good :good :good :spoils :spoils]
           [:zoom :good :good :good :good :good]
           [:intensity :good :good :good :good :good]]]
    (is (= [white coloured symmetric moving full]
           (mapv #(groups/fit kind #{%}) [:white :coloured :symmetric :moving :full]))
        (str kind)))
  (is (= :spoils (groups/fit :turn #{:symmetric :moving})) "the worst of a cue's traits"))
