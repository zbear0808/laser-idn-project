(require 'laser-show.app)
(laser-show.app/start-test!)
(wait-for main-window 20000)

(defn size! [w width height]
  (let [p (promise)]
    (javafx.application.Platform/runLater #(do (.setWidth w (double width)) (.setHeight w (double height)) (deliver p true)))
    @p (Thread/sleep 400)))

(defn tour-shot! [target base]
  (Thread/sleep 350)
  (shot! target (str "ux-tour/" base)))

(let [w (main-window)] [(.getWidth w) (.getHeight w)])
