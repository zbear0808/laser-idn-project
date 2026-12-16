(ns laser-show.output.lsps-receiver
  "An LSPS v1 receiver on loopback, written from docs/OUTPUT_DRIVERS.md §3
   alone: it requires none of the sender's code, so a test that reads the
   sender's datagrams with it checks the sender against the document."
  (:import [java.net DatagramPacket DatagramSocket InetAddress SocketException]
           [java.net SocketAddress]
           [java.nio ByteBuffer]
           [java.util Arrays]))

(set! *warn-on-reflection* true)

(def ^:private ^:const header-bytes 24)

(def ^:private ^:const point-bytes 10)

(def ^:private magic [0x4C 0x53 0x50 0x53])

(def ^:private ^:const flag-last 0x01)

(def ^:private ^:const flag-close 0x02)

(def ^:private wait-ms 2000)

(defn- u8 ^long [^bytes b ^long i] (bit-and (aget b i) 0xFF))

(defn- u16 ^long [^bytes b ^long i] (bit-or (bit-shift-left (u8 b i) 8) (u8 b (inc i))))

(defn- s16 ^long [^bytes b ^long i]
  (let [v (u16 b i)] (if (>= v 0x8000) (- v 0x10000) v)))

(defn- u32 ^long [^bytes b ^long i] (bit-or (bit-shift-left (u16 b i) 16) (u16 b (+ i 2))))

(defn- point [^bytes b ^long at]
  [(s16 b at) (s16 b (+ at 2)) (u16 b (+ at 4)) (u16 b (+ at 6)) (u16 b (+ at 8))])

(defn decode
  "One datagram as a packet map, `:points` as the wire's integers. A datagram
   §3.2 can't read (`:short`, `:magic`, `:version`, or `:length` when it isn't
   24 + 10 × count bytes) has a `:violation` and no `:points`; nothing throws."
  [^bytes b]
  (let [size (alength b)]
    (cond
      (< size header-bytes)
      {:size size :violation {:rule :short :detail (str size " bytes, shorter than the 24-byte header")}}

      (not= magic (mapv #(u8 b %) (range 4)))
      {:size size :violation {:rule :magic :detail (str "magic " (mapv #(u8 b %) (range 4)))}}

      (not= 1 (u8 b 4))
      {:size size :violation {:rule :version :detail (str "version " (u8 b 4))}}

      :else
      (let [flags (u8 b 5)
            n (u16 b 14)
            header {:flags flags
                    :last? (pos? (bit-and flags flag-last))
                    :close? (pos? (bit-and flags flag-close))
                    :sequence (u16 b 6)
                    :frame (u16 b 8)
                    :total (u16 b 10)
                    :index (u16 b 12)
                    :count n
                    :duration-us (u32 b 16)
                    :present-in-us (u32 b 20)
                    :size size}
            expected (+ header-bytes (* n point-bytes))]
        (if (= size expected)
          (assoc header :points (mapv #(point b (+ header-bytes (* (long %) point-bytes))) (range n)))
          (assoc header :violation {:rule :length
                                    :detail (str size " bytes for " n " points, not " expected)}))))))

(defn- next-16 ^long [^long v] (bit-and (inc v) 0xFFFF))

(defn frames
  "The complete frames in `packets` (`{:frame :total :duration-us :points}`), as
   §3.4's bridge draws them: a frame with a packet lost, out of order or
   unreadable is dropped, and CLOSE ends the session."
  [packets]
  (:out
   (reduce
    (fn [{:keys [building] :as acc} p]
      (cond
        (or (:violation p) (:close? p))
        (assoc acc :building nil)

        :else
        (let [continues? (and building
                              (= (:frame p) (:frame building))
                              (= (:index p) (:next building))
                              (= (:total p) (:total building)))
              building (cond
                         continues? (-> building
                                        (update :points into (:points p))
                                        (update :next + (:count p)))
                         (zero? (long (:index p))) {:frame (:frame p) :total (:total p)
                                                    :duration-us (:duration-us p)
                                                    :points (:points p) :next (:count p)}
                         :else nil)]
          (cond
            (nil? building) (assoc acc :building nil)
            (and (:last? p) (= (:next building) (:total building)))
            (-> acc (assoc :building nil) (update :out conj (dissoc building :next)))
            (:last? p) (assoc acc :building nil)
            :else (assoc acc :building building)))))
    {:building nil :out []}
    packets)))

(defn- flag-problems [{:keys [^long flags last? close?]}]
  (cond-> []
    (pos? (bit-and flags 0xFC)) (conj (format "unknown flag bits 0x%02X" (bit-and flags 0xFC)))
    (and last? close?) (conj "LAST and CLOSE together")))

(defn- close-problems [p]
  (let [nonzero (filterv #(not (zero? (long (get p %)))) [:frame :total :index :count :duration-us])]
    (when (seq nonzero)
      (str "CLOSE with " (pr-str (select-keys p nonzero))))))

(defn- check-sequence [{:keys [expect-seq] :as st} p add]
  (let [s (:sequence p)]
    (cond-> (assoc st :expect-seq (next-16 s))
      (and expect-seq (not= expect-seq s))
      (add {:rule :sequence :sequence s :detail (str s ", expected " expect-seq)}))))

(defn- unfinished [{:keys [building] :as st} add why]
  (cond-> st
    building (add {:rule :incomplete :frame (:frame building)
                   :detail (str "frame " (:frame building) " " why " after " (:next building)
                                " of " (:total building) " points")})))

(defn- start-frame [{:keys [last-frame new-session?] :as st} p add]
  (let [f (long (:frame p))
        expected (cond new-session? 0 last-frame (next-16 last-frame) :else nil)]
    (cond-> (assoc st :last-frame f :new-session? false
                   :building {:frame f :total (:total p) :duration-us (:duration-us p) :next 0})
      (and expected (not= expected f))
      (add {:rule :frame-number :frame f :detail (str "frame " f ", expected " expected)})
      (< (long (:duration-us p)) 1)
      (add {:rule :duration :frame f :detail (str "frame " f " lasts " (:duration-us p) " µs")}))))

(defn- check-data [{:keys [building] :as st} p add]
  (let [{:keys [frame index total duration-us last?]} p
        index (long index)
        n (long (:count p))
        total (long total)
        continues? (and building
                        (= index (long (:next building)))
                        (or (= frame (:frame building)) (pos? index)))
        st (cond
             continues? (cond-> st
                          (not= frame (:frame building))
                          (add {:rule :frame-number :frame frame
                                :detail (str "frame " frame " in the middle of frame " (:frame building))}))
             (zero? index) (start-frame (unfinished st add "cut short by a new frame") p add)
             :else (-> (unfinished st add "cut short")
                       (assoc :building nil)
                       (add {:rule :index :frame frame
                             :detail (str "frame " frame "'s packet at index " index ", expected "
                                          (if building (:next building) 0))})))
        {:keys [building] :as st} st]
    (if-not building
      st
      (let [reached (+ index n)
            frame-total (long (:total building))
            st (cond-> st
                 (not= total frame-total)
                 (add {:rule :total :frame frame :detail (str "total " total " after " frame-total)})
                 (not= duration-us (:duration-us building))
                 (add {:rule :duration :frame frame
                       :detail (str duration-us " µs after " (:duration-us building) " µs")})
                 (and (zero? n) (pos? frame-total))
                 (add {:rule :count :frame frame :detail (str "a packet of no points in a frame of " frame-total)})
                 (> reached frame-total)
                 (add {:rule :count :frame frame :detail (str "points to " reached " of " frame-total)})
                 (and last? (< reached frame-total))
                 (add {:rule :last :frame frame :detail (str "LAST after " reached " of " frame-total " points")})
                 (and (not last?) (>= reached frame-total))
                 (add {:rule :last :frame frame :detail (str "no LAST after all " frame-total " points")}))]
        (if (or last? (>= reached frame-total))
          (assoc st :building nil)
          (assoc-in st [:building :next] reached))))))

(defn violations
  "`[{:rule :packet :detail}]` for each way `packets` break §3 on loopback
   (nothing lost or reordered): L-1 to L-4, the flags, the close packet, and a
   frame's number, total and duration; `[]` for a clean stream."
  [packets max-packet-bytes]
  (let [max-packet-bytes (long max-packet-bytes)]
    (:out
     (reduce
      (fn [st [i p]]
        (let [add (fn [st v] (update st :out conj (assoc v :packet i)))
              st (cond-> st
                   (> (long (:size p)) max-packet-bytes)
                   (add {:rule :size :detail (str (:size p) " bytes, over " max-packet-bytes)}))
              st (if (:sequence p) (check-sequence st p add) st)]
          (cond
            (:violation p)
            (-> (add st (:violation p)) (assoc :building nil))

            :else
            (let [st (reduce #(add %1 {:rule :flags :detail %2}) st (flag-problems p))
                  st (reduce add st (for [[j [x y]] (map-indexed vector (:points p))
                                          :when (or (= -32768 x) (= -32768 y))]
                                      {:rule :point :detail (str "point " (+ (long (:index p)) (long j))
                                                                 " is " [x y])}))]
              (if (:close? p)
                (let [problem (close-problems p)]
                  (-> (unfinished st add "ended by CLOSE")
                      (cond-> problem (add {:rule :close :detail problem}))
                      (assoc :building nil :last-frame nil :new-session? true :expect-seq 0)))
                (check-data st p add))))))
      {:out [] :building nil :last-frame nil :new-session? false :expect-seq nil}
      (map-indexed vector packets)))))

(defn reply-bytes
  "A §3.7 reply: `\"LSPR\"`, version 1, flags 0, two pad bytes, then queued
   points, capacity, scan rate and the last frame number, each a u32."
  ^bytes [{:keys [queued-points capacity-points scan-rate frame]}]
  (let [b (ByteBuffer/allocate 24)]
    (.put b (.getBytes "LSPR" "US-ASCII"))
    (.put b (byte 1))
    (.put b (byte 0))
    (.putShort b (short 0))
    (doseq [v [queued-points capacity-points scan-rate frame]]
      (.putInt b (unchecked-int v)))
    (.array b)))

(defn reply!
  "Sends `data` from the receiver's socket to where its latest datagram came from."
  [{:keys [^DatagramSocket socket received]} ^bytes data]
  (let [^SocketAddress to (:from (peek @received))]
    (.send socket (DatagramPacket. data (alength data) to))))

(defn- receive-loop [^DatagramSocket socket received]
  (let [buf (byte-array 65536)
        packet (DatagramPacket. buf (alength buf))]
    (loop []
      (when-not (.isClosed socket)
        (try
          (.setLength packet (alength buf))
          (.receive socket packet)
          (swap! received conj {:bytes (Arrays/copyOfRange buf 0 (.getLength packet))
                                :from (.getSocketAddress packet)})
          (catch SocketException _))
        (recur)))))

(defn start!
  "A receiver on a free UDP port of 127.0.0.1: `{:port :socket :received}`,
   where `:received` is an atom of every datagram's `{:bytes}` in arrival
   order. Stop it with `stop!`."
  []
  (let [socket (doto (DatagramSocket. 0 (InetAddress/getByName "127.0.0.1"))
                 (.setReceiveBufferSize (* 8 1024 1024)))
        received (atom [])
        thread (doto (Thread. ^Runnable #(receive-loop socket received) "lsps-receiver")
                 (.setDaemon true)
                 (.start))]
    {:port (.getLocalPort socket) :socket socket :received received :thread thread}))

(defn stop!
  "Closes the receiver's socket and waits for its thread."
  [{:keys [^DatagramSocket socket ^Thread thread]}]
  (.close socket)
  (.join thread 1000))

(defmacro with-receiver
  "Binds `name` to `init` (a `start!`ed receiver) around `body`, then `stop!`s it."
  [[name init] & body]
  `(let [~name ~init]
     (try
       ~@body
       (finally
         (stop! ~name)))))

(defn packets
  "Every datagram received so far, `decode`d."
  [receiver]
  (mapv (comp decode :bytes) @(:received receiver)))

(defn raw
  "Every datagram received so far, as a vector of its bytes, 0-255."
  [receiver]
  (mapv (fn [{:keys [^bytes bytes]}] (mapv #(bit-and (long %) 0xFF) bytes)) @(:received receiver)))

(defn wait-for!
  "Polls `pred` until it returns truthy or `timeout-ms` pass; returns its last value."
  [pred timeout-ms]
  (let [deadline (+ (System/nanoTime) (* (long timeout-ms) 1000000))]
    (loop []
      (or (pred)
          (if (< (System/nanoTime) deadline)
            (do (Thread/sleep 2) (recur))
            (pred))))))

(defn wait-for-packets!
  "Waits up to 2 s for at least `n` datagrams, then returns `packets`."
  [receiver n]
  (wait-for! #(<= (long n) (count @(:received receiver))) wait-ms)
  (packets receiver))
