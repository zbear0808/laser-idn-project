(ns laser-show.idn.host
  "Which addresses more than one IDN unit can take a packet at: the limited
   broadcast, a network's directed broadcast (its last address, or the old
   form, its first) and multicast. A laser sent to one is warned about, since
   each unit then draws its picture. Pure: it reads the network interfaces as
   data (output.networks/interfaces), and looks no name up."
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

(defn- shared-kind
  [^InetAddress address interfaces]
  (let [bits (address-bits address)]
    (cond
      (.isMulticastAddress address) :multicast
      (or (nil? bits) (.isAnyLocalAddress address)) nil
      (or (= LIMITED_BROADCAST bits)
          (some #(directed-broadcast? address bits %) interfaces)) :broadcast)))

(defn typed-shared
  "{:kind (:broadcast or :multicast) :address} when host is written as an address
   more than one unit takes, else nil, as for a name. A directed broadcast is one of
   an interface that is up, on a network wider than a /31."
  [host interfaces]
  (when-let [address (literal host)]
    (when-let [kind (shared-kind address interfaces)]
      {:kind kind :address (.getHostAddress address)})))

(defn reach-shared
  "typed-shared of what an address check ([:rig-ui :reach id]) asked, by the
   interfaces it read."
  [{:keys [host address networks]}]
  (typed-shared (or address host) networks))
