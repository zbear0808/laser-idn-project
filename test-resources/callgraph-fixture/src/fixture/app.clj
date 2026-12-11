(ns fixture.app
  (:require [fixture.lib :as lib]
            [fixture.macros :refer [defslot defslot-named defthing]]))

(defthing settings {:a 1})

(defslot timing {:bpm 120})

(defslot-named playback {:playing false})

(defn- start []
  (lib/used 1))

(defn -main [& _]
  (start)
  (lib/countdown 3)
  (lib/expanding)
  ((requiring-resolve 'fixture.lib/resolved)))
