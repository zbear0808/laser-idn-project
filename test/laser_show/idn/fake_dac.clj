(ns laser-show.idn.fake-dac
  "A receive-only stand-in for an IDN DAC on loopback, for tests.

   start! binds 127.0.0.1 on a free port and records every datagram with its
   source port and arrival time. Each streaming engine has its own socket, so a
   source port identifies an engine. messages decodes what arrived the way a
   DAC would: IDN-Hello header, channel message, channel config, and frame
   samples laid out by the last config seen on that sender's channel, a
   fragmented frame's once its fragments are put back together.
   violations checks everything that arrived against the stream rules.

   It reads with its own words, as the specs give them, not with the
   encoder's constants or parser, so a constant laser-show.idn.stream gets
   wrong fails the tests instead of agreeing with itself (agent practices 07
   §2). reference-test checks it against captures of other people's IDN
   traffic.

   Waits are bounded by deadlines (wait-for!, quiet?), never fixed sleeps.

   Not a test namespace: the runner only selects namespaces ending in -test."
  (:import [java.io ByteArrayOutputStream]
           [java.net DatagramPacket DatagramSocket InetAddress SocketException SocketTimeoutException]
           [java.nio ByteBuffer ByteOrder]
           [java.util Arrays]))


;; Receiver

(defn- conj-kept
  "v with x added, cut to its last n items (all of them when n is nil). The
   cut is a copy, so the datagrams it drops can be collected."
  [v n x]
  (let [v (conj v x)
        c (count v)]
    (if (and n (> c (long n)))
      (into [] (subvec v (- c (long n))))
      v)))

(defn start!
  "Bind 127.0.0.1 on a free port and start recording datagrams on a daemon
   thread. Returns {:port … :received atom :arrived atom …}: :received
   holds the datagrams in arrival order, :arrived counts every one that
   arrived. Stop it with stop!.

   opts:
   - :keep - keep only the last n datagrams in :received (default: all of
     them), so a long watch can't fill the heap"
  ([] (start! {}))
  ([{n :keep}]
   {:pre [(or (nil? n) (pos-int? n))]}
   (let [socket (doto (DatagramSocket. 0 (InetAddress/getLoopbackAddress))
                  (.setSoTimeout 50)
                  (.setReceiveBufferSize (* 4 1024 1024)))
         received (atom [])
         arrived (atom 0)
         thread (doto (Thread.
                       (fn []
                         (let [buf (byte-array 65536)
                               pkt (DatagramPacket. buf (alength buf))]
                           (while (not (.isClosed socket))
                             (try
                               (.setLength pkt (alength buf))
                               (.receive socket pkt)
                               (swap! received conj-kept n {:port (.getPort pkt)
                                                            :ns (System/nanoTime)
                                                            :bytes (Arrays/copyOf buf (.getLength pkt))})
                               (swap! arrived inc)
                               (catch SocketTimeoutException _)
                               (catch SocketException _)))))
                       "fake-dac")
                  (.setDaemon true)
                  (.start))]
     {:port (.getLocalPort socket) :socket socket :thread thread :received received :arrived arrived})))

(defn stop!
  "Close the socket and wait for the receiver thread to end."
  [{:keys [^DatagramSocket socket ^Thread thread]}]
  (.close socket)
  (.join thread 1000))


;; Decoding

;; The words a DAC reads, as the specs give them and Wireshark's IDN dissector
;; (epan/dissectors/packet-idn.c) names them

(def ^:private ^:const cmd-channel-message 0x40) ; Hello §2.1, IDNCMD_MESSAGE
(def ^:private ^:const cmd-close 0x44)           ; Hello §2.1, IDNCMD_MESSAGE_CLOSE
(def ^:private ^:const chunk-frame-samples 0x02) ; Stream §2.1: frame samples, the entire chunk, IDNCT_LP_FRAME_CHUNK
(def ^:private ^:const chunk-frame-first 0x03)   ; Stream §2.1: frame samples, the first fragment, IDNCT_LP_FRAME_FF
(def ^:private ^:const chunk-sequel 0xC0)        ; Stream §2.1: 0xC0 and up are later fragments, IDNCT_LP_FRAME_SF
(def ^:private ^:const max-total-size 0xFF00)    ; Stream §2.1: Total Size is 0x0008-0xFF00
(def ^:private ^:const tag-void 0x0000)          ; Stream §3.4.2: aligns the tag array, describes no octet
(def ^:private ^:const tag-nop 0x4000)           ; Stream §3.4.5, IDNTAG_NOP: an octet that is ignored
(def ^:private ^:const tag-precision 0x4010)     ; Stream §3.4.5, IDNTAG_PRECISION: one more octet for the tag before

(def ^:private tag-fields
  "The octet descriptors a sample is drawn from: X and Y (Stream §3.4.7) and
   the ISP-DB25 red, green and blue at 638, 532 and 460 nm (§3.4.10), as
   packet-idn.c's IDNTAG_COORD_X, IDNTAG_COORD_Y and IDNTAG_COLOR_RED,
   _GREEN and _BLUE."
  {0x4200 :x
   0x4210 :y
   0x527E :r
   0x5214 :g
   0x51CC :b})

(defn- u8 ^long [^bytes b i] (bit-and (aget b (int i)) 0xFF))

(defn- u16 ^long [^bytes b i] (bit-or (bit-shift-left (u8 b i) 8) (u8 b (inc (long i)))))

(defn- u32 ^long [^bytes b i] (bit-or (bit-shift-left (u16 b i) 16) (u16 b (+ 2 (long i)))))

(defn- field-layout
  "[[field bytes] …] for a tag array: X, Y, red, green, blue, or :skip for
   an octet nothing here draws (NOP, a descriptor it doesn't know). A field
   followed by a precision tag takes 2 bytes; a void tag takes none."
  [tags]
  (loop [[tag & more] tags
         acc []]
    (cond
      (nil? tag) acc
      (= tag tag-void) (recur more acc)
      (= tag tag-nop) (recur more (conj acc [:skip 1]))
      :else (let [field (get tag-fields tag :skip)
                  wide? (= tag-precision (first more))]
              (recur (if wide? (rest more) more)
                     (conj acc [field (if wide? 2 1)]))))))

(defn- read-field [^ByteBuffer buf field width]
  (let [signed? (#{:x :y} field)]
    (if (= 2 width)
      (let [v (.getShort buf)] (if signed? v (bit-and v 0xFFFF)))
      (let [v (.get buf)] (if signed? v (bit-and v 0xFF))))))

(defn- decode-samples [^ByteBuffer buf tags]
  (let [layout (field-layout tags)
        size (reduce + (map second layout))]
    (when (pos? size)
      (vec (for [_ (range (quot (.remaining buf) size))]
             (let [values (into {} (keep (fn [[field width]]
                                           (let [v (read-field buf field width)]
                                             (when (not= :skip field) [field v]))))
                                layout)]
               (mapv #(get values % 0) [:x :y :r :g :b])))))))

(defn- decode-chunk
  "A frame samples chunk (Stream §6.2): {:duration-us :once? :samples}, the
   samples laid out by tags (nil :samples without tags). nil when it is
   shorter than its 4-octet header."
  [^bytes chunk tags]
  (when (>= (alength chunk) 4)
    (let [buf (doto (ByteBuffer/wrap chunk) (.order ByteOrder/BIG_ENDIAN))
          flags (bit-and (.get buf) 0xFF)
          duration (bit-or (bit-shift-left (bit-and (.get buf) 0xFF) 16)
                           (bit-shift-left (bit-and (.get buf) 0xFF) 8)
                           (bit-and (.get buf) 0xFF))]
      {:duration-us duration
       :once? (bit-test flags 0)
       :samples (when tags (decode-samples buf tags))})))

(defn- decode-channel-message
  "Decode one IDN-Stream channel message: its header, its configuration, and
   :data, the octets after them. A sequel fragment (chunk type 0xC0 and up)
   has no configuration: its CCLF bit marks the last fragment (Stream §2.1).
   tags-for is the tag array to use when the message carries no config."
  [^bytes payload tags-for]
  (let [buf (doto (ByteBuffer/wrap payload) (.order ByteOrder/BIG_ENDIAN))
        _total-size (bit-and (.getShort buf) 0xFFFF)
        cnl (bit-and (.get buf) 0xFF)
        chunk-type (bit-and (.get buf) 0xFF)
        timestamp (bit-and (.getInt buf) 0xFFFFFFFF)
        sequel? (>= chunk-type chunk-sequel)
        has-config? (and (not sequel?) (bit-test cnl 6))
        config (when (and has-config? (>= (.remaining buf) 4))
                 (let [scwc (bit-and (.get buf) 0xFF)
                       flags (bit-and (.get buf) 0xFF)
                       service-id (bit-and (.get buf) 0xFF)
                       service-mode (bit-and (.get buf) 0xFF)
                       tags (when (>= (.remaining buf) (* 4 scwc))
                              (vec (repeatedly (* 2 scwc) #(bit-and (.getShort buf) 0xFFFF))))]
                   {:flags flags :service-id service-id :service-mode service-mode :tags tags}))
        msg (cond-> {:channel-id (bit-and cnl 0x3F)
                     :has-config? has-config?
                     :chunk-type chunk-type
                     :timestamp timestamp}
              sequel? (assoc :last-fragment? (bit-test cnl 6))
              config (assoc :service-id (:service-id config)
                            :service-mode (:service-mode config)
                            :tags (:tags config)
                            :close? (bit-test (:flags config) 1)))
        data (Arrays/copyOfRange payload (.position buf) (alength payload))]
    (cond-> (assoc msg :data data)
      (= chunk-type chunk-frame-samples) (merge (decode-chunk data (or (:tags config) tags-for))))))

(defn- joined
  "parts, byte arrays, one after another in one array."
  ^bytes [parts]
  (let [out (ByteArrayOutputStream.)]
    (doseq [^bytes part parts]
      (.write out part 0 (alength part)))
    (.toByteArray out)))

(defn decode-all
  "Decode recorded datagrams ({:port :ns :bytes}) in arrival order. Samples of a
   message without config are decoded with the last config that sender sent on
   that channel (nil :samples if there was none yet). A datagram shorter than
   the 4-octet IDN-Hello header (Hello §2.1) has nil :cmd and :seq.

   A fragmented frame (Stream §2.1, §6) is put back together the way a DAC
   would: its first fragment (chunk type 0x03) and the sequels (0xC0) after
   it on the same sender's channel, up to the one whose CCLF bit marks the
   last, are one chunk split across their data sections. Once the last
   arrives, the first fragment gets the frame's :duration-us, :once? and
   :samples, and :fragments, how many messages it took. A sequel keeps no
   samples of its own and says :last-fragment?."
  [datagrams]
  (first
   (reduce (fn [[acc configs pending] {:keys [port ^bytes bytes] :as d}]
             (let [n (alength bytes)
                   header? (>= n 4)
                   cmd (when header? (u8 bytes 0))
                   base (assoc (dissoc d :bytes) :cmd cmd :seq (when header? (u16 bytes 2)))
                   payload (when (> n 4) (Arrays/copyOfRange bytes 4 n))]
               (if (and (= cmd cmd-channel-message) payload (>= (alength ^bytes payload) 8))
                 (let [k [port (bit-and (aget ^bytes payload 2) 0x3F)]
                       {:keys [data chunk-type] :as msg} (decode-channel-message payload (get configs k))
                       i (count acc)
                       acc (conj acc (merge base (dissoc msg :data)))
                       configs (cond-> configs
                                 (seq (:tags msg)) (assoc k (:tags msg)))
                       chunk (get pending k)]
                   (cond
                     (= chunk-type chunk-frame-first)
                     [acc configs (assoc pending k {:index i :parts [data] :tags (get configs k)})]

                     (< chunk-type chunk-sequel)
                     [acc configs (dissoc pending k)]

                     (nil? chunk)
                     [acc configs pending]

                     (:last-fragment? msg)
                     (let [parts (conj (:parts chunk) data)]
                       [(update acc (:index chunk) merge
                                (decode-chunk (joined parts) (:tags chunk))
                                {:fragments (count parts)})
                        configs
                        (dissoc pending k)])

                     :else
                     [acc configs (update-in pending [k :parts] conj data)]))
                 [(conj acc (assoc base :payload payload)) configs pending])))
           [[] {} {}]
           datagrams)))


;; Queries

(defn messages
  "Every datagram received so far, decoded (see decode-all). With :since-ns,
   only those that arrived after that System/nanoTime."
  [dac & {:keys [since-ns]}]
  (cond->> (decode-all @(:received dac))
    since-ns (filterv #(> (:ns %) since-ns))))

(defn frames
  "Frame messages only: whole chunks (0x02) and first fragments (0x03), whose
   :samples are the whole frame's once its last fragment arrived. Same
   options as messages."
  [dac & opts]
  (filterv #(#{chunk-frame-samples chunk-frame-first} (:chunk-type %))
           (apply messages dac opts)))

(defn senders
  "Source ports that sent a frame message. Same options as messages."
  [dac & opts]
  (set (map :port (apply frames dac opts))))

(defn ms-ago
  "System/nanoTime of ms milliseconds ago, for :since-ns."
  [ms]
  (- (System/nanoTime) (* (long ms) 1000000)))

(defn wait-for!
  "Call pred every few ms until it returns truthy or timeout-ms passes.
   Returns pred's value, or nil on timeout."
  [pred timeout-ms]
  (let [deadline (+ (System/nanoTime) (* (long timeout-ms) 1000000))]
    (loop []
      (or (pred)
          (when (< (System/nanoTime) deadline)
            (Thread/sleep 5)
            (recur))))))

(defn quiet?
  "True if no datagram arrives within the next ms milliseconds. Returns false
   as soon as one does."
  [dac ms]
  (let [n @(:arrived dac)]
    (not (wait-for! #(> @(:arrived dac) n) ms))))


;; Checking a stream against the rules

(def ^:private max-config-gap-us
  "Stream §2.2: on unreliable links the configuration SHALL be present every
   200 or 250 ms, so from one message with it to the next at most this."
  250000)

(defn- sample-size
  "Octets per sample for a tag array, or nil when it describes none."
  [tags]
  (let [size (reduce + (map second (field-layout tags)))]
    (when (pos? size) size)))

(defn- chunk-violations
  "Violations of a frame samples chunk, a whole one or one put back together
   from its fragments, its samples laid out by tags (Stream §6.2)."
  [^bytes chunk tags]
  (when (>= (alength chunk) 4)
    (let [flags (u8 chunk 0)
          octets (- (alength chunk) 4)
          size (sample-size tags)]
      (cond-> []
        (not (zero? (bit-and flags 0xFE)))
        (conj {:rule :unused-bits :detail (format "chunk flags 0x%02X: SCM or reserved bits set" flags)})

        (and (pos? octets) (nil? size))
        (conj {:rule :frame :detail "samples, but no configuration describes them"})

        (and (pos? octets) size (not (zero? (rem octets (long size)))))
        (conj {:rule :frame :detail (str octets " octets of samples, not a whole number of "
                                         size "-octet samples")})

        (and (pos? octets) size (zero? (rem octets (long size))) (< (quot octets (long size)) 2))
        (conj {:rule :frame :detail "one sample: a frame needs a start and an end point"})

        (and (pos? octets) size (zero? (rem octets (long size))))
        (into (let [buf (ByteBuffer/wrap chunk 4 (int size))
                    [[_ _ r g b]] (decode-samples (.slice buf) tags)]
                (when-not (= 0 r g b)
                  [{:rule :frame :detail (str "the first sample is lit: " [r g b])}])))))))

(defn- fragment-step
  "[violations pending'] for one message in the reassembly of a fragmented
   chunk (Stream §2.1, §6). pending is the chunk being put back together on
   the channel, {:ts :next :parts :tags :seq}, or nil; data the message's
   octets after its headers. A first fragment (0x03) starts one; a sequel
   (0xC0 and up) must follow one, with the first fragment's timestamp plus
   its number, and the one with CCLF set completes it, which then gets the
   frame rules; any other message ends one that never got its last."
  [pending chunk-type ts sq last? data tags]
  (let [unfinished (when pending
                     [{:rule :fragments
                       :detail (str "the chunk at " (:ts pending) " got no last fragment")}])]
    (cond
      (= chunk-type chunk-frame-first)
      [unfinished {:ts ts :next 1 :parts [data] :tags tags :seq sq}]

      (< chunk-type chunk-sequel)
      [unfinished nil]

      (nil? pending)
      [[{:rule :fragments :detail "a sequel fragment with no first fragment before it"}] nil]

      :else
      (let [n (long (:next pending))
            expected (bit-and (+ (long (:ts pending)) n) 0xFFFFFFFF)
            parts (conj (:parts pending) data)
            found (when (not= ts expected)
                    [{:rule :fragments
                      :detail (str "fragment " n "'s timestamp is " ts ", not " expected
                                   ", the first fragment's + " n)}])]
        (if last?
          [(into (vec found) (chunk-violations (joined parts) (:tags pending))) nil]
          [found (assoc pending :next (inc n) :parts parts)])))))

(defn- message-violations
  "Violations of one channel message (payload, the datagram minus its Hello
   header, sent with sequence number sq) on a channel in state {:configured?
   :last-config-ts :last-ts :tags :pending}, and the channel's next state."
  [^bytes payload sq {:keys [configured? last-config-ts last-ts tags pending] :as cnl}]
  (let [n (alength payload)
        total-size (u16 payload 0)
        cnl-byte (u8 payload 2)
        chunk-type (u8 payload 3)
        ts (u32 payload 4)
        sequel? (>= chunk-type chunk-sequel)
        back? (and (not sequel?) last-ts
                   (>= (bit-and (- ts (long last-ts)) 0xFFFFFFFF) 0x80000000))
        has-config? (and (not sequel?) (bit-test cnl-byte 6))
        [scwc cfl service-id service-mode] (if (and has-config? (<= 12 n))
                                             (map #(u8 payload %) (range 8 12))
                                             [0 0 0 0])
        data-at (if has-config? (+ 12 (* 4 scwc)) 8)
        headers? (<= data-at n)
        routing? (and has-config? (bit-test cfl 0))
        close? (and has-config? (bit-test cfl 1))
        config-tags (when (and has-config? headers? (pos? scwc))
                      (mapv #(u16 payload (+ 12 (* 2 %))) (range (* 2 scwc))))
        tags (or config-tags tags)
        data (if headers? (Arrays/copyOfRange payload (int data-at) n) (byte-array 0))
        since-config (when (and configured? (not sequel?) (not back?) (not close?))
                       (bit-and (- ts (long last-config-ts)) 0xFFFFFFFF))
        found (cond-> []
                (not (bit-test cnl-byte 7))
                (conj {:rule :message-size :detail "CNL bit 7 (channel message) is clear"})

                (not headers?)
                (conj {:rule :message-size :detail (str "its headers need " data-at " octets, it has " n)})

                back?
                (conj {:rule :timestamps :detail (str "timestamp " ts " after " last-ts)})

                (and (not sequel?) (not has-config?) (not configured?))
                (conj {:rule :config :detail "the first message on the channel has no configuration"})

                (and since-config (> (long since-config) max-config-gap-us))
                (conj {:rule :config :detail (str since-config " µs after the last configuration")})

                (and has-config? (not (zero? (bit-and cfl 0xFC))))
                (conj {:rule :unused-bits :detail (format "CFL 0x%02X: SDM or reserved bits set" cfl)})

                (and has-config? (not routing?) (not (zero? (bit-or scwc service-id service-mode))))
                (conj {:rule :unused-bits :detail "SCWC, service ID or mode set without Routing"}))
        [fragment-found pending'] (fragment-step pending chunk-type ts sq (bit-test cnl-byte 6) data tags)
        found (into found fragment-found)]
    [(if (or (not= total-size n) (< total-size 8) (> total-size max-total-size))
       (conj found {:rule :message-size :detail (str "total size " total-size ", message " n " octets")})
       (into found (when (= chunk-type chunk-frame-samples) (chunk-violations data tags))))
     (cond
       close? {}
       sequel? (assoc cnl :pending pending')
       :else (cond-> (assoc cnl :last-ts ts :tags tags :configured? (or configured? has-config?)
                            :pending pending')
               has-config? (assoc :last-config-ts ts)))]))

(defn check
  "What in datagrams ({:port :ns :bytes}, in arrival order) breaks the IDN
   stream rules: [{:rule :port :seq :detail} …], empty when nothing does.
   - :hello-header: 4 octets at least, command 0x40 or 0x44 (Hello §2.1, §6.2)
   - :sequence: +1 per packet from each sender, wrapping at 16 bits (Hello §6)
   - :message-size: total size = datagram minus 4, in 0x0008-0xFF00, CNL bit 7
     set, room for the headers it says it has (Hello §6.1, Stream §2.1)
   - :timestamps: never decrease on a sender's channel, wrapping at 32 bits,
     sequel fragments left out (Stream §2.1)
   - :config: on each channel the first message (and the first after a close)
     carries the configuration, and from one message that carries it to the
     next, by the messages' own timestamps, at most 250 ms; a message without
     it more than 250 ms after the last also breaks the rule. Sequel
     fragments and the message that closes the channel are left out
     (Stream §2.2)
   - :fragments: a sequel fragment follows a first fragment on its channel,
     with the first's timestamp plus its number, and the chunk gets its last
     fragment (CCLF set) before any other message on the channel and before
     the stream ends (Stream §2.1)
   - :frame: a non-empty frame, a whole chunk or one put back together from
     its fragments, has 2 samples at least, a whole number of them, and a
     dark first one (Stream §6.2)
   - :unused-bits: the upper Hello flags, SDM and the reserved CFL bits,
     SCWC/service ID/mode without Routing, and the chunk flags other than Once
     are zero (Hello §2.1, Stream §1.4, §2.2, §6.2)
   :skip leaves out the rules a test breaks on purpose."
  [datagrams & {:keys [skip]}]
  (let [skip (set skip)
        {:keys [found channels]}
        (reduce
         (fn [{:keys [seqs channels] :as acc} {:keys [port ^bytes bytes]}]
           (if (< (alength bytes) 4)
             (update acc :found conj {:rule :hello-header :port port
                                      :detail (str (alength bytes) " octets")})
             (let [cmd (u8 bytes 0)
                   flags (u8 bytes 1)
                   sq (u16 bytes 2)
                   expected (some-> (get seqs port) (+ 1) (bit-and 0xFFFF))
                   tag #(assoc % :port port :seq sq)
                   payload (when (> (alength bytes) 4) (Arrays/copyOfRange bytes 4 (alength bytes)))
                   channel (when (and payload (>= (alength payload) 3)) (bit-and (aget payload 2) 0x3F))
                   [msg-found cnl'] (if (and payload (>= (alength payload) 8)
                                             (#{cmd-channel-message cmd-close} cmd))
                                      (message-violations payload sq (get channels [port channel] {}))
                                      [(when payload
                                         [{:rule :message-size :detail (str (alength payload) " octets after the header")}])
                                       nil])
                   found (cond-> []
                           (not (#{cmd-channel-message cmd-close} cmd))
                           (conj {:rule :hello-header :detail (format "command 0x%02X" cmd)})

                           (not (zero? (bit-and flags 0xF0)))
                           (conj {:rule :unused-bits :detail (format "Hello flags 0x%02X" flags)})

                           (and expected (not= sq expected))
                           (conj {:rule :sequence :detail (str "expected " expected)})

                           :always (into msg-found))]
               (cond-> (-> acc
                           (update :found into (map tag) found)
                           (assoc-in [:seqs port] sq))
                 cnl' (assoc-in [:channels [port channel]] cnl')))))
         {:found [] :seqs {} :channels {}}
         datagrams)
        unfinished (for [[[port] {:keys [pending]}] channels
                         :when pending]
                     {:rule :fragments :port port :seq (:seq pending)
                      :detail (str "the chunk at " (:ts pending) " got no last fragment before the stream ended")})]
    (into [] (remove (comp skip :rule)) (concat found unfinished))))

(defn violations
  "check on every datagram dac has received (same options)."
  [dac & opts]
  (apply check @(:received dac) opts))
