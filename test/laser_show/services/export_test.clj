(ns laser-show.services.export-test
  "What an exporter is given for each kind, and what lands on disk: whole files or
   none, a show's new folder of one file per zone, and pictures with no calibration,
   safety zone or laser fit in them."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.services.export :as export]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.rig-shows :as rig-shows]))

(def ^:private exporter
  {:id :test/export :name "Test export" :extension "txt" :kinds #{:cue :show :page :effects} :fields []
   :export! (fn [_ write!] (write! (.getBytes "x")) nil)})

(def ^:private cue-opts {:kind :cue :key (tg/ck 0 0) :beats 2.0 :fps 30.0 :config {}})

(defn- item-zones []
  (assoc-in (rig-shows/open-show "item-zones") [:timing :bpm] 120.0))

(defn- frames-of [{:keys [frames]}]
  (reduce conj [] frames))

(defn- circle [id radius target]
  (cond-> {:type :preset :preset-id :circle :id id :enabled? true :effects []
           :params {:radius radius :red 1.0 :green 1.0 :blue 1.0}}
    target (assoc :target target)))

(def ^:private show-id #uuid "00000000-0000-4000-8000-00000000e4a0")

(defn- with-show [state]
  (assoc-in state [:chains :shows show-id]
            {:editor-type :timeline :name "Intro" :tracks [{:id #uuid "00000000-0000-4000-8000-00000000e4a1" :name "T"}]
             :items [(assoc (circle #uuid "00000000-0000-4000-8000-00000000e4a2" 0.5 :auto/left)
                            :timeline/start 0.0 :timeline/duration 2.0 :track-id #uuid "00000000-0000-4000-8000-00000000e4a1")
                     (assoc (circle #uuid "00000000-0000-4000-8000-00000000e4a3" 0.25 :auto/right)
                            :timeline/start 2.0 :timeline/duration 2.0 :track-id #uuid "00000000-0000-4000-8000-00000000e4a1")]}))

(def ^:private show-opts {:kind :show :key [:show show-id] :beats 4.0 :fps 10.0 :config {}})

(deftest a-cue-is-its-picture-before-any-laser-test
  (let [state (item-zones)
        [request & more] (export/requests state exporter cue-opts {})
        got (frames-of request)
        calibrated (-> state
                       (assoc-in [:chains :projector-effects :p2 :items]
                                 [{:id #uuid "00000000-0000-0000-0000-0000000000e2" :effect-id :corner-pin
                                   :enabled? true :params {:tl-x -0.1}}])
                       (update :projectors update-vals #(assoc % :enabled? false)))]
    (is (nil? more))
    (is (= {:kind :cue :name "Item beats the cue" :config {} :fps 30.0 :bpm 120.0 :beats 2.0 :frame-count 30}
           (dissoc request :frames)))
    (is (= 30 (count got)))
    (is (every? frame/any-points? got))
    (is (some offline-render/lit? got))
    (is (= (map frame/->vectors got)
           (map frame/->vectors (frames-of (first (export/requests calibrated exporter cue-opts {})))))
        "a calibration, or no laser on at all, changes nothing")))

(deftest frames-are-rendered-as-they-are-read-test
  (let [play! offline-render/play!
        ticks (atom 0)]
    (with-redefs [offline-render/play! (fn [state k beats inputs f]
                                         (play! state k beats inputs (fn [b tick] (swap! ticks inc) (f b tick))))]
      (let [[{:keys [frames]}] (export/requests (item-zones) exporter cue-opts {})]
        (is (zero? @ticks) "none before they're read")
        (is (= 3 (reduce (fn [n _] (if (= 2 n) (reduced 3) (inc n))) 0 frames)))
        (is (= 3 @ticks) "a reader that stops stops the render")
        (is (thrown? IllegalStateException (reduce conj [] frames)) "read once")))))

(deftest frames-keep-to-the-limits-test
  (let [lit [0.5 0.5 1.0 1.0 1.0]
        given (fn [picture max-points] (frame/->vectors (#'export/given-frame picture max-points)))]
    (is (= [[0.0 0.0 0.0 0.0 0.0]] (given nil 100)) "nothing drawn is one dark point")
    (is (= [[0.0 0.0 0.0 0.0 0.0] [0.0 0.0 1.0 1.0 1.0]]
           (given (frame/from-vectors [[##NaN 0.0 1.0 1.0 1.0] [0.0 0.0 1.0 1.0 1.0]]) 100)))
    (let [cut (given (frame/from-vectors (vec (repeat 200 lit))) 100)]
      (is (= 100 (count cut)))
      (is (t/blanked? (peek cut)) "ending dark"))))

(deftest a-show-is-a-request-per-zone-test
  (let [made (export/requests (with-show (item-zones)) exporter show-opts {})
        lit (into {} (map (juxt :zone #(mapv offline-render/lit? (frames-of %)))) made)]
    (is (= ["Left" "Right"] (map :zone made)))
    (is (= #{20} (set (map :frame-count made))) "the same length: 4 beats at 120 BPM, 10 frames a second")
    (is (= (concat (repeat 10 true) (repeat 10 false)) (get lit "Left")) "lit while its clip plays")
    (is (= (concat (repeat 10 false) (repeat 10 true)) (get lit "Right")))))

(deftest a-page-is-every-cue-with-content-test
  (let [state (item-zones)
        [{:keys [columns cues] :as request}] (export/requests state exporter {:kind :page :beats 1.0 :fps 10.0 :config {}} {})]
    (is (= 8 columns))
    (is (not (contains? request :frames)))
    (is (= [0 0] ((juxt :col :row) (first cues))))
    (is (= "Item beats the cue" (:name (first cues))))
    (is (every? #(= 5 (:frame-count %) (count (frames-of %))) cues))))

(def ^:private effects-key (tg/fxk [0 0]))

(defn- with-effects [items]
  (tg/with-fx (item-zones) [0 0] {:name "Chase" :active? false :items items}))

(def ^:private wave {:type :sawtooth :min 0.0 :max 1.0 :period 2.0 :phase 0.0 :loop-mode :loop :time-unit :beats :active? true})

(deftest effects-are-sampled-over-the-loop-test
  (let [state (with-effects [{:type :effect :id #uuid "00000000-0000-0000-0000-0000000000f1" :effect-id :translate :enabled? true
                              :params {:x wave :y 0.5}}
                             {:type :effect :id #uuid "00000000-0000-0000-0000-0000000000f2" :effect-id :rotation :enabled? false
                              :params {:angle 90.0}}])
        [{:keys [frame-count effects] :as request}] (export/requests state exporter {:kind :effects :key effects-key :beats 2.0 :fps 10.0 :config {}} {})
        {:keys [samples]} (first effects)]
    (is (= {:kind :effects :name "Chase" :bpm 120.0} (select-keys request [:kind :name :bpm])))
    (is (= [[:translate "Translate"]] (map (juxt :effect-id :name) effects)) "one that's off isn't there")
    (is (= 10 frame-count (count samples)))
    (is (= #{0.5} (set (map :y samples))))
    (is (= 10 (count (distinct (map :x samples)))) "the wave moves over its 2 beats")))

(deftest keyframes-along-the-frame-are-given-whole-test
  (let [km {:enabled? true :driver :point-index :repeats 2.0 :scroll 0.25 :moves :forward :period 4.0 :time-unit :beats :loop-mode :loop
            :keyframes [{:position 1.0 :interpolation :linear :params {:red 0.0 :green 0.0 :blue 1.0}}
                        {:position 0.0 :interpolation :step :params {:red 1.0 :green 0.0 :blue 0.0}}]}
        state (with-effects [{:type :effect :id #uuid "00000000-0000-0000-0000-0000000000f3" :effect-id :set-color :enabled? true
                              :params {:red 1.0 :green 1.0 :blue 1.0} :keyframe-modulator km}])
        [{:keys [effects]}] (export/requests state exporter {:kind :effects :key effects-key :beats 1.0 :fps 10.0 :config {}} {})]
    (is (= {:driver :point-index :repeats 2.0 :scroll 0.0 :time-unit :beats :edge-behavior :clamp
            :keyframes [{:position 0.0 :interpolation :step :params {:red 1.0 :green 0.0 :blue 0.0}}
                        {:position 1.0 :interpolation :linear :params {:red 0.0 :green 0.0 :blue 1.0}}]}
           (:by-point (first effects)))
        "in order, Moves folded into Scroll: 0.25 less one cycle in 4 beats")))

(deftest content-title-and-beats-test
  (let [state (with-show (with-effects [{:type :effect :id #uuid "00000000-0000-0000-0000-0000000000f4" :effect-id :translate :enabled? true
                                         :params {:x (assoc wave :period 8.0)}}]))]
    (is (export/content? state :cue (tg/ck 0 0)))
    (is (not (export/content? state :cue (tg/ck 9 9))))
    (is (export/content? state :effects effects-key))
    (is (export/content? state :page nil))
    (is (= ["Intro" "Chase" "item-zones"] [(export/title state :show [:show show-id]) (export/title state :effects effects-key) (export/title state :page nil)]))
    (is (= "Cues" (export/title (assoc-in state [:project :current-file] nil) :page nil)))
    (is (= "Club" (export/title (assoc-in state [:project :current-file] "/shows/Club.zip") :page nil)))
    (is (= [4.0 4.0 8.0] [(export/default-beats state :cue (tg/ck 0 0)) (export/default-beats state :show [:show show-id])
                          (export/default-beats state :effects effects-key)])
        "a show's length; the longest period of the effects")))

(defn- write! [exporter opts path]
  (export/export! (with-show (item-zones)) exporter opts {} (str path)))

(deftest a-file-is-whole-or-as-it-was-test
  (let [dir (test-files/temp-dir! "export")
        file (io/file dir "a.txt")
        failing (fn [e] (assoc exporter :export! (fn [_ write!] (write! (.getBytes "half")) (throw e))))]
    (try
      (is (= {:path (str file)} (write! exporter cue-opts file)))
      (is (= "x" (slurp file)))
      (is (= {:path (str file) :warning "Left out."} (write! (assoc exporter :export! (fn [_ write!] (write! (.getBytes "y")) {:warning "Left out."})) cue-opts file)))
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Too long" (write! (failing (ex-info "Too long." {})) cue-opts file)))
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Test export wrote nothing" (write! (assoc exporter :export! (fn [_ _] nil)) cue-opts file)))
      (is (= "y" (slurp file)) "as it was")
      (is (= ["a.txt"] (vec (.list dir))) "no temp file left")
      (finally (test-files/delete-tree! dir)))))

(deftest a-show-is-a-new-folder-test
  (let [dir (test-files/temp-dir! "export-show")
        listing #(sort (map (fn [f] (str/replace (str (.relativize (.toPath dir) (.toPath f))) "\\" "/")) (filter (fn [f] (.isFile f)) (file-seq dir))))]
    (try
      (is (= {:path (str (io/file dir "Intro")) :files 2} (write! exporter show-opts dir)))
      (is (= {:path (str (io/file dir "Intro 2")) :files 2} (write! exporter show-opts dir)) "never over a folder")
      (is (= ["Intro 2/Intro - Left.txt" "Intro 2/Intro - Right.txt" "Intro/Intro - Left.txt" "Intro/Intro - Right.txt"] (listing)))
      (testing "one zone fails: no folder"
        (is (thrown? Exception (write! (assoc exporter :export! (fn [{:keys [zone]} write!]
                                                                 (if (= "Right" zone) (throw (Exception. "boom")) (write! (.getBytes "x")))))
                                       show-opts dir)))
        (is (= ["Intro" "Intro 2"] (sort (.list dir)))))
      (finally (test-files/delete-tree! dir)))))

(deftest the-live-error-status-is-left-alone-test
  (let [before (output-errors/snapshot)
        state (assoc-in (item-zones) [:chains :cue-chains (second (tg/ck 0 0)) :items 0 :effects]
                        [{:type :effect :id #uuid "00000000-0000-0000-0000-0000000000f9" :effect-id :no-such-effect :enabled? true :params {}}])]
    (is (= 30 (count (frames-of (first (export/requests state exporter cue-opts {}))))))
    (is (= before (output-errors/snapshot)))))
