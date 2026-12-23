(ns laser-show.dev.reload-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.tools.namespace.find :as ns-find]
            [clojure.tools.namespace.parse :as ns-parse]
            [laser-show.dev.reload :as reload]
            [laser-show.events.core :as events]))

(deftest every-namespace-comes-after-what-it-requires-test
  (let [order (reload/discover-namespaces)
        position (zipmap order (range))
        edges (for [decl (ns-find/find-ns-decls-in-dir (io/file "src"))
                    dep (ns-parse/deps-from-ns-decl decl)
                    :let [ns-sym (ns-parse/name-from-ns-decl decl)]
                    :when (and (position ns-sym) (position dep))]
                [ns-sym dep])]
    (is (< 100 (count edges)) "the app's namespaces require each other")
    (is (= (count order) (count position)) "each once")
    (is (empty? (remove (fn [[ns-sym dep]] (< (position dep) (position ns-sym))) edges)))
    (is (not-any? #(str/starts-with? (str %) "laser-show.state") order) "app state survives")))

(deftest a-namespace-that-does-not-load-fails-the-reload-test
  (let [sent (atom [])
        reload! (fn [namespaces]
                  (reset! sent [])
                  (with-redefs [reload/discover-namespaces (constantly namespaces)
                                events/dispatch! #(swap! sent conj (:event/type %))]
                    (reload/reload-app-code!)))]
    (testing "the others still load, and the UI still renders again"
      (is (= {:success? false :failed '[laser-show.no-such-ns laser-show.nor-this]
              :error "Could not reload laser-show.no-such-ns, laser-show.nor-this"}
             (reload! '[laser-show.no-such-ns laser-show.status.words laser-show.nor-this])))
      (is (= [:registries/published :dev/reloaded] @sent)))
    (is (= {:success? true :reloaded-count 1} (reload! '[laser-show.status.words])))))
