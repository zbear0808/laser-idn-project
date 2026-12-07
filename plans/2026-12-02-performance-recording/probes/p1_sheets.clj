;; P1's contact sheets (04-replay-and-automation.md §8 "Frames", P1.6):
;; legacy_shows/timeline.edn's timeline cue (unchanged by P1) and fixture F
;; (test-resources/recorded-shows/replay-show.edn) under a live grid: the
;; Master [0 3] on, the vibe's FX set [0 1] (a Spin) and [5 5] (a Zone hop)
;; in [:vibe-runtime :fx-on], and a hue Rainbow [6 0] switched on by hand.
;; Before P1.3, F draws its clips only, with the whole live grid; after, its
;; presses punch its look's Scale, its look keeps the FX set off its frames,
;; and b1 darkens it over [5, 6).
;; Into debug-output/, each file suffixed with the first argument:
;;   clojure -J-Dglass.platform=headless -J-Dprism.order=sw -J-Djava.awt.headless=true \
;;     -J-Djavafx.enablePreview=true -M:mac-arm:dev -i plans/2026-12-02-performance-recording/probes/p1_sheets.clj -- before
(require '[clojure.edn :as edn]
         '[laser-show.routing.legacy-shows-test :as legacy]
         '[laser-show.test-support.contact-sheet :as sheet]
         '[laser-show.timeline.model :as model]
         '[laser-show.timeline.shows :as shows]
         '[laser-show.vibes.faders :as faders]
         '[laser-show.vibes.reactions :as reactions])
(def suffix (or (last *command-line-args*) "now"))
(def s1 #uuid "00000000-0000-4000-8000-0000000000f1")
(def f (model/normalize-timeline-cue (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn"))))
(defn cell [c active?] (assoc c :active? active?))
(def spin {:name "Spin" :active? true
           :items [{:id :spin :effect-id :rotation :enabled? true :params {:angle {:type :sine :min 0.0 :max 90.0 :period 4.0}}}]})
(def rainbow {:name "Rainbow" :active? true
              :items [{:id :rainbow :effect-id :hue-shift :enabled? true :params {:degrees {:type :sine :min -120.0 :max 120.0 :period 8.0}}}]})
(def grid {[0 3] (cell (faders/master-cell) true)
           [0 1] spin
           [5 5] (cell (reactions/reaction-cell :zone-hop nil) true)
           [6 0] rainbow})
(def timeline-state (legacy/open-show "timeline"))
(def timeline-cell (first (sort (keys (get-in timeline-state [:chains :cue-chains])))))
(def f-state (-> (legacy/rig-state)
                 (assoc-in [:timing :bpm] 120.0)
                 (assoc-in [:chains :shows s1] f)
                 (assoc-in [:chains :effect-chains] grid)
                 (assoc-in [:vibe-runtime :fx-on] [[0 1] [5 5]])))
(println (sheet/cue-sheet! (str "debug-output/p1-timeline-" suffix ".png") timeline-cell
                           {:state timeline-state :beats [0 0.5 1 1.5 2 2.5 3 3.5 4]}))
(println (sheet/cue-sheet! (str "debug-output/p1-f-" suffix ".png") (shows/play-key s1)
                           {:state f-state :beats [0 0.5 1 1.1 1.5 2 3 3.2 4.5 5.5 6 8 9 11 13 16]}))
(System/exit 0)
