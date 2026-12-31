(ns laser-show.subs.timeline-test
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects.calibration]
   [laser-show.animation.effects.color]
   [laser-show.animation.effects.intensity]
   [laser-show.animation.effects.points]
   [laser-show.animation.effects.shape]
   [laser-show.animation.effects.zone]
   [laser-show.output.driver]
   [laser-show.state.domains :as domains]
   [laser-show.subs :as subs]
   [laser-show.subs.timeline :as timeline-subs]
   [laser-show.test-support.grid :as tg]
   [laser-show.test-support.subs :refer [base-state context status-write dialog-u1]]
   [laser-show.timeline.shows :as shows]))

(def ^:private dialog-u2 #uuid "00000000-0000-0000-0000-00000000d1a2")

(deftest pose-picks-are-the-selected-clips-test
  (let [posed (fn [id] {:id id :effect-id :scale :params {}
                     :keyframe-modulator {:enabled? true :driver :time :time-unit :beats :period 4.0
                                          :keyframes (mapv (fn [p] {:position p :params {}}) [0.0 0.5 1.0])}})
        ctx (context (-> base-state
                         (assoc-in [:chains :shows dialog-u1] {:editor-type :timeline :items [{:id :c1 :effects [(posed :e1) {:id :plain :effect-id :scale}]}
                                                                                              {:id :c2 :effects [(posed :e2)]}]})
                         (assoc-in [:ui :timeline-editor dialog-u1 :selection] #{:c1})
                         (assoc-in [:ui :dialogs :timeline-cue-editor :effect-ui :items]
                                   {:selected-keyframes {:e1 1} :marked-keyframes {:e1 #{0.5 1.0}}})))]
    (is (= {:e1 #{1 2}} (fx/sub-ctx ctx timeline-subs/pose-picks dialog-u1)))))

(deftest a-recorded-clip-that-reaches-the-audience-is-marked-test
  (let [recorded {:role :hit :voice :hit :allow-audience? false}
        clip (fn [id more] (merge {:id id :target :crowd :timeline/start 0.0 :timeline/duration 2.0} more))
        group {:type :group :items [{:type :preset :preset-id :circle}]}
        circle {:type :preset :preset-id :circle}
        items [(clip :played (assoc group :recorded recorded))
               (clip :replaced (assoc circle :recorded recorded))
               (clip :allowed (assoc circle :recorded (assoc recorded :allow-audience? true)))
               (clip :elsewhere (assoc circle :recorded recorded :target :auto/left))
               (clip :by-hand circle)]]
    (is (= #{:played :replaced} (timeline-subs/audience-clip-ids base-state items)))))

(deftest timeline-dialog-subs-ignore-playback-and-other-shows-test
  (let [ctx (context (assoc-in base-state [:chains :shows] {dialog-u1 {:editor-type :timeline :name "One" :items []}
                                                            dialog-u2 {:editor-type :timeline :items []}}))
        show (fx/sub-ctx ctx subs/show-cue dialog-u1)
        ui (fx/sub-ctx ctx timeline-subs/timeline-ui dialog-u1)]
    (is (= "One" (:name show)))
    (is (= {:selection #{} :cursor-beat 0.0 :shown-lanes {} :hidden-lanes {} :folded-lanes #{} :open-clips {} :open-effects #{} :folded-groups #{} :folded-cards #{} :write-curves #{} :pose-params {}
             :soloed #{} :track-heights {}
            :audition {}} ui))
    (testing "the show clock's status doesn't invalidate the dialog's subs"
      (let [ctx' (status-write ctx)]
        (is (identical? show (fx/sub-ctx ctx' subs/show-cue dialog-u1)))
        (is (identical? ui (fx/sub-ctx ctx' timeline-subs/timeline-ui dialog-u1)))))
    (testing "another show's edits and view don't either"
      (let [ctx' (-> ctx
                     (fx/swap-context assoc-in [:chains :shows dialog-u2 :name] "Other")
                     (fx/swap-context assoc-in [:ui :timeline-editor dialog-u2 :selection] #{:x}))]
        (is (identical? show (fx/sub-ctx ctx' subs/show-cue dialog-u1)))
        (is (identical? ui (fx/sub-ctx ctx' timeline-subs/timeline-ui dialog-u1)))))
    (testing "a show that isn't there is nil, not an empty cue"
      (is (nil? (fx/sub-ctx ctx subs/show-cue (random-uuid)))))))

(deftest timeline-transport-reads-the-show-key-test
  (let [ctx (context (-> base-state
                         (assoc-in [:chains :shows dialog-u1] {:editor-type :timeline :items []})
                         (tg/with-cue [0 0] {:editor-type :timeline :items []})
                         (assoc-in [:playback :playing?] true)
                         (assoc-in [:playback :active-cues (tg/ck 0 0)] {:run :r0 :timeline? true})))
        transport (fn [playing? intent]
                    (fx/sub-ctx (fx/swap-context ctx update :playback
                                                 #(-> (assoc % :playing? playing?)
                                                      (assoc-in [:active-cues (shows/play-key dialog-u1)] intent)))
                                timeline-subs/timeline-transport dialog-u1))]
    (is (= :stopped (fx/sub-ctx ctx timeline-subs/timeline-transport dialog-u1)) "a grid cell's run isn't the show's")
    (is (= :playing (transport true {:run :r1 :timeline? true})))
    (is (= :paused (transport true {:run :r1 :timeline? true :paused? true})))
    (is (= [:held :held] [(transport false {:run :r1 :timeline? true})
                          (transport false {:run :r1 :timeline? true :paused? true})])
        "the transport stopped")))

(deftest timecode-chip-names-the-source-test
  (let [chip #(fx/sub-ctx (context (assoc-in (domains/build-initial-state) [:backend :timecode] %)) timeline-subs/timecode-chip)]
    (is (= {:state :stopped :text "MTC —" :tooltip "No MIDI timecode coming in (Settings → Timecode)"}
           (chip {:source :mtc :state :stopped})))
    (is (= {:state :running :text "LTC 01:02:03:10" :tooltip "Following LTC (Settings → Timecode)"}
           (chip {:source :ltc :state :running :text "01:02:03:10"})))
    (is (= "Art-Net timecode dropped out: carrying on at the last speed"
           (:tooltip (chip {:source :artnet :state :freewheel :text "00:00:01:00"}))))))

(deftest browser-search-test
  (let [items [{:kind :preset :browser-category :presets :name "Circle" :category-label "geometric"}
               {:kind :preset :browser-category :presets :name "Square" :category-label "geometric"}
               {:kind :preset :browser-category :text :name "Text Banner" :category-label "text"}
               {:kind :effect :browser-category :effects :name "Scale" :category-label "shape"}
               {:kind :grid :browser-category :grid :name "Intro Drop" :category-label "grid"}]]
    (is (= ["Circle" "Square" "Text Banner"] (mapv :name (timeline-subs/browser-search-items items :presets ""))))
    (is (= ["Circle"] (mapv :name (timeline-subs/browser-search-items items :all "circ geo"))))
    (is (= ["Scale"] (mapv :name (timeline-subs/browser-search-items items :effects "sca"))))
    (is (= ["Text Banner"] (mapv :name (timeline-subs/browser-search-items items :text ""))))
    (is (= ["Intro Drop"] (mapv :name (timeline-subs/browser-search-items items :grid "drop"))))
    (is (= [] (timeline-subs/browser-search-items items :effects "circle")))))

(deftest browser-items-omits-what-a-clip-cant-take-test
  (let [ids (set (map :id (fx/sub-ctx (context base-state) timeline-subs/browser-items :effects "")))]
    (is (every? ids [:scale :corner-pin :decimate]))
    (is (not-any? ids [:reroute :grid-warp :rgb-curves]))))
