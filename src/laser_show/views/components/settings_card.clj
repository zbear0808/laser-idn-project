(ns laser-show.views.components.settings-card
  "The frame and title row a Settings tab section is drawn in.")

(defn card
  "A section's v-box (props merged in): its title, then header-right after
   a spacer, on the first row, then children (nil ones left out)."
  [props title header-right children]
  (merge {:fx/type :v-box
          :spacing 12
          :style-class ["card"]
          :padding 16}
         props
         {:children (into [{:fx/type :h-box
                            :spacing 8
                            :alignment :center-left
                            :children (into [{:fx/type :label
                                              :text title
                                              :style-class ["label" "header-primary"]}]
                                            (when (seq header-right)
                                              (cons {:fx/type :region :h-box/hgrow :always} header-right)))}]
                          (remove nil?)
                          children)}))
