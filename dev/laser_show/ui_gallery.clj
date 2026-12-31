(ns laser-show.ui-gallery
  "Headless screenshots of every tab, menu and dialog, for UI audits: each of `scenes`,
   reached through the app's events, as <file>.png (and <file>--scroll-<n>.png for content
   that doesn't fit), with an index.md that lists what is cut off.
   clj -M:<platform>:dev:test-ui-headless:ui-gallery [out-dir [1024x700 …]]: with sizes,
   each in a folder of its own; debug-output/ui-gallery by default."
  (:require [cljfx.plorer :as p]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.common.timing :as timing]
            [laser-show.css.core :as css]
            [laser-show.events.core :as events]
            [laser-show.probe :as probe]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.reroute :as reroute]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.grid :as grid]
            [laser-show.views.root :as root])
  (:import [java.awt Color Graphics2D]
           [java.awt.image BufferedImage]
           [java.io File]
           [javafx.geometry Bounds]
           [javafx.scene Node Parent]
           [javafx.scene.control Control Labeled ScrollPane TextField Tooltip]
           [javafx.scene.text Text]
           [javafx.stage PopupWindow Stage Window]
           [javax.imageio ImageIO]))

(def ^:private settle-ms 400)

(def ^:private overflow-px 40)

(defn- helper-fn
  [sym]
  (fn [& args] (apply (probe/helper sym) args)))

(def ^:private main-window (helper-fn 'main-window))
(def ^:private click! (helper-fn 'click!))
(def ^:private right-click! (helper-fn 'right-click!))
(def ^:private choose! (helper-fn 'choose!))
(def ^:private wait-for (helper-fn 'wait-for))
(def ^:private app-state (helper-fn 'state))

(def ^:private on-fx (helper-fn 'on-fx))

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

(defn- the-one
  [windows]
  (wait-for #(let [ws (windows)] (when (= 1 (count ws)) (first ws))) 5000))

(defn- the-dialog [] (the-one dialogs))

(defn- the-popup [] (the-one popups))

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

(def ^:private a1-reroute-id #uuid "00000000-0000-0000-0000-00000000a1a1")

(defn- with-a1-reroute-steps-and-an-empty-b3
  [state]
  (-> state
      (grid/delete :cues [2 1])
      (update-in (grid/path (grid/key-at state :cues [0 0]))
                 #(-> %
                      (assoc :name "Intro"
                             :reroutes [(-> (reroute/instance)
                                            (assoc :id a1-reroute-id)
                                            (assoc-in [:params :table] {:auto/left :auto/right}))]
                             :target-steps (step-grid/from-target nil))
                      (dissoc :target)))))

(defn- a1
  []
  (grid/cue-key (app-state [:grid :cues [0 0]])))

(defn- laser-id
  [name]
  (some (fn [[id p]] (when (= name (:name p)) id)) (app-state [:projectors])))

(defn- populate!
  []
  (doseq [[name host] [["Laser A" "10.0.0.1"] ["Laser B" "10.0.0.2"]]]
    (dispatch! {:event/type :projectors/add-manual :name name :host host :port 7255})
    (wait-for #(laser-id name)))
  (events/write-state! update :projectors update-vals #(assoc % :enabled? true))
  (events/write-state! assoc-in [:projectors (laser-id "Laser A") :safety]
                       {:limit [-0.8 -0.6 0.8 0.9] :blocked [[-0.3 -0.6 0.3 -0.2]]})
  (doseq [col [0 1]]
    (dispatch! {:event/type :shows/new-from-cue :col col :row 0})
    (the-dialog)
    (events/write-state! assoc-in [:ui :dialogs :timeline-cue-editor :open?] false)
    (wait-for #(empty? (dialogs)) 5000))
  (events/write-state! assoc-in [:project :dirty?] false))

(def ^:private rig-report-show
  {:open? false :mode :report :file "friday.zip" :hardware {} :chains {} :pins {}})

(defn- select-laser!
  [name]
  (events/write-state! assoc-in [:projector-ui :active-projector] (some-> name laser-id)))

(defn- streams!
  [b]
  (events/write-state! #(-> %
                            (assoc-in [:playback :playing?] true)
                            (assoc-in [:ui :show-lock?] true)
                            (assoc-in [:ui :input-learn :active]
                                      {:learn-id 1 :owner :binding :capture :press
                                       :document-id (get-in % [:project :document-id])
                                       :target-action {:type :vibe :role :accent}})
                            (assoc-in [:backend :streaming :running?] true)
                            (assoc-in [:backend :streaming :status]
                                      {:engines 2 :wanted 2 :pending? false
                                       :projectors {(laser-id "Laser A") {:state :streaming :fps 60.0} (laser-id "Laser B") b}}))))

(def scenes
  "The screens, in order: :file, :about (index.md), :from (:starter or
   :populated), :tab, :setup, :shot (:main, :popup or :dialog), and the
   :dialog-id of the root/dialog-registry entry a dialog scene opens."
  (mapv
   #(merge {:from :starter} %)
   [{:file "tab-grid" :shot :main :tab :grid :setup play-a1! :about "The cue grid, A1 playing so the preview draws"}
    {:file "tab-vibes" :shot :main :tab :vibes :about "The starter vibes, Shapes being edited"}
    {:file "tab-vibes-new" :shot :main :tab :vibes :setup #(dispatch! {:event/type :vibe/add})
     :about "A new, empty vibe being edited, with its checklist's warnings"}
    {:file "tab-perform" :shot :main :tab :perform :setup play-a1! :about "The vibes' five keys and faders, A1 playing"}
    {:file "tab-shows-empty" :shot :main :tab :shows :about "The Shows library with no shows"}
    {:file "tab-effects" :shot :main :tab :effects :about "The effects grid, the starter chain in D1"}
    {:file "tab-projectors-empty" :shot :main :tab :projectors :about "The rig with no projectors"}
    {:file "tab-projectors-empty-scanned" :shot :main :tab :projectors
     :setup #(events/write-state! assoc-in [:rig-ui :last-scan]
                                  {:at-ms 0 :timeout-ms 3000 :found 0 :new 0 :os :macos
                                   :networks [{:name "en0" :up? true :loopback? false :broadcasts ["192.168.1.255"]}]})
     :about "The rig with no projectors after a scan that found none"}
    {:file "tab-zones" :shot :main :tab :zones :about "The starter zone groups, no lasers"}
    {:file "tab-settings" :shot :main :tab :settings :about "Link, CDJ, MIDI, OSC, keyboard, gamepad and add-ons"}
    {:file "tab-projectors" :shot :main :tab :projectors :from :populated :setup #(select-laser! "Laser A")
     :about "Two lasers, Laser A selected, with its safety zone and a blocked area"}
    {:file "tab-projectors-none-selected" :shot :main :tab :projectors :from :populated :setup #(select-laser! nil)
     :about "Two lasers, neither selected: the rig strip alone"}
    {:file "tab-shows" :shot :main :tab :shows :from :populated :about "Two shows, made from cues A1 and B1"}
    {:file "tab-zones-lasers" :shot :main :tab :zones :from :populated :about "The zone groups with two lasers"}
    {:file "band-degraded" :shot :main :tab :grid :from :populated
     :setup #(streams! {:state :error :error "java.net.UnknownHostException: laser-b.invalid"
                        :cause {:class "java.net.UnknownHostException" :message "laser-b.invalid"}})
     :about "The status band: one laser fails, with the show lock on and a control being learned"}
    {:file "band-perform" :shot :main :tab :perform :from :populated :setup #(streams! {:state :streaming :fps 60.0})
     :about "The status band at Perform's size: all streaming, the show lock on"}
    {:file "menu-problems" :shot :popup :from :populated
     :setup #(do (streams! {:state :error :error "java.net.NoRouteToHostException: No route to host"
                            :cause {:class "java.net.NoRouteToHostException" :message "No route to host"}})
                 (dispatch! {:event/type :file/project-load-failed :file-path "/nowhere/friday.zip" :reason "it isn't a show file (not a zip)"})
                 (dispatch! {:event/type :rig/startup-notice :text "Your rig file couldn't be read, so its backup from 3 Dec 14:02 is in use. The broken file was kept as rig-unreadable-2026-12-03-210511.edn."})
                 (click! "#problems-chip"))
     :about "The problems list: a laser that fails, a safety zone never set, a show that didn't open"}
    {:file "menu-file" :shot :popup :setup #(click! "#file-menu") :about "File menu"}
    {:file "menu-edit" :shot :popup :setup #(click! "#edit-menu") :about "Edit menu"}
    {:file "menu-transport" :shot :popup :setup #(click! "#transport-menu") :about "Transport menu"}
    {:file "menu-view" :shot :popup :setup #(click! "#view-menu") :about "View menu"}
    {:file "menu-help" :shot :popup :setup #(click! "#help-menu") :about "Help menu"}
    {:file "menu-grid-cue-cell" :shot :popup :tab :grid :setup #(right-click! "#grid-cell-0-0")
     :about "Right-click on cue A1"}
    {:file "menu-grid-empty-cell" :shot :popup :tab :grid :setup #(right-click! "#grid-cell-2-1")
     :about "Right-click on the empty cell B3"}
    {:file "menu-grid-column" :shot :popup :tab :grid :setup #(click! "#grid-column-number-0")
     :about "The menu under column 1's number"}
    {:file "menu-grid-column-one-at-a-time" :shot :popup :tab :grid
     :setup #(do (events/write-state! update :grid assoc
                                      :column-targets {1 :auto/left 3 :auto/right}
                                      :one-at-a-time #{1 2})
                 (click! "#grid-column-number-1"))
     :about "Column 2's menu: 2 has a target and plays one cue at a time, 3 only one at a time, 4 only a target"}
    {:file "menu-trigger-mode" :shot :popup :setup #(click! "#trigger-mode-selector")
     :about "The toolbar's trigger mode list"}
    {:file "dialog-effect-chain-editor" :shot :dialog :dialog-id :effect-chain-editor
     :setup #(dispatch! {:event/type :effect-chain/open-editor :col 0 :row 3})
     :about "Effects Chain editor: D1's chain, Master"}
    {:file "dialog-cue-chain-editor" :shot :dialog :dialog-id :cue-chain-editor
     :setup #(dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
     :about "Cue Chain editor: cue A1 \"Intro\""}
    {:file "dialog-cue-chain-editor-new" :shot :dialog :tab :grid
     :setup #(do (right-click! "#grid-cell-2-1") (choose! "Create Cue"))
     :about "Cue Chain editor after Create Cue on the empty cell B3"}
    {:file "dialog-timeline-cue-editor" :shot :dialog :dialog-id :timeline-cue-editor
     :setup #(dispatch! {:event/type :shows/new-from-cue :col 1 :row 0})
     :about "Timeline editor: a new show made from cue B1"}
    {:file "dialog-quantize-settings" :shot :dialog :dialog-id :quantize-settings
     :setup #(dispatch! {:event/type :timeline/open-quantize-settings})
     :about "The timeline's Quantize Settings"}
    {:file "dialog-reroute-editor" :shot :dialog :dialog-id :reroute-editor
     :setup #(dispatch! {:event/type :ui/open-dialog :dialog-id :reroute-editor :data {:cue-key (a1)}})
     :about "Reroute window: A1's Reroute"}
    {:file "dialog-step-grid-editor" :shot :dialog :dialog-id :step-grid-editor
     :setup #(dispatch! {:event/type :step-grid/open :cue-key (a1)})
     :about "Steps window: A1's steps"}
    {:file "dialog-add-projector-manual" :shot :dialog :dialog-id :add-projector-manual
     :setup #(dispatch! {:event/type :ui/open-dialog :dialog-id :add-projector-manual})
     :about "Add Projector by its address"}
    {:file "dialog-zone-group-editor" :shot :dialog :dialog-id :zone-group-editor
     :setup #(dispatch! {:event/type :zone-groups/add})
     :about "New Zone Group"}
    {:file "dialog-trigger-editor" :shot :dialog :dialog-id :trigger-editor
     :setup #(dispatch! {:event/type :ui/open-dialog :dialog-id :trigger-editor :data {:col 0 :row 0 :cell-mode :cue}})
     :about "Controls: the learned controls of cue A1"}
    {:file "dialog-unsaved-confirm" :shot :dialog :dialog-id :unsaved-confirm
     :setup #(do (dispatch! {:event/type :cue-chain/set-name :col 2 :row 0 :name "Dirty"})
                 (dispatch! {:event/type :file/new-project}))
     :about "Unsaved changes, after File > New"}
    {:file "dialog-rig-report" :shot :dialog :dialog-id :rig-report
     :setup #(do (events/write-state! assoc-in [:ui :dialogs :rig-report] rig-report-show)
                 (dispatch! {:event/type :rig/open-report}))
     :about "Rig report: what an opened show file needs of this rig"}
    {:file "dialog-recovery-offer" :shot :dialog :dialog-id :recovery-offer
     :setup #(events/write-state! assoc-in [:ui :dialogs :recovery-offer]
                                  {:open? true :zip "/nowhere/recovery/show.zip" :source "/nowhere/friday.zip"
                                   :written-at 1765746000000})
     :about "At start: the unsaved work of the last session, offered back"}
    {:file "dialog-confirm" :shot :dialog :dialog-id :confirm
     :setup #(events/write-state! assoc-in [:ui :dialogs :confirm]
                                  {:open? true :title "Remove Intro?" :message "It goes from the grid."
                                   :confirm-event {:event/type :cue-chain/set-name :col 0 :row 0 :name "Gone"}})
     :about "The shared confirmation, asking to remove a cue"}
    {:file "dialog-rekordbox-import" :shot :dialog :dialog-id :rekordbox-import
     :setup #(dispatch! {:event/type :rekordbox-import/open})
     :about "Import from rekordbox, no stick or export found"}
    {:file "dialog-ilda-export" :shot :dialog :dialog-id :ilda-export :from :populated
     :setup #(dispatch! {:event/type :ilda/export :key (a1)})
     :about "Export cue A1 as an .ild file"}
    {:file "dialog-export" :shot :dialog :dialog-id :export :from :populated
     :setup #(do (events/write-state! assoc-in [:backend :output :exporters :acme/points]
                                      {:id :acme/points :name "Acme points" :extension "txt" :kinds #{:cue}
                                       :fields [{:key :format :label "Format" :type :choice :options [[:short "Short"] [:long "Long"]] :default :short}
                                                {:key :company :label "Company" :type :string :default "Laser Show"}]})
                 (dispatch! {:event/type :export/open :exporter :acme/points :kind :cue :key (a1)}))
     :about "Export cue A1 with an add-on's exporter"}
    {:file "dialog-about" :shot :dialog :dialog-id :about
     :setup #(dispatch! {:event/type :help/about})
     :about "Help > About"}
    {:file "dialog-hazard" :shot :dialog :dialog-id :hazard
     :setup #(dispatch! {:event/type :help/laser-safety})
     :about "Help > Laser safety…, the notice every start opens"}]))

(def ^:private areas
  {:main "Main window" :popup "Menus" :dialog "Dialogs"})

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

(defn- node-image
  ^BufferedImage [el]
  (read-png (p/screenshot! el)))

(defn- compose
  ^BufferedImage [layers]
  (let [w (apply max (map (fn [[^BufferedImage i x]] (+ x (.getWidth i))) layers))
        h (apply max (map (fn [[^BufferedImage i _ y]] (+ y (.getHeight i))) layers))
        out (BufferedImage. w h BufferedImage/TYPE_INT_RGB)
        g ^Graphics2D (.createGraphics out)]
    (.setColor g (Color/decode (css/bg-primary)))
    (.fillRect g 0 0 w h)
    (doseq [[^BufferedImage i x y] layers]
      (.drawImage g i (int x) (int y) nil))
    (.dispose g)
    out))

(defn- screen-origin
  [window]
  (let [{wx :x wy :y scene :scene} (p/props window :only [:x :y :scene])
        {sx :x sy :y} (p/props scene :only [:x :y])]
    [(+ wx sx) (+ wy sy)]))

(defn- popup-over-window
  ^BufferedImage [owner popup]
  (let [root (:root (p/props (:scene (p/props popup :only [:scene])) :only [:root]))
        ^Bounds in-scene (:bounds-in-parent (p/props root :only [:bounds-in-parent]))
        [ox oy] (screen-origin owner)
        [px py] (screen-origin popup)]
    (compose [[(node-image owner) 0 0]
              [(node-image root) (- (+ px (.getMinX in-scene)) ox) (- (+ py (.getMinY in-scene)) oy)]])))

(defn- resize!
  [^Stage window [width height] dialog?]
  (on-fx #(let [[w h] (if dialog?
                        [(max (.getMinWidth window) (min (.getWidth window) (double width)))
                         (max (.getMinHeight window) (min (.getHeight window) (double height)))]
                        [(double width) (double height)])]
            (.setX window 0.0)
            (.setY window 0.0)
            (.setWidth window w)
            (.setHeight window h)))
  (pause! settle-ms))

(defn- shown?
  [^Node node]
  (or (nil? node) (and (.isVisible node) (recur (.getParent node)))))

(defn- scrolls?
  [^Node node]
  (boolean (some #(instance? ScrollPane %) (take-while some? (iterate #(.getParent ^Node %) (.getParent node))))))

(defn- cut-text
  [^Node node]
  (when (instance? Labeled node)
    (let [text (.getText ^Labeled node)
          shown (some #(when (and (instance? Text %) (not (identical? % (.getGraphic ^Labeled node)))) (.getText ^Text %))
                      (.getChildrenUnmodifiable ^Labeled node))]
      (when (and (seq text) shown (not= (str/replace text #"\s" "") (str/replace shown #"\s" "")))
        (str (pr-str text) " shows " (pr-str shown))))))

(defn- cut-typed
  [^Node node]
  (when (instance? TextField node)
    (let [field ^TextField node
          text (doto (Text. (.getText field)) (.setFont (.getFont field)))
          needs (.getWidth (.getLayoutBounds text))
          has (- (.getWidth field) (.getLeft (.getInsets field)) (.getRight (.getInsets field)))]
      (when (and (pos? (.getWidth field)) (> needs (+ 1.0 has)))
        (str "its text " (pr-str (.getText field)) " needs " (long needs) " px and has " (long has))))))

(defn- outside
  [^Node node width height]
  (when (and (instance? Control node) (not (scrolls? node)))
    (let [^Bounds b (.localToScene node (.getLayoutBounds node))]
      (when (or (> (.getMaxX b) (+ 1.0 (double width))) (> (.getMaxY b) (+ 1.0 (double height)))
                (< (.getMinX b) -1.0) (< (.getMinY b) -1.0))
        "is partly outside the window"))))

(defn- cut-off
  [^Window window]
  (on-fx #(let [scene (.getScene window)
                w (.getWidth scene)
                h (.getHeight scene)]
            (vec (for [^Node node (tree-seq (partial instance? Parent)
                                            (fn [^Parent p] (.getChildrenUnmodifiable p))
                                            (.getRoot scene))
                       :when (shown? node)
                       :let [problem (or (cut-text node) (cut-typed node) (outside node w h))]
                       :when problem]
                   (str (if-let [id (.getId node)] (str "#" id) (.getSimpleName (class node))) " " problem))))))

(defn- overflows?
  [{:keys [content viewport-bounds]}]
  (when content
    (let [^Bounds view viewport-bounds
          ^Bounds bounds (:layout-bounds (p/props content :only [:layout-bounds]))]
      (or (> (.getHeight bounds) (+ overflow-px (.getHeight view)))
          (> (.getWidth bounds) (+ overflow-px (.getWidth view)))))))

(defn- overflowing-contents
  [window]
  (->> (p/all window ScrollPane)
       (map #(p/props % :only [:visible :content :viewport-bounds]))
       (filter #(and (:visible %) (overflows? %)))
       (map :content)))

(defn- shoot!
  [{:keys [file shot dialog-id]} ^File out-dir size]
  (when dialog-id
    (wait-for #(app-state [:ui :dialogs dialog-id :open?])))
  (let [main (main-window)
        save! (fn [name image] (ImageIO/write ^BufferedImage image "png" (io/file out-dir (str name ".png"))) name)]
    (if (= :popup shot)
      (do (save! file (popup-over-window main (the-popup))) {:scrolls []})
      (let [window (if (= :dialog shot) (the-dialog) main)]
        (when size (resize! window size (= :dialog shot)))
        (save! file (node-image window))
        {:cut-off (cut-off window)
         :scrolls
         (vec (map-indexed #(save! (str file "--scroll-" (inc %1)) (compose [[(node-image %2) 0 0]]))
                          (overflowing-contents window)))}))))

(defn- take-scene!
  [snapshots out-dir size {:keys [file from tab setup] :as scene}]
  (try
    (reset-app! (snapshots from))
    (when tab (tab! tab))
    (when setup (setup))
    (events/flush!)
    (pause! settle-ms)
    (let [shot (shoot! scene out-dir size)]
      (println "Took" file)
      (merge scene shot))
    (catch Throwable t
      (println "Failed" file ":" (str t))
      (assoc scene :error (str t)))))

(defn- index-md
  [results]
  (let [failed (filter :error results)]
    (str/join
     "\n"
     (concat
      ["# UI gallery" ""
       (str "Taken by `clj -M:<platform>:dev:test-ui-headless:ui-gallery` (dev/laser_show/ui_gallery.clj): the app in test mode, headless, with no devices; the show clock"
            " runs. Menus are drawn over the window they open from. A `--scroll-<n>` file is the whole content"
            " of a scroll pane on that screen that doesn't fit.")
       ""]
      (mapcat (fn [rows]
                (concat [(str "## " (areas (:shot (first rows)))) "" "| File | What it shows |" "|---|---|"]
                        (for [{:keys [file about scrolls]} rows]
                          (str "| `" file ".png`" (apply str (map #(str "<br>`" % ".png`") scrolls))
                               " | " about " |"))
                        [""]))
              (partition-by :shot (remove :error results)))
      (when-let [rows (seq (for [{:keys [file cut-off]} results, line cut-off] (str "- `" file "`: " line)))]
        (concat ["## Cut off" ""] rows [""]))
      (when (seq failed)
        (concat ["## Failed" ""] (for [{:keys [file error]} failed] (str "- `" file "`: " error)) [""]))))))

(defn- clear-pngs!
  [^File dir]
  (doseq [^File f (.listFiles dir)
          :when (str/ends-with? (.getName f) ".png")]
    (.delete f)))

(defn take-gallery!
  "Take every scene into out-dir, on the app the probe mounted, and write
   index.md; with sizes ([width height]) once each, in out-dir/<width>x<height>.
   Returns the scenes, each with its :scrolls and :cut-off or its :error."
  [out-dir & sizes]
  (show-clock/start!)
  (events/write-state! with-a1-reroute-steps-and-an-empty-b3)
  (let [starter (app-state)
        snapshots {:starter starter :populated (do (populate!) (app-state))}
        take-size! (fn [[w h :as size]]
                     (let [dir (if size (io/file out-dir (str w "x" h)) (io/file out-dir))]
                       (.mkdirs dir)
                       (clear-pngs! dir)
                       (when size (resize! (main-window) size false))
                       (let [results (mapv #(take-scene! snapshots dir size %) scenes)]
                         (reset-app! starter)
                         (spit (io/file dir "index.md") (index-md results))
                         (println "Gallery:" (count (remove :error results)) "of" (count results) "screens in"
                                  (str (.getAbsoluteFile dir) "/index.md"))
                         results)))]
    (into [] (mapcat take-size!) (or (seq sizes) [nil]))))

(defn- parse-size
  [text]
  (mapv parse-long (str/split text #"x")))

(defn -main
  "Take the gallery into out-dir (debug-output/ui-gallery when none is
   named), at each size (\"1024x700\") when any is, then exit 0 when every
   scene was taken, else 1."
  ([] (-main "debug-output/ui-gallery"))
  ([out-dir & sizes]
   (let [results (atom nil)
         code (probe/run "the UI gallery" #(reset! results (apply take-gallery! out-dir (map parse-size sizes))))]
     (flush)
     (shutdown-agents)
     (System/exit (if (and (zero? code) (not-any? :error @results)) 0 1)))))
