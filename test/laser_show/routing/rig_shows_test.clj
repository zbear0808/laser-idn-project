(ns laser-show.routing.rig-shows-test
  "Six shows opened on one rig as File > Open does, each cue played alone at
   beats 0, 1.5 and 7.25: what every laser composes and every preview cell
   shows is what golden.edn holds (to 1/65536; never rewrite it to pass), and
   offline-render/cue-ticks sees the same. A mismatch writes a contact sheet to
   test-results/rig-shows/<show>-<col>-<row>.png."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.backend.multi-engine :as me]
            [laser-show.routing.rig :as rig]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.contact-sheet :as contact-sheet]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.timeline.shows :as shows]))

(defn- sent-frames
  [snapshot]
  (into (sorted-map)
        (map (fn [pid] [pid (#'me/projector-frame pid snapshot)]))
        (sort (keys (get-in snapshot [:routing :outputs])))))

(defn- golden-and-sent
  [state snapshot]
  (assoc (rig-shows/golden-frames state snapshot) :sent (sent-frames snapshot)))

(defn- cue-cells [state]
  (sort (keys (get-in state [:chains :cue-chains]))))

(defn routes
  "{show {cell (digests (play …))}} for every fixture show and every one of
   its cues."
  []
  (into (sorted-map)
        (for [show rig-shows/show-names
              :let [opened (rig-shows/open-show show)]]
          [show (into (sorted-map) (for [cell (cue-cells opened)] [cell (rig-shows/digests (rig-shows/play opened cell))]))])))

(def ^:private golden-file "test/laser_show/routing/rig_shows/golden.edn")

(defn- golden-text
  [routes]
  (str "{"
       (apply str (interpose "\n "
                             (for [[show cues] routes]
                               (str (pr-str show) "\n {"
                                    (apply str (interpose "\n  " (for [[cell beats] cues]
                                                                   (str (pr-str cell) " " (pr-str beats)))))
                                    "}"))))
       "}\n"))

(defn record-golden!
  "Write golden.edn from today's routing, one cue per line, when a change
   means the shows to route otherwise."
  []
  (with-open [w (io/writer golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; What every laser drew and every preview cell showed of each fixture show's")
      (println ";; cues (laser-show.routing.rig-shows-test/record-golden!),")
      (println ";; each frame's numbers hashed in steps of 1/65536 (digest).")
      (print (golden-text (routes))))))

(defn- golden []
  (edn/read-string (slurp (io/resource "laser_show/routing/rig_shows/golden.edn"))))

(defn- sheet-file
  [show [col row]]
  (str "test-results/rig-shows/" show "-" col "-" row ".png"))

(defn- changed-sheet!
  [opened show cell played]
  (try
    (let [bs (vec (keys played))]
      (str " (what the cue draws now: "
           (contact-sheet/sheet!
            (sheet-file show cell)
            (concat (for [pid (into (sorted-set) (mapcat (comp keys :lasers)) (vals played))
                          [stage frame-at] [["composed" #(get-in played [% :lasers pid :frame])]
                                            ["sent" #(get-in played [% :sent pid])]]]
                      {:label (str (rig/projector-name opened pid) "\n" stage)
                       :frames (mapv frame-at bs)})
                    (map-indexed (fn [i c]
                                   {:label (str "Preview " (inc i) ": " (if-some [t (:target c)] (rig/ref-name opened t) "Master"))
                                    :frames (mapv #(get-in played [% :preview i]) bs)})
                                 (get-in opened [:config :preview :grid-cells])))
            {:columns bs :corner "beat" :label-width 150})
           ")"))
    (catch Exception e
      (str " (no contact sheet: " (.getMessage e) ")"))))
(deftest rig-shows-route-as-recorded-test
  (let [expected (golden)]
    (is (= (set rig-shows/show-names) (set (keys expected))) "every show was recorded")
    (doseq [show rig-shows/show-names
            :let [opened (rig-shows/open-show show)]]
      (is (= (sort (keys (get expected show))) (cue-cells opened)) (str show ": the same cues"))
      (doseq [cell (cue-cells opened)]
        (testing (str show " " cell " " (get-in opened [:chains :cue-chains cell :name]))
          (let [played (rig-shows/play opened cell golden-and-sent)
                got (rig-shows/digests played)
                sheet (when (some #(not= (get-in expected [show cell %]) (get got %)) rig-shows/beats)
                        (changed-sheet! opened show cell played))]
            (doseq [b rig-shows/beats]
              (is (= (get-in expected [show cell b :lasers]) (get-in got [b :lasers]))
                  (str "every laser at beat " b sheet))
              (is (= (get-in expected [show cell b :preview]) (get-in got [b :preview]))
                  (str "every preview cell at beat " b sheet)))))))))

(deftest a-changed-cue-is-sheeted-as-each-laser-composes-it-and-is-sent-it-test
  (let [opened (assoc-in (rig-shows/open-show "starter") [:projectors :p3 :safety] {:limit [-1.0 -1.0 0.25 1.0] :blocked []})
        played (rig-shows/play opened [0 0] golden-and-sent)
        drawn (atom nil)]
    (with-redefs [contact-sheet/sheet! (fn [path rows _] (reset! drawn rows) path)]
      (changed-sheet! opened "starter" [0 0] played))
    (let [frames (into {} (map (juxt :label :frames)) @drawn)]
      (is (= ["Laser 1\ncomposed" "Laser 1\nsent" "Laser 2\ncomposed" "Laser 2\nsent"
              "Laser 3\ncomposed" "Laser 3\nsent" "Crowd\ncomposed" "Crowd\nsent"]
             (take 8 (map :label @drawn)))
          "two rows a laser, then the preview cells")
      (is (= (mapv #(get-in played [% :lasers :p3 :frame]) rig-shows/beats) (get frames "Laser 3\ncomposed"))
          "the composed row is what the golden compares, before the fit guard")
      (is (= (mapv #(get-in played [% :sent :p3]) rig-shows/beats) (get frames "Laser 3\nsent"))
          "the sent row what the engine sends")
      (is (not= (get frames "Laser 3\ncomposed") (get frames "Laser 3\nsent")) "which Laser 3's zone cuts"))))

(def ^:private show-id #uuid "00000000-0000-4000-8000-0000000005ee")

(defn- beyond-the-fixtures
  []
  (let [timeline (rig-shows/open-show "timeline")]
    [["starter, Left in column 1, scaled, with a zone pattern cell on"
      (-> (rig-shows/open-show "starter")
          (assoc-in [:grid :column-targets] {1 :auto/left})
          (update-in [:chains :effect-chains] assoc
                     [1 3] {:active? true
                            :items [{:id "scale" :effect-id :scale :enabled? true :params {:x-scale 0.5 :y-scale 0.5}}]}
                     [2 3] {:active? true
                            :items [{:id "swap" :effect-id :zone-pattern :enabled? true
                                     :params {:style :swap :zones [:auto/left :auto/right] :rate 0.25 :offset 0.0
                                              :clock :global :step-on :clock}}]}))
      [1 0]]
     ["timeline's Beat as a show"
      (assoc-in timeline [:chains :shows show-id] (get-in timeline [:chains :cue-chains [0 0]]))
      (shows/play-key show-id)]
     ["starter, Laser 1 calibrated on a sine, Laser 3 clipped"
      (-> (rig-shows/open-show "starter")
          (assoc-in [:chains :projector-effects :p1 :items]
                    [{:id #uuid "00000000-0000-4000-8000-0000000000c1" :effect-id :scale :enabled? true
                      :params {:x-scale {:type :sine :min 0.5 :max 1.5 :period 2.0} :y-scale 1.0}}])
          (assoc-in [:projectors :p3 :safety] {:limit [-1.0 -1.0 0.25 1.0] :blocked [[-0.1 -1.0 0.1 -0.2]]}))
      [0 0]]]))

(deftest the-contact-sheet-plays-a-cue-as-the-show-clock-does-test
  (doseq [[what opened k] (concat (for [show rig-shows/show-names
                                        :let [opened (rig-shows/open-show show)]
                                        cell (cue-cells opened)]
                                    [show opened cell])
                                  (beyond-the-fixtures))]
    (testing (str what " " k)
      (is (= (rig-shows/play opened k golden-and-sent)
             (update-vals (offline-render/cue-ticks opened k rig-shows/beats (offline-render/input-values opened)) #(golden-and-sent opened %)))
          "what every laser draws, every preview cell shows and every laser is sent at each of beats"))))

(deftest digest-is-the-same-on-every-platform-test
  (let [digest rig-shows/digest
        mac [[0.1 0.2 1.0 1.0 1.0] [-0.49899692895349707 -0.0316554086212551 1.0 1.0 1.0]]
        linux [[0.1 0.2 1.0 1.0 1.0] [-0.498996928953497 -0.03165540862125513 1.0 1.0 1.0]]]
    (is (= (digest mac) (digest linux)) "a last-bit difference isn't a different frame")
    (is (= (digest [[0.0 0.0 0.5 0.5 0.5]]) (digest [[-0.0 -1e-17 0.5 0.5 0.5]])) "nor is -0.0")
    (testing "a different frame is"
      (is (not= (digest mac) (digest (assoc-in mac [1 0] (+ -0.49899692895349707 (/ 1.0 32767))))) "one 16-bit step of x")
      (is (not= (digest mac) (digest (assoc-in mac [1 1] (- -0.0316554086212551 (/ 1.0 32767))))) "of y")
      (is (not= (digest mac) (digest (assoc-in mac [0 3] (- 1.0 (/ 1.0 255))))) "one 8-bit step of a colour")
      (is (not= (digest mac) (digest (rseq mac))) "the same points in another order")
      (is (not= (digest mac) (digest (pop mac))) "a point fewer"))))

(deftest rig-shows-open-clean-and-save-as-they-opened-test
  (doseq [show rig-shows/show-names]
    (testing show
      (let [opened (rig-shows/open-show show)]
        (is (false? (get-in opened [:project :dirty?])) "not unsaved")
        (is (empty? (get-in opened [:history :undo-stack])) "no undo step")
        (is (nil? (get-in opened [:ui :notice])) "and no notice")
        (is (= (rig-shows/show-file show) (persistent/project-files opened))
            "and saving it gives the files it opened")))))

(def ^:private steps-rows [:auto/left :auto/right])

(def ^:private steps-grid [[:auto/left] [:auto/right] [] [:auto/left :auto/right]])

(defn- steps-pattern-cue
  []
  {:items [{:type :preset :id #uuid "00000000-0000-4000-8000-0000000057e0" :preset-id :circle
            :params {} :effects [] :enabled? true}]
   :target :all
   :zone-patterns [{:id #uuid "00000000-0000-4000-8000-0000000057e1" :effect-id :zone-pattern :enabled? true
                    :params {:style :steps :zones steps-rows :steps steps-grid :rate 2.0 :offset 0.0
                             :step-on :clock :clock :cue :restart-on :own :follow-pads? false}}]})

(def ^:private steps-golden-file "test/laser_show/routing/rig_shows/steps-golden.edn")

(def ^:private steps-ticks
  (mapv #(* 0.125 %) (range 64)))

(defn- steps-played
  [cue]
  (let [opened (assoc-in (rig-shows/open-show "starter") [:chains :cue-chains [0 0]] cue)]
    (into (sorted-map)
          (map (fn [[b lasers]]
                 [b (into (sorted-map)
                          (map (fn [[pid l]] [pid (when l (assoc (rig-shows/digest (:frame l)) :regions (:regions l)))]))
                          lasers)]))
          (rig-shows/play-ticks opened [0 0] (fn [_ snapshot] (:lasers (rig-shows/golden-frames opened snapshot)))
                                steps-ticks any?))))

(defn record-steps-golden!
  "Write steps-golden.edn from today's routing of the steps cue, one tick per
   line, when a change means it to route otherwise."
  []
  (with-open [w (io/writer steps-golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; What every laser drew of a cue on All stepping Left, Right, a rest, Left + Right")
      (println ";; at 2 a beat, a tick every eighth of a beat (laser-show.routing.rig-shows-test/record-steps-golden!).")
      (print (str "{" (apply str (interpose "\n " (for [[b lasers] (steps-played (steps-pattern-cue))]
                                                    (str (pr-str b) " " (pr-str lasers)))))
                  "}\n")))))

(defn- steps-golden []
  (edn/read-string (slurp (io/resource "laser_show/routing/rig_shows/steps-golden.edn"))))

(deftest steps-pattern-golden-test
  (let [expected (steps-golden)
        got (steps-played (steps-pattern-cue))]
    (is (= 64 (count expected)) "64 ticks")
    (doseq [b steps-ticks]
      (is (= (get expected b) (get got b)) (str "every laser at beat " b)))))

(deftest target-steps-play-the-steps-pattern-golden-test
  (let [expected (steps-golden)
        got (steps-played (-> (steps-pattern-cue)
                              (dissoc :target :zone-patterns)
                              (assoc :target-steps {:rows steps-rows :steps steps-grid :rate 2.0 :offset 0.0
                                                    :step-on :clock :clock :cue :restart-on :own})))]
    (doseq [b steps-ticks]
      (is (= (get expected b) (get got b)) (str "the same cue written with :target-steps, every laser at beat " b)))))
