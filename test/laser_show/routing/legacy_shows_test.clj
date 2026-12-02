(ns laser-show.routing.legacy-shows-test
  "Old shows route as before (zones plan Z4, 06 §9, 00 R-2, spec 01
   invariant 3). Six shows saved before Z4, each opened on one rig through
   apply-loaded-project, the way File > Open does; each cue played alone and
   looked at at beats 0, 1.5 and 7.25. What every laser draws of it
   (routing.compose/projector-frame, the frame its engine composes before
   its calibration) and what every preview cell shows must be what
   golden.edn holds: record-golden! wrote it before Z4 changed anything
   (at c067030, and again at 64fab99 when digest moved to steps of 1/65536),
   so Z4's conversion has to route every one the same. When a cue's frames
   don't, a contact sheet of what it draws now, and what each laser is
   sent, goes to test-results/legacy-shows/<show>-<col>-<row>.png, named
   in the failure.

   The rig: Laser 1, Laser 2 (in Graphics, a smaller safety zone), Laser 3
   (in the manual Left), Laser 4 (off, in Graphics) and Crowd (excluded from
   All, in Crowd Scanning, scanning the audience). Lasers 1-3 make All and
   the automatic groups, Laser 2 the split middle.

   The contact sheet (test-support.contact-sheet/cue-ticks) plays every
   cue the same way without the show clock, and must see the same frames,
   and send each laser the same frame through its calibration and safety
   zone."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.events.core :as events]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.contact-sheet :as contact-sheet]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.preview :as preview]))

(def show-names
  "The fixture shows, test/laser_show/routing/legacy_shows/<name>.edn, each
   a project zip's files ({filename data})."
  ["destination" "item-zones" "selectors" "timeline" "preview" "starter"])

(def ^:private rig-projectors
  {:p1 {:name "Laser 1" :host "10.0.0.1" :service-id 0 :enabled? true :zone-groups [] :exclude-from-all? false
        :stable-id [:host "10.0.0.1" 0]}
   :p2 {:name "Laser 2" :host "10.0.0.2" :service-id 0 :enabled? true :zone-groups [:graphics] :exclude-from-all? false
        :stable-id [:host "10.0.0.2" 0] :safety {:limit [-0.8 -0.6 0.8 0.9] :blocked []}}
   :p3 {:name "Laser 3" :host "10.0.0.3" :service-id 0 :enabled? true :zone-groups [:left] :exclude-from-all? false
        :stable-id [:host "10.0.0.3" 0]}
   :p4 {:name "Laser 4" :host "10.0.0.4" :service-id 0 :enabled? false :zone-groups [:graphics] :exclude-from-all? false
        :stable-id [:host "10.0.0.4" 0]}
   :p5 {:name "Crowd" :host "10.0.0.5" :service-id 0 :enabled? true :zone-groups [:crowd] :exclude-from-all? true
        :tags #{:crowd-scanning} :stable-id [:host "10.0.0.5" 0]}})

(def ^:private rig {:order [:p1 :p2 :p3 :p4 :p5] :middle :split :split-width 0.75})

(defn rig-state
  "This machine's state before a show is opened: a new one, on the rig."
  []
  (assoc (domains/build-initial-state) :projectors rig-projectors :virtual-projectors {} :rig rig))

(defn show-file
  "The fixture show's files; a hardware.edn without projectors gets the
   rig's, as a show saved on this rig has."
  [show-name]
  (-> (str "laser_show/routing/legacy_shows/" show-name ".edn")
      io/resource
      slurp
      edn/read-string
      (update "hardware.edn" #(merge {:projectors rig-projectors :virtual-projectors {}} %))))

(defn open-show
  "The state after File > Open of the fixture show on the rig."
  [show-name]
  (persistent/apply-loaded-project (rig-state) (show-file show-name) (str show-name ".zip")))

(def beats
  "Where each cue is looked at: at 120 BPM, 0, 750 and 3,625 ms after it
   starts. The clock is ticked every quarter beat (125 ms) to get there: it
   skips a gap longer than a second (cue-timing)."
  [0.0 1.5 7.25])

(defn- tick-ns [beat]
  (long (* (double beat) 500.0 1e6)))

(def ^:private ticks
  "Every quarter beat up to the last of beats."
  (mapv #(* 0.25 %) (range (inc (long (* 4 (peek beats)))))))

(def ^:private steps-per-unit
  "A frame's numbers are hashed in steps of 1/65536: finer than a 16-bit
   coordinate (2/65535 from -1 to 1) and a 16-bit colour (1/65535), so any
   change a laser could show changes the hash, but the last bits of a double
   don't. Those differ from machine to machine: Math/sin and Math/cos are
   only good to an ulp, and the JVM computes them differently on aarch64
   and x86-64. A power of two keeps whole fractions such as 0.5 and 0.25 off
   the rounding edges."
  65536.0)

(defn- step [v]
  (Math/round (* steps-per-unit (double v))))

(defn- digest
  "A frame as {:points :hash}: its point count and the hash of its points'
   numbers in steps of 1/65536 (two frames hash alike only when every number
   rounds to the same step). nil for no frame."
  [frame]
  (when frame
    {:points (count frame)
     :hash (hash (mapv #(mapv step %) frame))}))

(defn- lasers
  "{projector-id {:frame :regions}} of what each laser of the tick's
   routing draws (:regions how many halves), or nil when nothing reaches
   it."
  [snapshot]
  (into (sorted-map)
        (map (fn [pid]
               [pid (some-> (compose/projector-frame (:cues snapshot) (:routing snapshot) pid)
                            (select-keys [:frame :regions]))]))
        (sort (keys (get-in snapshot [:routing :outputs])))))

(defn- preview-cells
  "What each of the preview's cells shows of the tick: its points, nil for
   none."
  [state snapshot]
  (let [p (some-> (:preview snapshot) deref)]
    (mapv #(not-empty (preview/cell-points p %)) (get-in state [:config :preview :grid-cells]))))

(defn- golden-frames
  "What golden.edn is made of for the tick's snapshot in state: what every
   laser draws (lasers) and every preview cell shows (preview-cells)."
  [state snapshot]
  {:lasers (lasers snapshot)
   :preview (preview-cells state snapshot)})

(defn- sent-frames
  "{projector-id frame} of what each laser of the tick's routing is sent,
   as its engine makes it (multi-engine's projector-frame: through its
   calibration and its safety zone), nil when nothing reaches it."
  [snapshot]
  (into (sorted-map)
        (map (fn [pid] [pid (#'multi-engine/projector-frame pid snapshot)]))
        (sort (keys (get-in snapshot [:routing :outputs])))))

(defn- golden-and-sent
  "golden-frames, and what every laser is sent (:sent, sent-frames)."
  [state snapshot]
  (assoc (golden-frames state snapshot) :sent (sent-frames snapshot)))

(defn play
  "The cue at playback key k of the opened state played alone, as a press
   (a grid cell, [col row]) or the Shows tab's Play (a show, [:show id])
   starts it, ticked every quarter beat: {beat (of-tick state snapshot)} at
   each of beats, of-tick golden-frames unless given ({:lasers :preview}).
   digests makes what golden.edn holds of them."
  ([opened k] (play opened k golden-frames))
  ([opened k of-tick]
   (state/init-state! opened)
   (show-time/reset-runtime!)
   (try
     (with-redefs [events/dispatch! (fn [_])]
       (events/event-handler (if (shows/play-key? k)
                               {:event/type :shows/play :show-id (shows/key-show-id k)}
                               {:event/type :grid/trigger-cell :col (nth k 0) :row (nth k 1)}))
       (into (sorted-map)
             (keep (fn [b]
                     (let [s (show-clock/tick! (tick-ns b))]
                       (when (some #(== b %) beats)
                         [b (of-tick (state/get-raw-state) s)]))))
             ticks))
     (finally
       (show-time/reset-runtime!)))))

(defn- digests
  "play's frames as golden.edn holds them: each frame as its digest, each
   laser's with its :regions."
  [played]
  (into (sorted-map)
        (map (fn [[b {:keys [lasers preview]}]]
               [b {:lasers (into (sorted-map)
                                 (map (fn [[pid l]] [pid (when l (assoc (digest (:frame l)) :regions (:regions l)))]))
                                 lasers)
                   :preview (mapv digest preview)}]))
        played))

(defn- cue-cells [state]
  (sort (keys (get-in state [:chains :cue-chains]))))

(defn routes
  "{show {cell (digests (play …))}} for every fixture show and every one of
   its cues."
  []
  (into (sorted-map)
        (for [show show-names
              :let [opened (open-show show)]]
          [show (into (sorted-map) (for [cell (cue-cells opened)] [cell (digests (play opened cell))]))])))

(def ^:private golden-file "test/laser_show/routing/legacy_shows/golden.edn")

(defn record-golden!
  "Write golden.edn from today's routing. Run once, before Z4 changed
   anything; never again unless an old show is meant to route otherwise."
  []
  (with-open [w (io/writer golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; What every laser drew and every preview cell showed of each fixture show's")
      (println ";; cues, before zones Z4 (laser-show.routing.legacy-shows-test/record-golden!),")
      (println ";; each frame's numbers hashed in steps of 1/65536 (digest).")
      (pprint/pprint (routes)))))

(defn- golden []
  (edn/read-string (slurp (io/resource "laser_show/routing/legacy_shows/golden.edn"))))

(defn- sheet-file
  "Where the contact sheet of show's cue at cell goes when its frames
   changed."
  [show [col row]]
  (str "test-results/legacy-shows/" show "-" col "-" row ".png"))

(defn- changed-sheet!
  "Draw what the cue at cell of show draws now (played, play's frames with
   golden-and-sent): two rows a laser, composed, what the golden compares
   (compose's frame, before the fit guard, so not cue-sheet!'s render
   row), and sent, what its engine sends; then a row per preview cell; a
   column per beat. Says where it went, for the failure; or why there is
   none, as the mismatch is reported all the same."
  [opened show cell played]
  (try
    (let [bs (vec (keys played))
          target #(if (contains? % :target) (:target %) (:zone-group-id %))]
      (str " (what the cue draws now: "
           (contact-sheet/sheet!
            (sheet-file show cell)
            (concat (for [pid (into (sorted-set) (mapcat (comp keys :lasers)) (vals played))
                          [stage frame-at] [["composed" #(get-in played [% :lasers pid :frame])]
                                            ["sent" #(get-in played [% :sent pid])]]]
                      {:label (str (rig/projector-name opened pid) "\n" stage)
                       :frames (mapv frame-at bs)})
                    (map-indexed (fn [i c]
                                   {:label (str "Preview " (inc i) ": " (if-some [t (target c)] (rig/ref-name opened t) "Master"))
                                    :frames (mapv #(get-in played [% :preview i]) bs)})
                                 (get-in opened [:config :preview :grid-cells])))
            {:columns bs :corner "beat" :label-width 150})
           ")"))
    (catch Exception e
      (str " (no contact sheet: " (.getMessage e) ")"))))

(deftest old-shows-route-as-before-test
  (let [expected (golden)]
    (is (= (set show-names) (set (keys expected))) "every show was recorded")
    (doseq [show show-names
            :let [opened (open-show show)]]
      (is (= (sort (keys (get expected show))) (cue-cells opened)) (str show ": the same cues"))
      (doseq [cell (cue-cells opened)]
        (testing (str show " " cell " " (get-in opened [:chains :cue-chains cell :name]))
          (let [played (play opened cell golden-and-sent)
                got (digests played)
                sheet (when (some #(not= (get-in expected [show cell %]) (get got %)) beats)
                        (changed-sheet! opened show cell played))]
            (doseq [b beats]
              (is (= (get-in expected [show cell b :lasers]) (get-in got [b :lasers]))
                  (str "every laser at beat " b sheet))
              (is (= (get-in expected [show cell b :preview]) (get-in got [b :preview]))
                  (str "every preview cell at beat " b sheet)))))))))

(deftest a-changed-cue-is-sheeted-as-each-laser-composes-it-and-is-sent-it-test
  (let [opened (assoc-in (open-show "starter") [:projectors :p3 :safety] {:limit [-1.0 -1.0 0.25 1.0] :blocked []})
        played (play opened [0 0] golden-and-sent)
        drawn (atom nil)]
    (with-redefs [contact-sheet/sheet! (fn [path rows _] (reset! drawn rows) path)]
      (changed-sheet! opened "starter" [0 0] played))
    (let [frames (into {} (map (juxt :label :frames)) @drawn)]
      (is (= ["Laser 1\ncomposed" "Laser 1\nsent" "Laser 2\ncomposed" "Laser 2\nsent"
              "Laser 3\ncomposed" "Laser 3\nsent" "Crowd\ncomposed" "Crowd\nsent"]
             (take 8 (map :label @drawn)))
          "two rows a laser, then the preview cells")
      (is (= (mapv #(get-in played [% :lasers :p3 :frame]) beats) (get frames "Laser 3\ncomposed"))
          "the composed row is what the golden compares, before the fit guard")
      (is (= (mapv #(get-in played [% :sent :p3]) beats) (get frames "Laser 3\nsent"))
          "the sent row what the engine sends")
      (is (not= (get frames "Laser 3\ncomposed") (get frames "Laser 3\nsent")) "which Laser 3's zone cuts"))))

(def ^:private show-id #uuid "00000000-0000-4000-8000-0000000005ee")

(defn- beyond-the-fixtures
  "[what state k] for what no fixture show has: on the starter show, column
   1's default target zone A, the effects grid scaling every point, and a
   Map cycle that sends zone A to Left (Left / Right), then from beat 4 to
   Lasers 1 and 3 (Odd / Even); the timeline fixture's Beat as a show; and
   the starter's circle on Laser 1 through a calibration that changes with
   the cue's beats, and on Laser 3 clipped by its safety zone."
  []
  (let [timeline (open-show "timeline")]
    [["starter, zone A in column 1, scaled, on a Map cycle"
      (-> (open-show "starter")
          (assoc-in [:grid :column-targets] {1 :zone/a})
          (update-in [:chains :effect-chains] assoc
                     [1 3] {:active? true
                            :items [{:id "scale" :effect-id :scale :enabled? true :params {:x-scale 0.5 :y-scale 0.5}}]}
                     [2 3] {:active? true
                            :items [{:id "cycle" :effect-id :zone-map-cycle :enabled? true
                                     :params {:maps [:map/left-right :map/odd-even] :rate 0.25 :offset 0.0
                                              :path :loop :step-on :clock}}]}))
      [1 0]]
     ["timeline's Beat as a show"
      (assoc-in timeline [:chains :shows show-id] (get-in timeline [:chains :cue-chains [0 0]]))
      (shows/play-key show-id)]
     ["starter, Laser 1 calibrated on a sine, Laser 3 clipped"
      (-> (open-show "starter")
          (assoc-in [:chains :projector-effects :p1 :items]
                    [{:id #uuid "00000000-0000-4000-8000-0000000000c1" :effect-id :scale :enabled? true
                      :params {:x-scale {:type :sine :min 0.5 :max 1.5 :period 2.0} :y-scale 1.0}}])
          (assoc-in [:projectors :p3 :safety] {:limit [-1.0 -1.0 0.25 1.0] :blocked [[-0.1 -1.0 0.1 -0.2]]}))
      [0 0]]]))

(deftest the-contact-sheet-plays-a-cue-as-the-show-clock-does-test
  (doseq [[what opened k] (concat (for [show show-names
                                        :let [opened (open-show show)]
                                        cell (cue-cells opened)]
                                    [show opened cell])
                                  (beyond-the-fixtures))]
    (testing (str what " " k)
      (is (= (play opened k golden-and-sent)
             (update-vals (contact-sheet/cue-ticks opened k beats) #(golden-and-sent opened %)))
          "what every laser draws, every preview cell shows and every laser is sent at each of beats"))))

(deftest digest-is-the-same-on-every-platform-test
  (let [digest #'digest
        ;; destination [0 0]'s sixth point at beat 1.5, as macOS (aarch64)
        ;; and Linux (x86-64) computed it: their Math/sin and Math/cos differ
        ;; in the last bits.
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

(deftest legacy-loads-are-clean-test
  (doseq [show show-names]
    (testing show
      (let [opened (open-show show)]
        (is (false? (get-in opened [:project :dirty?])) "not unsaved")
        (is (empty? (get-in opened [:history :undo-stack])) "no undo step")
        (is (nil? (get-in opened [:ui :notice])) "and no notice")
        (testing "and what it saves opens the same"
          (let [again (persistent/apply-loaded-project (rig-state) (persistent/project-files opened) "again.zip")]
            (is (= (get-in opened [:chains :cue-chains]) (get-in again [:chains :cue-chains])))
            (is (= (get-in opened [:chains :effect-chains]) (get-in again [:chains :effect-chains])))
            (is (= (:zone-groups opened) (:zone-groups again)))
            (is (= (get-in opened [:config :preview]) (get-in again [:config :preview])))
            (is (false? (get-in again [:project :dirty?])))))))))
