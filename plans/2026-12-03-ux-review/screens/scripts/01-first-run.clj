(def first-run-shots
  (vec
    (concat
      (for [t ["grid" "vibes" "perform" "shows" "effects" "projectors" "zones" "settings"]]
        (do (click! (str "#" t "-tab"))
            (tour-shot! (main-window) (str "first-run/" t))))
      (for [m ["file" "edit" "transport" "view" "help"]]
        (do (click! (str "#" m "-menu"))
            (Thread/sleep 300)
            (let [path (shot! (popup) (str "ux-tour/first-run/menu-" m))]
              (p/key-tap! (main-window) :escape)
              (Thread/sleep 200)
              path))))))
first-run-shots
