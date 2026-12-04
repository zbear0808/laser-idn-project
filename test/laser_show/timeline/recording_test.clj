(ns laser-show.timeline.recording-test
  "laser-show.timeline.recording (02-record.md §8 R1.2, 02a): the log the
   event side writes, the stamps, the passes and their takes. The world is
   the starter cues and vibes with a bed for each vibe, and 02 §7.2's show:
   a 32-beat intro, a Performance folder with HIT (#{:hit}) and VIBE
   (#{:vibe :blackout}), both armed."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.state.templates :as templates]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]))

(def ^:private s1 #uuid "00000000-0000-4000-8000-0000000005e1")
(def ^:private t-intro #uuid "00000000-0000-4000-8000-0000000000f0")
(def ^:private f-perf #uuid "00000000-0000-4000-8000-0000000000f9")
(def ^:private t-hit #uuid "00000000-0000-4000-8000-0000000000a1")
(def ^:private t-vibe #uuid "00000000-0000-4000-8000-0000000000a2")

(def ^:private shape
  {:items [{:type :preset :preset-id :circle :enabled? true}]})

(def ^:private show
  {:name "S1" :editor-type :timeline
   :tracks [{:id t-intro :type :track :name "Intro"}
            {:id f-perf :type :group :name "Performance"
             :items [{:id t-hit :type :track :name "HIT" :record {:input #{:hit}}}
                     {:id t-vibe :type :track :name "VIBE" :record {:input #{:vibe :blackout}}}]}]
   :items [{:id #uuid "00000000-0000-4000-8000-000000000a00" :type :preset :preset-id :circle :enabled? true
            :track-id t-intro :timeline/start 0.0 :timeline/duration 32.0}]})

(defn- a-fresh-world
  "The starter cues and vibes, beds [0 1] (Shapes) and [1 1] (Lines),
   column 0's default :zone/b, and show s1 open in the editor, both
   performance tracks armed; no vibe current yet."
  []
  (-> (domains/build-initial-state)
      (templates/apply-starter-cue-chains)
      (templates/apply-starter-vibes)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
      (assoc-in [:chains :cue-chains [0 1]] (assoc shape :name "Pad"))
      (assoc-in [:chains :cue-chains [1 1]] (assoc shape :name "Wash"))
      (assoc-in [:chains :cue-chains [2 0] :target] :zone/a)
      (assoc-in [:grid :column-targets 0] :zone/b)
      (assoc-in [:config :vibes :library :vibe-1 :bed] [0 1])
      (assoc-in [:config :vibes :library :vibe-2 :bed] [1 1])
      (assoc-in [:chains :shows s1] (model/normalize-timeline-cue show))
      (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id s1})
      (assoc-in [:recording :armed s1] #{t-hit t-vibe})))

(defn- a-run
  "state after event through the pipeline and what it dispatches inline,
   each logged as wrap-capture logs it."
  [state event t]
  (let [effects (events/handle-event-pipeline (assoc event :state state :time t))
        s (recording/capture state (or (:state effects) state) event (or (:input-time event) t))]
    (if-let [d (:dispatch effects)]
      (a-run s d t)
      s)))

(defn- a-world
  "a-fresh-world with Shapes current, its bed playing."
  []
  (a-run (a-fresh-world) {:event/type :vibe/select :vibe :vibe-1} 99000))

(defn- a-recording
  "world with a session recording s1, started at wall t on a stopped
   clock (at once)."
  ([world] (a-recording world 100000))
  ([world t]
   (:state (recording/start-plan world s1 {:beats 63.4 :running? false :now-ms t} {:input-time t}))))

(defn- a-log [state] (get-in state [:recording :log]))

(defn- kinds [state] (mapv (juxt :seq :kind) (a-log state)))

(defn- a-press [state role t] (a-run state {:event/type :vibe/press :role role :input-time t} t))
(defn- a-release [state role t] (a-run state {:event/type :vibe/release :role role :input-time t} t))


;; The log (02a §2)

(deftest hit-press-logs-press-and-voice-test
  (let [s (a-press (a-recording (a-world)) :hit 100550)
        [press start] (a-log s)
        cell (:cell start)]
    (is (= [[1 :press] [2 :voice-start]] (kinds s)))
    (is (= {:seq 1 :t 100550 :kind :press :role :hit :src :input :vibe :vibe-1} press))
    (is (= {:seq 2 :t 100550 :kind :voice-start :voice :hit :role :hit :mode :decay :vibe :vibe-1 :cause 1}
           (select-keys start [:seq :t :kind :voice :role :mode :vibe :cause])))
    (is (identical? (get-in s [:chains :cue-chains cell]) (:cue start)) "the cue, a reference")
    (is (= (if (= [2 0] cell) :zone/a (if (zero? (first cell)) :zone/b :all)) (:target start))
        "its resolved target: its own, else its column's, else :all (S-1)")
    (is (= cell (get-in s [:recording :session :live (:run start)])) "the session's open voices")
    (testing "without a session the pipeline leaves [:recording] as it was"
      (let [w (a-world)
            s (a-press w :hit 100550)]
        (is (identical? (:recording w) (:recording s)))))))

(deftest tap-then-decay-end-logs-voice-end-test
  (let [s (-> (a-recording (a-world)) (a-press :hit 100550) (a-release :hit 100610))
        {:keys [cell run]} (get-in s [:vibe-runtime :voices :hit])
        s (a-run s {:event/type :show-clock/cue-ended :cell cell :run run
                    :position-ids {:restart nil :seek nil}} 101068)]
    (is (= [[1 :press] [2 :voice-start] [3 :release] [4 :voice-end]] (kinds s)))
    (is (= {:seq 4 :t 101068 :kind :voice-end :run run} (last (a-log s))))
    (is (not (contains? (get-in s [:recording :session :live]) run)))))

(deftest vibe-tap-logs-change-and-beds-test
  (let [s (-> (a-world)
              (a-recording)
              (a-run {:event/type :vibe/press :role :vibe :src :pad} 101300)
              (a-run {:event/type :vibe/release :role :vibe :src :pad} 101400))
        [change end start] (a-log s)]
    (is (= {:kind :vibe-change :to :vibe-2 :from :vibe-1 :src :pad} (select-keys change [:kind :to :from :src :pulse?])))
    (is (= :voice-end (:kind end)) "the old bed")
    (is (= {:kind :voice-start :voice :bed :role :vibe :cell [1 1] :cause (:seq change)}
           (select-keys start [:kind :voice :role :cell :cause])))
    (is (= 101400 (:t change)) "a VIBE key's press makes no entry; its change does")))

(deftest solo-flash-ducks-and-restores-test
  (let [s (-> (a-world)
              (a-recording)
              (a-press :flash 100000)
              (a-release :flash 100500))
        ks (map :kind (a-log s))]
    (is (= [:press :voice-end :voice-start :release :voice-end :voice-start] ks)
        "the flash ducks the bed, and its release starts it again")
    (is (= :flash (:role (nth (a-log s) 2))))
    (is (= [:bed :vibe] ((juxt :voice :role) (last (a-log s)))))
    (is (= (:seq (nth (a-log s) 3)) (:cause (last (a-log s)))) "the bed's return is the release's")))

(deftest vibe-change-pulse-test
  (testing "a VIBE tap's change pulses, the session's first too (:from nil)"
    (let [s (-> (a-recording (a-fresh-world))
                (a-run {:event/type :vibe/press :role :vibe} 101000)
                (a-run {:event/type :vibe/release :role :vibe} 101050))
          change (first (filter #(= :vibe-change (:kind %)) (a-log s)))]
      (is (= {:to :vibe-2 :from nil} (select-keys change [:to :from]))
          "no vibe current: VIBE goes from the first of :order's (current-id) to the next")
      (is (not (contains? change :pulse?)))))
  (testing "the vibe a HIT press makes current pulses nothing live"
    (let [s (a-press (a-recording (a-fresh-world)) :hit 100500)
          vc (first (filter #(= :vibe-change (:kind %)) (a-log s)))]
      (is (= [:vibe-1 nil false] ((juxt :to :from :pulse?) vc))))))

(deftest look-set-changes-logged-test
  (let [w (-> (a-fresh-world)
              (assoc-in [:chains :effect-chains [0 3]] {:items [{:effect-id :scale}] :active? false})
              (assoc-in [:config :vibes :library :vibe-2 :fx] [[0 3]])
              (assoc-in [:chains :shows s1 :tracks 1 :items 1 :record :input] #{:vibe :fx})
              (a-run {:event/type :vibe/select :vibe :vibe-1} 99000))
        s (-> (a-recording w)
              (a-run {:event/type :vibe/press :role :vibe} 101000)
              (a-run {:event/type :vibe/release :role :vibe} 101050))
        on (first (filter #(= :fx-on (:kind %)) (a-log s)))]
    (is (= {:cell [0 3] :by :set :vibe :vibe-2 :vibe-name "Lines"} (select-keys on [:cell :by :vibe :vibe-name])))
    (is (= (:seq (first (filter #(= :vibe-change (:kind %)) (a-log s)))) (:cause on)) "the change's stamp")
    (let [dark (a-press s :blackout 102000)]
      (is (= [[0 3] "Lines"] ((juxt :cell :vibe-name) (first (filter #(= :fx-off (:kind %)) (a-log dark)))))))
    (testing "without a route that takes :fx, no look entries"
      (let [s (-> (a-recording (a-run (assoc-in (a-fresh-world) [:config :vibes :library :vibe-2 :fx] [[0 3]])
                                      {:event/type :vibe/select :vibe :vibe-1} 99000))
                  (a-run {:event/type :vibe/press :role :vibe} 101000)
                  (a-run {:event/type :vibe/release :role :vibe} 101050))]
        (is (not-any? #(#{:fx-on :fx-off} (:kind %)) (a-log s)))))))


;; Stamps (02a §3)

(defn- a-rec
  "A recording runtime with pass 1 open at beat 8.0, m 52300, at 120 BPM."
  []
  {:session :rec-1 :current 1 :passes {1 {:start 8.0 :start-ms 52300.0 :anchors [[52300.0 8.0 0.002]]}}})

(deftest stamp-examples-test
  (let [o 48000.0
        at (fn [rec t now] (recording/stamp rec t o now))]
    (is (= {:beat 8.5 :pass 1} (at (a-rec) 100550 52566.7)))
    (is (< (Math/abs (- 8.52 (:beat (at (a-rec) 100560 52566.7)))) 1e-9))
    (is (< (Math/abs (- 8.0333 (:beat (at (a-rec) (- 100566.7 400) 52566.7)))) 1e-4) "dated at most 250 ms back")
    (is (< (Math/abs (- 8.5334 (:beat (at (a-rec) (+ 100566.7 5) 52566.7)))) 1e-4) "never ahead")
    (testing "at a wrap: the closing pass, then rule 4"
      (let [rec (-> (a-rec)
                    (assoc-in [:passes 1] {:start 8.0 :start-ms 52300.0 :end 16.0 :end-ms 56300.0 :closing? true
                                           :anchors [[52300.0 8.0 0.002]]})
                    (assoc-in [:passes 2] {:start 8.0 :start-ms 56300.0 :anchors [[56300.0 8.0 0.002]]})
                    (assoc :current 2 :closed-ms [[52300.0 56300.0]]))]
        (is (< (Math/abs (- 15.99 (:beat (at rec 104295 56300.0)))) 1e-9))
        (is (= 1 (:pass (at rec 104295 56300.0))))
        (is (= {:beat 8.0 :pass 2} (at (update-in rec [:passes 1] dissoc :closing?) 104295 56316.7))
            "reported at an earlier tick: the open pass's start")))
    (testing "a tempo change re-anchors"
      (let [rec (assoc-in (a-rec) [:passes 1 :anchors] [[52300.0 8.0 0.002] [53000.0 9.4 (/ 128.0 60000.0)]])]
        (is (< (Math/abs (- 10.4667 (:beat (at rec 101500 53516.7)))) 1e-4))))
    (is (= {:beat nil :pass nil} (at (assoc (a-rec) :current nil :passes {}) 99900 51916.7)) "the count-in")))


;; From a pass to items (02 §7.2, 02a §5)

(def ^:private rec-1 #uuid "00000000-0000-4000-8000-0000000000e1")

(defn- entry [seq t m]
  (merge {:seq seq :t t} m))

(defn- section-7-2
  "02 §7.2's session and log, by hand: v1's bed r0 open at the start, a
   HIT tap at 8.5 decaying to 9.536, the change to v2 at 10.2, BLACKOUT at
   12.0 and its release at 14.0, Stop at 16.0."
  []
  (let [w (a-world)
        bed0 (recording/voice-entry w :bed {:cell [0 1] :run :r0})
        hit (-> (recording/voice-entry w :hit {:cell [2 0] :run :r1 :mode :decay}) (assoc :vibe :vibe-1 :vibe-name "Shapes"))
        bed2 (assoc (recording/voice-entry w :bed {:cell [1 1] :run :r2}) :vibe :vibe-2 :vibe-name "Lines")
        bed3 (assoc bed2 :run :r3)
        sess {:id rec-1 :show-id s1 :key [:show s1] :mode :replace
              :routes {:hit #{t-hit} :vibe #{t-vibe} :blackout #{t-vibe}}
              :open {:r0 (assoc bed0 :vibe :vibe-1 :vibe-name "Shapes")} :open-press {} :dark? false :next-pass 1}
        log [(entry 1 100550 {:kind :press :role :hit :src :input :vibe :vibe-1})
             (entry 2 100550 (assoc hit :kind :voice-start :cause 1))
             (entry 3 100610 {:kind :release :role :hit})
             (entry 4 101068 {:kind :voice-end :run :r1})
             (entry 5 101400 {:kind :vibe-change :to :vibe-2 :from :vibe-1 :src :pad})
             (entry 6 101400 {:kind :voice-end :run :r0})
             (entry 7 101400 (assoc bed2 :kind :voice-start :cause 5))
             (entry 8 102300 {:kind :blackout :on? true})
             (entry 9 102300 {:kind :voice-end :run :r2})
             (entry 10 103300 {:kind :blackout :on? false})
             (entry 11 103300 (assoc bed3 :kind :voice-start :cause 10))]
        report {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 1
                :span [8.0 16.0] :loop? false :ended :stop :last? true
                :stamps {1 8.5 2 8.5 3 8.62 4 9.536 5 10.2 6 10.2 7 10.2 8 12.0 9 12.0 10 14.0 11 14.0}
                :offsets {:r0 37.25} :beat-offset 56.0 :samples {}}]
    {:world (-> w (assoc-in [:recording :session] sess) (assoc-in [:recording :log] log))
     :sess sess :log log :report report}))

(defn- close? [a b] (< (Math/abs (- (double a) (double b))) 1e-9))

(defn- timing [item] [(:type item) (:timeline/start item) (:timeline/duration item)])

(deftest pass-takes-two-tracks-test
  (let [{:keys [sess log report]} (section-7-2)
        {:keys [by-role carry]} (recording/pass-takes sess log report)
        [v1 p1] (sort-by :type (:hit by-role))
        vibe (sort-by :timeline/start (:vibe by-role))
        [b1 b2 c1 b3] (sort-by (juxt :timeline/start :type) vibe)
        [d1] (:blackout by-role)]
    (is (= [:group 8.5] [(:type v1) (:timeline/start v1)]))
    (is (close? 1.036 (:timeline/duration v1)) "durations to 1e-9: 9.536 − 8.5")
    (is (= "Shapes · Cue 3.1" (:name v1)))
    (is (= :zone/a (:target v1)))
    (is (= {:role :hit :voice :hit :cell [2 0] :vibe :vibe-1 :session rec-1 :pass 1 :allow-audience? false} (:recorded v1)))
    (is (= [:press 8.5] [(:type p1) (:timeline/start p1)]))
    (is (close? 0.12 (:timeline/duration p1)))
    (is (= {:src :input :vibe :vibe-1} (:press p1)))
    (is (= {:session rec-1 :pass 1} (:recorded p1)))
    (is (= [:group 8.0 37.25 :zone/b "Shapes · Pad"] [(:type b1) (:timeline/start b1) (:timeline/offset b1) (:target b1) (:name b1)])
        "open at the pass's start, its offset the report's")
    (is (close? 2.2 (:timeline/duration b1)))
    (is (= [:press 10.2 0.0625 {:to :vibe-2 :from :vibe-1 :src :pad}] [(:type c1) (:timeline/start c1) (:timeline/duration c1) (:press c1)]))
    (is (= [:group 10.2 :all "Lines · Wash"] [(:type b2) (:timeline/start b2) (:target b2) (:name b2)]))
    (is (close? 1.8 (:timeline/duration b2)) "BLACKOUT stopped it at 12.0")
    (is (= [:blackout 12.0 2.0] (timing d1)))
    (is (= {:session rec-1 :pass 1} (:recorded d1)))
    (is (= [:group 14.0 2.0] (timing b3)) "back at the release, cut at the Stop")
    (is (= {:open [:r3] :dark? false} {:open (keys (:open carry)) :dark? (:dark? carry)}) "the bed still open")
    (testing "written: one take each, named alike, copies on the main lane, one label"
      (let [{:keys [world]} (section-7-2)
            {:keys [state label quantize]} (recording/write-pass world report)
            cue (get-in state [:chains :shows s1])
            track (fn [id] (model/find-track (:tracks cue) id))]
        (is (= "Record Take 1" label))
        (is (nil? quantize) "Record Quantization off")
        (is (= [["Take 1" [[8.0 16.0]] {:session rec-1 :pass 1 :ended :stop}]]
               (mapv (juxt :name :spans :recorded) (:takes (track t-hit)))
               (mapv (juxt :name :spans :recorded) (:takes (track t-vibe)))))
        (is (true? (:takes-shown? (track t-hit))))
        (is (= 2 (count (filter #(and (= t-hit (:track-id %)) (:take-id %)) (:items cue)))))
        (is (= 2 (count (filter #(and (= t-hit (:track-id %)) (:take/source %)) (:items cue)))))
        (is (= 5 (count (filter #(and (= t-vibe (:track-id %)) (:take/source %)) (:items cue)))))
        (is (= 32.0 (model/effective-length cue)) "16.0 < 32: the length stays")
        (is (nil? (get-in state [:recording :session])) "the last pass: the session goes")
        (is (empty? (get-in state [:recording :log])))
        (is (nil? (recording/write-pass state report)) "handled again: nothing")))))

(deftest record-quantization-keeps-groups-test
  (let [{:keys [world report]} (section-7-2)
        world (assoc-in world [:recording :session :quantize] 0.25)
        {:keys [state quantize]} (recording/write-pass world report)
        cue (model/apply-op (get-in state [:chains :shows s1]) quantize)
        at (fn [pred] (sort (map :timeline/start (filter pred (:items cue)))))
        vibe-lane? #(and (= t-vibe (:track-id %)) (:take-id %))]
    (is (= "Record Quantization" (model/op-label quantize)) "its own step (Q-R5)")
    (is (= {:span [8.0 16.0] :loop? false} (:pass quantize)))
    (is (= [8.0 10.25 10.25 12.0 14.0] (at vibe-lane?)) "the change and the bed it started move together")
    (is (= [8.5 8.5] (at #(and (= t-hit (:track-id %)) (:take-id %)))) "8.5 is on the 1/16 grid")
    (is (= (at vibe-lane?) (at #(and (= t-vibe (:track-id %)) (:take/source %)))) "and their copies")))

(deftest takes-reuse-only-when-they-line-up-test
  (let [{:keys [world report]} (section-7-2)
        report (assoc report :last? false :ended :jump :span [8.0 12.0]
                      :stamps (select-keys (:stamps report) [1 2 3 4 5 6 7 8 9]))
        one (:state (recording/write-pass world report))
        names (fn [state t] (mapv :name (:takes (model/find-track (get-in state [:chains :shows s1 :tracks]) t))))]
    (is (= ["Take 1"] (names one t-hit) (names one t-vibe)))
    (testing "the next pass starts at 4, before both: new takes, one name"
      (let [r2 {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 2 :span [4.0 6.0]
                :ended :stop :last? true :stamps {} :offsets {}}
            two (:state (recording/write-pass one r2))]
        (is (= ["Take 1" "Take 2"] (names two t-vibe)) "the open bed recorded on VIBE")
        (is (= ["Take 1"] (names two t-hit)) "nothing on HIT: no take (Q-R7)")))
    (let [r2 {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 2 :span [20.0 24.0]
              :ended :stop :last? true :stamps {} :offsets {}}
          busy (fn [state] (-> state
                               (assoc-in [:recording :session :open-press] {:hit {:src :input}})
                               (assoc-in [:recording :session :open] {:r9 (recording/voice-entry state :bed {:cell [1 1] :run :r9})})))]
      (testing "both tracks' takes came from pass 1 and end before 20: the pass reuses them"
        (let [two (:state (recording/write-pass (busy one) r2))]
          (is (= ["Take 1"] (names two t-hit) (names two t-vibe)))
          (is (= [[8.0 12.0] [20.0 24.0]] (:spans (first (:takes (model/find-track (get-in two [:chains :shows s1 :tracks]) t-vibe))))))))
      (testing "one track's take reusable and the other's not (VIBE's deleted): new ones for both, one name"
        (let [vibe-take (:id (first (:takes (model/find-track (get-in one [:chains :shows s1 :tracks]) t-vibe))))
              hand (update-in one [:chains :shows s1] model/apply-op {:op :delete-take :track-id t-vibe :take-id vibe-take})
              two (:state (recording/write-pass (busy hand) r2))]
          (is (= ["Take 2"] (names two t-vibe)))
          (is (= ["Take 1" "Take 2"] (names two t-hit))))))))

(deftest open-voice-offset-test
  (let [{:keys [sess log report]} (section-7-2)
        b1 (first (sort-by :timeline/start (:vibe (:by-role (recording/pass-takes sess log (assoc report :offsets {:r0 8.346}))))))]
    (is (= 8.346 (:timeline/offset b1)) "accumulated plus phase offset (review probe 2): its own beats at the start")))

(deftest voice-cut-continues-next-pass-test
  (let [{:keys [world report]} (section-7-2)
        r1 (assoc report :last? false :ended :wrap :span [8.0 9.0] :stamps {1 8.5 2 8.5 3 8.62})
        s (:state (recording/write-pass world r1))
        open (get-in s [:recording :session :open])
        r2 {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 2 :span [8.0 16.0] :ended :stop :last? true
            :stamps (select-keys (:stamps report) [4]) :offsets {:r1 0.5 :r0 38.25}}
        {:keys [by-role]} (recording/pass-takes (get-in s [:recording :session]) (get-in s [:recording :log]) (assoc r2 :stamps {4 8.536}))]
    (is (= #{:r0 :r1} (set (keys open))) "the bed and the HIT still open at the wrap")
    (let [[clip & more] (filter #(= :group (:type %)) (:hit by-role))]
      (is (nil? more))
      (is (= [8.0 0.5] ((juxt :timeline/start :timeline/offset) clip)) "the HIT goes on from the next pass's start, its offset that pass's")
      (is (close? 0.536 (:timeline/duration clip))))
    (is (= 2 (get-in s [:recording :session :next-pass])))))

(deftest held-press-continues-test
  (let [{:keys [world report]} (section-7-2)
        r1 (assoc report :last? false :ended :wrap :span [8.0 8.55] :stamps {1 8.5 2 8.5})
        s (:state (recording/write-pass world r1))
        p (first (filter #(= :press (:type %)) (:items (get-in s [:chains :shows s1]))))
        r2 {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 2 :span [8.0 16.0] :ended :stop :last? true
            :stamps {3 8.07} :offsets {}}
        {:keys [by-role]} (recording/pass-takes (get-in s [:recording :session]) (get-in s [:recording :log]) r2)
        cont (first (filter #(= :press (:type %)) (:hit by-role)))]
    (is (= [8.5 model/min-clip-length] ((juxt :timeline/start :timeline/duration) p)) "cut at the pass's end, at least 1/16")
    (is (= {:hit {:src :input :vibe :vibe-1}} (get-in s [:recording :session :open-press])))
    (is (= [8.0 {:continued? true :src :input} {:session rec-1 :pass 2}]
           ((juxt :timeline/start :press :recorded) cont)))
    (is (close? 0.07 (:timeline/duration cont)))))

(deftest silent-track-gets-no-take-test
  (let [{:keys [world report]} (section-7-2)
        world (assoc-in world [:recording :session :open] {})
        r (assoc report :stamps {1 8.5 2 8.5 3 8.62 4 9.536})
        cue (get-in (:state (recording/write-pass world r)) [:chains :shows s1])]
    (is (seq (:takes (model/find-track (:tracks cue) t-hit))))
    (is (nil? (:takes (model/find-track (:tracks cue) t-vibe))) "nothing played on VIBE: left alone (Q-R7)")))

(deftest deleted-track-drops-its-role-test
  (let [{:keys [world report]} (section-7-2)
        world (update-in world [:chains :shows s1] model/apply-op {:op :delete-tracks :track-ids [t-hit]})
        {:keys [state notice]} (recording/write-pass world report)
        cue (get-in state [:chains :shows s1])]
    (is (= "Recorded nothing for HIT: its track is gone." notice))
    (is (seq (:takes (model/find-track (:tracks cue) t-vibe))) "VIBE still records")))

(deftest voice-clip-moves-nested-windows-test
  (let [c #uuid "00000000-0000-4000-8000-0000000000cc"
        cue {:items [{:type :group :id #uuid "00000000-0000-4000-8000-0000000000cb" :items [{:type :preset :preset-id :circle :id c
                                                     :timeline/start 1.0 :timeline/duration 2.0}]}]}
        clip (recording/voice-clip {:cue cue :cell [0 0] :role :hit :voice :hit :target :all} 10.0 14.0 3.0 {:session :s :pass 1})
        child (get-in clip [:items 0 :items 0])]
    (is (= 8.0 (:timeline/start child)) "its window moved to the clip's origin, 10 − 3 + 1 (D5)")
    (is (not= c (:id child)) "a deep copy")
    (is (= 3.0 (:timeline/offset clip)))))

(deftest zone-pattern-and-timeline-voices-make-no-clip-test
  (let [base {:cell [0 0] :role :hit :voice :hit :target :all}]
    (is (nil? (recording/voice-clip (assoc base :cue (assoc shape :zone-patterns [{:effect-id :zone-chase :enabled? true}]))
                                    1.0 2.0 0.0 {})))
    (is (nil? (recording/voice-clip (assoc base :cue {:editor-type :timeline :items [] :tracks []}) 1.0 2.0 0.0 {})))
    (is (some? (recording/voice-clip (assoc base :cue (assoc shape :zone-patterns [{:effect-id :zone-chase :enabled? false}]))
                                     1.0 2.0 0.0 {})))
    (testing "the press is kept, and the notice counts the cue"
      (let [{:keys [world report]} (section-7-2)
            world (assoc-in world [:recording :log 1 :cue] (assoc shape :zone-patterns [{:effect-id :zone-chase :enabled? true}]))
            {:keys [state notice]} (recording/write-pass world (assoc report :stamps (select-keys (:stamps report) [1 2 3 4])))
            hit-lane (filter #(and (= t-hit (:track-id %)) (:take-id %)) (:items (get-in state [:chains :shows s1])))]
        (is (= [:press] (map :type hit-lane)))
        (is (re-find #"^1 cue couldn't be copied" notice))))))
