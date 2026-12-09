(ns laser-show.test-support.engines
  "IDN streaming engines for tests: the app builds its engines through the
   output runtime (multi-engine/create-engine-for-projector), so this
   shortcut to one engine sending to a host lives here."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]))

(defn create-engine
  "A streaming engine for an IDN DAC at target-host (the :idn driver), not
   started; se/create-driver-engine with the IDN config these opts make.

   - frame-provider: returns the frame to send (see se/create-driver-engine)
   - opts:
     - :id - names the engine (default \"host:port/channel\")
     - :fps, :scan-rate, :frame-signal - as se/create-driver-engine has them
     - :port - UDP port (default 7255)
     - :channel-id - IDN channel ID (0-63, default 0)
     - :service-id - IDN service ID (0-255, default 0): the output of a
       multi-head DAC
     - :output-config - bit depths (default 16-bit colour, 16-bit XY)
     - :target-mtu - MTU for fragmentation (default 1400)
     - :fragmentation-enabled? - application-layer fragmentation (default
       false: a frame past one message is cut)"
  [target-host frame-provider & {:keys [id fps port channel-id service-id output-config
                                        scan-rate target-mtu fragmentation-enabled? frame-signal]
                                  :or {fps se/DEFAULT_FPS
                                       port stream/IDN_PORT
                                       channel-id idn-driver/DEFAULT_CHANNEL_ID
                                       service-id 0
                                       output-config output-config/default-config
                                       target-mtu idn-driver/DEFAULT_TARGET_MTU
                                       fragmentation-enabled? false}}]
  (se/create-driver-engine idn-driver/driver
                           {:host target-host
                            :port port
                            :channel-id channel-id
                            :service-id service-id
                            :output-config output-config
                            :target-mtu target-mtu
                            :fragmentation-enabled? fragmentation-enabled?}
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
