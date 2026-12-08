(ns laser-show.dev-config
  "Development mode, which enables features like cljfx dev tools: the
   `laser-show.dev` system property, set by -Dlaser-show.dev=true (the :dev
   alias in deps.edn sets it). And the IDN stream debug logging switch,
   toggled at runtime.")

(defonce ^:private !idn-stream-logging (atom false))

(defn idn-stream-logging?
  "Returns true if IDN stream debug logging is enabled.
   Defaults to false. Toggle with set-idn-stream-logging!"
  []
  @!idn-stream-logging)

(defn set-idn-stream-logging!
  "Enable or disable IDN stream debug logging at runtime.
   
   Usage from REPL:
     (require '[laser-show.dev-config :as dev-config])
     (dev-config/set-idn-stream-logging! true)  ; Enable logging
     (dev-config/set-idn-stream-logging! false) ; Disable logging"
  [enabled?]
  (reset! !idn-stream-logging (boolean enabled?)))

(defn dev-mode?
  "Returns true if the application is running in development mode.
   
   Checks the `laser-show.dev` system property which is set via JVM opts
   in the :dev alias. This ensures dev tools are only loaded during
   development, not in production builds."
  []
  (= "true" (System/getProperty "laser-show.dev")))
