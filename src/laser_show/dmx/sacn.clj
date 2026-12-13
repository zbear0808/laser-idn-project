(ns laser-show.dmx.sacn
  "sACN, ANSI E1.31-2018 (ESTA, CP/2014-1009r6a), as bytes and maps. Pure:
   the only reader of E1.31 bytes; the socket is laser-show.input.dmx-node's.

   decode reads one datagram into one of:

     {:op :dmx :protocol :sacn :cid #uuid \"…\" :source-name \"Desk\"
      :priority 100 :sync-address 0 :seq 7 :preview? false
      :terminated? false :force-sync? false :universe 1 :data <bytes>}
     {:op :discovery :cid #uuid \"…\" :source-name \"Desk\" :page 0
      :last-page 0 :universes [1 2]}
     {:op :ignored :reason :sync}
     {:op :ignored :reason :start-code :start-code 0xDD :universe 1}
     {:op :rejected :reason :preamble}

   :ignored is a valid packet the app doesn't act on: a Synchronization
   Packet (the app does no universe synchronization) or data under an
   alternate START Code. :rejected is a packet a receiver shall discard,
   to be dropped and counted; its reason is :short, :preamble,
   :post-amble, :acn-id, :vector, :pdu-length, :source-name, :priority,
   :universe, :dmp, :slots or :universe-list.

   :data holds the data slots after the START Code, 0-based (slot 1 at
   index 0). A Stream_Terminated packet comes back as :dmx whatever its
   START Code: its slots are to be ignored, and it is data loss."
  (:import [java.nio.charset StandardCharsets]
           [java.util Arrays UUID]))

(def port 5568) ; ANSI E1.31-2018 Appendix A: ACN_SDT_MULTICAST_PORT 5568

(def discovery-universe 64214) ; ANSI E1.31-2018 Appendix A: E131_DISCOVERY_UNIVERSE 64214

(def network-data-loss-timeout-ms 2500) ; ANSI E1.31-2018 Appendix A: E131_NETWORK_DATA_LOSS_TIMEOUT 2.5 seconds

(def ^:private acn-packet-identifier
  (byte-array [0x41 0x53 0x43 0x2d 0x45 0x31 0x2e 0x31 0x37 0x00 0x00 0x00])) ; ANSI E1.31-2018 §5.3: ACN Packet Identifier

;; ANSI E1.31-2018 Appendix A: vectors
(def ^:private ^:const vector-root-e131-data 0x00000004)
(def ^:private ^:const vector-root-e131-extended 0x00000008)
(def ^:private ^:const vector-dmp-set-property 0x02)
(def ^:private ^:const vector-e131-data-packet 0x00000002)
(def ^:private ^:const vector-e131-extended-synchronization 0x00000001)
(def ^:private ^:const vector-e131-extended-discovery 0x00000002)
(def ^:private ^:const vector-universe-discovery-universe-list 0x00000001)

(def ^:private ^:const preamble-size 0x0010) ; ANSI E1.31-2018 §5.1: Preamble Size 0x0010

(def ^:private ^:const pdu-flags 0x7) ; ANSI E1.31-2018 §5.4: 0x7 in the top 4 bits of Flags and Length

(def ^:private ^:const address-and-data-type 0xa1) ; ANSI E1.31-2018 §7.3: Address Type and Data Type 0xa1

(def ^:private ^:const max-priority 200) ; ANSI E1.31-2018 §6.2.3: no priority outside the range of 0 to 200

(def ^:private ^:const max-universe 63999) ; ANSI E1.31-2018 §6.2.7: universe values limited to 1 to 63999

(def ^:private ^:const max-slots 512) ; ANSI E1.31-2018 §7.7: no more than the DMX512-A limit of 512 data slots

(def ^:private ^:const max-discovery-universes 512) ; ANSI E1.31-2018 §8.5: a sorted list of up to 512 16-bit universes

(def ^:private ^:const source-name-length 64) ; ANSI E1.31-2018 §6.2.2: Source Name, 64 octets, null-terminated UTF-8

;; ANSI E1.31-2018 §4: layer offsets, Tables 4-1 to 4-3
(def ^:private ^:const root-offset 16)
(def ^:private ^:const framing-offset 38)
(def ^:private ^:const dmp-offset 115)
(def ^:private ^:const discovery-layer-offset 112)
(def ^:private ^:const data-header-length 126)
(def ^:private ^:const sync-length 49)
(def ^:private ^:const discovery-header-length 120)

(defn- u8
  ^long [^bytes b ^long i]
  (bit-and (long (aget b i)) 0xFF))

(defn- u16
  ^long [^bytes b ^long i]
  (bit-or (bit-shift-left (u8 b i) 8) (u8 b (inc i))))

(defn- u32
  ^long [^bytes b ^long i]
  (bit-or (bit-shift-left (u16 b i) 16) (u16 b (+ i 2))))

(defn- rejected
  [reason]
  {:op :rejected :reason reason})

(defn- pdu-ok?
  [^bytes b ^long offset ^long len]
  (and (= pdu-flags (bit-shift-right (u8 b offset) 4))
       (= (- len offset) (bit-and (u16 b offset) 0x0FFF))))

(defn- source-name
  [^bytes b]
  (loop [i 0]
    (cond
      (= i source-name-length) nil
      (zero? (aget b (+ 44 i))) (String. b 44 (int i) StandardCharsets/UTF_8)
      :else (recur (inc i)))))

(defn- cid
  [^bytes b]
  (let [word (fn ^long [^long i] (bit-or (bit-shift-left (u32 b i) 32) (u32 b (+ i 4))))]
    (UUID. (word 22) (word 30))))

(defn- decode-data
  [^bytes b ^long len]
  (let [priority (u8 b 108)
        options (u8 b 112)
        universe (u16 b 113)
        terminated? (bit-test options 6)
        start-code (u8 b 125)
        slots (- (u16 b 123) 1)
        source (source-name b)]
    (cond
      (not= vector-e131-data-packet (u32 b 40)) (rejected :vector)
      (not (and (pdu-ok? b root-offset len) (pdu-ok? b framing-offset len) (pdu-ok? b dmp-offset len)))
      (rejected :pdu-length)
      (nil? source) (rejected :source-name)
      (> priority max-priority) (rejected :priority)
      (not (<= 1 universe max-universe)) (rejected :universe)
      (not (and (= vector-dmp-set-property (u8 b 117))
                (= address-and-data-type (u8 b 118))
                (zero? (u16 b 119))
                (= 1 (u16 b 121))))
      (rejected :dmp)
      (not (<= 0 slots max-slots)) (rejected :slots)
      (not= slots (- len data-header-length)) (rejected :pdu-length)
      (and (not terminated?) (not (zero? start-code)))
      {:op :ignored :reason :start-code :start-code start-code :universe universe}
      :else {:op :dmx
             :protocol :sacn
             :cid (cid b)
             :source-name source
             :priority priority
             :sync-address (u16 b 109)
             :seq (u8 b 111)
             :preview? (bit-test options 7)
             :terminated? terminated?
             :force-sync? (bit-test options 5)
             :universe universe
             :data (Arrays/copyOfRange b data-header-length (int len))})))

(defn- universe-list
  [^bytes b ^long len]
  (mapv #(u16 b (+ discovery-header-length (* 2 (long %))))
        (range (quot (- len discovery-header-length) 2))))

(defn- decode-discovery
  [^bytes b ^long len]
  (let [n (- len discovery-header-length)
        source (source-name b)]
    (cond
      (not (and (pdu-ok? b root-offset len) (pdu-ok? b framing-offset len) (pdu-ok? b discovery-layer-offset len)))
      (rejected :pdu-length)
      (nil? source) (rejected :source-name)
      (not= vector-universe-discovery-universe-list (u32 b 114)) (rejected :vector)
      (or (odd? n) (> (quot n 2) max-discovery-universes)) (rejected :pdu-length)
      :else (let [universes (universe-list b len)]
              (if (apply <= 0 universes)
                {:op :discovery
                 :cid (cid b)
                 :source-name source
                 :page (u8 b 118)
                 :last-page (u8 b 119)
                 :universes universes}
                (rejected :universe-list))))))

(defn- decode-extended
  [^bytes b ^long len]
  (let [framing-vector (u32 b 40)]
    (cond
      (= framing-vector vector-e131-extended-synchronization)
      (if (< len sync-length) (rejected :short) {:op :ignored :reason :sync})
      (= framing-vector vector-e131-extended-discovery)
      (if (< len discovery-header-length) (rejected :short) (decode-discovery b len))
      :else (rejected :vector))))

(defn decode
  "The packet in the first len bytes of b, as a map (see the namespace doc).
   Discards what a receiver shall discard (§5.1-§5.5, §6.5, §7.2-§7.5, §8.2)
   and what breaks a source's SHALL (a priority past 200, a universe outside
   1..63999, a source name without its null, more than 512 slots, a PDU
   length that doesn't run to the packet's end)."
  [^bytes b len]
  (let [len (long len)]
    (when (> len (alength b))
      (throw (ex-info "len is past the buffer" {:len len :buffer (alength b)})))
    (cond
      (< len framing-offset) (rejected :short)
      (not= preamble-size (u16 b 0)) (rejected :preamble)
      (not (zero? (u16 b 2))) (rejected :post-amble)
      (not (Arrays/equals b 4 16 ^bytes acn-packet-identifier 0 12)) (rejected :acn-id)
      :else (let [root-vector (u32 b 18)]
              (cond
                (= root-vector vector-root-e131-data)
                (if (< len data-header-length) (rejected :short) (decode-data b len))
                (= root-vector vector-root-e131-extended)
                (if (< len (+ framing-offset 6)) (rejected :short) (decode-extended b len))
                :else (rejected :vector))))))

(defn in-sequence?
  "False when a packet with sequence number next, after one with last, is
   out of sequence and to be discarded (§6.7.2): -20 < next - last <= 0 in
   signed 8-bit arithmetic. True when last is nil: no packet came before."
  [last next]
  (or (nil? last)
      (let [d (long (unchecked-byte (- (long next) (long last))))]
        (not (and (<= d 0) (> d -20))))))

(defn multicast-group
  "The IPv4 multicast address of a universe (§9.3.1), as text: 239.255,
   then its high and low bytes. Throws for a universe outside 1..63999 that
   isn't the discovery universe (§9.1.1)."
  [universe]
  (when-not (and (int? universe) (or (<= 1 (long universe) max-universe) (= universe discovery-universe)))
    (throw (ex-info (str "no E1.31 universe: " (pr-str universe)) {:universe universe})))
  (str "239.255." (bit-shift-right (long universe) 8) "." (bit-and (long universe) 0xFF)))

(defn- check!
  [ok? what value]
  (when-not ok?
    (throw (ex-info (str "an E1.31 Data Packet can't carry " (name what) " " (pr-str value)) {what value}))))

(def ^:private option-bits {:preview 0x80 :terminated 0x40 :force-sync 0x20})

(defn- put-u16!
  [^bytes b ^long i ^long v]
  (aset b i (unchecked-byte (bit-shift-right v 8)))
  (aset b (inc i) (unchecked-byte (bit-and v 0xFF))))

(defn- put-u32!
  [^bytes b ^long i ^long v]
  (put-u16! b i (bit-shift-right v 16))
  (put-u16! b (+ i 2) (bit-and v 0xFFFF)))

(defn- put-pdu-length!
  [^bytes b ^long offset ^long len]
  (put-u16! b offset (bit-or (bit-shift-left pdu-flags 12) (- len offset))))

(defn encode-data
  "An E1.31 Data Packet (Table 4-1) of data, 0 to 512 slots after a null
   START Code. Every key is required: :cid a UUID, :source-name up to 63
   UTF-8 octets, :priority 0..200, :sync-address 0..63999 (0: not
   synchronized), :seq 0..255, :options a set of :preview, :terminated and
   :force-sync, and :universe 1..63999. Throws on a field a source shall
   not send."
  ^bytes [{:keys [cid source-name priority sync-address seq options universe ^bytes data]}]
  (let [name-bytes (when (string? source-name) (.getBytes ^String source-name StandardCharsets/UTF_8))
        n (alength data)
        len (+ data-header-length n)
        b (byte-array len)]
    (check! (instance? UUID cid) :cid cid)
    (check! (and name-bytes (< (alength ^bytes name-bytes) source-name-length)) :source-name source-name)
    (check! (and (int? priority) (<= 0 (long priority) max-priority)) :priority priority)
    (check! (and (int? sync-address) (<= 0 (long sync-address) max-universe)) :sync-address sync-address)
    (check! (and (int? seq) (<= 0 (long seq) 255)) :seq seq)
    (check! (and (set? options) (every? option-bits options)) :options options)
    (check! (and (int? universe) (<= 1 (long universe) max-universe)) :universe universe)
    (check! (<= n max-slots) :slots n)
    (put-u16! b 0 preamble-size)
    (System/arraycopy ^bytes acn-packet-identifier 0 b 4 12)
    (put-pdu-length! b root-offset len)
    (put-u32! b 18 vector-root-e131-data)
    (put-u32! b 22 (bit-shift-right (.getMostSignificantBits ^UUID cid) 32))
    (put-u32! b 26 (bit-and (.getMostSignificantBits ^UUID cid) 0xFFFFFFFF))
    (put-u32! b 30 (bit-shift-right (.getLeastSignificantBits ^UUID cid) 32))
    (put-u32! b 34 (bit-and (.getLeastSignificantBits ^UUID cid) 0xFFFFFFFF))
    (put-pdu-length! b framing-offset len)
    (put-u32! b 40 vector-e131-data-packet)
    (System/arraycopy name-bytes 0 b 44 (alength ^bytes name-bytes))
    (aset b 108 (unchecked-byte priority))
    (put-u16! b 109 sync-address)
    (aset b 111 (unchecked-byte seq))
    (aset b 112 (unchecked-byte (reduce + 0 (map option-bits options))))
    (put-u16! b 113 universe)
    (put-pdu-length! b dmp-offset len)
    (aset b 117 (unchecked-byte vector-dmp-set-property))
    (aset b 118 (unchecked-byte address-and-data-type))
    (put-u16! b 121 1)
    (put-u16! b 123 (inc n))
    (System/arraycopy data 0 b data-header-length n)
    b))
