(ns laser-show.ui-gallery
  "Screenshots of every tab, menu and dialog of the app, taken headless, for
   agents auditing the UI's design. From the repo root:

     clj -M:<platform>:dev:test-ui-headless:ui-gallery [out-dir] [name-part ...]

   It mounts the app as laser-show.probe does (start-test!, with the rig
   file and the add-ons folder in temp folders), starts the show clock so
   the preview draws, and takes each of `scenes` in turn. A scene starts
   from one of two snapshots of app state, the starter show (:starter) or
   that show with two lasers and two shows (:populated), and gets
   to its screen through the app's own events and plorer's helpers. It
   saves <file>.png of the scene's window: the main window, a dialog, or the
   main window with its open menu drawn over it. For each scroll pane in
   that window whose content doesn't fit, it also saves
   <file>--scroll-<n>.png, the whole content.

   out-dir (default debug-output/ui-gallery) is emptied of PNGs first, then
   gets them and index.md, which says what each shows, how it was reached
   and its size, and lists the scenes that failed. Name parts after out-dir
   take only the scenes whose file contains one of them. It exits 0 when
   every scene was taken, else 1; a failed scene doesn't stop the others."
  (:require [cljfx.plorer :as p]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.string :as str]
            [laser-show.common.timing :as timing]
            [laser-show.css.core :as css]
            [laser-show.events.core :as events]
            [laser-show.probe :as probe]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.views.root :as root])
  (:import [java.awt Color Graphics2D]
           [java.awt.image BufferedImage]
           [java.io File]
           [java.time LocalDateTime]
           [java.time.format DateTimeFormatter]
           [javafx.geometry Bounds]
           [javafx.scene.control ScrollPane Tooltip]
           [javafx.stage PopupWindow Stage Window]
           [javax.imageio ImageIO]))

(def ^:private default-out-dir "debug-output/ui-gallery")

(def ^:private settle-ms 400)

(defn- helper-fn
  [sym]
  (fn [& args] (apply (probe/helper sym) args)))

(def ^:private main-window (helper-fn 'main-window))
(def ^:private click! (helper-fn 'click!))
(def ^:private right-click! (helper-fn 'right-click!))
(def ^:private choose! (helper-fn 'choose!))
(def ^:private wait-for (helper-fn 'wait-for))
(def ^:private app-state (helper-fn 'state))

(defn- pause!
  [ms]
  (timing/park-until (+ (System/nanoTime) (* 1000000 (long ms))) (constantly true)))

(defn- dispatch!
  [event]
  (events/dispatch! event)
  (events/flush!))

(defn- popups
  []
  (filterv #(and (instance? PopupWindow %) (not (instance? Tooltip %))) (p/all Window)))

(defn- dialogs
  []
  (let [main (main-window)]
    (filterv #(and (instance? Stage %) (not (identical? main %))) (p/all Window))))

(defn- the-dialog
  []
  (wait-for #(let [ds (dialogs)] (when (= 1 (count ds)) (first ds))) 5000))

(defn- the-popup
  []
  (wait-for #(let [ps (popups)] (when (= 1 (count ps)) (first ps))) 3000))

(defn- close-popups!
  []
  (when (seq (popups))
    (p/key-tap! (main-window) :escape)
    (wait-for #(empty? (popups)) 2000)))

(defn- reset-app!
  [snapshot]
  (close-popups!)
  (events/write-state! (constantly snapshot))
  (wait-for #(empty? (dialogs)) 5000)
  (events/flush!))

(defn- tab!
  [id]
  (dispatch! {:event/type :ui/set-active-tab :tab-id id}))

(defn- play-a1!
  []
  (dispatch! {:event/type :grid/trigger-cell :col 0 :row 0}))

(def ^:private a1-pattern-id #uuid "00000000-0000-0000-0000-00000000a1a1")

(defn- with-a1-pattern
  [state]
  (-> state
      (assoc-in [:chains :cue-chains [0 0] :name] "Intro")
      (assoc-in [:chains :cue-chains [0 0] :zone-patterns]
                [(assoc (zone-patterns/preset-instance :steps :cue) :id a1-pattern-id)])))

(defn- laser
  [n name more]
  (merge {:name name :host (str "10.0.0." n) :port 7255 :service-id 1 :enabled? true
          :zone-groups [] :exclude-from-all? false
          :output-config {:color-bit-depth 8 :xy-bit-depth 16}}
         more))

(def ^:private lasers
  {:laser-a (laser 1 "Laser A" {:safety {:limit [-0.8 -0.6 0.8 0.9]
                                         :blocked [[-0.3 -0.6 0.3 -0.2]]}})
   :laser-b (laser 2 "Laser B" {})})

(defn- populate!
  []
  (events/write-state! assoc :projectors lasers)
  (doseq [col [0 1]]
    (dispatch! {:event/type :shows/new-from-cue :col col :row 0})
    (the-dialog)
    (events/write-state! assoc-in [:ui :dialogs :timeline-cue-editor :open?] false)
    (wait-for #(empty? (dialogs)) 5000))
  (events/write-state! assoc-in [:project :dirty?] false))

(def ^:private rig-report-show
  {:open? false :mode :report :file "friday.zip" :hardware {} :chains {} :pins {}})

(defn- select-laser!
  [id]
  (events/write-state! assoc-in [:projector-ui :active-projector] id))

(defn- first-chain-item!
  [^Window dialog]
  (click! (first (p/all dialog ".chain-item"))))

(def scenes
  "Every screen the gallery takes, in order. :file names the PNG, :title and
   :about describe it in index.md, :from is the app state it starts from
   (:starter or :populated), :tab the main tab it opens first, :setup what
   it does then, and :shot what it saves: :main (the main window), :popup
   (the main window with its one open menu or list drawn over it) or
   :dialog (the one dialog open). :dialog-id is the root/dialog-registry
   entry a dialog scene opens."
  (mapv
   #(merge {:from :starter} %)
   [{:file "tab-grid" :shot :main :tab :grid :setup play-a1!
     :title "Grid tab" :about "The starter show's cue grid, with A1 playing so the preview draws"}
    {:file "tab-grid-idle" :shot :main :tab :grid
     :title "Grid tab, nothing playing" :about "The grid with no cue playing"}
    {:file "tab-vibes" :shot :main :tab :vibes
     :title "Vibes tab" :about "The starter vibes, Shapes being edited"}
    {:file "tab-vibes-new" :shot :main :tab :vibes :setup #(dispatch! {:event/type :vibe/add})
     :title "Vibes tab, a new vibe" :about "New vibe: an empty vibe being edited, with its checklist's warnings"}
    {:file "tab-perform" :shot :main :tab :perform :setup play-a1!
     :title "Perform tab" :about "The starter vibes' five keys and faders, with A1 playing"}
    {:file "tab-shows-empty" :shot :main :tab :shows
     :title "Shows tab, no shows" :about "The Shows library before any show is made"}
    {:file "tab-effects" :shot :main :tab :effects
     :title "Effects tab" :about "The effects grid: the starter show's effect chain in D1"}
    {:file "tab-projectors-empty" :shot :main :tab :projectors
     :title "Projectors tab, no projectors" :about "The rig before a projector is found or added"}
    {:file "tab-zones" :shot :main :tab :zones
     :title "Zone Groups tab" :about "The starter zone groups, no lasers"}
    {:file "tab-settings" :shot :main :tab :settings
     :title "Settings tab" :about "Link, CDJ, MIDI, OSC, keyboard, gamepad and add-on settings"}
    {:file "tab-projectors" :shot :main :tab :projectors :from :populated :setup #(select-laser! :laser-a)
     :title "Projectors tab, a laser selected" :about "Two lasers; Laser A selected, with its safety zone and a blocked area"}
    {:file "tab-projectors-none-selected" :shot :main :tab :projectors :from :populated :setup #(select-laser! nil)
     :title "Projectors tab, none selected" :about "Two lasers, neither selected: the rig strip alone"}
    {:file "tab-shows" :shot :main :tab :shows :from :populated
     :title "Shows tab" :about "Two shows, made from cues A1 and B1"}
    {:file "tab-zones-lasers" :shot :main :tab :zones :from :populated
     :title "Zone Groups tab, with lasers" :about "The zone groups with two lasers in the rig"}
    {:file "menu-file" :shot :popup :setup #(click! "#file-menu")
     :title "File menu" :about "The menu bar's File menu"}
    {:file "menu-edit" :shot :popup :setup #(click! "#edit-menu")
     :title "Edit menu" :about "The menu bar's Edit menu"}
    {:file "menu-transport" :shot :popup :setup #(click! "#transport-menu")
     :title "Transport menu" :about "The menu bar's Transport menu"}
    {:file "menu-view" :shot :popup :setup #(click! "#view-menu")
     :title "View menu" :about "The menu bar's View menu"}
    {:file "menu-help" :shot :popup :setup #(click! "#help-menu")
     :title "Help menu" :about "The menu bar's Help menu"}
    {:file "menu-grid-cue-cell" :shot :popup :tab :grid :setup #(right-click! "#grid-cell-0-0")
     :title "Grid cell menu, a cue" :about "Right-click on cue A1"}
    {:file "menu-grid-empty-cell" :shot :popup :tab :grid :setup #(right-click! "#grid-cell-2-1")
     :title "Grid cell menu, empty" :about "Right-click on the empty cell B3"}
    {:file "menu-grid-column" :shot :popup :tab :grid :setup #(click! "#grid-column-number-0")
     :title "Grid column menu" :about "The menu under column 1's number"}
    {:file "menu-trigger-mode" :shot :popup :setup #(click! "#trigger-mode-selector")
     :title "Trigger mode list" :about "The toolbar's trigger mode list, open"}
    {:file "dialog-effect-chain-editor" :shot :dialog :dialog-id :effect-chain-editor
     :setup #(dispatch! {:event/type :effect-chain/open-editor :col 0 :row 3})
     :title "Effects Chain editor" :about "The starter effect chain in D1, Master"}
    {:file "dialog-effect-chain-editor-item" :shot :dialog
     :setup #(do (dispatch! {:event/type :effect-chain/open-editor :col 0 :row 3})
                 (first-chain-item! (the-dialog)))
     :title "Effects Chain editor, an effect selected" :about "D1's chain with its first effect selected, so its parameters show"}
    {:file "dialog-cue-chain-editor" :shot :dialog :dialog-id :cue-chain-editor
     :setup #(dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
     :title "Cue Chain editor" :about "Cue A1 \"Intro\""}
    {:file "dialog-cue-chain-editor-item" :shot :dialog
     :setup #(do (dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
                 (first-chain-item! (the-dialog)))
     :title "Cue Chain editor, a preset selected" :about "Cue A1 with its first preset selected, so its parameters show"}
    {:file "dialog-cue-chain-editor-new" :shot :dialog :tab :grid
     :setup #(do (right-click! "#grid-cell-2-1") (choose! "Create Cue"))
     :title "Cue Chain editor, a new cue" :about "Create Cue on the empty cell B3: an empty chain"}
    {:file "dialog-timeline-cue-editor" :shot :dialog :dialog-id :timeline-cue-editor
     :setup #(dispatch! {:event/type :shows/new-from-cue :col 1 :row 0})
     :title "Timeline editor" :about "A new show made from cue B1"}
    {:file "dialog-quantize-settings" :shot :dialog :dialog-id :quantize-settings
     :setup #(dispatch! {:event/type :timeline/open-quantize-settings})
     :title "Quantize Settings" :about "The timeline's quantize settings"}
    {:file "dialog-zone-pattern-editor" :shot :dialog :dialog-id :zone-pattern-editor
     :setup #(dispatch! {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key [0 0]}})
     :title "Zone Pattern editor" :about "A1's zone pattern"}
    {:file "dialog-step-grid-editor" :shot :dialog :dialog-id :step-grid-editor
     :setup #(dispatch! {:event/type :step-grid/open
                         :target {:domain :cue-zone-patterns :entity-key [0 0] :effect-instance-id a1-pattern-id}})
     :title "Step Grid editor" :about "A1's zone pattern as a step grid"}
    {:file "dialog-add-projector-manual" :shot :dialog :dialog-id :add-projector-manual
     :setup #(dispatch! {:event/type :ui/open-dialog :dialog-id :add-projector-manual})
     :title "Add Projector" :about "Adding a projector by its address"}
    {:file "dialog-zone-group-editor" :shot :dialog :dialog-id :zone-group-editor
     :setup #(dispatch! {:event/type :zone-groups/add})
     :title "New Zone Group" :about "Making a zone group"}
    {:file "dialog-trigger-editor" :shot :dialog :dialog-id :trigger-editor
     :setup #(dispatch! {:event/type :ui/open-dialog :dialog-id :trigger-editor :data {:col 0 :row 0 :cell-mode :cue}})
     :title "Controls (trigger editor)" :about "The MIDI, OSC and key controls of cue A1"}
    {:file "dialog-unsaved-confirm" :shot :dialog :dialog-id :unsaved-confirm
     :setup #(do (dispatch! {:event/type :cue-chain/set-name :col 2 :row 0 :name "Dirty"})
                 (dispatch! {:event/type :file/new-project}))
     :title "Unsaved changes" :about "File > New with unsaved changes"}
    {:file "dialog-rig-report" :shot :dialog :dialog-id :rig-report
     :setup #(do (events/write-state! assoc-in [:ui :dialogs :rig-report] rig-report-show)
                 (dispatch! {:event/type :rig/open-report}))
     :title "Rig report" :about "A show file opened on this rig: what it needs"}
    {:file "dialog-confirm" :shot :dialog :dialog-id :confirm
     :setup #(events/write-state! assoc-in [:ui :dialogs :confirm]
                                  {:open? true :title "Remove Intro?" :message "It goes from the grid."
                                   :confirm-event {:event/type :cue-chain/set-name :col 0 :row 0 :name "Gone"}})
     :title "Confirm" :about "The shared confirmation, asking to remove a cue"}
    {:file "dialog-rekordbox-import" :shot :dialog :dialog-id :rekordbox-import
     :setup #(dispatch! {:event/type :rekordbox-import/open})
     :title "Import from rekordbox" :about "The rekordbox import, with no stick or export found"}
    {:file "dialog-ilda-export" :shot :dialog :dialog-id :ilda-export :from :populated
     :setup #(dispatch! {:event/type :ilda/export :key [0 0]})
     :title "Export ILDA File" :about "Exporting cue A1 as an .ild file, with two lasers in the rig"}
    {:file "dialog-about" :shot :dialog :dialog-id :about
     :setup #(dispatch! {:event/type :help/about})
     :title "About" :about "Help > About"}]))

(def ^:private areas
  {:main "Main window" :popup "Menus and lists" :dialog "Dialogs"})

(defn uncovered
  "What no scene shows: {:tabs ids :dialogs ids}, the root/main-tabs and
   root/dialog-registry entries without a scene."
  []
  (let [tabs (set (keep #(when (= :main (:shot %)) (:tab %)) scenes))
        dialog-ids (set (keep :dialog-id scenes))]
    {:tabs (remove tabs (map :id root/main-tabs))
     :dialogs (remove dialog-ids (map first root/dialog-registry))}))

(defn- read-png
  ^BufferedImage [path]
  (let [f (io/file path)]
    (try (ImageIO/read f) (finally (.delete f)))))

(defn- write-png!
  [^BufferedImage image ^File dest]
  (io/make-parents dest)
  (ImageIO/write image "png" dest)
  [(.getWidth image) (.getHeight image)])

(defn- background
  ^Color []
  (Color/decode (css/bg-primary)))

(defn- on-background
  ^BufferedImage [^BufferedImage image]
  (let [out (BufferedImage. (.getWidth image) (.getHeight image) BufferedImage/TYPE_INT_RGB)
        g ^Graphics2D (.createGraphics out)]
    (.setColor g (background))
    (.fillRect g 0 0 (.getWidth image) (.getHeight image))
    (.drawImage g image 0 0 nil)
    (.dispose g)
    out))

(defn- window-image
  ^BufferedImage [window]
  (read-png (p/screenshot! window)))

(defn- screen-origin
  [^Window window]
  (let [{wx :x wy :y scene :scene} (p/props window :only [:x :y :scene])
        {sx :x sy :y} (p/props scene :only [:x :y])]
    [(+ wx sx) (+ wy sy)]))

(defn- popup-over-window
  ^BufferedImage [^Window owner ^Window popup]
  (let [base (window-image owner)
        root (:root (p/props (:scene (p/props popup :only [:scene])) :only [:root]))
        pop (read-png (p/screenshot! root))
        ^Bounds in-scene (:bounds-in-parent (p/props root :only [:bounds-in-parent]))
        [ox oy] (screen-origin owner)
        [px py] (screen-origin popup)
        x (int (- (+ px (.getMinX in-scene)) ox))
        y (int (- (+ py (.getMinY in-scene)) oy))
        w (max (.getWidth base) (+ x (.getWidth pop)))
        h (max (.getHeight base) (+ y (.getHeight pop)))
        out (BufferedImage. w h BufferedImage/TYPE_INT_RGB)
        g ^Graphics2D (.createGraphics out)]
    (.setColor g (background))
    (.fillRect g 0 0 w h)
    (.drawImage g base 0 0 nil)
    (.drawImage g pop x y nil)
    (.dispose g)
    out))

(defn- overflowing-contents
  [window]
  (let [panes (filter #(:visible (p/props % :only [:visible])) (p/all window ScrollPane))]
    (keep (fn [pane]
            (let [{:keys [content viewport-bounds]} (p/props pane :only [:content :viewport-bounds])]
              (when content
                (let [^Bounds view viewport-bounds
                      ^Bounds bounds (:layout-bounds (p/props content :only [:layout-bounds]))]
                  (when (or (> (.getHeight bounds) (+ 40 (.getHeight view)))
                            (> (.getWidth bounds) (+ 40 (.getWidth view))))
                    content)))))
          panes)))

(defn- shoot!
  [{:keys [file shot]} ^File out-dir]
  (let [main (main-window)
        [window image] (case shot
                         :main [main (window-image main)]
                         :dialog (let [d (the-dialog)] [d (window-image d)])
                         :popup [main (popup-over-window main (the-popup))])
        size (write-png! image (io/file out-dir (str file ".png")))
        scrolls (vec (map-indexed
                      (fn [i content]
                        (let [name (str file "--scroll-" (inc i))]
                          {:file name
                           :size (write-png! (on-background (read-png (p/screenshot! content)))
                                             (io/file out-dir (str name ".png")))}))
                      (when-not (= :popup shot) (overflowing-contents window))))]
    {:window-title (:title (p/props window :only [:title]))
     :size size
     :scrolls scrolls}))

(defn- take-scene!
  [snapshots out-dir {:keys [file from tab setup] :as scene}]
  (try
    (reset-app! (snapshots from))
    (when tab (tab! tab))
    (when setup (setup))
    (events/flush!)
    (pause! settle-ms)
    (let [result (shoot! scene out-dir)]
      (println "Took" file)
      (merge scene result))
    (catch Throwable t
      (println "Failed" file ":" (.getMessage t))
      (assoc scene :error (str (.getSimpleName (class t)) ": " (.getMessage t))))))

(defn- git-head
  []
  (str/trim (:out (shell/sh "git" "rev-parse" "--short" "HEAD"))))

(defn- size-text
  [[w h]]
  (str w "×" h))

(defn- index-md
  [results]
  (let [taken (remove :error results)
        failed (filter :error results)]
    (str/join
     "\n"
     (concat
      ["# UI gallery"
       ""
       (str "Taken " (.format (LocalDateTime/now) (DateTimeFormatter/ofPattern "yyyy-MM-dd HH:mm"))
            " at commit " (git-head) " by `clj -M:<platform>:dev:test-ui-headless:ui-gallery`"
            " (dev/laser_show/ui_gallery.clj).")
       ""
       (str "The app runs in test mode, headless: no devices, network scan or inputs; the show clock runs."
            " The main window is the app's default size. A `--scroll-<n>` file is the whole content of a scroll"
            " pane in that screen that doesn't fit its viewport. Menus are drawn over the window they open from.")
       ""]
      (mapcat (fn [rows]
                (concat [(str "## " (areas (:shot (first rows)))) ""
                         "| File | Screen | What it shows | Window | Size |"
                         "|---|---|---|---|---|"]
                        (for [{:keys [file title about window-title size scrolls]} rows]
                          (str "| `" file ".png`"
                               (apply str (map #(str "<br>`" (:file %) ".png` " (size-text (:size %))) scrolls))
                               " | " title " | " about " | " window-title " | " (size-text size) " |"))
                        [""]))
              (partition-by (comp areas :shot) taken))
      (when (seq failed)
        (concat ["## Failed" ""]
                (for [{:keys [file error]} failed] (str "- `" file "`: " error))
                [""]))))))

(defn- clear-pngs!
  [^File dir]
  (doseq [^File f (.listFiles dir)
          :when (str/ends-with? (.getName f) ".png")]
    (.delete f)))

(defn- chosen-scenes
  [parts]
  (if (seq parts)
    (filterv (fn [{:keys [file]}] (some #(str/includes? file %) parts)) scenes)
    scenes))

(defn take-gallery!
  "Take the scenes whose file contains one of parts (all of them when parts
   is empty) into out-dir, on the app the probe mounted, and write index.md.
   Returns the scenes, each with its :size and :scrolls, or its :error."
  [out-dir parts]
  (let [dir (io/file out-dir)]
    (.mkdirs dir)
    (clear-pngs! dir)
    (show-clock/start!)
    (events/write-state! with-a1-pattern)
    (let [starter (app-state)
          populated (do (populate!) (app-state))
          snapshots {:starter starter :populated populated}
          results (mapv #(take-scene! snapshots dir %) (chosen-scenes parts))
          failed (filter :error results)]
      (reset-app! starter)
      (spit (io/file dir "index.md") (index-md results))
      (println "Gallery:" (count (remove :error results)) "screens in" (.getAbsolutePath dir) "(index.md)"
               (if (seq failed) (str "; failed: " (str/join ", " (map :file failed))) ""))
      results)))

(defn -main
  "Take the gallery into the folder named first (default
   debug-output/ui-gallery), of the scenes the other arguments name, then
   exit 0 when every scene was taken, else 1."
  [& [out-dir & parts]]
  (let [results (atom nil)
        code (probe/run "the UI gallery" #(reset! results (take-gallery! (or out-dir default-out-dir) parts)))
        code (if (and (zero? code) (some :error @results)) 1 code)]
    (flush)
    (shutdown-agents)
    (System/exit code)))
