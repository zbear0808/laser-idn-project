(require '[laser-show.routing.zone-patterns :as zone-patterns])

(defn close-all-dialogs! []
  (doseq [id [:effect-chain-editor :cue-chain-editor :timeline-cue-editor :zone-pattern-editor
              :step-grid-editor :add-projector-manual :zone-group-editor :trigger-editor
              :unsaved-confirm :rig-report :rekordbox-import :confirm :about]]
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id id}))
  (events/flush!)
  (Thread/sleep 400))

(defn dialog-shot! [open-event title-part base w h]
  (try
    (events/dispatch! open-event)
    (events/flush!)
    (let [dlg (wait-for #(window-titled title-part) 5000)]
      (when w (size! dlg w h))
      (Thread/sleep 600)
      (tour-shot! dlg (str "dialogs/" base)))
    (catch Exception ex (str base ": " (.getMessage ex)))))

(defn menu-shot! [target base]
  (try
    (right-click! target)
    (Thread/sleep 400)
    (let [path (shot! (popup) (str "ux-tour/menus/" base))]
      (p/key-tap! (main-window) :escape)
      (Thread/sleep 250)
      path)
    (catch Exception ex (str base ": " (.getMessage ex)))))

(click! "#grid-tab")
(Thread/sleep 300)
(def menu-shots
  [(menu-shot! "#grid-cell-0-2" "grid-cell-filled")
   (menu-shot! "#grid-cell-6-3" "grid-cell-empty")])

;; A1 gets a step-grid zone pattern, so the pattern and step grid windows have something to show
(def grid-id #uuid "00000000-0000-0000-0000-00000000d1a1")
(events/write-state! #(assoc-in % [:chains :cue-chains [0 0] :zone-patterns]
                                [(-> (zone-patterns/preset-instance :steps :cue) (assoc :id grid-id))]))

(def dialog-shots
  [(dialog-shot! {:event/type :cue-chain/open-editor :col 0 :row 2} "Cue Chain Editor" "cue-chain-editor" 1300 860)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :cue-chain/open-editor :col 3 :row 1} "Cue Chain Editor" "cue-chain-editor-effects" 1300 860)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :ui/open-dialog :dialog-id :trigger-editor :data {:col 0 :row 2 :cell-mode :cue}} "Triggers" "trigger-editor" nil nil)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :effect-chain/open-editor :col 0 :row 3} "Effects Chain" "effect-chain-editor-master" 1200 860)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key [0 0]}} "Zone Pattern" "zone-pattern-editor" nil nil)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :step-grid/open :target {:domain :cue-zone-patterns :entity-key [0 0] :effect-instance-id grid-id}} "Step Grid" "step-grid-editor" nil nil)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :ui/open-dialog :dialog-id :add-projector-manual} "Add Projector" "add-projector-manual" nil nil)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :zone-groups/add} "New Zone Group" "zone-group-editor-new" nil nil)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :rekordbox-import/open} "Import from rekordbox" "rekordbox-import" nil nil)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :help/about} "About" "about" nil nil)
   (do (close-all-dialogs!) nil)
   (dialog-shot! {:event/type :file/new-project} "Unsaved" "unsaved-confirm" nil nil)
   (do (close-all-dialogs!) nil)])

;; Effects tab: a zone pattern cell made from the empty cell's menu, and its window
(click! "#effects-tab")
(Thread/sleep 300)
(def effects-menu (menu-shot! "#effects-cell-5-3" "effect-cell-empty"))
(def effects-menu-filled (menu-shot! "#effects-cell-0-3" "effect-cell-filled"))
(def zp-cell (dialog-shot! {:event/type :zone-patterns/new-cell :col 1 :row 3 :style :chase} "Effects Chain" "effect-chain-editor-zone-chase" 1200 860))
(close-all-dialogs!)

[menu-shots (remove nil? dialog-shots) effects-menu effects-menu-filled zp-cell (windows)]
