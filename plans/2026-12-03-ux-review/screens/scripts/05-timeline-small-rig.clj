(require '[laser-show.state.persistent :as persistent]
         '[laser-show.state.domains :as domains]
         '[clojure.java.io :as io])

(def tl-shot (dialog-shot! {:event/type :shows/new-from-cue :col 0 :row 2} "Timeline Editor" "timeline-editor" 1440 860))
(close-all-dialogs!)
(events/dispatch! {:event/type :shows/new-from-cue :col 3 :row 1})
(events/flush!)
(Thread/sleep 800)
(close-all-dialogs!)
(click! "#shows-tab")
(Thread/sleep 600)
(def shows-shot (tour-shot! (main-window) "populated/shows-with-two"))

;; The preview's per-pane target picker
(click! "#grid-tab")
(Thread/sleep 300)
(def preview-popup
  (try (click! "#preview-zone-label-1")
       (Thread/sleep 500)
       (let [path (shot! (popup) "ux-tour/menus/preview-pane-target")]
         (p/key-tap! (main-window) :escape) (Thread/sleep 200) path)
       (catch Exception ex (.getMessage ex))))
(events/dispatch! {:event/type :preview/close-zone-selector})
(events/flush!)

;; A laptop-sized window, where labels get cut
(size! (main-window) 1280 720)
(def small-shots
  (vec (for [t ["grid" "vibes" "perform" "shows" "effects" "projectors" "zones"]]
         (do (click! (str "#" t "-tab"))
             (Thread/sleep 500)
             (tour-shot! (main-window) (str "small-1280x720/" t))))))
(size! (main-window) 1440 900)

;; A project made on another rig: Open shows the rig report
(def other-dir (doto (io/file (System/getProperty "java.io.tmpdir") (str "ux-tour-" (System/currentTimeMillis))) .mkdirs))
(defn laser [n host]
  {:name n :host host :port 7255 :service-id 1 :enabled? true :zone-groups [] :exclude-from-all? false
   :stable-id [:host host 1] :output-config {:color-bit-depth 8 :xy-bit-depth 16}})
(def friday
  (let [path (str (io/file other-dir "friday.zip"))
        show (-> (domains/build-initial-state)
                 (assoc :projectors {:projector-10-0-0-5-1 (assoc (laser "Laser L" "10.0.0.5") :safety {:limit [-0.9 -0.9 0.9 0.9] :blocked []})
                                     :projector-10-0-0-7-1 (laser "Laser R" "10.0.0.7")})
                 (assoc-in [:chains :cue-chains] {[0 0] {:items [] :destination-zone {:zone-group-id :auto.laser/projector-10-0-0-5-1}}}))]
    (persistent/write-project! path (persistent/project-files show))
    path))
(def rig-report-shot
  (try
    (events/dispatch! {:event/type :file/open-result :file-path friday})
    (events/flush!)
    (Thread/sleep 1200)
    (let [w (first (remove #(= % (main-window)) (filter #(instance? javafx.stage.Stage %) (p/all javafx.stage.Window))))]
      (if w (tour-shot! w "dialogs/rig-report-on-open") (str "no rig report window: " (pr-str (windows)))))
    (catch Exception ex (.getMessage ex))))
(def after-open (tour-shot! (main-window) "populated/after-opening-other-rig-project"))

[tl-shot shows-shot preview-popup small-shots rig-report-shot after-open (windows)]
