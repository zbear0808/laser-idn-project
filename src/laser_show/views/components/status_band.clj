(ns laser-show.views.components.status-band
  "The band under the toolbar, on every tab: the show's state in a word, why, how many
   lasers stream, and at the right a waiting learn, the show lock (status.band) and the
   problems list (status.problems). When it is narrow only the why gives way, all of it
   in its tooltip."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.status.words :as words]
            [laser-show.subs :as subs]
            [laser-show.subs.status :as status-subs]
            [laser-show.views.components.text :as text]))

(def ^:private height 28)
(def ^:private perform-height 34)
(def ^:private list-width 620)

(defn- dot
  [{:keys [state]}]
  {:fx/type :region
   :id "streaming-indicator"
   :min-width 10 :pref-width 10 :max-width 10
   :min-height 10 :pref-height 10 :max-height 10
   :style-class ["status-indicator"
                 (case state
                   :streaming "status-indicator-connected"
                   (:starting :mixed :stopping) "status-indicator-connecting"
                   (:stopped :idle) "status-indicator-off"
                   "status-indicator-disconnected")]})

(defn- why
  [{:keys [text tooltip action]}]
  (text/optional-label text (cond-> {:id "status-band-text"
                                     :min-width 0
                                     :style-class (cond-> ["label" "status-band-said"] action (conj "status-band-link"))
                                     :tooltip {:fx/type :tooltip :text (str tooltip) :wrap-text true :max-width 480}}
                              action (assoc :on-mouse-clicked action))))

(defn- learn-chip
  [{:keys [learn]}]
  (let [{:keys [text cancel]} learn]
    {:fx/type :h-box
     :id "status-band-learn-chip"
     :spacing 4
     :alignment :center-left
     :min-width :use-pref-size
     :max-height :use-pref-size
     :visible (some? learn)
     :managed (some? learn)
     :style-class ["status-band-chip" "status-band-attention"]
     :children [{:fx/type :label
                 :id "status-band-learn"
                 :text (str text)
                 :min-width :use-pref-size}
                (cond-> {:fx/type :button
                         :id "status-band-learn-cancel"
                         :text "✕"
                         :min-width :use-pref-size
                         :focus-traversable false
                         :style-class ["button" "status-band-cancel"]
                         :tooltip {:fx/type :tooltip :text "Stop learning"}}
                  cancel (assoc :on-action cancel))]}))

(defn- row-line
  [text style-class]
  {:fx/type :label
   :text text
   :wrap-text true
   :min-height :use-pref-size
   :max-width Double/MAX_VALUE
   :style-class ["label" style-class]})

(defn- kept-at
  [{:keys [at-ms count]}]
  (str (words/clock-text at-ms) (when (< 1 count) (str " ×" count))))

(defn- slug
  [& parts]
  (str/lower-case (str/join "-" (remove str/blank? (mapcat #(str/split (str %) #"[^A-Za-z0-9]+") parts)))))

(defn- problem-row
  [{:keys [row]}]
  (let [{:keys [id level text fix raw actions at-ms]} row
        more (str/join "  " (remove str/blank? [fix raw]))
        node-id (slug "problem" id)]
    {:fx/type :h-box
     :id node-id
     :spacing 8
     :pref-width list-width
     :alignment :top-left
     :style-class ["problem-row"]
     :children (-> [{:fx/type :region
                     :min-width 8 :pref-width 8 :max-width 8
                     :min-height 8 :pref-height 8 :max-height 8
                     :style-class ["status-indicator" (case level
                                                        :error "status-indicator-disconnected"
                                                        :warning "status-indicator-connecting"
                                                        "status-indicator-off")]}
                    {:fx/type :v-box
                     :h-box/hgrow :always
                     :children (cond-> [(row-line text "problem-text")]
                                 (seq more) (conj (row-line more "problem-more")))}]
                   (into (when at-ms
                           [{:fx/type :label :text (kept-at row) :min-width :use-pref-size :style-class ["label" "problem-more"]}]))
                   (into (map (fn [{:keys [label event]}]
                                {:fx/type :button :id (slug node-id label) :text label :min-width :use-pref-size
                                 :style-class ["button" "compact"] :on-action event}))
                         actions)
                   (into (when at-ms
                           [{:fx/type :button :id (str node-id "-dismiss") :text "✕" :min-width :use-pref-size
                             :style-class ["button" "compact" "problem-dismiss"]
                             :tooltip {:fx/type :tooltip :text "Dismiss"}
                             :on-action {:event/type :problems/dismiss :id id}}])))}))

(defn- list-item
  [k content]
  {:fx/type :custom-menu-item
   :fx/key k
   :style-class ["menu-item" "problem-item"]
   :content content})

(defn- problems-button
  [{:keys [fx/context]}]
  (let [{:keys [text tone rows]} (fx/sub-ctx context status-subs/problem-list)]
    {:fx/type :menu-button
     :id "problems-chip"
     :text text
     :min-width :use-pref-size
     :focus-traversable false
     :style-class ["menu-button" "status-band-chip" (str "status-band-" (name tone))]
     :items (cond-> (mapv (fn [row] (list-item (:id row) {:fx/type problem-row :row row})) rows)
              (empty? rows) (conj (list-item :none (row-line "Nothing is wrong that this app can see." "problem-more")))
              (some :at-ms rows) (conj (list-item :clear {:fx/type :h-box
                                                          :pref-width list-width
                                                          :alignment :center-right
                                                          :children [{:fx/type :button
                                                                      :id "problems-clear"
                                                                      :text "Clear all"
                                                                      :style-class ["button" "compact"]
                                                                      :on-action {:event/type :problems/clear-all}}]})))}))

(defn status-band
  "The status band (see the namespace), larger on Perform."
  [{:keys [fx/context]}]
  (let [{:keys [tone word lock? learn errors] connection :dot :as said} (fx/sub-ctx context status-subs/status-band)
        perform? (= :perform (fx/sub-ctx context subs/active-tab))
        tall (if perform? perform-height height)]
    {:fx/type :h-box
     :id "status-band"
     :spacing 12
     :alignment :center-left
     :min-height tall :pref-height tall :max-height tall
     :style-class (cond-> ["status-band" (str "status-band-" (name tone))]
                    perform? (conj "status-band-large"))
     :children [{:fx/type dot :state connection}
                {:fx/type :label
                 :id "status-band-word"
                 :text word
                 :min-width :use-pref-size
                 :style-class ["label" "status-band-said" "status-band-word"]}
                {:fx/type why :text (:text said) :tooltip (:tooltip said) :action (:action said)}
                (cond-> {:fx/type :label
                         :id "streaming-status-label"
                         :text (:count said)
                         :min-width :use-pref-size
                         :style-class ["label" "status-band-count"]}
                  (seq errors) (assoc :tooltip {:fx/type :tooltip :text (str/join "\n" errors)}))
                {:fx/type :hyperlink
                 :id "streaming-projectors-link"
                 :text "Projectors…"
                 :min-width :use-pref-size
                 :style-class "toolbar-link"
                 :focus-traversable false
                 :visible (= :idle connection)
                 :managed (= :idle connection)
                 :on-action {:event/type :ui/set-active-tab :tab-id :projectors}}
                {:fx/type :region :h-box/hgrow :always}
                {:fx/type learn-chip :learn learn}
                {:fx/type :label
                 :id "status-band-lock"
                 :text "SHOW LOCK"
                 :min-width :use-pref-size
                 :visible lock?
                 :managed lock?
                 :style-class ["label" "status-band-chip" "status-band-lock"]}
                {:fx/type problems-button}]}))
