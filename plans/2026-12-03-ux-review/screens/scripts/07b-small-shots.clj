(def small-shots
  (vec (for [t ["grid" "vibes" "perform" "shows" "effects" "projectors" "zones"]]
         (do (click! (str "#" t "-tab"))
             (Thread/sleep 500)
             (tour-shot! (main-window) (str "small-1280x800/" t))))))
(click! "#projectors-tab")
(events/dispatch! {:event/type :projectors/select-projector :projector-id (pids 0)})
(events/flush!)
(Thread/sleep 700)
(def small-proj (tour-shot! (main-window) "small-1280x800/projectors-selected"))
[small-shots small-proj (let [s (.getScene (main-window))] [(.getWidth s) (.getHeight s)])]
