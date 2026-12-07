(require '[laser-show.input.djlink-sim :as sim]
         '[clojure.java.io :as io])

(defn main-shot! [base] (tour-shot! (main-window) (str "extra/" base)))
(defn try-shot [label f] (try (f) (catch Exception ex (str label ": " (.getMessage ex)))))

;; a) The preview pane's target picker
(click! "#grid-tab")
(def preview-picker
  (try-shot "preview-picker"
    #(do (events/dispatch! {:event/type :preview/open-zone-selector :cell-index 1})
         (events/flush!)
         (Thread/sleep 500)
         (let [pops (filterv (fn [w] (instance? javafx.stage.PopupWindow w)) (p/all javafx.stage.Window))]
           (if (seq pops)
             (shot! (first pops) "ux-tour/extra/preview-pane-target-picker")
             (main-shot! "preview-pane-target-picker-inline"))))))
(events/dispatch! {:event/type :preview/close-zone-selector})
(events/flush!)

;; b) Learn in progress on a grid cell (B3), then cancelled
(def learn-shot
  (try-shot "learn"
    #(do (events/dispatch! {:event/type :input/start-learn :target-action {:type :trigger-cue :target [2 1]}
                            :document-id (state [:project :document-id])})
         (events/flush!)
         (Thread/sleep 600)
         (let [s (main-shot! "grid-learn-in-progress")]
           (right-click! "#grid-cell-2-1")
           (Thread/sleep 400)
           (let [m (shot! (popup) "ux-tour/extra/grid-cell-menu-while-learning")]
             (p/key-tap! (main-window) :escape)
             (Thread/sleep 200)
             [s m])))))
(events/dispatch! (merge {:event/type :input/cancel-learn} (state [:input :learn])))
(events/flush!)

;; c) OSC default mappings loaded (shown later in the tall Settings shot)
(events/dispatch! {:event/type :input/osc-load-default-mappings})
(events/flush!)

;; d) A fourth laser whose host can't be resolved, while streaming
(events/dispatch! {:event/type :projectors/add-manual :name "Balcony" :host "balcony-laser.invalid" :port 7255})
(events/flush!)
(Thread/sleep 2500)
(def bad-laser-status (state [:backend :streaming :status]))
(click! "#projectors-tab")
(Thread/sleep 400)
(def bad-laser-shots
  (try-shot "bad-laser"
    #(let [bad (first (filter (fn [[_ v]] (= "Balcony" (:name v))) (state [:projectors])))]
       (events/dispatch! {:event/type :projectors/select-projector :projector-id (key bad)})
       (events/flush!)
       (Thread/sleep 800)
       [(main-shot! "projectors-laser-error")
        (do (click! "#grid-tab") (Thread/sleep 500) (main-shot! "grid-with-one-laser-erroring"))])))

;; e) Opening a broken project file
(def broken (doto (io/file (System/getProperty "java.io.tmpdir") "ux-tour-broken.zip") (spit "this is not a zip")))
(def broken-shot
  (try-shot "broken"
    #(do (events/dispatch! {:event/type :file/open-result :file-path (str broken)})
         (events/flush!)
         (Thread/sleep 900)
         [(main-shot! "open-broken-project") (state [:ui :notice]) (windows)])))

;; f) The rekordbox import with the XML fixture read and the Friday playlist picked
(def rb-shot
  (try-shot "rekordbox"
    #(do (events/dispatch! {:event/type :rekordbox-import/open})
         (events/flush!)
         (events/dispatch! {:event/type :rekordbox-import/source-chosen :kind :xml
                            :file-path (str (io/file "test-resources/rekordbox/collection.xml"))})
         (events/flush!)
         (wait-for (fn [] (let [d (state [:ui :dialogs :rekordbox-import])] (and (:library d) (not (:reading? d))))) 10000)
         (let [lib (state [:ui :dialogs :rekordbox-import :library])
               walk (fn walk [ps] (some (fn [p] (if (= "Friday" (:name p)) (:id p) (walk (:children p)))) ps))
               pid (walk (:playlists lib))]
           (events/dispatch! {:event/type :rekordbox-import/select-playlist :playlist-id pid})
           (events/flush!)
           (wait-for (fn [] (seq (state [:ui :dialogs :rekordbox-import :rows]))) 10000)
           (Thread/sleep 600)
           (let [dlg (window-titled "Import from rekordbox")]
             (tour-shot! dlg "extra/rekordbox-import-friday-playlist"))))))
(events/dispatch! {:event/type :rekordbox-import/close})
(events/flush!)

;; g) Two simulated CDJs, one playing (shown in the tall Settings shot)
(def cdj
  (try-shot "cdj"
    #(do (sim/add-deck! 1 {:track {:title "Strobe" :artist "deadmau5" :duration-ms 637000} :bpm 128.0})
         (sim/add-deck! 2 {:model "CDJ-2000NXS2" :caps {:precise? false :metadata? true :beats? true}
                           :track {:title "Innerbloom" :artist "RÜFÜS DU SOL" :duration-ms 578000} :bpm 122.0})
         (sim/play! 1) (sim/set-master! 1)
         (Thread/sleep 800)
         :ok)))

;; h) Tall captures last: the window can grow but not shrink in headless mode
(click! "#settings-tab")
(size! (main-window) 1280 2600)
(Thread/sleep 900)
(def settings-tall (main-shot! "settings-full-with-osc-defaults-and-cdjs"))
(click! "#projectors-tab")
(Thread/sleep 300)
(events/dispatch! {:event/type :projectors/select-projector :projector-id (pids 0)})
(events/flush!)
(Thread/sleep 900)
(def projector-tall (main-shot! "projectors-selected-full-inspector"))
(click! "#vibes-tab")
(Thread/sleep 600)
(def vibes-tall (main-shot! "vibes-full"))

[preview-picker learn-shot bad-laser-status bad-laser-shots broken-shot rb-shot cdj settings-tall projector-tall vibes-tall]
