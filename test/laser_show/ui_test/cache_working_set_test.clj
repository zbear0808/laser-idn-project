(ns laser-show.ui-test.cache-working-set-test
  "The app's subscription cache (state.core/cache-factory) keeps what a
   render of the Grid tab with both chain editors open looks up (reactivity
   plan 36). Each render looks up every subscription and function component
   on screen; a cache that drops part of that each time runs those view
   bodies again for any change. The two-generation cache keeps a working
   set while it is at most half a generation
   (state.subscription-cache-test), which this checks the measured one is.
   Here a change no view reads runs no body, and another cell's rename
   only that cell's."
  (:require [cljfx.lifecycle :as lifecycle]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.subscription-cache :as subscription-cache]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- working-set
  []
  (let [ctx @(state/get-context-atom)
        generation (:cljfx.context/generation ctx)]
    (count (filter #(= generation (:cljfx.context/generation (val %)))
                   (seq @(:cljfx.context/*cache ctx))))))

(defn- showing? [title]
  (some #(and % (str/starts-with? % title)) (ui/window-titles)))

(deftest the-grid-and-both-editors-fit-in-half-the-cache-test
  (let [ran (atom [])
        call-context-fn @#'lifecycle/call-context-fn]
    (with-redefs-fn {#'lifecycle/call-context-fn (fn [context desc]
                                                   (swap! ran conj desc)
                                                   (call-context-fn context desc))}
      (fn []
        (app/start-test!)
        (ui/sync-fx!)
        (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
        (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 3})
        (ui/wait-for! #(and (showing? "Cue Chain Editor") (showing? "Effects Chain")))
        (let [render! (fn [f & args]
                        (reset! ran [])
                        (apply events/write-state! f args)
                        (ui/sync-fx!)
                        @ran)
              unrelated! #(count (render! assoc ::unrelated %))]
          (loop [n 0]
            (when (and (< n 10) (pos? (unrelated! n)))
              (recur (inc n))))
          (testing "five changes no view reads: no view body runs"
            (is (= [0 0 0 0 0] (mapv unrelated! (range 10 15)))))
          (testing "a render looks up at most half a generation, which every rotation keeps"
            (let [n (working-set)]
              (is (< 500 n) "the Grid's and both editors' views and subscriptions")
              (is (<= (* 2 n) subscription-cache/generation-size) (str n " entries"))))
          (testing "another cell's rename: only that cell's views run"
            (let [descs (render! assoc-in [:chains :cue-chains [3 0] :name] "Renamed")]
              (is (= #{[3 0]} (into #{} (map (juxt :col :row)) descs))))))))))
