(ns laser-show.views.status-bar
  "Status bar component showing current state information."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.show-time :as show-time]
            [laser-show.common.util :as u]
            [laser-show.profiling.latency :as latency]
            [laser-show.subs :as subs]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.subs.shows :as show-subs]
            [laser-show.css.core :as css]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.animation.cue-chains :as cue-chains]
            [clj-font-awesome.core :as fa])
  (:import [javafx.scene Node]
           [javafx.scene.control Labeled Tooltip]
           [javafx.scene.layout Pane]))

(def ^:private text-size
  13)

(defn status-item
  "A status item, label and value (:id and :tooltip on the value). When the bar is
   narrow only a :shrink? value gives way, ending in \"…\", the whole of it in its
   tooltip; the rest keep their width."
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

(def ^:private notice-width 360)
(def ^:private short-notice 50)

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
                   :min-width (if (< (count text) short-notice) :use-pref-size notice-width)
                   :tooltip {:fx/type :tooltip :text text :wrap-text true :max-width 480}
                   :style (str "-fx-text-fill: " (color) "; -fx-font-size: " text-size ";")}]})
    {:fx/type :label :text "" :pref-width 0}))

(def ^:private max-named-cues 2)

(defn playing-list
  "\"A1 circle · A2 square · ♪ One More Time · +2\": the first max-named-cues of the
   playing grid cues (grid order), then shows (\"♪ \" title), then how many more; nil
   when nothing plays."
  ([cues] (playing-list cues nil))
  ([cues shows]
   (let [names (concat (for [{:keys [col row] :as cue} cues]
                         (str/trim (str (u/cell-label col row) " " (cue-chains/label cue))))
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
                              (fx/sub-ctx context show-subs/playing-shows))]
    {:fx/type status-item
     :id "status-playing"
     :label "Playing"
     :value text}
    {:fx/type :label :text "" :pref-width 0}))

(def ^:private frame-stat-items
  [[:render "Render" nil {:value-width 210}]
   [:outputs "Latency" :outputs-tooltip {:shrink? true}]])

(defn- spread-text
  [{:keys [avg-us p95-us max-us]}]
  (str (latency/ms-text avg-us) " ms (p95 " (latency/ms-text p95-us) ", max " (latency/ms-text max-us) ")"))

(defn- output-text
  [{:keys [label total queued-us]}]
  (str label " " (latency/ms-text (:avg-us total)) " ms"
       (when queued-us (str " +" (Math/round (/ (double queued-us) 1000.0)) " ms queued"))))

(defn- output-line
  [{:keys [label projectors sends-per-s total render-us frame-us send-us wait-us queued-us]}]
  (str label ", " projectors (if (= 1 projectors) " laser, " " lasers, ") (Math/round (double sends-per-s)) " sends/s: "
       (spread-text total) " = render " (latency/ms-text render-us) " + frame " (latency/ms-text frame-us)
       " + send " (latency/ms-text send-us) "; waited " (latency/ms-text wait-us) " ms for its laser's thread"
       (when queued-us (str "; " (latency/ms-text queued-us) " ms queued on the device"))))

(defn frame-stats-texts
  "{:render :outputs :outputs-tooltip} of the show clock's :frame-stats, in ms:
   the render, and each output driver's total with its device queue (its parts
   in the tooltip); :outputs nil while nothing sends; nil without stats."
  [{:keys [render outputs]}]
  (when render
    (cond-> {:render (spread-text render)}
      (seq outputs) (assoc :outputs (str/join " · " (map output-text outputs))
                           :outputs-tooltip (str/join "\n" (map output-line outputs))))))

(defn- show! [^Node node show?]
  (when (not= show? (.isVisible node))
    (.setVisible node show?)
    (.setManaged node show?)))

(defn- redraw-frame-stats!
  [^Pane box snapshot _]
  (let [texts (frame-stats-texts (:frame-stats snapshot))
        items (.getChildren box)]
    (show! box (some? texts))
    (doseq [[i [k _ tooltip-k]] (map-indexed vector frame-stat-items)]
      (let [^Pane item (.get items i)
            ^Labeled value (.get (.getChildren item) 1)
            text (get texts k)]
        (clock-view/set-text! value (str text))
        (when-let [^Tooltip tooltip (and tooltip-k (.getTooltip value))]
          (let [tip (str (get texts tooltip-k))]
            (when (not= tip (.getText tooltip))
              (.setText tooltip tip))))
        (show! item (some? text))))))

(defn frame-stats-status
  "How long a frame takes, drawn from the show clock's newest tick at most
   every show-time/frame-stats-interval-ms, never app state: the render, and
   each output driver's total; hidden while there are none."
  [_]
  {:fx/type clock-view/ext-clock-redraw
   :redraw! #'redraw-frame-stats!
   :every-ms show-time/frame-stats-interval-ms
   :desc {:fx/type :h-box
          :id "status-frame-stats"
          :spacing 16
          :visible false
          :managed false
          :children (mapv (fn [[k label _ opts]]
                            (merge {:fx/type status-item
                                    :id (str "status-frame-" (name k))
                                    :label label
                                    :value ""
                                    :monospace? true
                                    :size 11}
                                   opts))
                          frame-stat-items)}})

(defn output-health-text
  "The output's health while streaming: the slowest and fastest frame rate the
   projectors draw and how many fail; the toolbar's words while starting or updating, or
   retiring; nil while streaming is off."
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
  "The output's health (output-health-text): it gives way with the latency
   when the bar is too narrow (status-item's :shrink?), all of it and the
   errors in its tooltip."
  [{:keys [fx/context]}]
  (let [{:keys [errors] :as connection} (fx/sub-ctx context projector-subs/connection-status)
        text (output-health-text connection (:projectors (fx/sub-ctx context projector-subs/streaming-status)))]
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
   frame times and the output's health at the right."
  [_]
  {:fx/type :h-box
   :id "status-bar"
   :style (str "-fx-background-color: " (css/bg-surface) "; "
               "-fx-padding: 4 16; "
               "-fx-border-color: " (css/border-default) "; "
               "-fx-border-width: 1 0 0 0;")
   :spacing 24
   :alignment :center-left
   :children [{:fx/type notice-status}
              {:fx/type playing-status}
              {:fx/type :region :h-box/hgrow :always}
              {:fx/type frame-stats-status}
              {:fx/type output-health}
              {:fx/type project-status}]})
