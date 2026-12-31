(ns laser-show.views.tabs.projectors-test
  "Pure helpers of the projectors tab: the output status line and the header
   of the rig strip (views/components/rig_strip.clj), the scan-rate
   field's parser, the inspector's title, and a calibration box's event."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.status.words :as words]
            [laser-show.test-support.desc :as desc]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.rig-strip :as rig-strip]
            [laser-show.views.tabs.projectors]))

(def ^:private output-status-text rig-strip/output-status-text)
(def ^:private parse-scan-rate #'laser-show.views.tabs.projectors/parse-scan-rate)
(def ^:private kept-settings-lines #'laser-show.views.tabs.projectors/kept-settings-lines)

(deftest kept-settings-lines-test
  (is (= ["Serial: NV-00123" "Output: 0"] (kept-settings-lines {:serial "NV-00123" :output 0}))
      "a driver that isn't installed: its settings as key: value lines, in their order, the keys humanised")
  (is (= ["Max packet bytes: 1400" "Fast: true" "Mode: wide" "Pins: [1 2]" "Ns key: x"]
         (kept-settings-lines {:max-packet-bytes 1400 :fast? true :mode :wide :pins [1 2] :acme/ns-key "x"})))
  (is (= [] (kept-settings-lines nil)))
  (is (= [] (kept-settings-lines {}))))

(deftest output-status-text-test
  (is (= "Streaming · 25.0 fps (limited by scan rate)"
         (output-status-text {:state :streaming :fps 25.0 :scan-limited? true})))
  (is (= "Streaming · 24.6 fps (limited by scan rate) · Corner Pin skipped"
         (output-status-text {:state :streaming :fps 24.63 :scan-limited? true :warning "Corner Pin skipped"}))
      "a live fps to one decimal, then the scan-rate note, then the warning")
  (is (= "Streaming" (output-status-text {:state :streaming})))
  (is (= "Starting…" (output-status-text {:state :starting})))
  (is (nil? (output-status-text nil)) "not streaming: no line"))

(def ^:private nova {:name "Nova" :found? true :driver-installed? true})

(deftest card-status-text-test
  (is (= {:text "Driver not installed" :tone :fault
          :tooltip "Nova: its driver, :acme/nova, isn't installed. Put its add-on in the Add-ons folder. (Output driver :acme/nova is not installed)"}
         (rig-strip/card-status-text {:state :error :kind :not-installed :driver :acme/nova :error "Output driver :acme/nova is not installed"}
                                     (assoc nova :driver-installed? false)))
      "short on the card; the sentence, what to do and the raw text in its tooltip")
  (is (= {:text "Driver not responding" :tone :fault
          :tooltip "Nova: its driver isn't responding. Turn it off. (The output driver is not responding)"}
         (rig-strip/card-status-text {:state :error :kind :stuck :error "The output driver is not responding"} nova)))
  (is (= {:text "In use by ShowCtl on 10.0.0.3" :tooltip "Nova: in use by ShowCtl on 10.0.0.3." :tone :attention}
         (rig-strip/card-status-text {:state :error :error "In use by ShowCtl on 10.0.0.3" :busy? true} nova)))
  (is (= {:text "Safety: dark" :tone :fault :tooltip "Nova: its safety check failed, so it is dark. Open its card. (boom)"}
         (rig-strip/card-status-text {:state :error :kind :safety :error "Safety error: output off" :detail "boom"} nova)))
  (is (= {:text "Can't find host" :tone :fault
          :tooltip "Nova: can't find nova.invalid on the network. Check its host name. (java.net.UnknownHostException: nova.invalid)"}
         (rig-strip/card-status-text {:state :error :error "java.net.UnknownHostException: nova.invalid"
                                      :cause {:class "java.net.UnknownHostException" :message "nova.invalid"}}
                                     (assoc nova :host "nova.invalid" :port 7255)))
      "no Java class name on the card")
  (is (= {:text "Streaming · 60.0 fps" :tooltip "Streaming · 60.0 fps" :tone nil}
         (rig-strip/card-status-text {:state :streaming :fps 60.0} nova)))
  (is (= {:text "Streaming · 60.0 fps · Interlock open" :tooltip "Streaming · 60.0 fps · Interlock open" :tone :attention}
         (rig-strip/card-status-text {:state :streaming :fps 60.0 :warning "Interlock open"} nova)))
  (is (= {:text "Not found in the last scan" :tooltip "Not found in the last scan" :tone :attention}
         (rig-strip/card-status-text nil (assoc nova :found? false))))
  (is (nil? (rig-strip/card-status-text nil nova))))

(deftest card-status-names-a-broadcast-address-while-it-streams-test
  (let [all {:name "All" :host "255.255.255.255" :port 7255 :service-id 1 :found? true :driver-installed? true
             :shared-host {:kind :broadcast :address "255.255.255.255"}
             :reach {:state :silent :host "255.255.255.255" :address "255.255.255.255" :at-ms 0}}
        warning "255.255.255.255 is a broadcast address: every unit that takes its packets draws this laser's picture, whatever that unit's own zone says."]
    (is (= {:text "255.255.255.255 is a broadcast address" :tooltip warning :tone :attention}
           (rig-strip/card-status-text nil all)))
    (is (= {:text "Streaming · 60.0 fps · broadcast address" :tooltip (str "Streaming · 60.0 fps\n" warning) :tone :attention}
           (rig-strip/card-status-text {:state :streaming :fps 60.0} all)))))

(deftest card-status-shows-the-address-check-test
  (let [truss {:name "Truss" :host "10.0.0.5" :port 7255 :service-id 1 :found? true :driver-installed? true}
        silent {:state :silent :host "10.0.0.5" :address "10.0.0.5" :at-ms 0}
        answering {:state :answering :host "10.0.0.5" :address "10.0.0.5" :unit-name "Truss" :outputs [] :at-ms 0}]
    (is (= "No answer from 10.0.0.5" (:text (rig-strip/card-status-text nil (assoc truss :reach silent))))
        "not streaming: the check's line")
    (is (= "Answers · Truss" (:text (rig-strip/card-status-text nil (assoc truss :reach answering :found? false))))
        "an answer beats \"Not found in the last scan\"")
    (is (= {:text "Streaming · 60.0 fps · no answer" :tone :attention}
           (select-keys (rig-strip/card-status-text {:state :streaming :fps 60.0} (assoc truss :reach silent)) [:text :tone]))
        "streaming, it says so, in amber, and never claims the laser gets nothing")
    (is (= "Streaming · 60.0 fps" (:text (rig-strip/card-status-text {:state :streaming :fps 60.0} (assoc truss :reach answering)))))
    (is (= "Can't find host"
           (:text (rig-strip/card-status-text {:state :error :error "java.net.UnknownHostException: x"
                                               :cause {:class "java.net.UnknownHostException" :message "x"}} (assoc truss :reach silent))))
        "an error, as before")))

(deftest rig-header-text-test
  (is (= "4 outputs · 3 on" (rig-strip/header-text [{:enabled? true} {:enabled? true} {:enabled? false} {:enabled? true}])))
  (is (= "1 output · 1 on" (rig-strip/header-text [{:enabled? true}])))
  (is (= "Tick On on a card to send it output." (rig-strip/header-text [{:enabled? false} {:enabled? false}]))))

(deftest rig-header-lines-test
  (let [scan {:at-ms 0 :timeout-ms 3000 :found 0 :new 0 :networks []}]
    (is (= [nil nil] (map #(rig-strip/header-lines [] %) [nil scan]))
        "no cards: the empty rig's panel says what to do, scanned or not")
    (is (= {:count "1 output · 1 on" :scan (words/scan-summary (assoc scan :found 1) [{:enabled? true :found? true}])}
           (rig-strip/header-lines [{:enabled? true :found? true}] (assoc scan :found 1)))
        "with cards, the count, then the scan")))

(deftest parse-scan-rate-test
  (doseq [[text expected] [["25000" 25000] ["25 000" 25000] ["25,000" 25000] [" 30000 " 30000]
                           ["25k" 25000] ["25K" 25000] ["27.5k" 27500] ["0" 0]
                           ["" nil] ["abc" nil] ["-5" nil] ["2.5" nil] ["25kk" nil] ["k" nil]]]
    (is (= expected (parse-scan-rate text)) (pr-str text))))

(deftest a-rate-over-the-drivers-maximum-says-what-runs-test
  (let [runs-at (fn [scan-rate]
                  (-> (desc/starter-state)
                      (assoc-in [:backend :output :drivers :test/slow]
                                {:id :test/slow :name "Slow" :transport :other :fields []
                                 :capabilities {:scan-rate {:min 5000 :max 30000 :default 30000}}})
                      (assoc :projectors {:a {:name "Slow" :driver :test/slow :driver-config {} :scan-rate scan-rate}})
                      (assoc-in [:projector-ui :active-projector] :a)
                      (desc/main-window :projectors)
                      (desc/by-id "projector-scan-rate-runs-at")
                      :text))]
    (is (= ["runs at 30000" nil nil] (map runs-at [60000 20000 2000]))
        "one in its range, or under its minimum, runs as stored")))

(deftest a-blank-name-titles-the-inspector-with-the-id-test
  (let [title (fn [projector-name]
                (-> (domains/build-initial-state)
                    (assoc-in [:projectors :projector/a] {:name projector-name :host "10.0.0.2"})
                    (assoc-in [:projector-ui :active-projector] :projector/a)
                    (desc/main-window :projectors)
                    (desc/by-id "projector-config-title")
                    :text))]
    (is (= "Stage left" (title "Stage left")))
    (is (= "a" (title "")) "as the rig names it (rig/projector-name)")))

(deftest a-lasers-inspector-controls-send-their-events-test
  (let [id #uuid "00000000-0000-0000-0000-0000000000a2"
        tree (-> (desc/starter-state)
                 (assoc :projectors {:a {:name "Fake 1" :host "127.0.0.1" :port 7255 :enabled? true}})
                 (assoc-in [:projector-ui :active-projector] :a)
                 (assoc-in [:chains :projector-effects :a :items]
                           [{:id id :effect-id :axis-transform :enabled? true
                             :params {:mirror-x? false :mirror-y? false :swap-axes? false}}])
                 (assoc-in [:list-ui (tg/laser-list :a)] {:selected-ids #{id} :last-selected-id id})
                 (desc/main-window :projectors))
        mirror-x (desc/by-id tree "param-mirror-x-check")
        clamp (desc/by-id tree (str "clamp-after-transform-" id))]
    (is (= "Mirror X" (:text mirror-x)))
    (is (= {:event/type :chain/update-param :domain :projector-effects :entity-key :a :effect-path [0]
            :effect-instance-id id :param-key :mirror-x? :fx/event true}
           ((get-in mirror-x [:user-data :on-change]) true)))
    (is (true? (:selected clamp)) "a transform's points are clamped until the user says otherwise")
    (is (= {:event/type :chain/set-clamp-after :domain :projector-effects :entity-key :a :effect-path [0]
            :effect-instance-id id :value false}
           (:on-action clamp)))
    (is (= {:event/type :projectors/request-remove :projector-id :a}
           (:on-action (desc/by-id tree "projector-remove-button"))))
    (is (= {:event/type :projectors/add-effect :projector-id :a
            :effect {:effect-id :decimate :params {:kpps 25 :fps 30}}}
           (:on-action (desc/by-id tree "projector-add-effect-decimate"))))))
