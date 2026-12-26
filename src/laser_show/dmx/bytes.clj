(ns laser-show.dmx.bytes
  "What the DMX codecs share: unsigned reads from a byte array, and the
   refusals. Pure.")

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn u8
  "The unsigned byte at i."
  ^long [^bytes b ^long i]
  (bit-and (long (aget b i)) 0xFF))

(defn u16be
  "The unsigned 16-bit word at i, high byte first."
  ^long [^bytes b ^long i]
  (bit-or (bit-shift-left (u8 b i) 8) (u8 b (inc i))))

(defn u16le
  "The unsigned 16-bit word at i, low byte first."
  ^long [^bytes b ^long i]
  (bit-or (u8 b i) (bit-shift-left (u8 b (inc i)) 8)))

(defn u32be
  "The unsigned 32-bit word at i, high byte first."
  ^long [^bytes b ^long i]
  (bit-or (bit-shift-left (u16be b i) 16) (u16be b (+ i 2))))

(defn rejected
  "A packet decode refuses: dropped, and counted under reason."
  [reason]
  {:op :rejected :reason reason})

(defn check!
  "Throws, naming the packet and the field, unless ok?: an encoder refuses
   a value its packet can't carry."
  [ok? packet field value]
  (when-not ok?
    (throw (ex-info (str packet " can't carry " (name field) " " (pr-str value)) {field value}))))
