(ns laser-show.idn.host
  "The addresses an IDN laser is never sent to, since more than one unit can
   take a packet there: the limited broadcast, a network's directed broadcast
   (its last address, or the old form, its first) and multicast. Pure: it reads
   an address and the network interfaces as data (output.networks/interfaces),
   and looks no name up."
  (:require [clojure.string :as str])
  (:import [java.net Inet4Address InetAddress]
           [java.nio ByteBuffer]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const LIMITED_BROADCAST 0xFFFFFFFF)

(defn- literal
  ^InetAddress [host]
  (when (string? host)
    (try
      (InetAddress/ofLiteral (str/trim host))
      (catch IllegalArgumentException _ nil))))

(defn- ipv4-bits
  [address]
  (when (instance? Inet4Address address)
    (bit-and 0xFFFFFFFF (long (.getInt (ByteBuffer/wrap (.getAddress ^InetAddress address)))))))

(defn- ends-network?
  [^long bits {:keys [address prefix]}]
  (when-let [own (ipv4-bits (literal address))]
    (when (and (int? prefix) (<= 1 (long prefix) 30))
      (let [host-mask (dec (bit-shift-left 1 (- 32 (long prefix))))
            host-part (bit-and bits host-mask)]
        (and (= (bit-or bits host-mask) (bit-or (long own) host-mask))
             (or (= 0 host-part) (= host-mask host-part)))))))

(defn- directed-broadcast?
  [^InetAddress address bits {:keys [up? broadcasts networks]}]
  (let [text (.getHostAddress address)]
    (and up?
         (or (some #(ends-network? bits %) networks)
             (and (some #{text} broadcasts)
                  (not-any? #(= text (:address %)) networks))))))

(defn refusal
  "Why address isn't one laser's: :broadcast, :multicast, or nil when it can be.
   A directed broadcast is known only for a network in interfaces that is up."
  [^InetAddress address interfaces]
  (let [bits (ipv4-bits address)]
    (cond
      (.isMulticastAddress address) :multicast
      (or (nil? bits) (.isAnyLocalAddress address)) nil
      (or (= LIMITED_BROADCAST bits)
          (some #(directed-broadcast? address bits %) interfaces)) :broadcast)))

(defn typed-refusal
  "{:kind :address} when host is written as an address that refusal refuses, else
   nil: a name is only known once it is looked up."
  [host interfaces]
  (when-let [address (literal host)]
    (when-let [kind (refusal address interfaces)]
      {:kind kind :address (.getHostAddress address)})))

(defn reach-refusal
  "typed-refusal of what an address check ([:rig-ui :reach id]) asked, by the
   interfaces it read."
  [{:keys [host address networks]}]
  (typed-refusal (or address host) networks))

(defn refusal-message
  "What a laser's status says of host, looked up as address and refused as kind:
   \"Won't send to truss.local (10.0.0.255): a broadcast address\"."
  [host ^InetAddress address kind]
  (let [ip (.getHostAddress address)]
    (str "Won't send to " (if (= host ip) host (str host " (" ip ")")) ": a " (name kind) " address")))
