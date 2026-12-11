(ns laser-show.views.status-bar
  "Status bar component showing current state information."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.show-time :as show-time]
            [laser-show.common.util :as u]
            [laser-show.subs :as subs]
            [laser-show.css.core :as css]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.grid-cell :as grid-cell]
            [clj-font-awesome.core :as fa])
  (:import [javafx.scene Node]
           [javafx.scene.layout Pane]))

(def ^:private text-size
  13)

(defn status-item
  "A single status bar item with label and value. :id and :tooltip (text)
   go on the value; :value-color replaces its text colour; :size is the text
   size in px (default text-size).

   When the bar is too narrow for every item, the bar's HBox shrinks every
   item that can shrink by the same amount, so the labels and values keep
   their width (or :value-width) and never cut off: only a value with
   :shrink? gives way, ending in \"…\", the whole of it in its tooltip
   (:tooltip, else the value)."
  [{:keys [id label value value-width monospace? alignment value-color tooltip size shrink?]
    :or {alignment :center-left size text-size}}]
  {:fx/type :h-box
   :spacing 4
   :alignment :center-left
   :children [{:fx/type :label
               :text (str label ":")
               :min-width :use-pref-size
               :style (str "-fx-text-fill: " (css/text-muted) "; -fx-font-size: " size ";")}
              (cond-> {:fx/type :label
                       :text (str value)
                       :style (str "-fx-text-fill: " (or value-color (css/text-secondary)) "; "
                                   "-fx-font-size: " size ";"
                                   (when monospace?
                                     " -fx-font-family: 'Consolas', 'Monaco', monospace;"))}
                id (assoc :id id)
                (not shrink?) (assoc :min-width :use-pref-size)
                (or tooltip shrink?) (assoc :tooltip {:fx/type :tooltip :text (or tooltip (str value))})
                value-width (assoc :min-width value-width
                                   :pref-width value-width
                                   :alignment alignment))]})

(def ^:private notice-looks
  {:error {:icon :circle-exclamation :color css/red}
   :warning {:icon :triangle-exclamation :color css/accent-warning}
   :info {:icon :circle-info :color css/text-secondary}})

(defn notice-status
  "The notice a failure leaves ([:ui :notice]), at the left. It goes after
   6 s (its timer) or on a click."
  [{:keys [fx/context]}]
  (if-let [{:keys [id text level]} (fx/sub-ctx context subs/notice)]
    (let [{:keys [icon color]} (get notice-looks level (:info notice-looks))]
      {:fx/type :h-box
       :id "status-notice"
       :spacing 4
       :alignment :center-left
       :style "-fx-cursor: hand;"
       :on-mouse-clicked {:event/type :ui/clear-notice :id id}
       :children [{:fx/type fa/icon
                   :name icon
                   :size 12
                   :color (color)}
                  {:fx/type :label
                   :id "status-notice-text"
                   :text text
                   :tooltip {:fx/type :tooltip :text text :wrap-text true :max-width 480}
                   :style (str "-fx-text-fill: " (color) "; -fx-font-size: " text-size ";")}]})
    {:fx/type :label :text "" :pref-width 0}))

(def ^:private max-named-cues 2)

(defn playing-list
  "\"A1 circle · A2 square · ♪ One More Time · +2\": the first
   max-named-cues of what plays, the grid cues (subs/playing-cues, in grid
   order) by cell and by the name on their cell, then the shows
   (subs/playing-shows) as \"♪ \" and their title, then how many more. nil
   when nothing plays."
  ([cues] (playing-list cues nil))
  ([cues shows]
   (let [names (concat (for [{:keys [col row] :as cue} cues]
                         (str/trim (str (u/cell-label col row) " " (grid-cell/cell-label cue))))
                       (for [{:keys [title]} shows]
                         (str "♪ " title)))]
     (when (seq names)
       (let [more (- (count names) max-named-cues)]
         (str/join " · " (cond-> (vec (take max-named-cues names))
                           (pos? more) (conj (str "+" more)))))))))

(defn playing-status
  "What plays (playing-list). Held cues don't play: nothing draws them."
  [{:keys [fx/context]}]
  (if-let [text (playing-list (fx/sub-ctx context subs/playing-cues)
                              (fx/sub-ctx context subs/playing-shows))]
    {:fx/type status-item
     :id "status-playing"
     :label "Playing"
     :value text}
    {:fx/type :label :text "" :pref-width 0}))

(defn- format-us
  [us]
  (format "%5dµs" (long (or us 0))))

(def ^:private frame-stat-items
  [[:base "Base" 56]
   [:effects "Effects" 56]
   [:total "Total (avg)" 56]
   [:p95 "p95" 56]
   [:max "max" 56]
   [:send "Send" 245]])

(defn frame-stats-texts
  "What the frame times show of stats (the show clock's :frame-stats, its
   snapshot's): {:base :effects :total :p95 :max :send}, each formatted;
   :send is the output's send times (every output driver's), nil when the
   stats have none. nil without stats."
  [{:keys [avg-base-us avg-effects-us avg-latency-us
           p95-latency-us max-latency-us
           avg-idn-us p95-idn-us max-idn-us]}]
  (when avg-latency-us
    {:base (format-us avg-base-us)
     :effects (format-us avg-effects-us)
     :total (format-us avg-latency-us)
     :p95 (format-us p95-latency-us)
     :max (format-us max-latency-us)
     :send (when avg-idn-us
             (str (format-us avg-idn-us)
                  " (p95: " (format-us p95-idn-us)
                  ", max: " (format-us max-idn-us) ")"))}))

(defn- show! [^Node node show?]
  (when (not= show? (.isVisible node))
    (.setVisible node show?)
    (.setManaged node show?)))

(defn- redraw-frame-stats!
  [^Pane box snapshot _]
  (let [texts (frame-stats-texts (:frame-stats snapshot))
        items (.getChildren box)]
    (show! box (some? texts))
    (doseq [[i [k]] (map-indexed vector frame-stat-items)]
      (let [^Pane item (.get items i)
            text (get texts k)]
        (clock-view/set-text! (.get (.getChildren item) 1) (str text))
        (show! item (some? text))))))

(defn frame-stats-status
  "Frame generation latency and the output's send times (every output
   driver's), drawn from the show clock's newest tick (its :frame-stats) at
   most every show-time/frame-stats-interval-ms, so they never go through app state. Hidden while
   there are none, and the send times while the stats have none."
  [_]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'redraw-frame-stats!
   :every-ms show-time/frame-stats-interval-ms
   :desc {:fx/type :h-box
          :id "status-frame-stats"
          :spacing 16
          :visible false
          :managed false
          :children (mapv (fn [[k label width]]
                            {:fx/type status-item
                             :id (str "status-frame-" (name k))
                             :label label
                             :value ""
                             :value-width width
                             :monospace? true
                             :size 11})
                          frame-stat-items)}})

(defn output-health-text
  "How the output does while streaming is on, from the toolbar's connection
   status (subs/connection-status) and each projector's output status
   ([:backend :streaming :status :projectors]): the frame rate the projectors
   draw (the slowest and the fastest) and how many fail, also while others
   still start (:mixed). While none streams yet or the outputs change
   (:starting), and while an error comes as an engine is retired
   (:retiring?: any report can be the old engine's, so no rate is read),
   what the toolbar says (\"Starting…\", \"Updating outputs…\", \"Updating
   outputs… · 1 error\"). nil while streaming is off or has nothing to
   stream, which the toolbar says."
  [{:keys [running? state status-text errors retiring?]} projectors]
  (let [rates (sort (keep (fn [{s :state fps :fps}] (when (= :streaming s) fps)) (vals projectors)))
        rate (when (seq rates)
               (let [low (double (first rates))
                     high (double (last rates))]
                 (if (== low high)
                   (format "%.1f fps" low)
                   (format "%.1f–%.1f fps" low high))))
        failing (when (seq errors)
                  (str (count errors) (if (= 1 (count errors)) " error" " errors")))]
    (when running?
      (cond
        (or (= :starting state) (and (= :error state) retiring?)) status-text
        (#{:streaming :mixed :error} state) (or (not-empty (str/join " · " (remove nil? [rate failing])))
                                                "Starting…")))))

(defn output-health
  "The output's health (output-health-text): the first thing to give way
   when the bar is too narrow (status-item's :shrink?), all of it and the
   errors in its tooltip."
  [{:keys [fx/context]}]
  (let [{:keys [errors] :as connection} (fx/sub-ctx context subs/connection-status)
        text (output-health-text connection (:projectors (fx/sub-ctx context subs/streaming-status)))]
    (if text
      {:fx/type status-item
       :id "status-output-health"
       :label "Output"
       :value text
       :value-color (when (seq errors) (css/red))
       :shrink? true
       :tooltip (str/join "\n" (cons text errors))}
      {:fx/type :label :text "" :pref-width 0})))

(defn- project-status
  [{:keys [fx/context]}]
  (let [{:keys [dirty? has-project?]} (fx/sub-ctx context subs/project-status)]
    (if has-project?
      {:fx/type :h-box
       :spacing 4
       :alignment :center-left
       :children [{:fx/type fa/icon
                   :name (if dirty? :circle :check)
                   :size 12
                   :style-class [(if dirty? "icon-warning" "icon-success")]}
                  {:fx/type :label
                   :text (if dirty? "Modified" "Saved")
                   :min-width :use-pref-size
                   :style (str "-fx-text-fill: "
                              (if dirty? (css/accent-warning) (css/accent-success))
                              "; -fx-font-size: " text-size ";")}]}
      {:fx/type :label :text "" :pref-width 0})))

(defn status-bar
  "Main status bar component: the notice and what plays at the left; the
   output's health at the right, with the frame times in dev mode."
  [{:keys [fx/context]}]
  {:fx/type :h-box
   :id "status-bar"
   :style (str "-fx-background-color: " (css/bg-surface) "; "
               "-fx-padding: 4 16; "
               "-fx-border-color: " (css/border-default) "; "
               "-fx-border-width: 1 0 0 0;")
   :spacing 24
   :alignment :center-left
   :children (cond-> [{:fx/type notice-status}
                      {:fx/type playing-status}
                      {:fx/type :region :h-box/hgrow :always}]
               (fx/sub-ctx context subs/dev-mode?) (conj {:fx/type frame-stats-status})
               true (conj {:fx/type output-health}
                          {:fx/type project-status}))})
