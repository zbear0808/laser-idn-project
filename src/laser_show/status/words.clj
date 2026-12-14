(ns laser-show.status.words
  "Sentences for what went wrong, from plain data: a laser's error on its card
   (laser-error) and a scan's result (scan-summary). Each keeps the raw text
   for the tooltip. Pure."
  (:require [clojure.string :as str])
  (:import [java.time Instant ZoneId]
           [java.time.format DateTimeFormatter]))

(defn- class-and-message
  [raw]
  (let [[_ cls msg] (re-matches #"(?s)((?:[a-z][a-z0-9_]*\.)+[A-Z][A-Za-z0-9_$]*)(?::\s*(.*))?" (str raw))]
    (when cls {:class cls :message (str msg)})))

(defn- named
  [card-name text]
  (str card-name ": " text))

(defn- network-error
  [{:keys [class message]} {:keys [host port] card-name :name}]
  (let [host (if (str/blank? (str host)) "the device" host)
        port-text (if port (str "port " port) "its port")
        is? #(= (str "java.net." %) class)
        says? #(str/includes? (str/lower-case message) %)]
    (cond
      (is? "UnknownHostException")
      {:short "Can't find host" :text (named card-name (str "can't find " (if (= "the device" host) (first (str/split message #":")) host) " on the network"))
       :fix "Check its host name."}
      (or (is? "NoRouteToHostException") (and (is? "SocketException") (says? "host is down")))
      {:short "No answer" :text (named card-name (str host " doesn't answer"))
       :fix "Check its power and cable, and that it's on this computer's network."}
      (is? "PortUnreachableException")
      {:short "Port refused" :text (named card-name (str host " refuses " port-text)) :fix "Check its port and IDN input."}
      (and (is? "SocketException") (says? "network is unreachable"))
      {:short "Can't reach it" :text (named card-name (str "no network on this computer reaches " host))
       :fix "Check the cable or Wi-Fi."}
      (and (is? "SocketException") (says? "permission denied"))
      {:short "Not allowed" :text (named card-name (str "this computer won't send to " host))
       :fix (if port (str "A firewall may block UDP port " port ".") "A firewall may block it.")})))

(defn laser-error
  "{:short :text :fix :raw} for a projector's :error status on card {:name :host
   :port}: :short for the card, :text the sentence, :fix what to do (or nil),
   :raw the status's own text. nil for any other status."
  [{:keys [state kind error detail busy?]} {card-name :name :as card}]
  (when (= :error state)
    (let [raw (str error)
          [_ driver-id] (re-matches #"Output driver (\S+) is not installed" raw)
          words (cond
                  (= :safety kind) {:short "Safety: dark" :text (named card-name "its safety check failed, so it is dark")
                                    :fix "Open its card."}
                  (= :stuck kind) {:short "Driver not responding" :text (named card-name "its driver isn't responding")
                                   :fix "Turn it off."}
                  busy? {:short raw :text (named card-name (str (str/lower-case (subs raw 0 1)) (subs raw 1))) :fix nil}
                  (= "No host" raw) {:short "No host" :text (str card-name " has no host address") :fix "Set its host on its card."}
                  driver-id {:short "Driver not installed" :text (named card-name (str "its driver, " driver-id ", isn't installed"))
                             :fix "Put its add-on in the Add-ons folder."}
                  (= "The streaming thread ended" raw) {:short "Output stopped" :text (str card-name "'s output stopped unexpectedly")
                                                        :fix "Turn it off and on."}
                  :else (or (some-> (class-and-message raw) (network-error card))
                            {:short raw
                             :text (if (str/starts-with? raw (str card-name ":")) raw (named card-name raw))
                             :fix nil}))]
      (assoc words :raw (if (= :safety kind) (str (or detail raw)) raw)))))

(def ^:private clock-format
  (DateTimeFormatter/ofPattern "HH:mm"))

(defn clock-text
  "at-ms as this computer's wall clock shows it: \"14:02\"."
  [at-ms]
  (.format ^DateTimeFormatter clock-format (.atZone (Instant/ofEpochMilli (long at-ms)) (ZoneId/systemDefault))))

(defn network-names
  "The names of interfaces (output.discovery/interfaces' maps) a scan can reach:
   up, not loopback, with an IPv4 broadcast address."
  [interfaces]
  (into [] (comp (filter :up?) (remove :loopback?) (filter (comp seq :broadcasts)) (map :name)) interfaces))

(defn- outputs-text
  [n]
  (str n (if (= 1 n) " output" " outputs")))

(defn- empty-scan-text
  [{:keys [timeout-ms networks]}]
  (let [names (network-names networks)]
    (str "no laser answered within " (quot (long timeout-ms) 1000) " s. Is it on, with IDN output on? "
         (if (seq names)
           (str "Is it on a network this computer is on (" (str/join ", " names) ")? ")
           "This computer isn't on a network. ")
         "A firewall can block UDP port 7255. Or add it by its address: Add Manual...")))

(defn scan-summary
  "What the last scan found, in words, for the Projectors header: last-scan is
   [:rig-ui :last-scan] ({:at-ms :failed? :error :found :new :timeout-ms
   :networks}), cards subs/rig-cards' maps. nil before any scan."
  [{:keys [at-ms failed? error found new] :as last-scan} cards]
  (when last-scan
    (let [at (str "Scan at " (clock-text at-ms))
          missing (count (remove :found? cards))]
      (cond
        failed? (str at " failed" (when-not (str/blank? error) (str ": " error)) ".")
        (and (zero? found) (empty? cards)) (str at ": " (empty-scan-text last-scan))
        (zero? found) (str at " found no laser: none of the " (count cards) " in the rig answered.")
        :else (str at " found " (outputs-text found) ", "
                   (case (long new)
                     0 "none new."
                     1 "1 new: it's Off until you tick On."
                     (str new " new: they're Off until you tick On."))
                   (when (pos? missing)
                     (str " " missing (if (= 1 missing) " laser in the rig wasn't found." " lasers in the rig weren't found."))))))))

(defn- outputs-list
  [outputs]
  (str/join ", " (map #(str/trim (str (:service-id %) " " (:name %))) outputs)))

(defn reach-line
  "{:text :tooltip :tone} of an address check ([:rig-ui :reach id], hello/check-unit's
   result), :tone :attention when it needs a look, else nil; nil before any check.
   It never says the laser receives nothing."
  [{:keys [state host address unit-name outputs missing-output at-ms error]}]
  (case state
    :checking {:text (str "Checking " host "…") :tooltip (str "Asking " host " whether it answers IDN-Hello") :tone nil}
    :answering (if missing-output
                 {:text (str "Answers, but has no output " missing-output)
                  :tooltip (str "Its laser outputs: " (outputs-list outputs)) :tone :attention}
                 {:text (str "Answers · " (if (str/blank? unit-name) address unit-name))
                  :tooltip (str address " answered an IDN-Hello check at " (clock-text at-ms) ": "
                                (case (count outputs)
                                  0 "it listed no laser outputs"
                                  1 "1 laser output"
                                  (str (count outputs) " laser outputs")))
                  :tone nil})
    :silent {:text (str "No answer from " host)
             :tooltip (str "Nothing answered within 1 s. Check the laser's power, cable and address. "
                           "A firewall can block answers even when the laser receives.")
             :tone :attention}
    :failed {:text (str "Couldn't check " host) :tooltip (str error) :tone :attention}
    nil))
