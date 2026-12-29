(ns laser-show.output.loopback
  "The built-in UDP drivers' :open-dry: a real session of the driver's :open
   to a socket of its own on this machine, so what it sends reaches no device.
   Nothing reads that socket: the OS drops what doesn't fit its buffer."
  (:import [java.net DatagramSocket InetAddress]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn open-dry
  "open's session of config and ctx, sent to a new loopback socket, the
   session's :sink, whatever :host and :port config has. Leaves nothing open
   when it throws. The driver's :close! ends with close-sink!."
  [open config ctx]
  (let [sink (DatagramSocket. 0 (InetAddress/getLoopbackAddress))]
    (try
      (assoc (open (assoc config
                          :host (.getHostAddress (.getLocalAddress sink))
                          :port (.getLocalPort sink))
                   ctx)
             :sink sink)
      (catch Throwable t
        (.close sink)
        (throw t)))))

(defn close-sink!
  "Close session's :sink; nothing for a session that isn't dry."
  [session]
  (when-let [^DatagramSocket sink (:sink session)]
    (.close sink)))
