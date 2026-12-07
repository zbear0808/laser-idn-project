;; P2's contact sheets (04-replay-and-automation.md §8 "Frames", P2.4):
;; fixture F (test-resources/recorded-shows/replay-show.edn) with its
;; automation items a1-a3, plus an FX item m1 whose Size follows fader 2
;; (Morph), under P1's live grid: the Master [0 3] on (no fader learned, so
;; at its default, full), the vibe's FX set [0 1] (a Spin) and [5 5] (a
;; Zone hop) in [:vibe-runtime :fx-on], and a hue Rainbow [6 0] by hand.
;; Before P2.2, F's curves do nothing; after, a1 and a3 dim F's frames
;; (0.75 at 2, 0.5 at 4 to 6, 0.2 at 6 to 8, back to 1.0 at 12) and a2 grows
;; m1's Size over [4, 12).
;; Into debug-output/, each file suffixed with the first argument:
;;   clojure -J-Dglass.platform=headless -J-Dprism.order=sw -J-Djava.awt.headless=true \
;;     -J-Djavafx.enablePreview=true -M:mac-arm:dev -i plans/2026-12-02-performance-recording/probes/p2_sheets.clj -- before
(require '[clojure.edn :as edn]
         '[laser-show.routing.legacy-shows-test :as legacy]
         '[laser-show.test-support.contact-sheet :as sheet]
         '[laser-show.timeline.model :as model]
         '[laser-show.timeline.shows :as shows]
         '[laser-show.vibes.faders :as faders]
         '[laser-show.vibes.reactions :as reactions])
(def suffix (or (last *command-line-args*) "now"))
(def s1 #uuid "00000000-0000-4000-8000-0000000000f1")
(def morph {:id :m1 :type :fx :name "Groove · Morph: Size" :fx/cell [3 1] :fx/beat-offset 0.0 :track-id :t-look
            :effects (:items (faders/morph-cell :size nil))
            :timeline/start 0.0 :timeline/duration 16.0 :recorded {:vibe :v-1 :by :set :session :rec-1 :pass 2}})
(def f (model/normalize-timeline-cue (update (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn"))
                                             :items conj morph)))
(defn cell [c active?] (assoc c :active? active?))
(def spin {:name "Spin" :active? true
           :items [{:id :spin :effect-id :rotation :enabled? true :params {:angle {:type :sine :min 0.0 :max 90.0 :period 4.0}}}]})
(def rainbow {:name "Rainbow" :active? true
              :items [{:id :rainbow :effect-id :hue-shift :enabled? true :params {:degrees {:type :sine :min -120.0 :max 120.0 :period 8.0}}}]})
(def grid {[0 3] (cell (faders/master-cell) true)
           [0 1] spin
           [5 5] (cell (reactions/reaction-cell :zone-hop nil) true)
           [6 0] rainbow})
(def f-state (-> (legacy/rig-state)
                 (assoc-in [:timing :bpm] 120.0)
                 (assoc-in [:chains :shows s1] f)
                 (assoc-in [:chains :effect-chains] grid)
                 (assoc-in [:vibe-runtime :fx-on] [[0 1] [5 5]])))
(println (sheet/cue-sheet! (str "debug-output/p2-f-" suffix ".png") (shows/play-key s1)
                           {:state f-state :beats [0 2 3 4.5 5 6.5 7 8 9 10 11 12 13 14 16]}))
(System/exit 0)
