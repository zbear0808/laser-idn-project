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

(defn- same-host?
  [a b]
  (and (string? a) (string? b) (= (str/trim a) (str/trim b))))

(defn check-of
  "reach, a laser's last address check ([:rig-ui :reach id]), when it asked host,
   the laser's own now; nil for a check of the host it had before."
  [host reach]
  (when (same-host? host (:host reach)) reach))

(defn shared-host
  "typed-shared of where a laser is sent: what its last check (reach) found host to
   be, else host as written."
  [host reach interfaces]
  (typed-shared (or (:address (check-of host reach)) host) interfaces))

(defn shared-text
  "What a shared address of kind means for laser, for after \"10.0.0.255 is \"."
  [kind laser]
  (str "a " (name kind) " address: every unit that takes its packets draws " laser
       "'s picture, whatever that unit's own zone says."))
