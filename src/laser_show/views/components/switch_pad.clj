(ns laser-show.views.components.switch-pad
  "The switch pad of the pattern pads and STEP: a label that takes the
   press, never the focus, :large (name, state, keys) or :small, the strip
   and row that hold them, and a waiting pad's blink (redraw-blink!).
   Classes and widths are the caller's."
  (:require [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.clock-view :as clock-view])
  (:import [javafx.scene Node]))

(def ^:private blink-half-ns
  125000000)

(defn redraw-blink!
  "A pad a switch waits for (pending?) blinks at 4 Hz from the newest
   tick's time; with no tick, or a stale one (no clock), it stays lit."
  [^Node node snapshot pending?]
  (let [tick (clock-view/fresh-tick snapshot)]
    (clock-view/blink! node (and pending? tick (odd? (quot (long (:at-ns tick)) blink-half-ns))))))

(defn- pending-text
  [pending]
  (if (= :bar pending) "next bar" "next beat"))

(defn state-text
  "A large pad's state line: waiting, now, on the bar or blank."
  [{:keys [active? pending bar?]}]
  (cond
    pending (pending-text pending)
    active? "now"
    bar? "on the bar"
    :else ""))

(defn small-text
  "A small pad's text: \"● name\" in use, \"name ◌\" waiting."
  [{:keys [name active? pending]}]
  (cond active? (str "● " name) pending (str name " ◌") :else name))

(defn bar-item
  "The pad node-id's Switch on the bar item, applied at address."
  [node-id address bar? on-change]
  {:fx/type applied-value/applied-control
   :property :selected
   :address address
   :value bar?
   :on-change on-change
   :desc {:fx/type :check-menu-item
          :id (str node-id "-bar")
          :text "Switch on the bar"}})

(defn shell
  "The pad's label, pressed by mouse or touch."
  [{:keys [id classes pointer menu]}]
  {:fx/type :label
   :id id
   :focus-traversable false
   :pick-on-bounds true
   :style-class classes
   :on-mouse-pressed pointer
   :on-touch-pressed pointer
   :context-menu menu})

(defn large
  "desc as a large pad, [min-width pref-width] wide, showing children."
  [desc [min-width pref-width] children]
  (assoc desc
         :min-width min-width
         :pref-width pref-width
         :max-width Double/MAX_VALUE
         :min-height 64
         :alignment :center
         :content-display :graphic-only
         :graphic {:fx/type :v-box
                   :alignment :center
                   :spacing 2
                   :mouse-transparent true
                   :children children}))

(defn small
  "desc as a small pad showing text."
  [desc text]
  (assoc desc :min-width :use-pref-size :text text))

(defn strip
  "The Grid tab's strip: label, then pads; a flow pane with flow?. Hidden
   while not shown?."
  [{:keys [id label shown? flow? pads]}]
  (merge (if flow?
           {:fx/type :flow-pane :hgap 6 :vgap 4}
           {:fx/type :h-box :spacing 6})
         {:id id
          :alignment :center-right
          :visible shown?
          :managed shown?
          :children (if shown?
                      (into [{:fx/type :label :text label :style-class ["label" "switch-pad-strip-label"]}] pads)
                      [])}))

(defn row
  "The Perform tab's row: title over pads sharing the width. Always there,
   hidden while not shown?, so the tab never remakes its nodes."
  [{:keys [id title shown? spacing pads]}]
  {:fx/type :v-box
   :id id
   :spacing 6
   :visible shown?
   :managed shown?
   :children (if shown?
               [{:fx/type :label :text title :style-class ["label" "switch-pad-row-title"]}
                {:fx/type :h-box
                 :spacing spacing
                 :children (mapv #(assoc % :h-box/hgrow :always) pads)}]
               [])})
