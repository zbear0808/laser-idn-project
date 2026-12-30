(ns laser-show.subs.projectors-test
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects.calibration]
   [laser-show.animation.effects.color]
   [laser-show.animation.effects.intensity]
   [laser-show.animation.effects.points]
   [laser-show.animation.effects.shape]
   [laser-show.animation.effects.zone]
   [laser-show.events.core :as events]
   [laser-show.output.driver]
   [laser-show.state.core :as state]
   [laser-show.state.domains :as domains]
   [laser-show.subs.projectors :as projector-subs]
   [laser-show.test-support.grid :as tg]
   [laser-show.test-support.starter :as starter]
   [laser-show.test-support.subs :refer [base-state context runs-per-edit]]
   [laser-show.views.components.rig-strip :as rig-strip]))

(deftest connection-status-says-why-nothing-streams-test
  (let [said-at (fn [running? status]
                  (fx/sub-ctx (context (-> base-state
                                           (assoc-in [:backend :streaming :running?] running?)
                                           (assoc-in [:backend :streaming :status] status)))
                              projector-subs/connection-status))
        status-at (fn [running? status]
                    (select-keys (said-at running? status) [:running? :state :status-text]))]
    (is (= {:running? true :state :idle :status-text "No projectors enabled"}
           (status-at true {:engines 0 :wanted 0 :pending? false :projectors {}}))
        "streaming is on, with nothing to stream")
    (is (= {:running? true :state :streaming :status-text "Streaming to 1 of 1"}
           (status-at true {:engines 1 :wanted 1 :pending? false
                            :projectors {:a {:state :streaming :fps 59.8}}})))
    (is (= {:running? false :state :stopped :status-text "Not streaming"} (status-at false nil)))
    (is (= {:running? true :state :starting :status-text "Starting…"} (status-at true nil))
        "on, and the output runtime has published nothing yet")
    (testing "off: the intent goes first, whatever the last report says"
      (let [stopping {:engines 1 :wanted 0 :pending? false
                      :projectors {:a {:state :error :error "open failed"}}}]
        (is (= {:running? false :state :stopping :status-text "Stopping…"} (status-at false stopping))
            "an engine is still there, with an old error")
        (is (= [] (:errors (said-at false stopping))) "and its tooltip doesn't list that error"))
      (is (= ["Laser L: open failed"]
             (:errors (fx/sub-ctx (context (-> base-state
                                               (assoc-in [:projectors :a] {:name "Laser L"})
                                               (assoc-in [:backend :streaming :running?] true)
                                               (assoc-in [:backend :streaming :status]
                                                         {:engines 1 :wanted 1 :pending? false
                                                          :projectors {:a {:state :error :error "open failed"}}})))
                                  projector-subs/connection-status)))
          "on, an error is named for the rig's projector")
      (is (= {:running? false :state :stopped :status-text "Not streaming"}
             (status-at false {:engines 0 :wanted 0 :pending? true :projectors {}}))
          "a queued command alone is no engine"))))

(deftest connection-status-follows-published-projector-states-test
  (let [starting {:state :starting}
        streams {:state :streaming :fps 59.8}
        failed {:state :error :error "open failed"}
        sample (fn [engines wanted pending? projectors]
                 {:engines engines :wanted wanted :pending? pending? :projectors projectors})
        names {:a {:name "Laser L"} :b {:name "Laser R"}}]
    (doseq [[why status expected errors retiring?]
            [["a command pending" (sample 1 1 true {:a starting})
              [:starting "Starting…"] []]
             ["the queue drained, and it still starts" (sample 1 1 false {:a starting})
              [:starting "Starting…"] []]
             ["it streams" (sample 1 1 false {:a streams})
              [:streaming "Streaming to 1 of 1"] []]
             ["another one added, still pending" (sample 2 2 true {:a streams :b starting})
              [:starting "Updating outputs…"] []]
             ["one streams, the other starts" (sample 2 2 false {:a streams :b starting})
              [:mixed "Streaming to 1 of 2 · 1 starting"] []]
             ["both stream" (sample 2 2 false {:a streams :b streams})
              [:streaming "Streaming to 2 of 2"] []]
             ["B failed before it was registered" (sample 1 2 false {:a starting :b failed})
              [:error "0 of 2 streaming · 1 starting · 1 error"] ["Laser R: open failed"]]
             ["both failed, with no engine" (sample 0 2 false {:b failed :a (assoc failed :error "No host")})
              [:error "0 of 2 streaming · 2 errors"] ["Laser L has no host address" "Laser R: open failed"]]
             ["recovered: the errors go" (sample 2 2 false {:a streams :b streams})
              [:streaming "Streaming to 2 of 2"] []]
             ["two of three still start" (sample 3 3 false {:a streams :b starting :c starting})
              [:mixed "Streaming to 1 of 3 · 2 starting"] []]
             ["one not in the rig fails: its id names it" (sample 3 3 false {:a streams :b starting :c failed})
              [:error "Streaming to 1 of 3 · 1 starting · 1 error"] ["c: open failed"]]
             ["an old engine retires" (sample 2 1 true {:old streams :a streams})
              [:starting "Updating outputs…"] [] true]
             ["it fails while it retires" (sample 2 1 true {:old failed :a streams})
              [:error "Updating outputs… · 1 error"] ["old: open failed"] true]
             ["the new one fails while the old one, streaming, retires" (sample 2 1 true {:old streams :a failed})
              [:error "Updating outputs… · 1 error"] ["Laser L: open failed"] true]
             ["still there with nothing pending: never 2 of 1" (sample 2 1 false {:old streams :a streams})
              [:starting "Updating outputs…"] [] true]
             ["gone" (sample 1 1 false {:a streams})
              [:streaming "Streaming to 1 of 1"] []]
             ["a warning is no error, and its output counts once" (sample 2 2 false {:a (assoc streams :warning "Corner Pin skipped") :b streams})
              [:streaming "Streaming to 2 of 2"] []]]]
      (let [{:keys [running? state status-text] :as said} (projector-subs/connection-status-of true status names)]
        (testing (str why " " (pr-str status))
          (is (= expected [state status-text]))
          (is (= errors (:errors said)) "the tooltip: a line for each error, by id")
          (is (= (boolean retiring?) (:retiring? said)))
          (is (= (= why "both failed, with no engine") (:all-failing? said)))
          (is (true? running?) "the intent, so the button stays Stop"))))))

(deftest a-blank-projector-name-labels-its-error-by-id-test
  (is (= ["a: open failed"]
         (:errors (projector-subs/connection-status-of true
                                             {:engines 1 :wanted 1 :pending? false
                                              :projectors {:a {:state :error :error "open failed"}}}
                                             {:a {:name ""}})))
      "as the rig names it (rig/projector-name), never \": open failed\""))

(deftest rig-cards-test
  (let [s (-> base-state
              (assoc :projectors {:l {:name "Laser L" :host "10.0.0.5" :service-id 1 :stable-id [:unit "0A 1B" 1] :enabled? true}
                                  :aud {:name "Aud" :host "10.0.0.12" :service-id 1 :enabled? true :exclude-from-all? true
                                        :tags #{:crowd-scanning}}
                                  :r {:name "Laser R" :host "10.0.0.7" :service-id 2 :enabled? true}
                                  :spare {:name "Spare" :host "10.0.0.9" :enabled? false}})
              (assoc-in [:projector-ui :active-projector] :r))
        cards (fx/sub-ctx (context s) projector-subs/rig-cards)]
    (is (= [:l :r :spare :aud] (mapv :id cards)) "in rig order: by IP as numbers")
    (is (= [1 2 nil nil] (mapv :position cards)) "the number is the place in E: none for one off or excluded")
    (is (= ["Laser L" "Laser R" "Spare" "Aud"] (mapv :name cards)))
    (is (= ["10.0.0.5 #1" "10.0.0.7 #2" "10.0.0.9" "10.0.0.12 #1"] (mapv :host-label cards)))
    (is (= [false true false false] (mapv :selected? cards)))
    (is (= [true true false true] (mapv :enabled? cards)))
    (is (= [false false false true] (mapv :excluded? cards)))
    (is (= #{:crowd-scanning} (:tags (last cards))))
    (is (= "Unit 0A 1B · output 1" (:identity (first cards))))
    (is (every? :found? cards) "before any scan, no card says it wasn't found")
    (testing "after a scan, a laser it didn't find says so"
      (let [scanned (-> s
                        (assoc-in [:rig-ui :scanned?] true)
                        (assoc-in [:projector-ui :discovered-devices] [{:address "10.0.0.5" :services [{:service-id 1}]}
                                                                        {:address "10.0.0.9" :services []}]))]
        (is (= [true false true false] (mapv :found? (fx/sub-ctx (context scanned) projector-subs/rig-cards))))))
    (testing "the outputs of one device know of each other"
      (let [two (assoc-in s [:projectors :l2] {:name "Laser L2" :host "10.0.0.5" :service-id 2 :enabled? true})]
        (is (= {:l true :l2 true :r false}
               (into {} (keep #(when (#{:l :l2 :r} (:id %)) [(:id %) (:multi-output? %)]))
                     (fx/sub-ctx (context two) projector-subs/rig-cards))))))))

(deftest active-projector-is-nil-for-a-dangling-id-test
  (let [s (assoc base-state :projectors {:r {:name "Laser R" :host "10.0.0.7"}})
        active #(fx/sub-ctx (context (assoc-in s [:projector-ui :active-projector] %)) projector-subs/active-projector)]
    (is (= {:id :r :name "Laser R" :host "10.0.0.7"} (active :r)))
    (is (nil? (active :gone)) "no projector, so the inspector shows none")
    (is (nil? (active nil)))
    (testing "with no projectors at all"
      (is (nil? (fx/sub-ctx (context (assoc-in base-state [:projector-ui :active-projector] :gone)) projector-subs/active-projector))))))

(defn- matrix [projectors & {:keys [middle zone-groups]}]
  (fx/sub-ctx (context (cond-> (assoc base-state :projectors projectors)
                         middle (assoc-in [:rig :middle] middle)
                         zone-groups (assoc :zone-groups zone-groups)))
              projector-subs/rig-matrix))

(defn- column [m id]
  (into {} (map (fn [row] [(:id row) (get-in row [:cells id])])) (:rows m)))

(deftest rig-matrix-marks-test
  (testing "one laser: Left and Odd are its left half, Right and Even its right half"
    (let [m (matrix {:p {:name "P" :host "10.0.0.1" :zone-groups []}})]
      (is (= [:p] (:columns m)))
      (is (= [:all :auto/left :auto/right :auto/center :auto/odd :auto/even :each-laser :crowd :graphics]
             (mapv :id (:rows m)))
          "All, the automatic groups, each laser, then your groups by name")
      (is (= {:all :whole :auto/left :left-half :auto/right :right-half :auto/center :whole :auto/odd :left-half
              :auto/even :right-half :each-laser :whole :crowd :not-member :graphics :not-member}
             (column m :p)))
      (is (= [:all :auto :auto :auto :auto :auto :laser :custom :custom] (mapv :kind (:rows m))))
      (is (= ["All" "Left" "Right" "Center" "Odd" "Even" "Each laser" "Crowd Scanning" "Graphics"] (mapv :name (:rows m))))))
  (testing "three lasers, the middle one split; one off and one excluded from All"
    (let [m (matrix {:a {:name "A" :host "10.0.0.1"} :b {:name "B" :host "10.0.0.2"} :c {:name "C" :host "10.0.0.3"}
                     :off {:name "Off" :host "10.0.0.4" :enabled? false :zone-groups [:graphics]}
                     :aud {:name "Aud" :host "10.0.0.5" :exclude-from-all? true :zone-groups [:crowd]}})]
      (is (= [:a :b :c :off :aud] (:columns m)))
      (is (= {:all :whole :auto/left :whole :auto/right :not-in :auto/center :not-in :auto/odd :whole :auto/even :not-in
              :each-laser :whole :crowd :not-member :graphics :not-member}
             (column m :a)))
      (is (= {:all :whole :auto/left :left-half :auto/right :right-half :auto/center :whole :auto/odd :not-in
              :auto/even :whole :each-laser :whole :crowd :not-member :graphics :not-member}
             (column m :b))
          "the middle laser: ◧ in Left, ◨ in Right")
      (is (= {:all :off :auto/left :off :auto/right :off :auto/center :off :auto/odd :off :auto/even :off
              :each-laser :off :crowd :not-member :graphics :member}
             (column m :off))
          "a laser that is off: – in All and the automatic rows; its own groups still say what it's in")
      (is (= {:all :excluded :auto/left :excluded :auto/right :excluded :auto/center :excluded :auto/odd :excluded
              :auto/even :excluded :each-laser :whole :crowd :member :graphics :not-member}
             (column m :aud))
          "excluded: × in All and the automatic rows, but it has its own group")))
  (testing "the middle in both: whole in both"
    (let [m (matrix {:a {:host "10.0.0.1"} :b {:host "10.0.0.2"} :c {:host "10.0.0.3"}} :middle :both)]
      (is (= [:whole :whole] ((juxt :auto/left :auto/right) (column m :b)))))))

(deftest projector-load-test
  (let [load {:points-in 3000 :points 1800 :budget 1250 :min-fps 20 :scan-rate 25000
              :est-fps 8 :guard-fps 16 :reduced-pct 40 :dim-pct 0 :regions 0}
        ctx (context (-> (domains/build-initial-state)
                         (assoc-in [:backend :streaming :status :projectors]
                                   {:p1 {:state :streaming :fps 19.9 :low? true :load load}
                                    :p4 {:state :error :error "gone"}})))]
    (is (= {:load load :low? true} (fx/sub-ctx ctx projector-subs/projector-load :p1)))
    (is (nil? (fx/sub-ctx ctx projector-subs/projector-load :p4)) "not streaming: no load")))

(def ^:private bridge
  {:name "Bridge" :driver :lsps :driver-config {:host "127.0.0.1" :port 7266}
   :stable-id [:manual :lsps :b] :enabled? true})

(defn- with-drivers [s]
  (assoc-in s [:backend :output :drivers] (laser-show.output.driver/descriptors)))

(deftest rig-cards-show-driver-summary-test
  (let [s (-> base-state
              with-drivers
              (assoc :projectors {:l {:name "Laser L" :host "10.0.0.5" :service-id 1 :enabled? true}
                                  :b bridge
                                  :b2 (assoc bridge :name "Bridge 2" :stable-id [:manual :lsps :b2])
                                  :nova {:name "Nova" :driver :acme/nova :driver-config {:serial "NV-00123"}
                                        :stable-id [:device :acme/nova "NV-00123" 0] :enabled? false}}))
        by-id #(into {} (map (juxt :id %)) (fx/sub-ctx (context %2) projector-subs/rig-cards))]
    (is (= {:l "10.0.0.5 #1" :b "LSPS · 127.0.0.1:7266" :b2 "LSPS · 127.0.0.1:7266" :nova "acme/nova · not installed"}
           (by-id :host-label s))
        "the address line is driver/summary")
    (is (= {:l :idn :b :lsps :b2 :lsps :nova :acme/nova} (by-id :driver s)))
    (is (= {:l ["10.0.0.5 #1" nil] :b ["LSPS" "127.0.0.1:7266"] :b2 ["LSPS" "127.0.0.1:7266"]
            :nova ["acme/nova" "not installed"]}
           (by-id :address-lines s))
        "on two lines for another driver")
    (is (= {:l false :b false :b2 false :nova false} (by-id :multi-output? s))
        "lasers without a host aren't one device's outputs")
    (is (= {:l true :b true :b2 true :nova true} (by-id :identifiable? s)))
    (is (= "Added by hand: a scan doesn't look for it" (:b (by-id :identity s))))
    (is (= "Device NV-00123 · output 0" (:nova (by-id :identity s))))
    (testing "after a scan, a driver without discovery or one that isn't installed is never marked missing"
      (let [scanned (-> s
                        (assoc-in [:rig-ui :scanned?] true)
                        (assoc-in [:projector-ui :discovered-devices] [{:address "10.0.0.9" :services []}]))]
        (is (= {:l false :b true :b2 true :nova true} (by-id :found? scanned)))))))

(deftest add-manual-form-sub-test
  (let [form #(fx/sub-ctx (context (assoc-in (with-drivers base-state) [:ui :dialogs :add-projector-manual] %)) projector-subs/add-manual-form)]
    (is (= [:idn :lsps] (mapv :id (fx/sub-ctx (context (with-drivers base-state)) projector-subs/add-manual-types))) "IDN first")
    (testing "IDN's fields, checked as its driver declares them"
      (doseq [[typed can-add? errors] [[{} false {:host "Host is required"}]
                                       [{:host nil :port nil} false {:host "Host is required"}]
                                       [{:host "10.0.0.5"} true {}]
                                       [{:host "10.0.0.5" :port "" :service-id "2"} true {}]
                                       [{:host "10.0.0.5" :port "72x"} false {:port "Port must be a whole number"}]
                                       [{:host "10.0.0.5" :port "99999"} false {:port "Port must be 1–65535"}]
                                       [{:host "10.0.0.5" :service-id "256"} false {:service-id "Service must be 0–255"}]]]
        (is (= {:driver :idn :can-add? can-add? :errors errors}
               (select-keys (form (assoc typed :open? true)) [:driver :can-add? :errors]))
            (pr-str typed))))
    (testing "an IDN host more than one unit takes: the form warns, and Add stays on"
      (let [lan [{:name "en0" :up? true :loopback? false :networks [{:address "10.0.0.176" :prefix 24}]}]
            form-on (fn [rig-ui host]
                      (fx/sub-ctx (context (-> (with-drivers base-state)
                                               (assoc :rig-ui rig-ui)
                                               (assoc-in [:ui :dialogs :add-projector-manual] {:open? true :host host})))
                                  projector-subs/add-manual-form))]
        (is (= {:can-add? true
                :host-warning "10.0.0.255 is a broadcast address: every unit that takes its packets draws this laser's picture, whatever that unit's own zone says."}
               (select-keys (form-on {:last-scan {:at-ms 1 :networks lan}} " 10.0.0.255 ") [:can-add? :host-warning])))
        (is (nil? (:host-warning (form-on {:last-scan {:at-ms 1 :networks lan}} "10.0.0.25"))))
        (is (nil? (:host-warning (form-on {} "10.0.0.255"))) "no interface list read")
        (is (= [true true] ((juxt :can-add? (comp some? :host-warning)) (form-on {} "239.0.0.1"))))))
    (let [{:keys [can-add? errors config fields]} (form {:open? true :driver :lsps})]
      (is (false? can-add?))
      (is (= {:host "Host is required"} errors))
      (is (= {:port 7266 :max-packet-bytes 1400 :listen-replies? false} config))
      (is (= [:host :port :max-packet-bytes :listen-replies?] (mapv :key fields))))
    (is (true? (:can-add? (form {:open? true :driver :lsps :driver-config {:host "127.0.0.1"}}))))
    (is (= {:port "Port must be 1–65535"}
           (:errors (form {:open? true :driver :lsps :driver-config {:host "127.0.0.1" :port "99999"}}))))
    (is (false? (:can-add? (form {:open? true :driver :acme/gone :driver-config {:host "h"}}))) "not installed")
    (testing "the name an unnamed one gets (the Name field's prompt)"
      (is (= "LSPS 1" (:default-name (form {:open? true :driver :lsps}))))
      (is (= "LSPS 2" (:default-name (fx/sub-ctx (context (-> (with-drivers base-state)
                                                                (assoc :projectors {:b (assoc bridge :name "LSPS 1")})
                                                                (assoc-in [:ui :dialogs :add-projector-manual] {:open? true :driver :lsps})))
                                                 projector-subs/add-manual-form))))
      (is (nil? (:default-name (form {:open? true}))) "IDN is named after its host"))))

(deftest projector-driver-sub-test
  (let [s (-> base-state with-drivers
              (assoc :projectors {:l {:name "Laser L" :host "10.0.0.5"} :b bridge
                                  :nova {:name "Nova" :driver :acme/nova :driver-config {:serial "NV-00123"}}}))
        info #(fx/sub-ctx (context s) projector-subs/projector-driver %)]
    (is (= {:driver :idn :idn? true :installed? true :name "IDN (ILDA Digital Network)"}
           (select-keys (info :l) [:driver :idn? :installed? :name])))
    (is (= {:driver :lsps :idn? false :installed? true :name "LSPS point stream (UDP)"
            :config {:host "127.0.0.1" :port 7266 :max-packet-bytes 1400 :listen-replies? false} :summary "LSPS · 127.0.0.1:7266"}
           (select-keys (info :b) [:driver :idn? :installed? :name :config :summary])))
    (is (= {:driver :acme/nova :installed? false :name "acme/nova" :config {:serial "NV-00123"} :fields []}
           (select-keys (info :nova) [:driver :installed? :name :config :fields]))
        "kept as it is, read only")
    (is (nil? (info :nope)))))

(deftest settings-that-arent-a-map-read-as-none-test
  (testing "lane B review: a :driver-config that isn't a map (a hand-edited rig file's) reads as none, so the projector's settings and its card still show"
    (let [message "Output driver :lsps's settings must be a map, not \"port=1\""
          s (-> base-state with-drivers
                (assoc :projectors {:b (assoc bridge :driver-config "port=1")
                                    :n (assoc bridge :name "Bridge N" :stable-id [:manual :lsps :n] :driver-config 5)
                                    :nova {:name "Nova" :driver :acme/nova :driver-config [:serial "NV-1"]
                                           :stable-id [:device :acme/nova "NV-1" 0] :enabled? false}})
                (assoc-in [:backend :streaming :status :projectors :b] {:state :error :error message}))
          info #(fx/sub-ctx (context s) projector-subs/projector-driver %)
          cards (into {} (map (juxt :id identity)) (fx/sub-ctx (context s) projector-subs/rig-cards))]
      (is (= {:config {:port 7266 :max-packet-bytes 1400 :listen-replies? false} :summary "LSPS · 7266"}
             (select-keys (info :b) [:config :summary]))
          "a string: the field defaults")
      (is (= {:port 7266 :max-packet-bytes 1400 :listen-replies? false} (:config (info :n))) "a number too")
      (is (= {} (:config (info :nova))) "a driver that isn't installed: nothing to show as kept")
      (is (= ["LSPS · 7266" ["LSPS" "7266"]] ((juxt :host-label :address-lines) (cards :b))) "every card has its summary")
      (is (= #{:b :n :nova} (set (keys cards))))
      (is (= {:state :error :error message} (fx/sub-ctx (context s) projector-subs/projector-output-status :b))
          "so the card can show why it doesn't stream"))))

(deftest projector-driver-info-sub-test
  (is (= "buffer-ms 40 · interlock closed · lit? true · rate 30.5 · scan-rate 30303"
         (projector-subs/driver-info-text {:scan-rate 30303 :buffer-ms 40 :interlock :closed :lit? true :rate 30.5
                                 :fifo [1 2] :nested {:a 1} :gone nil}))
      "plain keys and values, by key; nested ones and nil left out")
  (is (nil? (projector-subs/driver-info-text {:fifo [1 2]})))
  (is (nil? (projector-subs/driver-info-text nil)))
  (let [s (assoc-in base-state [:backend :streaming :status :projectors :b]
                    {:state :streaming :fps 59.8 :warning "Interlock open" :driver-info {:scan-rate 30303.0}})]
    (is (= "scan-rate 30303" (fx/sub-ctx (context s) projector-subs/projector-driver-info :b)) "a whole double as a whole number")
    (is (nil? (fx/sub-ctx (context s) projector-subs/projector-driver-info :a)))))

(deftest addon-rows-test
  (let [statuses [{:id :test/sample :name "Sample add-on" :version "1.0.0" :source "/Users/zoë/LaserShowProjects/addons/sample.jar"
                   :state :loaded :drivers [:test/sample-stream :test/gone] :load-ms 12}
                  {:id :test/broken :name "Broken add-on" :version "1.0.0" :source "C:\\Users\\Zoë Smith\\LaserShowProjects\\addons\\broken.jar"
                   :state :failed :error "Could not load acme.driver: boom"}
                  {:source "/addons/garbage.jar" :state :failed :error "Can't read garbage.jar: zip END header not found"}
                  {:id :test/windows-only :version "2.0" :source "/addons/win.jar" :state :skipped
                   :error "Not available on macOS (aarch64); it supports Windows"}
                  {:id :dev/nova :name "Nova (dev)" :source "jar:file:/Users/z/.m2/nova.jar!/laser-show-addon.edn" :state :loaded :drivers []}]
        drivers {:test/sample-stream {:id :test/sample-stream :name "Sample add-on stream"}}
        ctx (context (-> base-state
                         (assoc-in [:backend :output :addons] statuses)
                         (assoc-in [:backend :output :drivers] drivers)
                         (assoc-in [:backend :output :dir] "/Users/zoë/LaserShowProjects/addons")
                         (assoc-in [:backend :output :pending-installs]
                                   [{:id :acme/nova :name "Acme Nova" :version "0.3.0" :file "/Users/zoë/LaserShowProjects/addons/acme.jar.new" :replaced? false}
                                    {:id :acme/x :file "C:\\addons\\x.jar.new" :replaced? true}])))]
    (is (= [{:title "Sample add-on 1.0.0" :state :loaded :state-text "Loaded"
             :drivers "Sample add-on stream (:test/sample-stream), :test/gone" :exporters nil :file "sample.jar"}
            {:title "Broken add-on 1.0.0" :state :failed :state-text "Failed: Could not load acme.driver: boom"
             :drivers nil :exporters nil :file "broken.jar"}
            {:title "garbage.jar" :state :failed :state-text "Failed: Can't read garbage.jar: zip END header not found"
             :drivers nil :exporters nil :file "garbage.jar"}
            {:title ":test/windows-only 2.0" :state :skipped
             :state-text "Skipped: Not available on macOS (aarch64); it supports Windows" :drivers nil :exporters nil :file "win.jar"}
            {:title "Nova (dev)" :state :loaded :state-text "Loaded" :drivers nil :exporters nil :file "nova.jar"}]
           (fx/sub-ctx ctx projector-subs/addon-rows)))
    (is (= [{:title "Acme Nova 0.3.0" :state-text "Installed, loads at next start" :file "acme.jar.new"}
            {:title ":acme/x" :state-text "Installed, loads at next start" :file "x.jar.new"}]
           (fx/sub-ctx ctx projector-subs/pending-install-rows)))
    (is (= "/Users/zoë/LaserShowProjects/addons" (fx/sub-ctx ctx projector-subs/addons-dir)))
    (testing "before startup has said: nothing"
      (let [ctx (context base-state)]
        (is (= [] (fx/sub-ctx ctx projector-subs/addon-rows)))
        (is (= [] (fx/sub-ctx ctx projector-subs/pending-install-rows)))))))

(deftest a-projectors-chain-reads-only-that-chain-test
  (let [s (-> (domains/build-initial-state)
              (starter/apply-starter-cue-chains)
              (assoc-in [:chains :projector-effects :p1 :items] [{:id :c :type :effect :effect-id :axis-transform :enabled? true :params {}}]))]
    (is (= [{} {} {:projector-effect-chain 1}]
           (runs-per-edit {#'projector-subs/projector-effect-chain :projector-effect-chain}
                          s
                          #(fx/sub-ctx % projector-subs/projector-effect-chain :p1)
                          [#(tg/assoc-cue-in % [1 0] [:name] "Box")
                           #(tg/assoc-fx-in % [0 3] [:active?] false)
                           #(assoc-in % [:chains :projector-effects :p1 :items 0 :enabled?] false)]))
        "a cue's name, a cell's switch: no; its own chain: yes")
    (is (= [] (fx/sub-ctx (context s) projector-subs/projector-effect-chain :p2)) "a projector without a chain")))

(def ^:private nova-descriptor
  {:id :acme/nova :name "Acme Nova (test)" :short-name "Nova" :transport :usb :fields [] :discover? true :addon nil})

(defn- nova-p [key output & {:as more}]
  (merge {:name (str key "/" output) :driver :acme/nova :driver-config {}
          :stable-id [:device :acme/nova key output] :enabled? false}
         more))

(def ^:private driver-rig
  (-> base-state
      (assoc-in [:backend :output :drivers] (assoc (laser-show.output.driver/descriptors) :acme/nova nova-descriptor))
      (assoc :projectors {:l {:name "Laser L" :host "10.0.0.5" :service-id 1 :enabled? true}
                          :n1a (nova-p "NV-1" 0 :enabled? true)
                          :n1b (nova-p "NV-1" 1)
                          :n2 (nova-p "NV-2" 0)
                          :hand {:name "Hand" :driver :acme/nova :driver-config {} :stable-id [:manual :acme/nova :hand]}
                          :b {:name "Bridge" :driver :lsps :driver-config {:host "127.0.0.1" :port 7266}
                              :stable-id [:manual :lsps :b] :enabled? true}
                          :lost {:name "Lost" :driver :lsps :driver-config {} :stable-id [:device :lsps "X" 0]}})))

(deftest rig-cards-find-driver-outputs-test
  (let [by-id #(into {} (map (juxt :id %)) (fx/sub-ctx (context %2) projector-subs/rig-cards))
        scanned (-> driver-rig
                    (assoc-in [:rig-ui :scanned?] true)
                    (assoc-in [:projector-ui :discovered-devices]
                              [{:address "10.0.0.5" :services [{:service-id 1}] :driver :idn}
                               {:driver :acme/nova :device-key "NV-1" :outputs [{:output-id 0 :driver-config {}}]}]))]
    (testing "before any scan, every card is found"
      (is (every? true? (vals (by-id :found? driver-rig)))))
    (testing "after one: found, or not found, for a driver with :discover; never for one without"
      (is (= {:l true :n1a true :n1b false :n2 false :hand true :b true :lost true} (by-id :found? scanned))
          "NV-1's output 1 and NV-2 weren't found; one added by hand isn't looked for; LSPS has no :discover"))
    (testing "a device's outputs are grouped by its driver and key"
      (is (= {:l false :n1a true :n1b true :n2 false :hand false :b false :lost false} (by-id :multi-output? driver-rig)))
      (is (false? (:n2 (by-id :multi-output? (assoc-in driver-rig [:projectors :lost :stable-id]
                                                       [:device :lsps "NV-2" 0]))))
          "the same key under a different driver does not make a group")
      (is (= {:l nil :n1a "NV-1" :n1b "NV-1" :n2 "NV-2" :hand nil :b nil :lost "X"} (by-id :device-key driver-rig))
          "the card knows its device, for the menu"))))

(deftest answering-reach-counts-as-found-test
  (let [state (-> (domains/build-initial-state)
                  (assoc :projectors {:p {:name "Truss" :host "10.0.0.5" :port 7255 :service-id 1 :enabled? true}})
                  (assoc-in [:rig-ui :scanned?] true)
                  (assoc-in [:projector-ui :discovered-devices] []))
        card #(first (projector-subs/rig-cards (fx/create-context % state/cache-factory)))]
    (is (false? (:found? (card state))) "not in the last scan")
    (is (true? (:found? (card (assoc-in state [:rig-ui :reach :p] {:state :answering :host "10.0.0.5" :address "10.0.0.5" :outputs []}))))
        "but it answers when asked directly")
    (is (= {:p {:state :silent :host "10.0.0.5"}}
           (projector-subs/projector-reach (fx/create-context (-> state (assoc-in [:rig-ui :reach :p] {:state :silent :host "10.0.0.5"})
                                                        (assoc-in [:rig-ui :reach :gone] {:state :silent :host "10.0.0.5"}))
                                                    state/cache-factory)))
        "only the lasers that exist")))

(deftest a-card-warns-of-the-host-it-has-now-test
  (let [lan [{:name "en0" :up? true :loopback? false :networks [{:address "10.0.0.176" :prefix 24}]}]
        pipeline #(:state (events/handle-event-pipeline (assoc %2 :state %1)))
        typed (fn [state host]
                (let [s (pipeline state {:event/type :projectors/update-settings :projector-id :p :updates {:host host}})]
                  (pipeline s {:event/type :projectors/check-result :projector-id :p :networks lan
                               :check-id (get-in s [:rig-ui :reach :p :check-id]) :reach {:state :silent :address host}})))
        card #(first (fx/sub-ctx (context %) projector-subs/rig-cards))
        said (fn [state] [(:text (rig-strip/card-status-text nil (card state)))
                          (:text (rig-strip/card-status-text {:state :streaming :fps 60.0} (card state)))])
        start (assoc (domains/build-initial-state)
                     :projectors {:p {:name "Truss" :host "10.0.0.5" :port 7255 :service-id 1 :enabled? true}})
        warned ["10.0.0.255 is a broadcast address" "Streaming · 60.0 fps · broadcast address"]]
    (testing "typed, then undone: the check of the other host says nothing of this one"
      (is (= warned (said (typed start "10.0.0.255"))))
      (is (= [nil "Streaming · 60.0 fps"] (said (pipeline (typed start "10.0.0.255") {:event/type :edit/undo})))))
    (testing "typed over, then undone back to it: the warning is there again, with no check of it"
      (is (= warned (said (pipeline (typed (typed start "10.0.0.255") "10.0.0.6") {:event/type :edit/undo})))))
    (testing "an unanswered check of another host says nothing either"
      (is (= ["No answer from 10.0.0.6" "Streaming · 60.0 fps · no answer"] (said (typed start "10.0.0.6"))))
      (is (= [nil "Streaming · 60.0 fps"] (said (pipeline (typed start "10.0.0.6") {:event/type :edit/undo})))))
    (testing "a scan can't find a broadcast host by its address, so it isn't called missing"
      (let [scanned #(-> % (assoc-in [:rig-ui :scanned?] true) (assoc-in [:projector-ui :discovered-devices] []))]
        (is (= [true false] (map (comp :found? card scanned #(typed start %)) ["10.0.0.255" "10.0.0.6"])))))
    (testing "another driver's laser has no warning"
      (is (nil? (:shared-host (card (update-in start [:projectors :p] assoc :driver :lsps :host "255.255.255.255"))))))))

(deftest rig-cards-carry-audience-and-zone-test
  (let [zone {:limit [-0.5 -0.5 0.5 0.5] :blocked [[-0.1 -0.1 0.1 0.1] [0.2 0.2 0.3 0.3]]}
        s (assoc (domains/build-initial-state)
                 :projectors {:a {:name "A" :host "10.0.0.1" :enabled? true}
                              :b {:name "B" :host "10.0.0.2" :enabled? true :safety {:limit "x"}}
                              :c {:name "C" :host "10.0.0.3" :enabled? true :zone-groups [:crowd]
                                  :safety {:limit [-1.0 -1.0 1.0 1.0] :blocked []}}
                              :d {:name "D" :host "10.0.0.4" :enabled? true :safety zone}})
        cards (into {} (map (juxt :id #(select-keys % [:audience? :zone :blocked :blocked-areas])))
                    (fx/sub-ctx (context s) projector-subs/rig-cards))]
    (is (= {:a {:audience? false :zone :never-set :blocked 0 :blocked-areas []}
            :b {:audience? false :zone :unreadable :blocked 0 :blocked-areas nil}
            :c {:audience? true :zone :whole :blocked 0 :blocked-areas []}
            :d {:audience? false :zone :set :blocked 2 :blocked-areas (:blocked zone)}}
           cards))))

(deftest rig-problems-reruns-only-for-its-inputs-test
  (let [s (assoc (domains/build-initial-state)
                 :projectors {:a {:name "A" :host "10.0.0.1" :enabled? true}})
        ctx (context s)
        before (fx/sub-ctx ctx projector-subs/rig-problems)]
    (is (= [:zone-never-set] (mapv :kind before)))
    (testing "an unrelated change: the same rows, not worked out again"
      (is (identical? before (fx/sub-ctx (fx/swap-context ctx assoc-in [:grid :selected-cell] [1 0]) projector-subs/rig-problems))))
    (testing "a zone drawn: the row goes"
      (is (= [] (fx/sub-ctx (fx/swap-context ctx assoc-in [:projectors :a :safety] {:limit [-0.5 -0.5 0.5 0.5] :blocked []})
                            projector-subs/rig-problems))))
    (testing "an address check that found its host to be a broadcast address"
      (is (= [:shared-address :zone-never-set]
             (sort (map :kind (fx/sub-ctx (fx/swap-context ctx assoc-in [:rig-ui :reach :a]
                                                           {:state :silent :host "10.0.0.1" :address "255.255.255.255"})
                                          projector-subs/rig-problems))))))))
