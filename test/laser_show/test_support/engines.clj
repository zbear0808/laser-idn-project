(ns laser-show.test-support.engines
  "IDN streaming engines for tests: the app builds its engines through the
   output runtime (multi-engine/create-engine-for-projector), so this
   shortcut to one engine sending to a host lives here."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]))

(defn create-engine
  "A streaming engine for an IDN DAC at target-host, not started: opts :id,
   :fps, :scan-rate, :frame-signal (as se/create-driver-engine), :port (7255),
   :channel-id (0), :service-id (0) and :output-config (16-bit)."
  [target-host frame-provider & {:keys [id fps port channel-id service-id output-config
                                        scan-rate frame-signal]
                                  :or {fps se/DEFAULT_FPS
                                       port stream/IDN_PORT
                                       channel-id idn-driver/DEFAULT_CHANNEL_ID
                                       service-id 0
                                       output-config output-config/default-config}}]
  (se/create-driver-engine idn-driver/driver
                           {:host target-host
                            :port port
                            :channel-id channel-id
                            :service-id service-id
                            :output-config output-config}
                           frame-provider
                           :id (or id (str target-host ":" port "/" channel-id))
                           :fps fps
                           :scan-rate scan-rate
                           :frame-signal frame-signal))

(defn stop!
  "Stop engine as the runtime does, (se/stop-all! [engine]), and return it."
  [engine]
  (se/stop-all! [engine])
  engine)
