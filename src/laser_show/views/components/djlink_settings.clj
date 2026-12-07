(ns laser-show.views.components.djlink-settings
  "Settings' CDJ network (Pro DJ Link) section (rekordbox plan R4): the
   switch, the connection's status and what went wrong, the decks on the
   network, and the latency setting. The connection is
   laser-show.input.djlink's; this shows [:config :djlink] and
   [:backend :djlink] through subs/djlink-status and subs/djlink-decks."
  (:require [cljfx.api :as fx]
            [laser-show.common.util :as u]
            [laser-show.css.core :as css]
            [laser-show.subs :as subs]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]))


(defn- status-text
  "The status line for the connection."
  [{:keys [state player-number devices simulated?]}]
  (cond
    simulated? "Simulated decks"
    (= :starting state) "Looking for CDJs…"
    (= :online state) (str "Connected as player " player-number " · "
                           (count devices) (if (= 1 (count devices)) " device" " devices"))
    (= :error state) "Not connected"
    :else "Off"))

(defn- status-color [{:keys [state simulated?]}]
  (cond
    (or simulated? (= :online state)) (css/green)
    (= :starting state) (css/orange)
    (= :error state) (css/red)
    :else (css/text-muted)))

(defn- note
  "A sentence under the status line (an error or a warning), or nothing."
  [id text color]
  (when text
    {:fx/type :label
     :id id
     :text text
     :wrap-text true
     :style (str "-fx-text-fill: " color "; -fx-font-size: 11;")}))


;; The deck table

(def ^:private columns
  "[key header] of the deck table, in order."
  [[:player "Player"] [:model "Model"] [:track "Track"] [:playing? "Playing"] [:master? "Master"]
   [:on-air? "On air"] [:quality "Position quality"] [:show "Show"]])

(defn- cell-text [row k]
  (let [v (get row k)]
    (if (boolean? v) (if v "Yes" "—") (str v))))

(defn- deck-table
  "The decks on the network, one row each (subs/djlink-decks), with any
   unsupported player's warning under the table."
  [{:keys [fx/context]}]
  (let [rows (fx/sub-ctx context subs/djlink-decks)]
    (if (empty? rows)
      {:fx/type :label
       :id "djlink-no-decks"
       :text "No decks on the network."
       :style (str "-fx-text-fill: " (css/text-muted) ";")}
      {:fx/type :v-box
       :spacing 6
       :children
       (into [{:fx/type :grid-pane
               :id "djlink-decks"
               :hgap 12
               :vgap 4
               :children
               (into (u/mapv-indexed (fn [i [_ header]]
                                         {:fx/type :label
                                          :grid-pane/row 0
                                          :grid-pane/column i
                                          :text header
                                          :style (str "-fx-text-fill: " (css/text-secondary) "; -fx-font-weight: bold;")})
                                       columns)
                     (for [[r {:keys [player driving?] :as row}] (map-indexed vector rows)
                           [i [k _]] (map-indexed vector columns)]
                       {:fx/type :label
                        :id (str "djlink-deck-" player "-" (name k))
                        :grid-pane/row (inc r)
                        :grid-pane/column i
                        :text (cell-text row k)
                        :style (str "-fx-text-fill: " (css/text-primary) ";"
                                    (when (and driving? (= :show k)) " -fx-font-weight: bold;"))}))}]
             (keep (fn [{:keys [player warning]}]
                     (note (str "djlink-deck-" player "-warning") warning (css/orange))))
             rows)})))


;; The section

(defn- latency-row
  [{:keys [latency-ms]}]
  {:fx/type :h-box
   :spacing 8
   :alignment :center-left
   :children [{:fx/type :label
               :text "Latency:"
               :style (str "-fx-text-fill: " (css/text-secondary) ";")}
              {:fx/type commit-field/commit-field
               :id "djlink-latency-field"
               :text (str (or latency-ms 0))
               :pref-width 70
               :on-commit (fn [typed]
                            (when-let [ms (parse-long (.trim ^String typed))]
                              {:event/type :djlink/set-latency :ms ms}))}
              {:fx/type :label
               :text "ms (positive: the lasers run later; -500 to 500)"
               :style (str "-fx-text-fill: " (css/text-muted) "; -fx-font-size: 10;")}]})

(defn djlink-settings-section
  "The CDJ network (Pro DJ Link) section of the Settings tab."
  [{:keys [fx/context]}]
  (let [{:keys [enabled? error warning simulated?] :as status} (fx/sub-ctx context subs/djlink-status)]
    {:fx/type :v-box
     :id "djlink-settings"
     :spacing 12
     :style (str "-fx-background-color: " (css/bg-primary) "; "
                 "-fx-padding: 16; "
                 "-fx-background-radius: 8; "
                 "-fx-border-color: " (css/border) "; "
                 "-fx-border-radius: 8; "
                 "-fx-border-width: 1;")
     :children
     (filterv some?
              [{:fx/type :h-box
                :spacing 8
                :alignment :center-left
                :children [{:fx/type :label
                            :text "CDJ network (Pro DJ Link)"
                            :style (str "-fx-font-size: 16; -fx-font-weight: bold; "
                                        "-fx-text-fill: " (css/text-primary) ";")}
                           {:fx/type :region :h-box/hgrow :always}
                           {:fx/type applied-value/applied-control
                            :property :selected
                            :address [:config :djlink :enabled?]
                            :value (boolean enabled?)
                            :on-change (fn [on?] {:event/type :djlink/set-enabled :enabled? on?})
                            :desc {:fx/type :check-box
                                   :id "djlink-enabled"
                                   :text "Connect"
                                   :style (str "-fx-text-fill: " (css/text-primary) ";")
                                   :tooltip {:fx/type :tooltip
                                             :text "Join the CDJs' network to see their decks. Needs a wired connection, and rekordbox closed on this computer."}}}]}
               {:fx/type :h-box
                :spacing 8
                :alignment :center-left
                :children [{:fx/type :circle
                            :radius 5
                            :fill (status-color status)}
                           {:fx/type :label
                            :id "djlink-status"
                            :text (status-text status)
                            :style (str "-fx-text-fill: " (css/text-primary) ";")}]}
               (note "djlink-error" error (css/red))
               (note "djlink-warning" warning (css/orange))
               (when simulated?
                 (note "djlink-simulated" "These decks are simulated (laser-show.input.djlink-sim): the CDJ network stays off until they stop." (css/text-muted)))
               {:fx/type deck-table}
               {:fx/type latency-row
                :latency-ms (:latency-ms status)}])}))
