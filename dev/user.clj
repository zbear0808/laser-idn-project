(ns user
  "REPL helpers: (start) and (stop) the app, CSS hot reload (watch-styles!,
   reload-styles!), the cljfx dev tools (help, help-ui, explain-desc; the :dev
   alias, docs/CLJFX_DEV_TOOLS.md), profiler-ui (docs/PROFILING.md) and
   save-state-debug!."
  (:require [clojure.tools.namespace.find :as ns-find]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(defonce ^:private !app-started? (atom false))

(defn start
  "Start the laser show application."
  []
  (if @!app-started?
    (println "⚠️  App already started. Use (stop) first to restart.")
    (do
      (println "\n🚀 Starting Laser Show...")
      
      (require 'laser-show.app)
      ((resolve 'laser-show.app/start!))
      
      (reset! !app-started? true)
      
      (println "\n✅ Ready!")
      (println "   Use (watch-styles!) for CSS hot-reload"))))

(defn stop
  "Stop the application."
  []
  (println "\n🛑 Stopping...")
  
  (when @!app-started?
    (try
      (require 'laser-show.app)
      ((resolve 'laser-show.app/stop!))
      (catch Exception e
        (println "⚠️  Error stopping app:" (.getMessage e))))
    (reset! !app-started? false))
  
  (println "✅ Stopped."))

(defonce ^:private !style-watches (atom #{}))

(defn- discover-style-vars
  []
  (let [src-dir (io/file "src")
        css-namespaces (->> (ns-find/find-namespaces-in-dir src-dir)
                            (filter #(str/starts-with? (str %) "laser-show.css."))
                            (remove #{'laser-show.css.reload 'laser-show.css.core}))
        ]
    (doseq [ns-sym css-namespaces]
      (try (require ns-sym) (catch Exception _)))
    (->> css-namespaces
         (mapcat (fn [ns-sym]
                   (when-let [ns-obj (find-ns ns-sym)]
                     (->> (ns-publics ns-obj)
                          vals
                          (filter (fn [v]
                                    (when-let [val (try @v (catch Exception _ nil))]
                                      (and (map? val)
                                           (contains? val :cljfx.css/url))))))))))))

(defn watch-styles!
  "Hot-reload CSS: watch every laser-show.css.* var with a :cljfx.css/url, and
   when one is re-evaluated dispatch :dev/reloaded {:kind :styles}, so the app
   re-renders with the new stylesheet. unwatch-styles! stops it."
  []
  (when-not @!app-started?
    (println "⚠️  App not started. Call (start) first.")
    (throw (ex-info "App must be started before watching styles" {})))
  
  (let [style-vars (discover-style-vars)]
    (doseq [v style-vars]
      (add-watch v ::style-reload
                 (fn [_ _ old-val new-val]
                   (when (not= old-val new-val)
                     (let [url (:cljfx.css/url new-val)]
                       (if url
                         (do
                           (println "🎨 Style updated:" (symbol v))
                           ((requiring-resolve 'laser-show.events.core/dispatch!)
                            {:event/type :dev/reloaded :kind :styles}))
                         (println "⚠️  Warning: No :cljfx.css/url in" (symbol v)))))))
      (swap! !style-watches conj v))
    
    (println "👁️  Watching" (count @!style-watches) "style var(s) for hot-reload")
    (println "   Edit any CSS file and eval the (def ...) form to update styles instantly!")))

(defn unwatch-styles!
  "Stop watching style vars for hot-reload."
  []
  (doseq [v @!style-watches]
    (remove-watch v ::style-reload))
  (reset! !style-watches #{})
  (println "👁️  Stopped watching styles"))

(defn reload-styles!
  "Reload every stylesheet now, as after editing a colour another style
   derives from; needs no watch-styles!."
  []
  (println "🎨 Reloading all CSS...")
  
  (if @!app-started?
    (do
      (require 'laser-show.css.reload)
      (let [result ((resolve 'laser-show.css.reload/reload-all-styles!))]
        (if (:success? result)
          (println "✅ All CSS reloaded!")
          (println "⚠️  Error reloading CSS:" (:error result)))))
    (println "⚠️  App not started. Call (start) first.")))

(defn help
  "cljfx's docs: (help) lists the types, (help :label) a type's props,
   (help :label :text) one prop. Needs the :dev alias."
  ([]
   (if-let [help-fn (try (requiring-resolve 'cljfx.dev/help) (catch Exception _ nil))]
     (help-fn)
     (println "⚠️  cljfx.dev not available. Start REPL with: clj -M:dev")))
  ([type-kw]
   (if-let [help-fn (try (requiring-resolve 'cljfx.dev/help) (catch Exception _ nil))]
     (help-fn type-kw)
     (println "⚠️  cljfx.dev not available. Start REPL with: clj -M:dev")))
  ([type-kw prop-kw]
   (if-let [help-fn (try (requiring-resolve 'cljfx.dev/help) (catch Exception _ nil))]
     (help-fn type-kw prop-kw)
     (println "⚠️  cljfx.dev not available. Start REPL with: clj -M:dev"))))

(defn help-ui
  "Open cljfx.dev's searchable window of every type and its props. Needs the
   :dev alias."
  []
  (if-let [help-ui-fn (try (requiring-resolve 'cljfx.dev/help-ui) (catch Exception _ nil))]
    (help-ui-fn)
    (println "⚠️  cljfx.dev not available. Start REPL with: clj -M:dev")))

(defn explain-desc
  "Validate a cljfx description and print what's wrong with it, e.g.
   (explain-desc {:fx/type :label :text 123}). Needs the :dev alias."
  [desc]
  (if-let [explain-fn (try (requiring-resolve 'cljfx.dev/explain-desc) (catch Exception _ nil))]
    (explain-fn desc)
    (println "⚠️  cljfx.dev not available. Start REPL with: clj -M:dev")))

(defn profiler-ui
  "Serve clj-async-profiler's web UI at http://localhost:<port> (default 8080),
   to browse and compare the flamegraphs it saved (docs/PROFILING.md)."
  ([]
   (profiler-ui 8080))
  ([port]
   ((requiring-resolve 'clj-async-profiler.core/serve-ui) port)
   (println (format "🌐 Profiler UI started at http://localhost:%d" port))))

(defn save-state-debug!
  "Pretty-print the app state to a timestamped EDN file in
   debug-output in the app folder (app-dirs/app-dir) and return its
   absolute path."
  []
  (if @!app-started?
    (do
      (require 'laser-show.state.core)
      ((resolve 'laser-show.state.core/save-state-debug!) ((requiring-resolve 'laser-show.common.app-dirs/app-file) "debug-output")))
    (println "⚠️  App not started. Call (start) first.")))

(comment
  (start)
  (stop)
  
  (watch-styles!)
  (reload-styles!)
  (unwatch-styles!)
  
  (help)
  (help :label)
  (help :label :text)
  (help-ui)
  (explain-desc {:fx/type :label :text "Hello"})
  
  (require '[clj-async-profiler.core :as prof])
  (prof/profile-for 30)
  (prof/profile-for 30 {:event :alloc})
  (profiler-ui 8080)
  
  (save-state-debug!)

  (require '[laser-show.input.djlink-sim :as sim])
  (sim/add-deck! 1 {:track {:title "Strobe" :artist "deadmau5" :duration-ms 637000} :bpm 128.0})
  (sim/add-deck! 2 {:model "CDJ-2000NXS2" :caps {:precise? false :metadata? true :beats? true}})
  (sim/play! 1) (sim/set-master! 1) (sim/set-pitch! 1 1.06) (sim/seek! 1 60000)
  (sim/stop!)
  )
