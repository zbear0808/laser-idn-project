(ns laser-show.views.components.wrap-row
  "wrap-row, a :flow-pane whose preferred width is its children side by side
   on one row. A FlowPane's own preferred width is its wrap length, so in an
   HBox it wraps even when the HBox has room; this one keeps one row while
   it fits, and wraps onto more rows only when the HBox gives it less."
  (:require [cljfx.composite :as composite]
            [cljfx.fx.flow-pane :as fx.flow-pane])
  (:import [javafx.geometry Insets]
           [javafx.scene Node]
           [javafx.scene.layout FlowPane]))

(defn- one-row-width
  ^double [^FlowPane pane]
  (let [kids (filterv #(.isManaged ^Node %) (.getChildren pane))
        ^Insets insets (.getInsets pane)]
    (+ (.getLeft insets)
       (.getRight insets)
       (reduce + 0.0 (map #(.snapSizeX pane (.prefWidth ^Node % -1.0)) kids))
       (* (.snapSpaceX pane (.getHgap pane)) (max 0 (dec (count kids)))))))

(def wrap-row
  "The cljfx type: takes every :flow-pane prop."
  (composite/lifecycle
   {:props fx.flow-pane/props
    :args []
    :ctor (fn []
            (proxy [FlowPane] []
              (computePrefWidth [_height]
                (one-row-width this))))}))
