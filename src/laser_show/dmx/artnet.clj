(ns laser-show.dmx.artnet
  "Art-Net 4's packets as bytes and maps (Artistic Licence, Art-Net 4,
   Document Revision 1.4dp, 23/10/2025, art-net.org.uk/downloads/art-net.pdf).
   Pure: the only reader of Art-Net bytes; the socket is
   laser-show.input.dmx-node's.

   decode reads one datagram into one of:

     {:op :dmx :protocol :artnet :port-address 1 :seq 0 :physical 0 :data <bytes>}
     {:op :poll :flags 2 :diag-priority 16 :targeted? false :target-top 0
      :target-bottom 0 :esta-man 0 :oem 0}
     {:op :timecode :stream-id 0 :frames 10 :seconds 3 :minutes 2 :hours 1 :type 1}
     {:op :sync}
     {:op :trigger :oem 0xFFFF :key 1 :sub-key 5}
     {:op :ignored :opcode 0x5100}
     {:op :rejected :reason :short}

   :ignored is Art-Net, but no packet the app reads; :rejected is no valid
   Art-Net packet, to be dropped and counted. A :rejected reason is :short, :id, :prot-ver, :length or :port-address.
   :data holds the ArtDmx Length's channels, 0-based (channel 1 at index 0).
   A :timecode map without :op is the fields laser-show.input.timecode-hub
   takes; its numbers come as sent, unchecked."
  (:import [java.nio.charset StandardCharsets]
           [java.util Arrays]))

(def port 6454) ; Art-Net 4 Terminology: Art-Net uses only one port of 0x1936

;; Art-Net 4 OpCodes: Table 1, transmitted low byte first
(def op-poll 0x2000)
(def op-poll-reply 0x2100)
(def op-dmx 0x5000)
(def op-nzs 0x5100)
(def op-sync 0x5200)
(def op-time-code 0x9700)
(def op-trigger 0x9900)

(def ^:private id-bytes (.getBytes "Art-Net\u0000" StandardCharsets/US_ASCII)) ; Art-Net 4 ArtDmx: ID 'A' 'r' 't' '-' 'N' 'e' 't' 0x00

(def ^:private ^:const prot-ver 14) ; Art-Net 4 ArtPoll: ProtVer current value 14; ignore a version lower than 14

(def ^:private ^:const header-length 12)

(def ^:private ^:const poll-length 14) ; Art-Net 4 ArtPoll: accept a packet of 14 bytes or larger, missing fields zero

(def ^:private ^:const dmx-header-length 18)

(def ^:private ^:const max-channels 512) ; Art-Net 4 ArtDmx: Length is an even number in the range 2 to 512

(def ^:private ^:const sync-length 14)

(def ^:private ^:const time-code-length 19)

(def ^:private ^:const trigger-length 530) ; Art-Net 4 ArtTrigger: Payload is a fixed length array of 512 bytes

(def ^:private ^:const max-port-address 32767) ; Art-Net 4 Universe Addressing: Port-Address valid range is 1 to 32,767

(defn- u8
  ^long [^bytes b ^long i]
  (bit-and (long (aget b i)) 0xFF))

(defn- u16be
  ^long [^bytes b ^long i]
  (bit-or (bit-shift-left (u8 b i) 8) (u8 b (inc i))))

(defn- u16le
  ^long [^bytes b ^long i]
  (bit-or (u8 b i) (bit-shift-left (u8 b (inc i)) 8)))

(defn- rejected
  [reason]
  {:op :rejected :reason reason})

(defn- art-net-id?
  [^bytes b]
  (Arrays/equals b 0 8 ^bytes id-bytes 0 8))

(defn- poll-field
  ^long [^bytes b ^long len ^long i]
  (if (< i len) (u8 b i) 0))

(defn- decode-poll
  [^bytes b ^long len]
  (let [flags (u8 b 12)
        word (fn ^long [^long i] (bit-or (bit-shift-left (poll-field b len i) 8) (poll-field b len (inc i))))]
    {:op :poll
     :flags flags
     :diag-priority (u8 b 13)
     :targeted? (bit-test flags 5)
     :target-top (word 14)
     :target-bottom (word 16)
     :esta-man (word 18)
     :oem (word 20)}))

(defn- decode-dmx
  [^bytes b ^long len]
  (let [net (u8 b 15)
        port-address (bit-or (bit-shift-left net 8) (u8 b 14))
        n (u16be b 16)]
    (cond
      (or (> net 0x7F) (zero? port-address)) (rejected :port-address)
      (or (zero? n) (> n max-channels)) (rejected :length)
      (> (+ dmx-header-length n) len) (rejected :short)
      :else {:op :dmx
             :protocol :artnet
             :port-address port-address
             :seq (u8 b 12)
             :physical (u8 b 13)
             :data (Arrays/copyOfRange b dmx-header-length (int (+ dmx-header-length n)))})))

(defn- decode-time-code
  [^bytes b]
  {:op :timecode
   :stream-id (u8 b 13)
   :frames (u8 b 14)
   :seconds (u8 b 15)
   :minutes (u8 b 16)
   :hours (u8 b 17)
   :type (u8 b 18)})

(defn- decode-trigger
  [^bytes b]
  {:op :trigger :oem (u16be b 14) :key (u8 b 16) :sub-key (u8 b 17)})

(def ^:private readers
  {op-poll [poll-length decode-poll]
   op-dmx [dmx-header-length decode-dmx]
   op-sync [sync-length (fn [_ _] {:op :sync})]
   op-time-code [time-code-length (fn [b _] (decode-time-code b))]
   op-trigger [trigger-length (fn [b _] (decode-trigger b))]})

(defn decode
  "The packet in the first len bytes of b, as a map (see the namespace doc).
   Only minimum lengths are checked, as Art-Net 4's General Notes say, and
   extra bytes at the end are ignored."
  [^bytes b len]
  (let [len (long len)]
    (when (> len (alength b))
      (throw (ex-info "len is past the buffer" {:len len :buffer (alength b)})))
    (cond
      (< len 10) (rejected :short)
      (not (art-net-id? b)) (rejected :id)
      :else
      (let [opcode (u16le b 8)]
        (if-let [[min-length read-packet] (get readers opcode)]
          (cond
            (< len header-length) (rejected :short)
            (< (u16be b 10) prot-ver) (rejected :prot-ver)
            (< len (long min-length)) (rejected :short)
            :else (read-packet b len))
          {:op :ignored :opcode opcode})))))

(defn- check!
  [ok? what value]
  (when-not ok?
    (throw (ex-info (str "ArtDmx can't carry " what " " (pr-str value)) {what value}))))

(defn encode-dmx
  "An ArtDmx packet: port-address 1..32767, seq 0..255 (0 turns sequencing
   off), physical 0..255 and data, an even count of 2 to 512 channels.
   Throws on a field the packet can't carry."
  ^bytes [{:keys [port-address seq physical ^bytes data]}]
  (let [n (alength data)]
    (check! (and (int? port-address) (<= 1 (long port-address) max-port-address)) :port-address port-address)
    (check! (and (int? seq) (<= 0 (long seq) 255)) :seq seq)
    (check! (and (int? physical) (<= 0 (long physical) 255)) :physical physical)
    (check! (and (<= 2 n max-channels) (even? n)) :length n)
    (let [b (byte-array (+ dmx-header-length n))
          pa (long port-address)]
      (System/arraycopy ^bytes id-bytes 0 b 0 8)
      (aset b 8 (unchecked-byte (bit-and op-dmx 0xFF)))
      (aset b 9 (unchecked-byte (bit-shift-right op-dmx 8)))
      (aset b 11 (unchecked-byte prot-ver))
      (aset b 12 (unchecked-byte seq))
      (aset b 13 (unchecked-byte physical))
      (aset b 14 (unchecked-byte (bit-and pa 0xFF)))
      (aset b 15 (unchecked-byte (bit-shift-right pa 8)))
      (aset b 16 (unchecked-byte (bit-shift-right n 8)))
      (aset b 17 (unchecked-byte (bit-and n 0xFF)))
      (System/arraycopy data 0 b dmx-header-length n)
      b)))
