(ns laser-show.output.networks
  "This machine's network interfaces, read as data."
  (:require [clojure.tools.logging :as log])
  (:import [java.net Inet4Address InterfaceAddress NetworkInterface SocketException]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- interface-data [^NetworkInterface ni]
  (try
    (let [ipv4 (filterv (fn [^InterfaceAddress a] (instance? Inet4Address (.getAddress a))) (.getInterfaceAddresses ni))]
      {:name (.getName ni) :up? (.isUp ni) :loopback? (.isLoopback ni)
       :broadcasts (into [] (keep (fn [^InterfaceAddress a] (some-> (.getBroadcast a) .getHostAddress))) ipv4)
       :networks (mapv (fn [^InterfaceAddress a]
                         {:address (.getHostAddress (.getAddress a)) :prefix (long (.getNetworkPrefixLength a))})
                       ipv4)})
    (catch SocketException _ nil)))

(defn- read-interfaces
  []
  (into [] (keep interface-data) (some-> (NetworkInterface/getNetworkInterfaces) enumeration-seq)))

(defonce ^:private !unreadable? (atom false))

(defn interfaces
  "This machine's network interfaces in order, as data: [{:name :up? :loopback?
   :broadcasts [\"192.168.1.255\"] :networks [{:address \"192.168.1.20\" :prefix 24}]}],
   IPv4 only. [] when the OS's list can't be read, logged once until it reads again."
  []
  (try
    (let [found (read-interfaces)]
      (reset! !unreadable? false)
      found)
    (catch Exception e
      (when (compare-and-set! !unreadable? false true)
        (log/warn "Could not list the network interfaces:" (.getMessage e)))
      [])))
