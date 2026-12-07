(def vibe-names (mapv :name (vals (get-in (state) [:config :vibes :library]))))
(def tab-shots
  (vec
    (for [t ["grid" "vibes" "perform" "shows" "effects" "projectors" "zones"]]
      (do (click! (str "#" t "-tab"))
          (Thread/sleep 500)
          (tour-shot! (main-window) (str "populated/" t))))))

;; The Projectors tab with the first laser selected: its inspector
(click! "#projectors-tab")
(events/dispatch! {:event/type :projectors/select-projector :projector-id (pids 0)})
(events/flush!)
(Thread/sleep 700)
(def proj-sel (tour-shot! (main-window) "populated/projectors-selected"))

;; The Zone Groups tab with Left selected
(click! "#zones-tab")
(Thread/sleep 300)
(def zones-left (try (click! "#zone-group-item-auto-left") (Thread/sleep 500)
                     (tour-shot! (main-window) "populated/zones-left")
                     (catch Exception ex (.getMessage ex))))

;; Perform with HIT held
(click! "#perform-tab")
(events/dispatch! {:event/type :vibe/press :role :hit :src :pad})
(events/flush!)
(Thread/sleep 600)
(def perform-held (tour-shot! (main-window) "populated/perform-hit-held"))
(events/dispatch! {:event/type :vibe/release :role :hit :src :pad})
(events/flush!)

;; Settings, the whole page: a tall window
(click! "#settings-tab")
(size! (main-window) 1440 2600)
(Thread/sleep 800)
(def settings-tall (tour-shot! (main-window) "populated/settings-full"))
(size! (main-window) 1440 900)
(Thread/sleep 400)

[vibe-names tab-shots proj-sel zones-left perform-held settings-tall]
