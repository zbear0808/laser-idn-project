(ns laser-show.views.components.step-grid
  "The steps window's parts, for a cue's steps (its :cue-key): the body (one pane
   taking the mouse, so a drag paints across cells, #step-cell-<row>-<step>), the row
   labels, the step numbers, + Row and the toolbar; the playhead is drawn from the show
   clock's newest tick, never app state. key-event is a pure fn; the body turns its
   mouse into a press's events on the FX thread."
  (:require [cljfx.api :as fx]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.text :as phrases]
            [laser-show.css.canvas :as canvas]
            [laser-show.events.core :as events]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.subs :as subs]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.keys :as keys])
  (:import [javafx.application Platform]
           [javafx.scene Node]
           [javafx.scene.canvas Canvas GraphicsContext]
           [javafx.scene.control Labeled]
           [javafx.scene.input KeyCode KeyEvent MouseButton MouseEvent]))

(def cell-w "A cell's width, px: 32 steps fit the window." 22.0)
(def cell-h "A cell's height, px." 26.0)
(def ^:private label-w 150.0)
(def ^:private numbers-h 18.0)

(defn- key-event
  [code {:keys [shift? shortcut?]} cue-key]
  (let [ev (fn [type & {:as more}] (merge {:event/type type :cue-key cue-key} more))]
    (cond
      shortcut? (condp = code
                  KeyCode/C (ev :step-grid/copy)
                  KeyCode/V (ev :step-grid/paste)
                  nil)
      (and shift? (= KeyCode/LEFT code)) (ev :step-grid/rotate :by -1)
      (and shift? (= KeyCode/RIGHT code)) (ev :step-grid/rotate :by 1)
      :else (condp = code
              KeyCode/LEFT (ev :step-grid/cursor :move [0 -1])
              KeyCode/RIGHT (ev :step-grid/cursor :move [0 1])
              KeyCode/UP (ev :step-grid/cursor :move [-1 0])
              KeyCode/DOWN (ev :step-grid/cursor :move [1 0])
              KeyCode/SPACE (ev :step-grid/toggle)
              KeyCode/ENTER (ev :step-grid/toggle)
              KeyCode/DELETE (ev :step-grid/clear-step)
              KeyCode/BACK_SPACE (ev :step-grid/clear-step)
              KeyCode/HOME (ev :step-grid/cursor :to :first)
              KeyCode/END (ev :step-grid/cursor :to :last)
              nil))))

(defn- on-key
  [cue-key]
  (fn [^KeyEvent e]
    (when-let [event (key-event (.getCode e) {:shift? (.isShiftDown e) :shortcut? (.isShortcutDown e)} cue-key)]
      (.consume e)
      (events/dispatch! event))))

(defn beat-lines
  "{step :beat or :bar}, the steps a line goes before: a beat every rate steps, a bar
   every 4 × rate, from the offset, while it steps on the beat at whole steps a beat;
   else none."
  [{:keys [rate offset] :as params} len]
  (let [r (phrases/whole-long rate)
        o (if (number? offset) (phrases/whole-long offset) 0)]
    (if (and r o (pos? r) (< r (quot Long/MAX_VALUE cue-timing/beats-per-bar)) (= :clock (target-steps/step-on params)))
      (let [bar (* cue-timing/beats-per-bar r)
            o (mod o bar)]
        (into {} (keep (fn [k]
                         (let [d (- k o)]
                           (cond
                             (zero? (mod d bar)) [k :bar]
                             (zero? (mod d r)) [k :beat]))))
              (range 1 len)))
      {})))

(defn- cell
  [row step lit? cursor?]
  {:fx/type :region
   :fx/key [:cell row step]
   :id (str "step-cell-" row "-" step)
   :layout-x (* step cell-w)
   :layout-y (* row cell-h)
   :min-width cell-w :pref-width cell-w :max-width cell-w
   :min-height cell-h :pref-height cell-h :max-height cell-h
   :style-class (cond-> ["step-cell"]
                  lit? (conj "step-cell-on")
                  cursor? (conj "step-cell-cursor"))})

(defn- line [step kind height]
  {:fx/type :region
   :fx/key [:line step]
   :layout-x (- (* step cell-w) 1.0)
   :layout-y 0.0
   :min-width 2.0 :pref-width 2.0 :max-width 2.0
   :min-height height :pref-height height :max-height height
   :mouse-transparent true
   :style-class [(if (= :bar kind) "step-grid-bar-line" "step-grid-beat-line")]})

(defn- body-cell
  [^Node node ^MouseEvent e]
  (let [{:keys [rows length]} (.getUserData node)]
    (step-grid/cell-at (.getX e) (.getY e) cell-w cell-h rows length)))

(defn- paint-end-event
  [{:keys [gesture-id address]} reason]
  (assoc address :event/type :step-grid/paint-end :history/gesture-id gesture-id :reason reason))

(defn- body-pressed!
  [^MouseEvent e]
  (let [^Node node (.getSource e)]
    (.requestFocus node)
    (.consume e)
    (when (= MouseButton/PRIMARY (.getButton e))
      (when-let [[row step :as at] (body-cell node e)]
        (let [{:keys [editor-id cue-key]} (.getUserData node)
              address {:editor-id editor-id :cue-key cue-key}
              {:keys [gesture-id]} (gesture/capture! node address #(events/dispatch! (paint-end-event %1 %2))
                                                     :last-cell at)]
          (events/dispatch! (assoc address :event/type :step-grid/paint-start
                                   :history/gesture-id gesture-id :row row :step step)))))))

(defn paint-event
  "The event a drag of a press (its gesture/capture: :gesture-id :address
   :last-cell) to the cell at [row step] makes: a :step-grid/paint with the
   press's id, or nil while it stays in the cell it last painted."
  [{:keys [gesture-id address last-cell]} [row step :as at]]
  (when (not= at last-cell)
    (assoc address :event/type :step-grid/paint :history/gesture-id gesture-id :row row :step step)))

(defn- body-dragged!
  [^MouseEvent e]
  (let [^Node node (.getSource e)]
    (when-let [{:keys [gesture-id] :as capture} (gesture/capture node)]
      (when (.isPrimaryButtonDown e)
        (when-let [at (body-cell node e)]
          (when-let [event (paint-event capture at)]
            (gesture/update-capture! node gesture-id assoc :last-cell at)
            (events/dispatch! event)))))))

(defn- body-released!
  [^MouseEvent e]
  (when (= MouseButton/PRIMARY (.getButton e))
    (gesture/finish! (.getSource e) nil :release)))

(defn- grid-body
  [{:keys [editor-id cue-key grid]}]
  (let [{:keys [rows lit length cursor params]} grid
        n (count rows)
        w (* length cell-w)
        h (* n cell-h)
        [cr cs] cursor]
    (gesture/wrap-owner
     {:fx/type :pane
      :id "step-grid-body"
      :focus-traversable true
      :min-width w :pref-width w :max-width w
      :min-height h :pref-height h :max-height h
      :style-class ["step-grid-body"]
      :user-data {:editor-id editor-id :cue-key cue-key :rows n :length length}
      :on-mouse-pressed body-pressed!
      :on-mouse-dragged body-dragged!
      :on-mouse-released body-released!
      :on-key-pressed (on-key cue-key)
      :children (into (mapv (fn [[k kind]] (line k kind h)) (sort (beat-lines params length)))
                      (for [r (range n)
                            k (range length)]
                        (cell r k (contains? (nth lit k) (:ref (nth rows r))) (and (= r cr) (= k cs)))))}
     {:on-created (fn [^Node node]
                    (keys/claim-keys! node #{:left :right :up :down :space :enter :delete :back_space :home :end})
                    (Platform/runLater #(.requestFocus node)))})))

(defn- playing-step
  [snapshot cue-key]
  (get-in (clock-view/fresh-tick snapshot) [:target-steps cue-key]))

(defn- now-text
  [step length]
  (if (and (number? step) (pos? (long length)))
    (str "Step " (inc (mod (long step) (long length))) " of " length)
    "Not playing"))

(defn- redraw-playhead!
  [^Canvas canvas snapshot {:keys [cue-key length]}]
  (let [^GraphicsContext gc (.getGraphicsContext2D canvas)
        w (.getWidth canvas)
        h (.getHeight canvas)
        step (playing-step snapshot cue-key)]
    (.clearRect gc 0 0 w h)
    (when (and (number? step) (pos? (long length)))
      (let [x (* (double (mod (long step) (long length))) cell-w)]
        (.setFill gc canvas/step-playhead-fill)
        (.fillRect gc x 0 cell-w h)
        (.setStroke gc canvas/step-playhead-edge)
        (.setLineWidth gc 2.0)
        (.strokeRect gc (+ x 1.0) 1.0 (- cell-w 2.0) (- h 2.0))))))

(defn- playhead
  [{:keys [grid]}]
  (let [{:keys [cue-key length rows]} grid]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-playhead!
     :desc {:fx/type :canvas
            :id "step-grid-playhead"
            :width (* length cell-w)
            :height (max 1.0 (* (count rows) cell-h))
            :mouse-transparent true
            :style-class ["step-playhead"]
            :user-data {:cue-key cue-key :length length}}}))

(defn- redraw-now!
  [^Labeled node snapshot {:keys [cue-key length]}]
  (clock-view/set-text! node (now-text (playing-step snapshot cue-key) length)))

(defn now-line
  "\"Step 5 of 8\" while the cue plays, \"Not playing\" while it
   doesn't (#step-grid-now). Props: :grid."
  [{:keys [grid]}]
  (let [{:keys [cue-key length]} grid]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-now!
     :desc {:fx/type :label
            :id "step-grid-now"
            :text (now-text nil length)
            :min-width :use-pref-size
            :user-data {:cue-key cue-key :length length}
            :style-class ["label" "zone-pattern-now"]}}))

(defn- ref-items
  [menu-rows rows event]
  (into []
        (keep (fn [{:keys [kind text checked? target audience?]}]
                (case kind
                  :header {:fx/type :menu-item :text text :disable true :style-class ["menu-item" "target-menu-header"]}
                  :separator {:fx/type :separator-menu-item}
                  (:ref :group) (cond-> {:fx/type :menu-item
                                         :text (str (if checked? "✓ " "   ") text (when audience? " · audience"))
                                         :disable (boolean (some #{target} rows))
                                         :on-action (event target)}
                                  audience? (assoc :style-class ["menu-item" "target-menu-audience"]))
                  nil)))
        menu-rows))

(defn- row-menu
  [cue-key ref menu-rows rows]
  (let [ev (fn [type & {:as more}] (merge {:event/type type :cue-key cue-key :row ref} more))]
    {:fx/type :context-menu
     :items [{:fx/type :menu
              :text "Change"
              :items (ref-items menu-rows rows #(ev :step-grid/set-row :ref %))}
             {:fx/type :separator-menu-item}
             {:fx/type :menu-item :text "Move up" :on-action (ev :step-grid/move-row :delta -1)}
             {:fx/type :menu-item :text "Move down" :on-action (ev :step-grid/move-row :delta 1)}
             {:fx/type :separator-menu-item}
             {:fx/type :menu-item :text "Fill every step" :on-action (ev :step-grid/fill-row :every 1)}
             {:fx/type :menu-item :text "Every 2nd" :on-action (ev :step-grid/fill-row :every 2)}
             {:fx/type :menu-item :text "Every 4th" :on-action (ev :step-grid/fill-row :every 4)}
             {:fx/type :menu-item :text "Clear row" :on-action (ev :step-grid/clear-row)}
             {:fx/type :separator-menu-item}
             {:fx/type :menu-item :text "Remove row" :on-action (ev :step-grid/remove-row)}]}))

(defn- row-labels
  [{:keys [fx/context cue-key grid]}]
  (let [rows (mapv :ref (:rows grid))
        menu-rows (target-control/menu-model (assoc (target-control/menu-context context) :scope :steps :lane rows))]
    {:fx/type :v-box
     :min-width label-w :pref-width label-w :max-width label-w
     :children (-> [{:fx/type :region :min-height numbers-h :pref-height numbers-h :max-height numbers-h}]
                   (into (map-indexed (fn [i {:keys [ref text]}]
                                        {:fx/type :label
                                         :id (str "step-row-" i)
                                         :text text
                                         :min-height cell-h :pref-height cell-h :max-height cell-h
                                         :max-width label-w
                                         :style-class ["label" "step-row-label"]
                                         :tooltip {:fx/type :tooltip :text (str text ". Right-click for the row's menu")}
                                         :context-menu (row-menu cue-key ref menu-rows rows)}))
                         (:rows grid))
                   (conj (merge {:id "step-grid-add-row"
                                 :text "+ Row"
                                 :focus-traversable false
                                 :items (ref-items menu-rows rows (fn [ref] {:event/type :step-grid/add-row :cue-key cue-key :ref ref}))}
                                (if (:next-row grid)
                                  {:fx/type :split-menu-button
                                   :style-class ["split-menu-button" "step-grid-add-row"]
                                   :tooltip {:fx/type :tooltip :text "Adds a row for Left, Right, then each laser; its menu, any group or laser"}
                                   :on-action {:event/type :step-grid/add-row :cue-key cue-key}}
                                  {:fx/type :menu-button
                                   :style-class ["menu-button" "step-grid-add-row"]
                                   :tooltip {:fx/type :tooltip :text "Left, Right and each laser are rows: pick any other group or laser"}}))))}))

(defn- step-numbers
  [{:keys [cue-key grid]}]
  (let [{:keys [length params]} grid
        lines (beat-lines params length)]
    {:fx/type :h-box
     :min-height numbers-h :pref-height numbers-h :max-height numbers-h
     :children (vec (for [k (range length)]
                      {:fx/type :label
                       :fx/key k
                       :id (str "step-number-" k)
                       :text (str (inc k))
                       :alignment :center
                       :min-width cell-w :pref-width cell-w :max-width cell-w
                       :style-class (cond-> ["label" "step-number"]
                                      (or (zero? k) (= :bar (get lines k))) (conj "step-number-bar"))
                       :context-menu {:fx/type :context-menu
                                      :items [{:fx/type :menu-item :text "Clear step"
                                               :on-action {:event/type :step-grid/clear-step :cue-key cue-key :step k}}
                                              {:fx/type :menu-item :text "Light every row"
                                               :on-action {:event/type :step-grid/fill-step :cue-key cue-key :step k}}]}}))}))

(def ^:private start-names
  {:alternate "Alternate" :chase "Chase" :ping-pong "Ping-pong" :random "Random" :center-out "Center-out" :all-on "All on"})

(defn- start-tooltip
  [style len]
  (if (= :all-on style)
    "Lights every row on every step"
    (str "Replaces the grid with the first " (phrases/count-text len "step" "steps") " of " (start-names style) " over these rows")))

(defn- small-button [id text tooltip on-action & {:keys [selected? disable]}]
  (cond-> {:fx/type :button
           :id id
           :text text
           :focus-traversable false
           :min-width :use-pref-size
           :style-class (cond-> ["button" "step-grid-button"] selected? (conj "step-grid-button-selected"))
           :tooltip {:fx/type :tooltip :text tooltip}
           :on-action on-action}
    (some? disable) (assoc :disable disable)))

(defn- caption [text]
  {:fx/type :label :text text :min-width :use-pref-size :style-class ["label-secondary"]})

(def ^:private setting-specs
  (param-controls/params-vector->map target-steps/settings))

(defn- setting
  [cue-key params k]
  {:fx/type param-controls/param-control
   :param-key k
   :param-spec (get setting-specs k)
   :current-value (get params k)
   :on-change-event {:event/type :step-grid/set-setting :cue-key cue-key}
   :on-text-event {:event/type :step-grid/set-setting :cue-key cue-key}
   :label-width 90})

(defn toolbar
  "The steps window's toolbar: Length, Rate, Step on, Offset, Count from and Restart
   on (plain numbers and choices, each sending :step-grid/set-setting), Start from,
   Copy, Paste and Clear; it reads Paste's clip through its context."
  [{:keys [fx/context cue-key grid]}]
  (let [{:keys [length params]} grid
        can-paste? (fx/sub-ctx context subs/can-paste? :step-grid)
        ev (fn [type & {:as more}] (merge {:event/type type :cue-key cue-key} more))]
    {:fx/type :v-box
     :spacing 8
     :children
     (vec
      (concat
       [{:fx/type :h-box
         :spacing 6
         :alignment :center-left
         :children [(caption "Steps")
                    (small-button "step-grid-length-8" "8" "8 steps" (ev :step-grid/set-length :n 8) :selected? (= 8 length))
                    (small-button "step-grid-length-16" "16" "16 steps" (ev :step-grid/set-length :n 16) :selected? (= 16 length))
                    (small-button "step-grid-length-32" "32" "32 steps" (ev :step-grid/set-length :n 32) :selected? (= 32 length))
                    {:fx/type commit-field/commit-field
                     :id "step-grid-length"
                     :text (str length)
                     :pref-width 48
                     :on-commit (fn [typed]
                                  (when-let [n (commit-field/parse-whole typed)]
                                    (ev :step-grid/set-length :n n)))}]}
        {:fx/type :h-box
         :spacing 16
         :alignment :center-left
         :children [(setting cue-key params :rate)
                    {:fx/type :label :id "step-grid-rate-text" :text (target-steps/rate-text params)
                     :min-width :use-pref-size :style-class ["label" "label-hint" "zone-pattern-hint"]}
                    (setting cue-key params :step-on)]}
        {:fx/type :h-box
         :spacing 16
         :alignment :center-left
         :children (cond-> [(setting cue-key params :offset)]
                     (= :clock (target-steps/step-on params)) (into [(setting cue-key params :clock)
                                                                     (setting cue-key params :restart-on)]))}
        {:fx/type :h-box
         :spacing 6
         :alignment :center-left
         :children (-> [(caption "Start from")]
                       (into (for [style target-steps/fill-styles]
                               (small-button (str "step-grid-start-" (name style)) (start-names style)
                                             (start-tooltip style length) (ev :step-grid/start-from :style style))))
                       (into [{:fx/type :region :h-box/hgrow :always :min-width 12}
                              (small-button "step-grid-copy" "Copy" (str "Copy this grid (" (shortcuts/shortcut-text :c) ")")
                                            (ev :step-grid/copy))
                              (small-button "step-grid-paste" "Paste" (str "Paste the grid you copied (" (shortcuts/shortcut-text :v) ")")
                                            (ev :step-grid/paste) :disable (not can-paste?))
                              (small-button "step-grid-clear" "Clear" "Clears every step: the rows and the length stay"
                                            (ev :step-grid/clear))]))}]))}))

(defn grid-view
  "The row labels and the grid (its numbers over its cells, the playhead
   over them), side by side; past 32 steps the grid scrolls sideways.
   Props: :editor-id (the window's session) :cue-key :grid."
  [{:keys [editor-id cue-key grid]}]
  {:fx/type :h-box
   :spacing 6
   :children [{:fx/type row-labels :cue-key cue-key :grid grid}
              {:fx/type :scroll-pane
               :id "step-grid-scroll"
               :h-box/hgrow :always
               :focus-traversable false
               :fit-to-height true
               :vbar-policy :never
               :hbar-policy :as-needed
               :style-class ["scroll-pane-base" "step-grid-scroll"]
               :content {:fx/type :v-box
                         :children [{:fx/type step-numbers :cue-key cue-key :grid grid}
                                    {:fx/type :stack-pane
                                     :alignment :top-left
                                     :children [{:fx/type grid-body :fx/key [:body editor-id]
                                                 :editor-id editor-id :cue-key cue-key :grid grid}
                                                {:fx/type playhead :fx/key :playhead :grid grid}]}]}}]})
