(ns laser-show.input.fixtures
  "Real-shaped input messages built with midi-clj and osc-clj, a fake
   javax.sound.midi input device, and Carabiner stood in for behind
   beat-carabiner's fns (with-carabiner) and on a loopback port
   (with-phase-server), or run for real from lib-carabiner's binary
   (with-real-carabiner). app-dispatcher dispatches through a fresh event instance."
  (:require [beat-carabiner.core :as bc]
            [cljfx.api :as fx]
            [cljfx.event-handler :as event-handler]
            [clojure.java.io :as io]
            [laser-show.events.core :as events]
            [laser-show.input.link :as link]
            [laser-show.test-support.files :as files]
            [laser-show.test-support.wait :as wait]
            [overtone.midi :as m]
            [overtone.osc.decode :as osc-decode]
            [overtone.osc.encode :as osc-encode]
            [overtone.osc.util :as osc-util])
  (:import [java.io BufferedReader File InputStreamReader]
           [java.lang ProcessBuilder$Redirect]
           [java.net InetAddress ServerSocket Socket]
           [java.nio ByteBuffer]
           [java.nio.charset StandardCharsets]
           [java.util Locale]
           [java.util.concurrent TimeUnit]
           [javax.sound.midi MidiDevice MidiMessage Receiver ShortMessage SysexMessage Transmitter]
           [org.deepsymmetry.libcarabiner Runner]))

(defn short-message
  "Builds a javax.sound.midi.ShortMessage. channel is 0-based (0-15)."
  [command channel data1 data2]
  (doto (ShortMessage.)
    (.setMessage (int command) (int channel) (int data1) (int data2))))

(defn midi-msg
  "Builds a message map exactly like overtone.midi/midi-handle-events
   passes to its handler."
  ([^ShortMessage sm] (midi-msg sm -1))
  ([^ShortMessage sm timestamp]
   (assoc (m/midi-msg sm timestamp) :device {:name "Test Device"})))

(defn note-on [channel note velocity]
  (midi-msg (short-message ShortMessage/NOTE_ON channel note velocity)))

(defn note-off [channel note]
  (midi-msg (short-message ShortMessage/NOTE_OFF channel note 0)))

(defn control-change [channel control value]
  (midi-msg (short-message ShortMessage/CONTROL_CHANGE channel control value)))

(defn program-change [channel program]
  (midi-msg (short-message ShortMessage/PROGRAM_CHANGE channel program 0)))

(defn mtc-quarter-frame
  "An MTC quarter-frame (status 0xF1) as midi-clj delivers it:
   {:channel 1 :command nil :status :midi-time-code :data1 byte ...}."
  [qf-byte]
  (midi-msg (doto (ShortMessage.)
              (.setMessage (int ShortMessage/MIDI_TIME_CODE) (int qf-byte) (int 0)))))

(defn system-real-time
  "A system real-time message (0xF8 Timing Clock, 0xFA Start, 0xFB
   Continue, 0xFC Stop) as midi-clj delivers it: a keyword :status and the
   status byte's low nibble as :channel."
  [status]
  (midi-msg (doto (ShortMessage.)
              (.setMessage (int status)))))

(defn song-position
  "A Song Position Pointer (0xF2) as midi-clj delivers it, with its two data
   bytes, the low 7 bits first."
  [lsb msb]
  (midi-msg (doto (ShortMessage.)
              (.setMessage (int ShortMessage/SONG_POSITION_POINTER) (int lsb) (int msb)))))

(defn sysex-msg
  "A SysEx message map as midi-clj's sysex handler receives it. bytes
   include the leading F0 (like the wire); :data is what getData returns."
  [bytes]
  (let [msg (doto (SysexMessage.)
              (.setMessage (byte-array (map unchecked-byte bytes)) (count bytes)))]
    {:timestamp -1
     :data (.getData msg)
     :status (.getStatus msg)
     :length (.getLength msg)
     :device {:name "Test Device"}}))

(defn osc-msg
  "Builds an OSC message the way an osc-clj server delivers it to listeners:
   encoded to bytes, decoded back, then tagged with the source host/port.
   Use (float x) / (int x) args to choose the OSC type tag (f / i)."
  [path & args]
  (let [msg (apply osc-util/mk-osc-msg path (osc-util/osc-type-tag args) args)
        buf (ByteBuffer/allocate 1024)]
    (osc-encode/osc-encode-msg buf msg)
    (.flip buf)
    (assoc (osc-decode/osc-decode-packet buf)
           :src-host "localhost"
           :src-port 9001)))

(defn midi-source
  "A MIDI input as overtone.midi/midi-sources lists it, on a fake device
   whose every transmitter hands send-midi!'s messages to its receiver.
   calls gets :open, :get-transmitter, [:set-receiver r], :close-transmitter, :close-device."
  ([device-name] (midi-source device-name (atom [])))
  ([device-name calls]
   (let [open? (atom false)
         transmitters (atom [])
         record! #(swap! calls conj %)
         transmitter (fn []
                       (let [receiver (atom nil)]
                         (reify Transmitter
                           (setReceiver [_ r] (record! [:set-receiver r]) (reset! receiver r))
                           (getReceiver [_] @receiver)
                           (close [this]
                             (record! :close-transmitter)
                             (swap! transmitters #(filterv (fn [t] (not (identical? t this))) %))))))
         device (reify MidiDevice
                  (getDeviceInfo [_] nil)
                  (open [_] (record! :open) (reset! open? true))
                  (isOpen [_] @open?)
                  (close [_]
                    (record! :close-device)
                    (reset! open? false)
                    (reset! transmitters []))
                  (getMaxTransmitters [_] -1)
                  (getMaxReceivers [_] 0)
                  (getTransmitter [_]
                    (record! :get-transmitter)
                    (let [t (transmitter)]
                      (swap! transmitters conj t)
                      t))
                  (getTransmitters [_] @transmitters))]
     (with-meta {:name device-name
                 :description device-name
                 :vendor "Fake"
                 :version "1.0"
                 :sources Integer/MAX_VALUE
                 :sinks 0
                 :info nil
                 :device device}
       {:type :midi-device}))))

(defn send-midi!
  "What a source (midi-source) sends: msg (a ShortMessage, e.g.
   (short-message ShortMessage/NOTE_ON 0 60 100)) to the receiver of each
   transmitter still open, as the device's own thread would."
  [source ^MidiMessage msg]
  (doseq [^Transmitter t (.getTransmitters ^MidiDevice (:device source))]
    (when-let [^Receiver r (.getReceiver t)]
      (.send r msg -1))))

(defn with-carabiner
  "(f carabiner) with beat-carabiner's connection stood in for, carabiner an
   atom {:connected? :status :status-listeners :disconnection-listeners
   :calls}; what f leaves connected is released, and the Link owner reopened."
  ([f] (with-carabiner {} f))
  ([{:keys [refuse? status]} f]
   (let [carabiner (atom {:connected? false
                          :status (merge {:link-bpm nil :link-peers 0} status)
                          :status-listeners #{}
                          :disconnection-listeners #{}
                          :calls []})
         call! #(swap! carabiner update :calls conj %)]
     (with-redefs [bc/connect (fn []
                                (call! :connect)
                                (:connected? (swap! carabiner update :connected? #(or % (not refuse?)))))
                   bc/active? #(:connected? @carabiner)
                   bc/state #(:status @carabiner)
                   bc/disconnect (fn []
                                   (call! :disconnect)
                                   (when (:connected? @carabiner)
                                     (swap! carabiner assoc :connected? false)
                                     (doseq [l (:disconnection-listeners @carabiner)] (l false))))
                   bc/add-status-listener (fn [l]
                                            (call! :add-listener)
                                            (swap! carabiner update :status-listeners conj l))
                   bc/remove-status-listener (fn [l]
                                               (call! :remove-listener)
                                               (swap! carabiner update :status-listeners disj l))
                   bc/add-disconnection-listener (fn [l]
                                                   (call! :add-closed-listener)
                                                   (swap! carabiner update :disconnection-listeners conj l))
                   bc/remove-disconnection-listener (fn [l]
                                                      (call! :remove-closed-listener)
                                                      (swap! carabiner update :disconnection-listeners disj l))
                   bc/beat-at-time (fn [& _] (call! :beat-at-time) nil)]
       (link/open!)
       (try
         (f carabiner)
         (finally
           (link/release! 2000)
           (link/open!)))))))

(defn report-status!
  "What a status from Carabiner does in beat-carabiner: status (:link-bpm,
   :link-peers) is what bc/state gives from now on, and each status
   listener hears it, as on its read thread."
  [carabiner status]
  (let [{:keys [status status-listeners]} (swap! carabiner update :status merge status)]
    (doseq [listener status-listeners]
      (listener status))))

(defn drop-carabiner!
  "What beat-carabiner's read loop does when the connection ends without
   a disconnect: not connected, then each disconnection listener hears
   unexpected? (default true)."
  ([carabiner] (drop-carabiner! carabiner true))
  ([carabiner unexpected?]
   (swap! carabiner assoc :connected? false)
   (doseq [listener (:disconnection-listeners @carabiner)]
     (listener unexpected?))))

(defn carabiner-calls
  "How many calls of kind k (with-carabiner's :calls) carabiner has had."
  [carabiner k]
  (count (filter #{k} (:calls @carabiner))))

(def ^:private greeting
  "status { :peers 1 :bpm 120.000000 :start 0 :beat 0.000000 }\n")

(defn- serve-client!
  [server ^Socket socket]
  (try
    (let [reader (BufferedReader. (InputStreamReader. (.getInputStream socket) StandardCharsets/UTF_8))
          out (.getOutputStream socket)
          write! (fn [^String s] (.write out (.getBytes s StandardCharsets/UTF_8)) (.flush out))]
      (write! greeting)
      (loop []
        (when-let [line (.readLine reader)]
          (swap! server update :received conj line)
          (when-let [[_ t q] (re-matches #"phase-at-time (-?\d+) (\S+)" line)]
            (some-> (:hold @server) (deref 5000 nil))
            (let [quantum (parse-double q)]
              (if-not (and quantum (<= 2.0 quantum 16.0))
                (write! "bad-quantum\n")
                (let [beats (double ((:phase-at @server) (parse-long t)))
                      phase (- beats (* quantum (Math/floor (/ beats quantum))))]
                  (write! (str greeting "phase-at-time { :when " t " :quantum " q
                               " :phase " (if (Double/isNaN phase) "##NaN" (String/format Locale/ROOT "%.6f" (object-array [phase]))) " }\n"))))))
          (recur))))
    (catch Exception _ nil)
    (finally
      (swap! server update :closed inc)
      (try (.close socket) (catch Exception _ nil)))))

(defn with-phase-server
  "(f server) with a loopback Carabiner that greets, records :received lines and,
   once :hold is delivered, answers phase-at-time with :phase-at's beats modulo
   the quantum (bad-quantum outside 2 to 16); server an atom {:port :received :phase-at :hold :clients :closed}."
  [f]
  (let [listening (ServerSocket. 0 50 (InetAddress/getLoopbackAddress))
        server (atom {:port (.getLocalPort listening) :received [] :phase-at (constantly 0.0)
                      :hold nil :clients 0 :closed 0 :sockets []})
        acceptor (doto (Thread. ^Runnable
                        (fn []
                          (try
                            (loop []
                              (let [socket (.accept listening)]
                                (swap! server #(-> % (update :clients inc) (update :sockets conj socket)))
                                (doto (Thread. ^Runnable #(serve-client! server socket) "fake-carabiner-client")
                                  (.setDaemon true)
                                  (.start))
                                (recur)))
                            (catch Exception _ nil)))
                        "fake-carabiner")
                   (.setDaemon true)
                   (.start))]
    (try
      (f server)
      (finally
        (.close listening)
        (.join acceptor 1000)
        (doseq [^Socket socket (:sockets @server)]
          (try (.close socket) (catch Exception _ nil)))))))

(defn- free-carabiner-port
  []
  (loop [tries 20]
    (let [port (+ 20000 (rand-int 12000))
          free? (try (.close (ServerSocket. port 50 (InetAddress/getLoopbackAddress))) true
                     (catch Exception _ false))]
      (cond free? port
            (pos? tries) (recur (dec tries))
            :else (throw (ex-info "No free port for Carabiner" {}))))))

(defn- answers?
  [port]
  (try (.close (Socket. "127.0.0.1" (int port))) true
       (catch Exception _ false)))

(defn with-real-carabiner
  "(f port) with the Carabiner binary lib-carabiner bundles for this OS
   running on a free loopback port, stopped after. It joins the machine's
   Link session, so f only asks it questions: it never sets a tempo."
  [f]
  (let [runner (Runner/getInstance)]
    (when-not (.canRunCarabiner runner)
      (throw (ex-info "lib-carabiner has no Carabiner for this OS" {:os (System/getProperty "os.name")})))
    (files/with-temp-dir "carabiner"
      (fn [^File dir]
        (let [windows? (.contains (System/getProperty "os.name") "Windows")
              exe (io/file dir (str "carabiner" (when windows? ".exe")))
              port (free-carabiner-port)]
          (with-open [in (io/input-stream (io/resource (str "org/deepsymmetry/libcarabiner/" (.getExecutableName runner))))]
            (io/copy in exe))
          (.setExecutable exe true)
          (let [process (-> (ProcessBuilder. ^java.util.List [(.getPath exe) "--port" (str port) "--daemon"])
                            (.redirectErrorStream true)
                            (.redirectOutput ProcessBuilder$Redirect/DISCARD)
                            (.start))]
            (try
              (when-not (wait/until #(answers? port) {:timeout-ms 5000})
                (throw (ex-info "Carabiner didn't open its port" {:port port :alive? (.isAlive process)})))
              (f port)
              (finally
                (.destroy process)
                (when-not (.waitFor process 2 TimeUnit/SECONDS)
                  (.destroyForcibly process)
                  (.waitFor process 2 TimeUnit/SECONDS))))))))))

(defn app-dispatcher
  "A dispatch fn wired as the app wires its own (co-effects, effects, the
   event executor), on a fresh events/new-instance!."
  []
  (-> (events/instance-handler (events/new-instance!))
      (fx/wrap-co-effects events/co-effects)
      (fx/wrap-effects events/effects)
      (event-handler/wrap-async {:fx/executor events/event-executor})))

(defn handled?
  "Whether a :dev/flush sent through dispatch is handled within ms."
  [dispatch ms]
  (let [p (promise)]
    (dispatch {:event/type :dev/flush :promise p})
    (deref p ms false)))
