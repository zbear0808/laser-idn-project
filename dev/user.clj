(ns user
  "Development utilities for REPL workflow.
   
   Usage:
     (start)           - Start the app
     (stop)            - Stop the app
     (watch-styles!)   - Enable CSS hot-reload (eval style def to update UI)
     (reload-styles!)  - Force reload ALL CSS (edit anything, call this!)
     (unwatch-styles!) - Disable CSS hot-reload
     
   Dev Tools (requires :dev alias):
     (help)            - List all cljfx types
     (help :label)     - Show props for a specific type
     (help :label :text) - Show details for a specific prop
     (help-ui)         - Open interactive reference browser
     (explain-desc desc) - Validate a cljfx description
     
   Profiling (clj-async-profiler - CPU/allocation flamegraphs):
      (profile-cpu 10)  - Profile CPU for 10 seconds
      (profile-alloc 10) - Profile allocations for 10 seconds
      (profile-section! #(...)) - Profile a code section
      (view-flamegraph) - Open latest flamegraph
      (profiler-ui 8080) - Start profiler web UI
      
   JFR Profiling (low-overhead continuous profiling):
      (jfr-start)       - Start continuous JFR recording
      (jfr-stop)        - Stop JFR recording
      (jfr-dump)        - Dump recording to file
      (jfr-spikes 5000) - Alert on frames >5ms
      (jfr-auto-dump 10000) - Auto-dump on frames >10ms
      (jfr-status)      - Show JFR status
      
   Debug:
      (save-state-debug!) - Save app state to timestamped EDN file"
  (:require [clojure.tools.namespace.find :as ns-find]
            [clojure.java.io :as io]
            [clojure.string :as str]))


;; State


(defonce ^:private !app-started? (atom false))


;; Public API


(defn start
  "Start the laser show application."
  []
  (if @!app-started?
    (println "⚠️  App already started. Use (stop) first to restart.")
    (do
      (println "\n🚀 Starting Laser Show...")
      
      ;; Load and start the app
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


;; CSS Hot-Reload Support


(defonce ^:private !style-watches (atom #{}))

(defn- discover-style-vars
  "Dynamically discover CSS style vars from laser-show.css.* namespaces.
   
   Finds all public vars in CSS namespaces that contain cljfx CSS maps
   (identified by having a :cljfx.css/url key in their value).
   
   Returns a sequence of var objects."
  []
  (let [src-dir (io/file "src")
        css-namespaces (->> (ns-find/find-namespaces-in-dir src-dir)
                            (filter #(str/starts-with? (str %) "laser-show.css."))
                            ;; Exclude reload namespace itself
                            (remove #{'laser-show.css.reload 'laser-show.css.core}))
        ]
    ;; Load all CSS namespaces and find vars with :cljfx.css/url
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
  "Enable CSS hot-reload. Re-evaluating style defs updates UI instantly.
   
   How it works:
   1. Discovers CSS module vars dynamically (vars with :cljfx.css/url)
   2. When you eval a (def theme ...) form, the var changes
   3. The watch callback dispatches :dev/reloaded {:kind :styles}, which
      bumps [:styles :reload-trigger]
   4. cljfx sees the state change and re-renders, picking up new CSS URLs
   
   Style vars are discovered automatically from laser-show.css.* namespaces,
   so new CSS files are automatically included without manual updates.
   
   Usage:
   1. Call (watch-styles!) after starting the app with (start)
   2. Edit any CSS file (e.g., src/laser_show/css/theme.clj)
   3. Eval the (def theme ...) form (e.g., Ctrl+Enter in Calva)
   4. UI updates instantly with new styles!
   
   Call (unwatch-styles!) when done iterating on styles."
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
                           ;; Its handler bumps [:styles :reload-trigger], so
                           ;; subs/stylesheet-urls computes the CSS URLs again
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
  "Force reload all CSS stylesheets.
   
   This is useful when:
   - You edit a color definition or other downstream value
   - You don't want to hunt for the (def theme ...) form
   - You just want to see all CSS changes immediately
   
   Usage:
   1. Edit any CSS file or color definition
   2. Call (reload-styles!)
   3. All CSS reloads instantly!
   
   Note: You don't need to call (watch-styles!) first - this works standalone."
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


;; cljfx Dev Tools
;; These functions provide convenient access to cljfx.dev utilities
;; They require the :dev alias to be active


(defn help
  "Look up cljfx types and props documentation.
   
   Usage:
     (help)            - List all available types
     (help :label)     - Show props for a specific type
     (help :label :text) - Show details for a specific prop
   
   Note: Requires the :dev alias (cljfx.dev dependency)."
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
  "Open an interactive reference browser window.
   
   Shows a searchable UI with all cljfx types and their props.
   Great for discovering available components and options.
   
   Note: Requires the :dev alias (cljfx.dev dependency)."
  []
  (if-let [help-ui-fn (try (requiring-resolve 'cljfx.dev/help-ui) (catch Exception _ nil))]
    (help-ui-fn)
    (println "⚠️  cljfx.dev not available. Start REPL with: clj -M:dev")))

(defn explain-desc
  "Validate a cljfx description and explain any errors.
   
   Usage:
     (explain-desc {:fx/type :label :text 123})
     ;; => Shows error: 123 is not a string
     
     (explain-desc {:fx/type :label :text \"Hello\"})
     ;; => Success!
   
   Note: Requires the :dev alias (cljfx.dev dependency)."
  [desc]
  (if-let [explain-fn (try (requiring-resolve 'cljfx.dev/explain-desc) (catch Exception _ nil))]
    (explain-fn desc)
    (println "⚠️  cljfx.dev not available. Start REPL with: clj -M:dev")))


;; Profiling Support


(defn profile-cpu
  "Profile CPU usage for the specified duration.
   
   Parameters:
   - duration-sec: How long to profile (in seconds)
   
   Example:
     (profile-cpu 30)  ; Profile for 30 seconds"
  [duration-sec]
  (require 'laser-show.profiling.async-profiler)
  ((resolve 'laser-show.profiling.async-profiler/profile-cpu!) duration-sec))

(defn profile-alloc
  "Profile memory allocations for the specified duration.
   
   Parameters:
   - duration-sec: How long to profile (in seconds)
   
   Example:
     (profile-alloc 30)  ; Profile allocations for 30 seconds"
  [duration-sec]
  (require 'laser-show.profiling.async-profiler)
  ((resolve 'laser-show.profiling.async-profiler/profile-alloc!) duration-sec))

(defn profile-section!
  "Profile a specific section of code (CPU profiling).
   
   Parameters:
   - f: A zero-argument function to profile
   
   Example:
     (profile-section! #(dotimes [i 1000] (expensive-fn i)))"
  [f]
  (require 'laser-show.profiling.async-profiler)
  ((resolve 'laser-show.profiling.async-profiler/profile-section!) f))

(defn view-flamegraph
  "Open the most recent flamegraph in the browser."
  []
  (require 'laser-show.profiling.async-profiler)
  ((resolve 'laser-show.profiling.async-profiler/view-latest!)))

(defn profiler-ui
  "Start the profiler web UI for browsing all profiles.
   
   Parameters:
   - port: Port number to serve on (default: 8080)
   
   Example:
     (profiler-ui 8080)"
  ([]
   (profiler-ui 8080))
  ([port]
   (require 'laser-show.profiling.async-profiler)
   ((resolve 'laser-show.profiling.async-profiler/serve-ui!) port)))

(defn profiler-status
  "Print the current profiler status."
  []
  (require 'laser-show.profiling.async-profiler)
  ((resolve 'laser-show.profiling.async-profiler/print-status)))


;; JFR (Java Flight Recorder) Profiling
;; Low-overhead continuous profiling for identifying frame spikes


(defn jfr-start
  "Start continuous JFR recording for frame profiling.
   
   JFR runs with <1% overhead, suitable for continuous use.
   Records custom frame events and correlates with GC/JIT activity.
   
   Options:
   - :max-age - How long to keep events (default \"5m\")
   - :max-size - Maximum recording size (default \"100m\")
   - :settings - :default, :profile, or path to .jfc file
   
   Example:
     (jfr-start)
     (jfr-start {:max-age \"10m\" :settings :profile})"
  ([]
   (require 'laser-show.profiling.jfr-profiler)
   ((resolve 'laser-show.profiling.jfr-profiler/start-recording!)))
  ([opts]
   (require 'laser-show.profiling.jfr-profiler)
   ((resolve 'laser-show.profiling.jfr-profiler/start-recording!) opts)))

(defn jfr-stop
  "Stop JFR recording."
  []
  (require 'laser-show.profiling.jfr-profiler)
  ((resolve 'laser-show.profiling.jfr-profiler/stop-recording!)))

(defn jfr-dump
  "Dump current JFR recording to file.
   Recording continues after dump.
   
   Example:
     (jfr-dump)
     (jfr-dump \"spike-investigation.jfr\")"
  ([]
   (require 'laser-show.profiling.jfr-profiler)
   ((resolve 'laser-show.profiling.jfr-profiler/dump-recording!)))
  ([filename]
   (require 'laser-show.profiling.jfr-profiler)
   ((resolve 'laser-show.profiling.jfr-profiler/dump-recording!) filename)))

(defn jfr-spikes
  "Start real-time spike detection (threshold in microseconds).
   Alerts when frame generation exceeds threshold.
   
   Example:
     (jfr-spikes 5000)   ; Alert on frames >5ms
     (jfr-spikes 16000)  ; Alert on frames >16ms (60 FPS budget)"
  [threshold-us]
  (require 'laser-show.profiling.jfr-profiler)
  ((resolve 'laser-show.profiling.jfr-profiler/start-spike-detection!) threshold-us))


(defn jfr-auto-dump
  "Auto-dump recording on spikes.
   Automatically saves JFR when frame exceeds threshold.
   
   Parameters:
   - threshold-us: Microseconds threshold for auto-dump
   - cooldown-sec: (optional) Minimum seconds between dumps (default 30)
   
   Example:
     (jfr-start)            ; Must start recording first
     (jfr-auto-dump 10000)  ; Dump on frames >10ms"
  ([threshold-us]
   (require 'laser-show.profiling.jfr-profiler)
   ((resolve 'laser-show.profiling.jfr-profiler/spike-auto-dump!) threshold-us))
  ([threshold-us cooldown-sec]
   (require 'laser-show.profiling.jfr-profiler)
   ((resolve 'laser-show.profiling.jfr-profiler/spike-auto-dump!) threshold-us cooldown-sec)))

(defn jfr-status
  "Print JFR profiler status."
  []
  (require 'laser-show.profiling.jfr-profiler)
  ((resolve 'laser-show.profiling.jfr-profiler/print-status)))

(defn jfr-recordings
  "List all JFR recordings in the output directory."
  []
  (require 'laser-show.profiling.jfr-profiler)
  ((resolve 'laser-show.profiling.jfr-profiler/print-recordings)))


;; Debug Utilities


(defn save-state-debug!
  "Save current application state to an EDN file for debugging.
   
   Creates a timestamped file in the debug-output/ directory.
   The state is pretty-printed for readability.
   
   Returns the absolute path of the saved file.
   
   Example:
     (save-state-debug!)
     ;; => \"c:/path/to/project/debug-output/state-debug-2026-02-01T041817.edn\""
  []
  (if @!app-started?
    (do
      (require 'laser-show.state.core)
      ((resolve 'laser-show.state.core/save-state-debug!)))
    (println "⚠️  App not started. Call (start) first.")))


;; REPL Quick Reference


(comment
  ;; App lifecycle
  (start)  ;; Start the app
  (stop)   ;; Stop the app
  
  ;; CSS Hot-Reload
  (watch-styles!)    ;; Enable automatic watching (eval defs to reload)
  (reload-styles!)   ;; Force reload ALL CSS at once (edit anything, call this!)
  (unwatch-styles!)  ;; Disable automatic watching
  ;; Tip: Edit any CSS file, then call (reload-styles!) - no need to find the def!
  
  ;; cljfx Dev Tools (requires :dev alias)
  (help)                            ;; List all cljfx types
  (help :label)                     ;; Show props for :label
  (help :label :text)               ;; Show details for :text prop
  (help-ui)                         ;; Open interactive browser
  (explain-desc {:fx/type :label :text "Hello"})  ;; Validate description
  
  ;; Profiling (async-profiler - flamegraphs)
  (profile-cpu 30)                  ;; Profile CPU for 30 seconds
  (profile-alloc 30)                ;; Profile allocations for 30 seconds
  (profile-section! prn #_(your-code))   ;; Profile specific code
  (view-flamegraph)                 ;; Open latest flamegraph
  (profiler-ui 8080)                ;; Start web UI
  (profiler-status)                 ;; Check profiler status
  
  ;; JFR Profiling (low-overhead continuous profiling)
  (jfr-start)                       ;; Start continuous recording
  (jfr-start {:max-age "10m"})      ;; With custom options
  (jfr-spikes 5000)                 ;; Alert on frames >5ms
  (jfr-auto-dump 10000)             ;; Auto-save on frames >10ms
  (jfr-dump)                        ;; Save recording to file
  (jfr-dump "my-recording.jfr")     ;; Save with custom name
  (jfr-stop)                        ;; Stop recording
  (jfr-status)                      ;; Check JFR status
  (jfr-recordings)                  ;; List saved recordings
  
  ;; Debug
  (save-state-debug!)               ;; Save app state to timestamped EDN file

  ;; Simulated CDJs (no hardware; Settings → CDJ network shows them)
  (require '[laser-show.input.djlink-sim :as sim])
  (sim/add-deck! 1 {:track {:title "Strobe" :artist "deadmau5" :duration-ms 637000} :bpm 128.0})
  (sim/add-deck! 2 {:model "CDJ-2000NXS2" :caps {:precise? false :metadata? true :beats? true}})
  (sim/play! 1) (sim/set-master! 1) (sim/set-pitch! 1 1.06) (sim/seek! 1 60000)
  (sim/stop!)
  )
