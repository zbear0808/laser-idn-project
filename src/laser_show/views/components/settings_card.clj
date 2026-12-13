(ns laser-show.views.components.settings-card
  "The frame and title row a Settings tab section is drawn in."
  (:require [laser-show.css.core :as css]))

(defn card
  "A section's v-box (props merged in): its title, then header-right after
   a spacer, on the first row, then children (nil ones left out)."
  [props title header-right children]
  (merge {:fx/type :v-box
          :spacing 12
          :style (str "-fx-background-color: " (css/bg-primary) "; "
                      "-fx-padding: 16; "
                      "-fx-background-radius: 8; "
                      "-fx-border-color: " (css/border) "; "
                      "-fx-border-radius: 8; "
                      "-fx-border-width: 1;")}
         props
         {:children (into [{:fx/type :h-box
                            :spacing 8
                            :alignment :center-left
                            :children (into [{:fx/type :label
                                              :text title
                                              :style (str "-fx-font-size: 16; -fx-font-weight: bold; "
                                                          "-fx-text-fill: " (css/text-primary) ";")}]
                                            (when (seq header-right)
                                              (cons {:fx/type :region :h-box/hgrow :always} header-right)))}]
                          (remove nil?)
                          children)}))
