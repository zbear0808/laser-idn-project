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

(defn- address-bits
  [address]
  (when (instance? Inet4Address address)
    (bit-and 0xFFFFFFFF (long (.getInt (ByteBuffer/wrap (.getAddress ^InetAddress address)))))))

(defn ipv4-bits
  "The 32 bits of an IPv4 address as text, or nil for anything else."
  [text]
  (address-bits (literal text)))

(defn- host-mask
  ^long [prefix]
  (dec (bit-shift-left 1 (- 32 (long prefix)))))

(defn on-network?
  "Is the address of bits (ipv4-bits) on network, an interface's {:address
   :prefix}? false when network's own values aren't an IPv4 one's."
  [bits {:keys [address prefix]}]
  (let [own (ipv4-bits address)]
    (boolean (when (and bits own (int? prefix) (<= 0 (long prefix) 32))
               (let [mask (host-mask prefix)]
                 (= (bit-or (long bits) mask) (bit-or (long own) mask)))))))

(defn- ends-network?
  [bits {:keys [prefix] :as network}]
  (and (on-network? bits network)
       (<= 1 (long prefix) 30)
       (let [mask (host-mask prefix)]
         (contains? #{0 mask} (bit-and (long bits) mask)))))

(defn- directed-broadcast?
  [^InetAddress address bits {:keys [up? broadcasts networks]}]
  (and up?
       (or (some #(ends-network? bits %) networks)
           (and (some #{(.getHostAddress address)} broadcasts)
                (not-any? #(and (on-network? bits %) (< 30 (long (:prefix %)))) networks)))))

(defn refusal
  "Why address isn't one laser's: :broadcast, :multicast, or nil when it can be.
   A directed broadcast is known only for a network in interfaces that is up; a
   /31 or a /32 has none, whatever broadcast address its interface reports."
  [^InetAddress address interfaces]
  (let [bits (address-bits address)]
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
