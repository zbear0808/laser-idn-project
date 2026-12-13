(ns laser-show.dev-config
  "Dev mode (the laser-show.dev property, the :dev alias): frame times and
   dev-only settings. Render validation (cljfx.dev's checks, stacks and F12) is
   a second switch in it (laser-show.dev.validate, :dev-validate). And the IDN
   stream debug logging switch, set at runtime.")

(defonce ^:private !idn-stream-logging (atom false))

(defn idn-stream-logging?
  "Returns true if IDN stream debug logging is enabled.
   Defaults to false. Toggle with set-idn-stream-logging!"
  []
  @!idn-stream-logging)

(defn set-idn-stream-logging!
  "Turns IDN stream debug logging on or off at runtime."
  [enabled?]
  (reset! !idn-stream-logging (boolean enabled?)))

(defn dev-mode?
  "Is the laser-show.dev system property \"true\" (the :dev alias)?"
  []
  (= "true" (System/getProperty "laser-show.dev")))

(defn validate-renders?
  "Does cljfx.dev check every render (dev mode with laser-show.dev.validate
   \"true\", the :dev-validate alias)? Each render runs several times slower."
  []
  (and (dev-mode?) (= "true" (System/getProperty "laser-show.dev.validate"))))
