;; R1's contact sheets (02-record.md §8 R1.3, As built (R1)): a show of two
;; tracks, a star on Intro and a square on HIT, rendered with no session
;; (before), while a replace pass records HIT (after: HIT's main lane is
;; quiet, Intro plays), and while an overdub pass records it (HIT plays).
;; Into debug-output/. From the repo root:
;;   clojure -J-Dglass.platform=headless -J-Dprism.order=sw -J-Djava.awt.headless=true \
;;     -J-Djavafx.enablePreview=true -M:mac-arm:dev -i plans/2026-12-02-performance-recording/probes/r1_sheets.clj
(require '[laser-show.timeline.takes-pin-test :as pin]
         '[laser-show.test-support.contact-sheet :as sheet]
         '[laser-show.timeline.model :as model]
         '[laser-show.timeline.shows :as shows])
(def base (pin/opened))
(def s1 #uuid "00000000-0000-4000-8000-0000000000b1")
(def rot [{:id :fx :effect-id :rotation :enabled? true :params {:angle {:type :sine :min 0.0 :max 180.0 :period 3.0}}}])
(def show (model/normalize-timeline-cue
           {:editor-type :timeline :target :all
            :tracks [{:id :intro :type :track :name "Intro"} {:id :hit :type :track :name "HIT" :target :zone/b :record {:input #{:hit}}}]
            :items [{:id :a :type :preset :preset-id :star :enabled? true :params {:num-points 5} :track-id :intro
                     :timeline/start 0.0 :timeline/duration 8.0 :effects rot}
                    {:id :b :type :preset :preset-id :square :enabled? true :params {:num-points 8} :track-id :hit
                     :timeline/start 0.0 :timeline/duration 8.0 :effects rot}]}))
(defn session [mode] {:id :rec-1 :show-id s1 :key (shows/play-key s1) :mode mode :routes {:hit #{:hit}}
                      :start {:mode :playing} :open {} :open-press {} :next-pass 1 :seq0 1})
(def beats [0 0.5 1 1.5 2 2.5 3 3.5])
(def state (assoc-in base [:chains :shows s1] show))
(defn sheet! [file st] (println (sheet/cue-sheet! (str "debug-output/" file) (shows/play-key s1) {:state st :beats beats})))
(sheet! "r1-pass-before.png" state)
(sheet! "r1-pass-replace.png" (assoc-in state [:recording :session] (session :replace)))
(sheet! "r1-pass-overdub.png" (assoc-in state [:recording :session] (session :overdub)))
(System/exit 0)
