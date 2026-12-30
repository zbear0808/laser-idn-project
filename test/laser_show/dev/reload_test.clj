(ns laser-show.dev.reload-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.tools.namespace.dependency :as ns-dep]
            [clojure.tools.namespace.find :as ns-find]
            [clojure.tools.namespace.parse :as ns-parse]
            [laser-show.css.reload :as css-reload]
            [laser-show.dev.reload :as reload]
            [laser-show.events.core :as events]
            [laser-show.test-support.files :as test-files]))

(defn- src-graph []
  (reload/dependency-graph (io/file "src")))

(defn- loaded-too-early
  [order]
  (let [position (zipmap order (range))
        edges (for [decl (ns-find/find-ns-decls-in-dir (io/file "src"))
                    dep (ns-parse/deps-from-ns-decl decl)
                    :let [ns-sym (ns-parse/name-from-ns-decl decl)]
                    :when (and (position ns-sym) (position dep))]
                [ns-sym dep])]
    {:edges (count edges)
     :early (remove (fn [[ns-sym dep]] (< (position dep) (position ns-sym))) edges)}))

(deftest every-namespace-comes-after-what-it-requires-test
  (let [graph (src-graph)
        order (:namespaces (reload/reload-plan graph (ns-dep/nodes graph)))
        {:keys [edges early]} (loaded-too-early order)]
    (is (< 100 edges) "the app's namespaces require each other")
    (is (= (count order) (count (set order))) "each once")
    (is (empty? early))
    (is (not-any? #(str/starts-with? (str %) "laser-show.state") order) "app state survives"))
  (testing "Reload Styles: a colour before the styles made from it"
    (let [order (css-reload/css-namespaces)
          {:keys [edges early]} (loaded-too-early order)]
      (is (some #{'laser-show.css.theme} order))
      (is (< 10 edges))
      (is (empty? early)))))

(deftest a-namespace-that-does-not-load-fails-the-reload-test
  (let [sent (atom [])
        reload! (fn [namespaces]
                  (reset! sent [])
                  (with-redefs [reload/current-plan (constantly {:namespaces namespaces})
                                events/dispatch! #(swap! sent conj (:event/type %))]
                    (reload/reload-app-code!)))]
    (testing "the others still load, and the UI still renders again"
      (is (= {:success? false :failed '[laser-show.no-such-ns laser-show.nor-this]
              :error "Could not reload laser-show.no-such-ns, laser-show.nor-this"}
             (reload! '[laser-show.no-such-ns laser-show.status.words laser-show.nor-this])))
      (is (= [:registries/published :dev/reloaded] @sent)))
    (is (= {:success? true :reloaded-count 1} (reload! '[laser-show.status.words])))))

(deftest a-plan-reloads-what-changed-or-asks-for-a-restart-test
  (let [graph (src-graph)
        plan #(reload/reload-plan graph %)]
    (is (= {:namespaces [] :restart-for []} (plan #{})))
    (let [{:keys [namespaces restart-for]} (plan '#{laser-show.views.status-bar})]
      (is (= [] restart-for))
      (is (= 'laser-show.views.status-bar (first namespaces)) "then what depends on it")
      (is (some #{'laser-show.views.root} namespaces))
      (is (not-any? '#{laser-show.animation.frame laser-show.idn.stream} namespaces)))
    (doseq [core '[laser-show.animation.frame laser-show.idn.stream laser-show.animation.types laser-show.state.core]]
      (is (= [core] (:restart-for (plan #{core 'laser-show.views.status-bar}))) (str core)))))

(deftest a-style-reload-leaves-the-views-that-use-it-to-reload-app-test
  (test-files/with-temp-dir "reload-styles"
    (fn [dir]
      (let [edited (doto (io/file dir "theme.clj") (spit ""))
            planned? #(boolean (some #{'laser-show.views.status-bar} (:namespaces (reload/current-plan))))]
        (with-redefs [reload/source-files (constantly {'laser-show.css.theme edited})
                      events/dispatch! (constantly nil)]
          (is (planned?) "it copies a colour as it loads")
          (is (= {:success? true :reloaded-count 1} (css-reload/reload-all-styles!)))
          (is (planned?) "still, after Reload Styles")
          (with-redefs [reload/current-plan (constantly {:namespaces '[laser-show.css.theme]})]
            (reload/reload-app-code!))
          (is (not (planned?)) "until Reload App Code loads it"))))))

(deftest a-restart-reloads-nothing-test
  (let [sent (atom [])]
    (with-redefs [reload/current-plan (constantly {:namespaces '[laser-show.no-such-ns]
                                                   :restart-for '[laser-show.animation.frame]})
                  events/dispatch! #(swap! sent conj %)]
      (is (= {:success? false :restart-for '[laser-show.animation.frame]
              :error "Restart the app to load laser-show.animation.frame"}
             (reload/reload-app-code!)))
      (is (= [] @sent)))))

(deftest a-file-has-changed-when-written-after-its-load-test
  (test-files/with-temp-dir "reload"
    (fn [dir]
      (let [file (doto (io/file dir "a.clj") (spit "") (.setLastModified 5000))]
        (is (= '#{a} (reload/changed-since-load {'a file} {} 4000)) "since the app started")
        (is (= #{} (reload/changed-since-load {'a file} '{a 6000} 4000)) "loaded since")
        (is (= '#{a} (reload/changed-since-load {'a file} '{a 4500} 6000)) "written again")))))
