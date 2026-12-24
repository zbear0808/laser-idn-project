(ns laser-show.status.words-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.idn.host :as idn-host]
            [laser-show.status.words :as words])
  (:import [java.time LocalDate LocalTime ZoneId ZonedDateTime]))

(def ^:private balcony {:name "Balcony" :host "10.0.0.5" :port 7255})

(defn- raw [^Throwable e] (output-errors/message e))

(deftest laser-error-sentences-test
  (testing "the exceptions the IDN driver meets, as the status words them"
    (is (= {:short "Can't find host"
            :text "Balcony: can't find balcony-laser.invalid on the network"
            :fix "Check its host name."
            :raw "java.net.UnknownHostException: balcony-laser.invalid"}
           (words/laser-error {:state :error :error (raw (java.net.UnknownHostException. "balcony-laser.invalid"))}
                              (assoc balcony :host "balcony-laser.invalid"))))
    (is (= "Balcony: can't find truss.local on the network"
           (:text (words/laser-error {:state :error :error (raw (java.net.UnknownHostException. "truss.local: unknown host"))}
                                     (assoc balcony :host "truss.local"))))
        "the host the card has, not the JDK's \"x: unknown host\"")
    (is (= "Balcony: can't find truss.local on the network"
           (:text (words/laser-error {:state :error :error (raw (java.net.UnknownHostException. "truss.local: unknown host"))}
                                     (dissoc balcony :host)))))
    (is (= {:short "Can't reach it" :text "Balcony: no network on this computer reaches 10.0.0.5"
            :fix "Check the cable or Wi-Fi." :raw "java.net.SocketException: Network is unreachable"}
           (words/laser-error {:state :error :error (raw (java.net.SocketException. "Network is unreachable"))} balcony)))
    (is (= "No answer"
           (:short (words/laser-error {:state :error :error (raw (java.net.NoRouteToHostException. "No route to host"))} balcony))
           (:short (words/laser-error {:state :error :error (raw (java.net.SocketException. "Host is down"))} balcony))))
    (is (= "Balcony: 10.0.0.5 doesn't answer"
           (:text (words/laser-error {:state :error :error (raw (java.net.NoRouteToHostException. "No route to host"))} balcony))))
    (is (= {:short "Port refused" :text "Balcony: 10.0.0.5 refuses port 7255" :fix "Check its port and IDN input."
            :raw "java.net.PortUnreachableException: ICMP Port Unreachable"}
           (words/laser-error {:state :error :error (raw (java.net.PortUnreachableException. "ICMP Port Unreachable"))} balcony)))
    (is (= {:short "Not allowed" :text "Balcony: this computer won't send to 10.0.0.5"
            :fix "A firewall may block UDP port 7255, or it is a network's broadcast address."
            :raw "java.net.SocketException: Permission denied"}
           (words/laser-error {:state :error :error (raw (java.net.SocketException. "Permission denied"))} balcony)))
    (is (= "Not allowed"
           (:short (words/laser-error {:state :error :error (raw (java.net.BindException. "Permission denied"))} balcony)))
        "how the JDK reports a broadcast address the OS refuses"))
  (testing "every refusal the IDN driver words is read, not shown raw"
    (doseq [[host ip kind text] [["10.0.0.255" "10.0.0.255" :broadcast "10.0.0.255 is a broadcast address"]
                                 ["all.example" "10.0.0.255" :broadcast "all.example (10.0.0.255) is a broadcast address"]
                                 ["ff02::1" "ff02::1" :multicast "ff02::1 (ff02:0:0:0:0:0:0:1) is a multicast address"]]
            :let [message (idn-host/refusal-message host (java.net.InetAddress/ofLiteral ip) kind)]]
      (is (= (str "Balcony: " text ", which more than one laser can take, so it is dark")
             (:text (words/laser-error {:state :error :error message} balcony))))))
  (testing "an address more than one laser can take, as the IDN driver refuses it"
    (is (= {:short "Broadcast address"
            :text "Balcony: 10.0.0.255 is a broadcast address, which more than one laser can take, so it is dark"
            :fix "Set the laser's own address on its card." :raw "Won't send to 10.0.0.255: a broadcast address"}
           (words/laser-error {:state :error :error "Won't send to 10.0.0.255: a broadcast address"} balcony)))
    (is (= ["Multicast address" "Balcony: all.example (239.0.0.1) is a multicast address, which more than one laser can take, so it is dark"]
           ((juxt :short :text) (words/laser-error {:state :error :error "Won't send to all.example (239.0.0.1): a multicast address"} balcony)))))
  (testing "the runtime's own messages"
    (is (= {:short "No host" :text "Balcony has no host address" :fix "Set its host on its card." :raw "No host"}
           (words/laser-error {:state :error :error "No host"} balcony)))
    (is (= {:short "Driver not installed" :text "Balcony: its driver, :acme/nova, isn't installed"
            :fix "Put its add-on in the Add-ons folder." :raw "Output driver :acme/nova is not installed"}
           (words/laser-error {:state :error :error "Output driver :acme/nova is not installed"} balcony)))
    (is (= {:short "Driver not responding" :text "Balcony: its driver isn't responding" :fix "Turn it off."
            :raw "The output driver is not responding"}
           (words/laser-error {:state :error :kind :stuck :error "The output driver is not responding"} balcony)))
    (is (= {:short "Safety: dark" :text "Balcony: its safety check failed, so it is dark" :fix "Open its card."
            :raw "boom"}
           (words/laser-error {:state :error :kind :safety :error "Safety error: output off" :detail "boom"} balcony)))
    (is (= {:short "In use by ShowCtl on 10.0.0.3" :text "Balcony: in use by ShowCtl on 10.0.0.3" :fix nil
            :raw "In use by ShowCtl on 10.0.0.3"}
           (words/laser-error {:state :error :error "In use by ShowCtl on 10.0.0.3" :busy? true} balcony)))
    (is (= {:short "Output stopped" :text "Balcony's output stopped unexpectedly" :fix "Turn it off and on."
            :raw "The streaming thread ended"}
           (words/laser-error {:state :error :error "The streaming thread ended"} balcony))))
  (testing "nil unless the status is an error"
    (is (nil? (words/laser-error {:state :streaming :fps 60.0} balcony)))
    (is (nil? (words/laser-error nil balcony)))))

(deftest unknown-message-is-kept-test
  (is (= {:short "E-stop active" :text "Balcony: E-stop active" :fix nil :raw "E-stop active"}
         (words/laser-error {:state :error :error "E-stop active"} balcony)))
  (is (= {:short "Laser R: open failed" :text "Laser R: open failed" :fix nil :raw "Laser R: open failed"}
         (words/laser-error {:state :error :error "Laser R: open failed"} {:name "Laser R"}))
      "a message that already starts with the laser's name isn't named twice")
  (is (= "java.io.IOException: odd" (:short (words/laser-error {:state :error :error "java.io.IOException: odd"} balcony)))))

(defn- at-ms
  [hh mm]
  (.toEpochMilli (.toInstant (ZonedDateTime/of (LocalDate/of 2026 12 13) (LocalTime/of hh mm) (ZoneId/systemDefault)))))

(def ^:private networks
  [{:name "lo0" :up? true :loopback? true :broadcasts []}
   {:name "en0" :up? true :loopback? false :broadcasts ["192.168.1.255"]}
   {:name "en7" :up? true :loopback? false :broadcasts ["10.0.0.255"]}
   {:name "en9" :up? false :loopback? false :broadcasts ["172.16.0.255"]}])

(deftest scan-summary-test
  (let [scan {:at-ms (at-ms 14 2) :timeout-ms 3000 :found 3 :new 1 :networks networks}]
    (is (nil? (words/scan-summary nil [])) "no scan yet: nothing")
    (is (= "Scan at 14:02 found 3 outputs, 1 new: it's Off until you tick On."
           (words/scan-summary scan [{:found? true}])))
    (is (= "Scan at 14:02 found 3 outputs, 2 new: they're Off until you tick On."
           (words/scan-summary (assoc scan :new 2) [])))
    (is (= "Scan at 14:02 found 1 output, none new."
           (words/scan-summary (assoc scan :found 1 :new 0) [{:found? true}])))
    (is (= "Scan at 14:02 found 1 output, none new. 2 lasers in the rig weren't found."
           (words/scan-summary (assoc scan :found 1 :new 0) [{:found? true} {:found? false} {:found? false}])))
    (is (= (str "Scan at 14:02: no laser answered within 3 s. Is it on, with IDN output on? "
                "Is it on a network this computer is on (en0, en7)? A firewall can block UDP port 7255. "
                "Or add it by its address: Add Manual...")
           (words/scan-summary (assoc scan :found 0 :new 0) [])))
    (is (= (str "Scan at 14:02: no laser answered within 3 s. Is it on, with IDN output on? "
                "This computer isn't on a network. A firewall can block UDP port 7255. "
                "Or add it by its address: Add Manual...")
           (words/scan-summary (assoc scan :found 0 :new 0 :networks (take 1 networks)) [])))
    (is (= "Scan at 14:02 found no laser: none of the 3 in the rig answered. A firewall can block UDP port 7255."
           (words/scan-summary (assoc scan :found 0 :new 0) [{:found? false} {:found? false} {:found? false}])))
    (is (= "Scan at 14:02 failed: Network is unreachable."
           (words/scan-summary {:at-ms (at-ms 14 2) :failed? true :error "Network is unreachable"} [])))
    (is (= "Scan at 14:02 failed."
           (words/scan-summary {:at-ms (at-ms 14 2) :failed? true :error nil} [])))))

(deftest reach-line-test
  (let [at (at-ms 14 2)]
    (is (nil? (words/reach-line nil)) "never checked: nothing")
    (is (= {:text "Checking 10.0.0.5…" :tooltip "Asking 10.0.0.5 whether it answers IDN-Hello" :tone nil}
           (words/reach-line {:state :checking :host "10.0.0.5"})))
    (is (= {:text "Answers · StageMate Truss" :tooltip "10.0.0.5 answered an IDN-Hello check at 14:02: 1 laser output"
            :tone nil}
           (words/reach-line {:state :answering :host "10.0.0.5" :address "10.0.0.5" :unit-name "StageMate Truss"
                              :outputs [{:service-id 1 :name "Laser"}] :at-ms at})))
    (is (= "Answers · 10.0.0.5"
           (:text (words/reach-line {:state :answering :host "10.0.0.5" :address "10.0.0.5" :unit-name "" :outputs [] :at-ms at})))
        "a unit without a name: its address")
    (is (= {:text "Answers, but has no output 3" :tooltip "Its laser outputs: 1 Laser" :tone :attention}
           (words/reach-line {:state :answering :host "10.0.0.5" :address "10.0.0.5" :unit-name "T" :at-ms at
                              :outputs [{:service-id 1 :name "Laser"}] :missing-output 3})))
    (is (= {:text "No answer from 10.0.0.5"
            :tooltip (str "Nothing answered within 1 s. Check the laser's power, cable and address. "
                          "A firewall can block answers even when the laser receives.")
            :tone :attention}
           (words/reach-line {:state :silent :host "10.0.0.5" :address "10.0.0.5" :at-ms at})))
    (is (= {:text "Couldn't check truss.local" :tooltip "truss.local: nodename nor servname provided" :tone :attention}
           (words/reach-line {:state :failed :host "truss.local" :error "truss.local: nodename nor servname provided"
                              :class "java.net.SocketException"})))))

(deftest reach-line-says-when-a-unit-wont-play-test
  (let [line (fn [& bits]
               (words/reach-line {:state :answering :host "10.0.0.5" :address "10.0.0.5" :unit-name "Truss" :at-ms (at-ms 14 2)
                                  :outputs [{:service-id 1 :name "Laser"}]
                                  :status (merge {:malfunction false :offline false :excluded false :occupied false :realtime true}
                                                 (zipmap bits (repeat true)))}))]
    (is (= "Answers · Truss" (:text (line))))
    (doseq [[bit text] {:malfunction "Answers, but reports a malfunction"
                        :offline "Answers, but isn't ready"
                        :excluded "Answers, but is set to refuse this app"
                        :occupied "Answers, but every connection it takes is in use"}]
      (is (= text (:text (line bit))))
      (is (= :attention (:tone (line bit))))
      (is (str/starts-with? (:tooltip (line bit)) "10.0.0.5 answered an IDN-Hello check at 14:02: ")))
    (is (= "Answers, but reports a malfunction" (:text (line :occupied :malfunction))) "the worst first")
    (is (= {:text "Answers · Truss" :tone nil
            :tooltip (str "10.0.0.5 answered an IDN-Hello check at 14:02: 1 laser output. "
                          "Every connection it takes is in use, by this app's stream or by another controller")}
           (words/reach-line {:state :answering :host "10.0.0.5" :address "10.0.0.5" :unit-name "Truss" :at-ms (at-ms 14 2)
                              :outputs [{:service-id 1 :name "Laser"}] :status {:occupied :streaming}}))
        "while one of our lasers streams to it")
    (is (= "Answers, but every connection it takes is in use"
           (:text (words/reach-line {:state :answering :host "10.0.0.5" :address "10.0.0.5" :at-ms (at-ms 14 2)
                                     :outputs [{:service-id 1 :name "Laser"}] :missing-output 3 :status {:occupied true}})))
        "before an output it lacks")))

(def ^:private home-networks
  [{:name "lo0" :up? true :loopback? true :broadcasts ["127.255.255.255"] :networks [{:address "127.0.0.1" :prefix 8}]}
   {:name "en0" :up? true :loopback? false :broadcasts ["192.168.1.255"] :networks [{:address "192.168.1.20" :prefix 24}]}])

(deftest on-networks-test
  (is (true? (words/on-networks? "192.168.1.50" home-networks)))
  (is (false? (words/on-networks? "10.0.0.5" home-networks)))
  (is (nil? (words/on-networks? "fe80::1" home-networks)) "not IPv4: no claim")
  (is (nil? (words/on-networks? "truss.local" home-networks)))
  (is (false? (words/on-networks? "10.0.0.5" [{:name "odd" :up? true :loopback? false :networks [{:address "10.0.0.1"}]}]))
      "a network without a prefix holds nothing")
  (is (false? (words/on-networks? "127.0.0.2" home-networks)) "loopback isn't a network a laser is on")
  (is (true? (words/on-networks? "10.1.200.7" [{:name "eth0" :up? true :loopback? false :networks [{:address "10.1.0.1" :prefix 16}]}]))))

(deftest os-scan-sentences-test
  (let [scan {:at-ms (at-ms 14 2) :timeout-ms 3000 :found 0 :new 0 :networks networks}
        empty-start (str "Scan at 14:02: no laser answered within 3 s. Is it on, with IDN output on? "
                         "Is it on a network this computer is on (en0, en7)? ")]
    (is (= (str empty-start "Windows Firewall may be blocking the answers: allow Laser Show on Private networks "
                "(Windows Security → Firewall & network protection → Allow an app). Or add it by its address: Add Manual...")
           (words/scan-summary (assoc scan :os :windows) [])))
    (is (= (str empty-start "A firewall (ufw, firewalld) may drop the answers: allow UDP from port 7255. "
                "Or add it by its address: Add Manual...")
           (words/scan-summary (assoc scan :os :linux) [])))
    (is (= (str empty-start "If macOS asked about the local network, allow it in System Settings → Privacy & Security → "
                "Local Network. Or add it by its address: Add Manual...")
           (words/scan-summary (assoc scan :os :macos) [])))
    (is (= (str empty-start "A firewall can block UDP port 7255. Or add it by its address: Add Manual...")
           (words/scan-summary (assoc scan :os :other) [])))
    (is (= (str "Scan at 14:02 failed: macOS is keeping Laser Show off the local network. Turn Laser Show on in "
                "System Settings → Privacy & Security → Local Network, then Scan again.")
           (words/scan-summary {:at-ms (at-ms 14 2) :failed? true :error "No route to host" :os :macos} [])))
    (is (= "Scan at 14:02 failed: No route to host."
           (words/scan-summary {:at-ms (at-ms 14 2) :failed? true :error "No route to host" :os :linux} []))
        "elsewhere it means what it says")
    (is (= (str "Scan at 14:02 found no laser: the one in the rig didn't answer. The scan found nothing, but Truss "
                "(10.0.0.5) answers when asked directly: a firewall is probably dropping the scan's answers.")
           (words/scan-summary (assoc scan :os :windows)
                               [{:name "Truss" :found? true :reach {:state :answering :address "10.0.0.5"}}]))
        "the check answers, the scan doesn't: a firewall's signature")))

(deftest check-of-a-refused-address-test
  (let [line {:text "192.168.1.255 is a broadcast address"
              :tooltip "192.168.1.255 is a broadcast address: more than one laser can take what is sent there. Enter the laser's own address."
              :tone :attention}]
    (is (= line (words/reach-line {:state :silent :host "all.example" :address "192.168.1.255" :networks home-networks})))
    (is (= line (words/reach-line {:state :failed :host "192.168.1.255" :error "odd" :networks home-networks})))
    (is (= "No answer from 10.0.0.255"
           (:text (words/reach-line {:state :silent :host "10.0.0.255" :address "10.0.0.255" :networks home-networks})))
        "on no network of this computer")))

(deftest check-sentence-test
  (let [at (at-ms 14 2)]
    (is (= (str "10.0.0.5 isn't on this computer's networks (192.168.1.20/24 on en0). Put the laser and this computer "
                "on one network, or check its address.")
           (:tooltip (words/reach-line {:state :silent :host "10.0.0.5" :address "10.0.0.5" :at-ms at
                                        :os :macos :networks home-networks}))))
    (is (= "No answer from 10.0.0.5"
           (:text (words/reach-line {:state :silent :host "10.0.0.5" :address "10.0.0.5" :at-ms at
                                     :os :macos :networks home-networks}))))
    (is (str/starts-with? (:tooltip (words/reach-line {:state :silent :host "192.168.1.50" :address "192.168.1.50" :at-ms at
                                                       :os :macos :networks home-networks}))
                          "Nothing answered within 1 s.")
        "on this computer's network: the plain sentence")
    (is (= "Can't find truss.local on the network: check its name, or use its IP address."
           (:tooltip (words/reach-line {:state :failed :host "truss.local" :error "truss.local: unknown host"
                                        :class "java.net.UnknownHostException" :os :linux}))))
    (is (= (str "macOS is keeping Laser Show off the local network. Turn Laser Show on in System Settings → "
                "Privacy & Security → Local Network, then Scan again.")
           (:tooltip (words/reach-line {:state :failed :host "10.0.0.5" :error "No route to host"
                                        :class "java.net.NoRouteToHostException" :os :macos}))))
    (is (= "No route to host"
           (:tooltip (words/reach-line {:state :failed :host "10.0.0.5" :error "No route to host"
                                        :class "java.net.NoRouteToHostException" :os :other})))
        "an OS this doesn't know: the raw text")))
