(ns laser-show.views.components.visual-editors.timeline.add-automation
  "\"Add automation\": the menu of what could move an effect and doesn't yet (poses, a curve or
   a wave for each value: timeline.poses/addable), on a clip effect's timeline row and on every
   effect's card. Each choice adds it and opens its lane; :shows are curves no lane shows now."
  (:require [laser-show.timeline.poses :as poses]))

(def ^:private most-in-a-row 4)

(defn- section
  [id label items]
  (cond
    (empty? items) []
    (<= (count items) (long most-in-a-row)) (mapv (fn [item] (update item :text #(str label " " %))) items)
    :else [{:fx/type :menu :id id :text label :items items}]))

(defn- item
  [id text event]
  {:fx/type :menu-item :id id :text text :on-action event})

(defn- curve-event
  [{:keys [show-id effect clip-id track-id]} k]
  (merge {:show-id show-id :effect-instance-id (:id effect) :param-key k}
         (if clip-id
           {:event/type :timeline/edit-envelope :clip-id clip-id}
           {:event/type :timeline/automate-track-param :track-id track-id})))

(defn- choices
  [{:keys [id show-id effect clip-id owner-id shows] :as props}]
  (let [{:keys [poses? curves waves]} (poses/addable effect)
        item-id (fn [kind k] (str id "-" (when kind (str kind "-")) (name k)))]
    (into []
          cat
          [(when (and clip-id poses?)
             [(item (str id "-poses") "Poses (all values together)"
                    {:event/type :timeline/add-pose :show-id show-id :clip-id clip-id :effect-instance-id (:id effect)})])
           (section (str id "-curves") "Curve for"
                    (mapv (fn [{:keys [key label]}] (item (item-id nil key) label (curve-event props key))) curves))
           (when clip-id
             (section (str id "-waves") "Wave for"
                      (mapv (fn [{:keys [key label]}]
                              (item (item-id "wave" key) label
                                    {:event/type :timeline/set-wave :show-id show-id :clip-id clip-id :owner-id owner-id
                                     :effect-instance-id (:id effect) :param-key key :on? true}))
                            waves)))
           (section (str id "-shows") "Show"
                    (mapv (fn [{:keys [key label]}] (item (item-id "show" key) label (curve-event props key))) shows))])))

(defn add-menu
  "The menu button :id for :effect of show :show-id, on clip :clip-id (its :owner-id the item
   holding it) or track :track-id. :shows [spec …] can be shown again; :more items come after;
   :blocked, why nothing can be added now, or nil."
  [{:keys [id text style-class more blocked] :as props}]
  (let [items (cond-> (if blocked [] (choices props))
                (seq more) (into more))]
    {:fx/type :menu-button
     :id id
     :text text
     :style-class style-class
     :focus-traversable false
     :min-width :use-pref-size
     :disable (empty? items)
     :tooltip {:fx/type :tooltip :text (cond blocked blocked
                                             (:clip-id props) "Add automation: poses, a curve or a wave"
                                             :else "Add automation: a curve for one of its values")}
     :items items}))
