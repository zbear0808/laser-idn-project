(ns laser-show.status.words
  "Sentences for what went wrong, from plain data: a laser's error on its card
   (laser-error) and a scan's result (scan-summary). Each keeps the raw text
   for the tooltip. Pure."
  (:require [clojure.string :as str]
            [laser-show.idn.host :as idn-host])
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
      (and (or (is? "SocketException") (is? "BindException")) (says? "permission denied"))
      {:short "Not allowed" :text (named card-name (str "this computer won't send to " host))
       :fix (str "A firewall may block " (if port (str "UDP port " port) "it") ", or it is a network's broadcast address.")})))

(defn- refused-address
  [raw card-name]
  (when-let [[_ host kind] (re-matches #"Won't send to (.+): a (broadcast|multicast) address" raw)]
    {:short (str (str/capitalize kind) " address")
     :text (named card-name (str host " is a " kind " address, which more than one laser can take, so it is dark"))
     :fix "Set the laser's own address on its card."}))

(defn refused-host-text
  "The sentence for a typed host that isn't one laser's, idn.host/typed-refusal's
   {:kind :address}."
  [{:keys [kind address]}]
  (str address " is a " (name kind) " address: more than one laser can take what is sent there. "
       "Enter the laser's own address."))

(defn- dark-text
  [refused]
  (if (= 1 (count refused))
    (let [{:keys [laser] {:keys [kind address]} :refused} (first refused)]
      (str laser " is dark: " address " is a " (name kind) " address, not one laser's. Set its own address on its card."))
    (str (count refused) " lasers are dark: " (str/join ", " (map :laser refused))
         ". Their hosts are broadcast or multicast addresses. Set each one's own address on its card.")))

(defn- unanswered-text
  [silent]
  (if (= 1 (count silent))
    (let [{:keys [laser host]} (first silent)]
      (str laser " (" host ") didn't answer at Stream on. It may not get the show: check its cable, or a firewall."))
    (str (count silent) " lasers didn't answer at Stream on: " (str/join ", " (map :laser silent))
         ". They may not get the show: check their cables, or a firewall.")))

(defn stream-on-text
  "The notice of the lasers that gave no answer at Stream on, [{:laser :host
   :refused}] (:refused idn.host/reach-refusal's): the refused ones are dark."
  [lasers]
  (let [{refused true silent false} (group-by (comp some? :refused) lasers)]
    (str/join " " (cond-> []
                    refused (conj (dark-text refused))
                    silent (conj (unanswered-text silent))))))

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
                  :else (or (refused-address raw card-name)
                            (some-> (class-and-message raw) (network-error card))
                            {:short raw
                             :text (if (str/starts-with? raw (str card-name ":")) raw (named card-name raw))
                             :fix nil}))]
      (assoc words :raw (if (= :safety kind) (str detail) raw)))))

(def ^:private clock-format
  (DateTimeFormatter/ofPattern "HH:mm"))

(defn clock-text
  "at-ms as this computer's wall clock shows it: \"14:02\"."
  [at-ms]
  (.format ^DateTimeFormatter clock-format (.atZone (Instant/ofEpochMilli (long at-ms)) (ZoneId/systemDefault))))

(defn network-names
  "The names of interfaces (output.networks/interfaces' maps) a scan can reach:
   up, not loopback, with an IPv4 broadcast address."
  [interfaces]
  (into [] (comp (filter :up?) (remove :loopback?) (filter (comp seq :broadcasts)) (map :name)) interfaces))

(defn- outputs-text
  [n]
  (str n (if (= 1 n) " output" " outputs")))

(def ^:private macos-local-network
  (str "macOS is keeping Laser Show off the local network. Turn Laser Show on in System Settings → "
       "Privacy & Security → Local Network, then Scan again."))

(defn- no-route?
  [error class]
  (or (= "java.net.NoRouteToHostException" class) (str/includes? (str/lower-case (str error)) "no route to host")))

(defn- firewall-text
  [os]
  (case os
    :windows (str "Windows Firewall may be blocking the answers: allow Laser Show on Private networks "
                  "(Windows Security → Firewall & network protection → Allow an app).")
    :linux "A firewall (ufw, firewalld) may drop the answers: allow UDP from port 7255."
    :macos "If macOS asked about the local network, allow it in System Settings → Privacy & Security → Local Network."
    "A firewall can block UDP port 7255."))

(defn- empty-scan-text
  [{:keys [timeout-ms networks os]}]
  (let [names (network-names networks)]
    (str "no laser answered within " (quot (long timeout-ms) 1000) " s. Is it on, with IDN output on? "
         (if (seq names)
           (str "Is it on a network this computer is on (" (str/join ", " names) ")? ")
           "This computer isn't on a network. ")
         (firewall-text os) " Or add it by its address: Add Manual...")))

(defn- answers-directly-text
  [cards]
  (when-let [{card-name :name {:keys [address]} :reach} (first (filter #(= :answering (get-in % [:reach :state])) cards))]
    (str "The scan found nothing, but " card-name " (" address ") answers when asked directly: "
         "a firewall is probably dropping the scan's answers.")))

(defn scan-summary
  "What the last scan found, in words, for the Projectors header: last-scan is
   [:rig-ui :last-scan] ({:at-ms :failed? :error :found :new :timeout-ms :networks
   :os}), cards subs/rig-cards' maps (their :reach too). nil before any scan."
  [{:keys [at-ms failed? error found new os] :as last-scan} cards]
  (when last-scan
    (let [at (str "Scan at " (clock-text at-ms))
          missing (count (remove :found? cards))
          direct (answers-directly-text cards)]
      (cond
        (and failed? (= :macos os) (no-route? error nil)) (str at " failed: " macos-local-network)
        failed? (str at " failed" (when-not (str/blank? error) (str ": " error)) ".")
        (and (zero? found) (empty? cards)) (str at ": " (empty-scan-text last-scan))
        (zero? found) (str at " found no laser: "
                           (if (= 1 (count cards)) "the one in the rig didn't answer." (str "none of the " (count cards) " in the rig answered."))
                           " " (or direct (firewall-text os)))
        :else (str at " found " (outputs-text found) ", "
                   (case (long new)
                     0 "none new."
                     1 "1 new: it's Off until you tick On."
                     (str new " new: they're Off until you tick On."))
                   (when (pos? missing)
                     (str " " missing (if (= 1 missing) " laser in the rig wasn't found." " lasers in the rig weren't found."))))))))

(defn- ipv4-bits
  [ip]
  (when-let [octets (some->> (re-matches #"(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})" (str ip)) rest (map parse-long))]
    (when (every? #(<= 0 % 255) octets)
      (reduce (fn [acc o] (+ (* acc 256) o)) 0 octets))))

(defn- same-network?
  [ip-bits {:keys [address prefix]}]
  (when-let [own (ipv4-bits address)]
    (let [shift (- 32 (long prefix))]
      (= (bit-shift-right (long ip-bits) shift) (bit-shift-right (long own) shift)))))

(defn- lan-networks
  [interfaces]
  (for [{:keys [up? loopback? networks] iface :name} interfaces
        :when (and up? (not loopback?))
        n networks]
    (assoc n :interface iface)))

(defn on-networks?
  "Is IPv4 address ip on one of interfaces' networks (output.networks/interfaces'
   :networks, up and not loopback)? nil when ip isn't IPv4 or no network is known."
  [ip interfaces]
  (let [bits (ipv4-bits ip)
        lans (lan-networks interfaces)]
    (when (and bits (seq lans))
      (boolean (some #(same-network? bits %) lans)))))

(defn- off-networks-text
  [host interfaces]
  (let [lans (lan-networks interfaces)]
    (str host " isn't on this computer's networks"
         (when (seq lans)
           (str " (" (str/join ", " (map #(str (:address %) "/" (:prefix %) " on " (:interface %)) lans)) ")"))
         ". Put the laser and this computer on one network, or check its address.")))

(defn- failed-check-text
  [{:keys [host error class os]}]
  (cond
    (= "java.net.UnknownHostException" class) (str "Can't find " host " on the network: check its name, or use its IP address.")
    (and (= :macos os) (no-route? error class)) macos-local-network
    :else (str error)))

(defn- outputs-list
  [outputs]
  (str/join ", " (map #(str/trim (str (:service-id %) " " (:name %))) outputs)))

(def ^:private unit-problems
  [[:malfunction "reports a malfunction" "it reports a permanent malfunction, such as a blown fuse"]
   [:offline "isn't ready" "it says it is unavailable: it may be starting up, too hot, or stopped by its E-Stop"]
   [:excluded "is set to refuse this app" "it is set to refuse client group 0, which this app sends in"]
   [:occupied "every connection it takes is in use" "another controller may be using it"]])

(defn- unit-problem
  [status]
  (first (filter #(true? (get status (first %))) unit-problems)))

(defn- refused-line
  [reach]
  (when-let [{:keys [kind] :as refused} (idn-host/reach-refusal reach)]
    {:text (str (:address refused) " is a " (name kind) " address")
     :tooltip (refused-host-text refused)
     :tone :attention}))

(defn reach-line
  "{:text :tooltip :tone} of an address check ([:rig-ui :reach id], hello/check-unit's
   result), :tone :attention when it needs a look, else nil; nil before any check.
   It never says the laser receives nothing."
  [{:keys [state host address unit-name status outputs missing-output at-ms networks] :as reach}]
  (case state
    :checking {:text (str "Checking " host "…") :tooltip (str "Asking " host " whether it answers IDN-Hello") :tone nil}
    :answering (let [[_ problem detail] (unit-problem status)
                     answered (str address " answered an IDN-Hello check at " (clock-text at-ms) ": ")]
                 (cond
                   problem {:text (str "Answers, but " problem) :tooltip (str answered detail) :tone :attention}
                   missing-output {:text (str "Answers, but has no output " missing-output)
                                   :tooltip (str "Its laser outputs: " (outputs-list outputs)) :tone :attention}
                   :else {:text (str "Answers · " (if (str/blank? unit-name) address unit-name))
                          :tooltip (str answered
                                        (case (count outputs)
                                          0 "it listed no laser outputs"
                                          1 "1 laser output"
                                          (str (count outputs) " laser outputs"))
                                        (when (= :streaming (:occupied status))
                                          ". Every connection it takes is in use, by this app's stream or by another controller"))
                          :tone nil}))
    :silent (or (refused-line reach)
                {:text (str "No answer from " host)
                 :tooltip (if (false? (on-networks? address networks))
                            (off-networks-text address networks)
                            (str "Nothing answered within 1 s. Check the laser's power, cable and address. "
                                 "A firewall can block answers even when the laser receives."))
                 :tone :attention})
    :failed (or (refused-line reach)
                {:text (str "Couldn't check " host) :tooltip (failed-check-text reach) :tone :attention})
    nil))
