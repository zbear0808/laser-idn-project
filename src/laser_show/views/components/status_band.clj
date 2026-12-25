(ns laser-show.views.components.status-band
  "The band under the toolbar, on every tab: the show's state in a word, why, how many
   lasers stream, and at the right a waiting learn and the show lock (status.band). When
   it is narrow only the why gives way, all of it in its tooltip."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.subs :as subs]
            [laser-show.subs.status :as status-subs]
            [laser-show.views.components.text :as text]))

(def ^:private height 28)
(def ^:private perform-height 34)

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
                 :style-class ["label" "status-band-chip" "status-band-lock"]}]}))
