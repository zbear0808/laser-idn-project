(ns laser-show-test-addon.sample.helper
  "Required by the sample driver on its first frame, not when it loads.
   It reads the frame through laser-show.output.api, as an add-on must."
  (:require [laser-show.output.api :as api]))

(defn describe [frame]
  (str (api/point-count frame) " points"))
