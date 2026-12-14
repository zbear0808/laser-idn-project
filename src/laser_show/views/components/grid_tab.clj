(ns laser-show.views.components.grid-tab
  "The cue and effects grid tabs' layout: header, row letters and cells, which grow with
   the tab, their labels too (cell-size, label-size). The cells are sized for 4 rows,
   and the rows under those scroll; each of a grid's :max-rows keeps a place of its own,
   so a row that comes or goes leaves the others where they are."
  (:require [cljfx.api :as fx]
            [laser-show.css.core :as css]
            [laser-show.views.components.measured :as measured]
            [laser-show.views.components.text :as text]))

(def ^:private gap
  4)

(def ^:private padding
  8)

(def ^:private letters-width
  24)

(def ^:private numbers-height
  22)

(def ^:private min-cell [64 48])

(def ^:private shown-rows 4)

(def ^:private scroll-bar-width 8)

(defn- rows-shown [rows]
  (min rows shown-rows))

(defn cell-size
  "[width height] of each cell of a cols × rows grid in width × height, labels included:
   4 rows share the height, the rest scroll (and the scroll bar takes its width); never
   taller than wide, nor under 64×48; [80 60] before layout."
  [cols rows width height]
  (if (and width height)
    (let [[min-w min-h] min-cell
          shown (rows-shown rows)
          bar (if (> rows shown) scroll-bar-width 0)
          share (fn [space n] (long (Math/floor (/ (double space) n))))
          w (max min-w (share (- width letters-width (* 2 padding) (* (dec cols) gap) bar) cols))
          h (-> (share (- height numbers-height (* 2 padding) (* (dec shown) gap)) shown)
                (min w)
                (max min-h))]
      [w h])
    [80 60]))

(defn label-size
  "Font size in px of a w × h cell's label: a sixth of its width (of the
   width a 4:3 cell of its height has, when it is wider), 12 to 16."
  [w h]
  (-> (min w (* 4/3 h)) double (/ 6.0) Math/round (max 12) (min 16)))

(defn- min-area-size
  [cols rows]
  (let [[w h] min-cell
        shown (rows-shown rows)]
    [(+ letters-width (* 2 padding) (* cols w) (* (dec cols) gap))
     (+ numbers-height (* 2 padding) (* shown h) (* (dec shown) gap))]))

(defn- font-style [px]
  (str "-fx-font-size: " px "px;"))

(defn- grid-row
  [{:keys [row cols cell-component size font-size]}]
  {:fx/type :h-box
   :spacing gap
   :children (vec
               (for [col (range cols)]
                 {:fx/type cell-component
                  :fx/key [col row]
                  :col col
                  :row row
                  :size size
                  :font-size font-size}))})

(defn- grid
  [{:keys [fx/context size-sub max-rows cell-component size font-size]}]
  (let [[cols rows] (fx/sub-ctx context size-sub)]
    {:fx/type :v-box
     :spacing gap
     :padding padding
     :alignment :center
     :children (vec
                 (for [row (range max-rows)
                       :let [shown? (< row rows)]]
                   {:fx/type :v-box
                    :fx/key row
                    :managed shown?
                    :visible shown?
                    :children (if shown?
                                [{:fx/type grid-row
                                  :row row
                                  :cols cols
                                  :cell-component cell-component
                                  :size size
                                  :font-size font-size}]
                                [])}))}))

(defn grid-header
  "The column numbers over the grid, each as wide as its column, or :column-component in
   each number's place. :size-sub is the grid's [cols rows] subscription (subs/grid-size,
   subs/effects-grid-size)."
  [{:keys [fx/context size-sub size font-size column-component]}]
  (let [[cols _] (fx/sub-ctx context size-sub)
        [w _] size]
    {:fx/type :h-box
     :spacing gap
     :padding {:left (+ letters-width padding) :right padding}
     :children (vec
                 (for [col (range cols)]
                   (if column-component
                     {:fx/type column-component
                      :col col
                      :id (str "grid-column-number-" col)
                      :width w
                      :height numbers-height
                      :font-size font-size}
                     {:fx/type :label
                      :id (str "grid-column-number-" col)
                      :text (str (inc col))
                      :min-width w
                      :pref-width w
                      :min-height numbers-height
                      :pref-height numbers-height
                      :alignment :center
                      :style-class ["label-secondary"]
                      :style (font-style font-size)})))}))

(defn grid-with-labels
  "The grid with its row letters, each as high as its row. :size-sub as for
   grid-header, :max-rows the most rows it can have (subs/max-cue-rows, effects-grid-rows)."
  [{:keys [fx/context size-sub max-rows cell-component size font-size]}]
  (let [[_cols rows] (fx/sub-ctx context size-sub)
        [_ h] size]
    {:fx/type :h-box
     :children [{:fx/type :v-box
                 :spacing gap
                 :padding {:top padding}
                 :children (vec
                             (for [row (range rows)]
                               {:fx/type :label
                                :id (str "grid-row-letter-" row)
                                :text (str (char (+ 65 row)))
                                :pref-width letters-width
                                :min-height h
                                :pref-height h
                                :alignment :center
                                :style-class ["label-secondary"]
                                :style (font-style font-size)}))}
                {:fx/type grid
                 :size-sub size-sub
                 :max-rows max-rows
                 :cell-component cell-component
                 :size size
                 :font-size font-size}]}))

(defn- grid-area
  [{:keys [fx/context size-sub max-rows cell-component column-component width height]}]
  (let [[cols rows] (fx/sub-ctx context size-sub)
        [w h :as size] (cell-size cols rows width height)
        font-size (label-size w h)
        [min-width min-height] (min-area-size cols rows)]
    {:fx/type :v-box
     :id "grid-area"
     :min-width min-width
     :min-height min-height
     :children [{:fx/type grid-header
                 :size-sub size-sub
                 :size size
                 :font-size font-size
                 :column-component column-component}
                {:fx/type :scroll-pane
                 :id "grid-scroll"
                 :v-box/vgrow :always
                 :fit-to-width true
                 :hbar-policy :never
                 :vbar-policy :as-needed
                 :style-class ["scroll-pane-base"]
                 :style "-fx-padding: 0; -fx-background-insets: 0;"
                 :content {:fx/type grid-with-labels
                           :size-sub size-sub
                           :max-rows max-rows
                           :cell-component cell-component
                           :size size
                           :font-size font-size}}]}))

(defn generic-grid-tab
  "A grid tab: its header, hint, :empty-hint line and cells, as many as
   :size-sub ([cols rows], subs/grid-size or subs/effects-grid-size) says, of :max-rows."
  [{:keys [size-sub max-rows cell-component column-component header-text hint-text empty-hint header-extra]}]
  {:fx/type :v-box
   :style (str "-fx-background-color: " (css/bg-primary) ";")
   :padding 16
   :spacing 8
   :children [(cond-> {:fx/type :label
                       :text header-text
                       :style "-fx-text-fill: white; -fx-font-size: 16; -fx-font-weight: bold;"}
                header-extra (as-> title {:fx/type :h-box
                                          :alignment :center-left
                                          :spacing 12
                                          :children [title
                                                     {:fx/type :region :h-box/hgrow :always}
                                                     header-extra]}))
              {:fx/type :label
               :id "grid-hint"
               :text hint-text
               :style (str "-fx-text-fill: " (css/text-muted) "; -fx-font-size: 11;")}
              (text/optional-label empty-hint {:id "grid-empty-hint"
                                               :style (str "-fx-text-fill: " (css/text-secondary) "; -fx-font-size: 11;")})
              {:fx/type measured/measured
               :v-box/vgrow :always
               :desc {:fx/type grid-area
                      :size-sub size-sub
                      :max-rows max-rows
                      :cell-component cell-component
                      :column-component column-component}}]})
