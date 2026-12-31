(ns laser-show.test-support.fake-dac
  "The loopback fake DAC (idn-mock-receiver) as laser-show's tests use it:
   the commands the app sends, and a mock whose stream is checked against
   the IDN rules when the test is done. Not a test namespace: tests require
   it."
  (:require [clojure.test :refer [is]]
            [idn-mock.hello :as mock-hello]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire])
  (:import [java.net DatagramSocket InetAddress InetSocketAddress SocketException]))

(def ^:private ^:const first-port 20000)

(def ^:private ^:const port-count 10000)

(defonce ^:private !next-port (atom (rand-int port-count)))

(defn- free?
  [port]
  (try
    (with-open [socket (DatagramSocket. nil)]
      (.setReuseAddress socket false)
      (.bind socket (InetSocketAddress. (InetAddress/getLoopbackAddress) (int port)))
      true)
    (catch SocketException _ false)))

(defn- next-port! []
  (+ first-port (mod (swap! !next-port inc) port-count)))

(defn- free-port
  [ports]
  (or (first (filter free? ports))
      (throw (ex-info "No free port for a fake DAC" {:first-port first-port :port-count port-count}))))

(defn start!
  "idn-mock's start! on a free port from 20000 to 29999. No OS gives a socket that
   asks for any port one of these, so none the app opens can get a fake DAC's port
   and have the DAC answer itself."
  ([] (start! {}))
  ([opts]
   (dac/start! (assoc opts :port (free-port (repeatedly port-count next-port!))))))

(def app-commands
  "The IDN-RT commands laser-show sends: channel messages and the graceful
   close, never their acknowledged forms or an abort. For the :commands
   option of idn-mock's violations and check."
  #{wire/cmd-channel-message wire/cmd-close})

(def app-and-check-commands
  "app-commands and the address check's Hello requests (scan, service map), which
   Stream on sends each On IDN laser from a socket of their own (hello/check-unit)."
  (conj app-commands mock-hello/cmd-scan-request mock-hello/cmd-servicemap-request))

(defn with-checked-dac
  "Start a loopback fake DAC, reset skip (an atom of the rules a test breaks
   on purpose) to #{}, and call (f fake). Afterwards it asserts that what
   arrived breaks no IDN rule but those in skip, then stops the DAC."
  [skip f]
  (let [fake (start!)]
    (reset! skip #{})
    (try
      (f fake)
      (finally
        (let [found (dac/violations fake :commands app-and-check-commands :skip @skip)]
          (is (empty? found) (str "the stream breaks IDN rules: " (pr-str (take 5 found)))))
        (dac/stop! fake)))))
