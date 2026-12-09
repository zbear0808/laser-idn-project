;; Review probe for plans/2026-12-02-performance-recording/01-quantize.md@e842569c (2026-12-03).
;; Run: clj -M:mac-arm -i plans/2026-12-02-performance-recording/probes/review-pr-q_shortcut.clj
;; How JavaFX writes Shift+Shortcut+U in a menu on this platform, which shortcuts/shortcut-text
;; promises to match ("as the menus show their [:shortcut :c] accelerators").
(import '[javafx.scene.input KeyCode KeyCodeCombination KeyCombination KeyCombination$Modifier])

(println "os.name" (System/getProperty "os.name"))
(doseq [[label mods] [["shortcut+u" [KeyCombination/SHORTCUT_DOWN]]
                      ["shift+shortcut+u" [KeyCombination/SHORTCUT_DOWN KeyCombination/SHIFT_DOWN]]
                      ["shortcut+shift+z (Redo)" [KeyCombination/SHIFT_DOWN KeyCombination/SHORTCUT_DOWN]]]]
  (println label "->" (pr-str (.getDisplayText (KeyCodeCombination. (if (re-find #"z" label) KeyCode/Z KeyCode/U)
                                                                    (into-array KeyCombination$Modifier mods))))))
(System/exit 0)
