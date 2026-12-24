(ns laser-show.events.projector-handlers-test
  (:require
   [laser-show.test-support.grid :as tg]
   [clojure.edn :as edn]
   [clojure.java.io :as io]
   [clojure.test :refer [deftest is testing]]
   [laser-show.state.history :as history]
   [clojure.string :as str]
   [laser-show.events.core :as events]
   [laser-show.events.handlers.projector :as projector-handlers]
   [laser-show.events.handlers.history :as history-handlers]
   [laser-show.events.handlers.rig :as rig-handlers]
   [laser-show.events.safety-guard :as guard]
   [laser-show.events.show-lock :as show-lock]
   [laser-show.animation.fit-guard :as fit-guard]
   [laser-show.animation.safety :as safety]
   [laser-show.idn.stream :as stream]
   [laser-show.output.driver :as driver]
   [laser-show.output.fields :as fields]
   [laser-show.routing.refs :as refs]
   [laser-show.routing.rig :as rig]
   [laser-show.test-support.files :as test-files]
   [laser-show.vibes.library :as library]
   [laser-show.state.domains :refer [build-initial-state]]
   [laser-show.state.persistent :as persistent]
   [laser-show.state.rig-file :as rig-file]
   [laser-show.state.rig-store :as rig-store]
   [laser-show.test-support.pipeline :as pipeline]))

(def base-state
  "Base state using actual app initial state structure."
  (build-initial-state))

(def sample-state
  "Empty projector state for testing device addition."
  base-state)

(def test-projector-id :proj-1)

(def state-with-projector
  "Test state with a projector that has RGB curves and corner-pin effects."
  (-> sample-state
      (assoc-in [:projectors test-projector-id]
                {:name "Test Projector"
                 :host "192.168.1.100"
                 :enabled? true
                 :tags #{}})
      (assoc-in [:chains :projector-effects test-projector-id :items]
                [{:id (java.util.UUID/fromString "00000000-0000-0000-0000-000000000001")
                  :effect-id :rgb-curves
                  :enabled? true
                  :params {:r-curve-points [[0.0 0.0] [1.0 1.0]]
                           :g-curve-points [[0.0 0.0] [1.0 1.0]]
                           :b-curve-points [[0.0 0.0] [1.0 1.0]]}}
                 {:id (java.util.UUID/fromString "00000000-0000-0000-0000-000000000002")
                  :effect-id :corner-pin
                  :enabled? true
                  :params {:tl-x -1.0 :tl-y 1.0
                           :tr-x 1.0 :tr-y 1.0
                           :bl-x -1.0 :bl-y -1.0
                           :br-x 1.0 :br-y -1.0}}])))

(deftest handle-projectors-toggle-zone-group-test
  (testing "Adds zone group when not present"
    (let [event {:event/type :projectors/toggle-zone-group
                 :projector-id test-projector-id
                 :zone-group-id :graphics
                 :state (assoc-in state-with-projector [:projectors test-projector-id :zone-groups] [])}
          result (projector-handlers/handle event)
          zone-groups (get-in result [:state :projectors test-projector-id :zone-groups])]
      (is (= [:graphics] zone-groups))))
  
  (testing "Removes zone group when present"
    (let [state-with-groups (assoc-in state-with-projector
                                      [:projectors test-projector-id :zone-groups]
                                      [:graphics :crowd :group-balcony])
          event {:event/type :projectors/toggle-zone-group
                 :projector-id test-projector-id
                 :zone-group-id :crowd
                 :state state-with-groups}
          result (projector-handlers/handle event)
          zone-groups (get-in result [:state :projectors test-projector-id :zone-groups])]
      (is (= [:graphics :group-balcony] zone-groups)))))

(deftest toggle-refuses-derived-groups-test
  (let [vp-state (assoc-in state-with-projector [:virtual-projectors :vp1] {:name "VP" :parent-projector-id test-projector-id
                                                                             :zone-groups []})]
    (doseq [ref [:all :auto/left :auto/even :auto.laser/proj-1]]
      (testing (str ref)
        (is (identical? vp-state (:state (projector-handlers/handle {:event/type :projectors/toggle-zone-group
                                                                     :projector-id test-projector-id :zone-group-id ref
                                                                     :state vp-state})))
            "All and the automatic groups are never stored")
        (is (identical? vp-state (:state (projector-handlers/handle {:event/type :projectors/vp-toggle-zone-group
                                                                     :vp-id :vp1 :zone-group-id ref :state vp-state})))
            "nor in a virtual projector's list")))))

(deftest set-tag-keeps-a-set-test
  (let [tag (fn [state t on?] (:state (projector-handlers/handle {:event/type :projectors/set-tag :projector-id test-projector-id
                                                                  :tag t :on? on? :state state})))
        tags #(get-in % [:projectors test-projector-id :tags])
        listed (update-in state-with-projector [:projectors test-projector-id] assoc :tags [:graphics] :zone-groups [:graphics])
        both (tag listed :crowd-scanning true)]
    (is (= #{:graphics :crowd-scanning} (tags both)))
    (is (set? (tags both)) "a hand-edited file's vector is kept as a set")
    (is (= #{:crowd-scanning} (tags (tag both :graphics false))))
    (is (identical? both (tag both :graphics true)) "it sets, never toggles")
    (is (identical? both (tag both :graphics "yes")))
    (is (identical? both (:state (projector-handlers/handle {:event/type :projectors/set-tag :projector-id :nope
                                                             :tag :graphics :on? true :state both}))))
    (testing "the vibes read it"
      (is (contains? (library/audience-groups (tag state-with-projector :crowd-scanning true)) :all)
          "a scanner in All makes every All cue an audience cue"))))

(deftest set-exclude-from-all-test
  (let [excluded (fn [state on?] (:state (projector-handlers/handle {:event/type :projectors/set-exclude-from-all
                                                                     :projector-id test-projector-id :exclude? on?
                                                                     :state state})))
        out (excluded state-with-projector true)]
    (is (true? (get-in out [:projectors test-projector-id :exclude-from-all?])))
    (is (= [:auto.laser/proj-1]
           (rig/refs-for (excluded (assoc-in state-with-projector [:projectors test-projector-id :zone-groups] []) true)
                         test-projector-id))
        "out of All and the automatic groups: only its own group reaches it")
    (is (false? (get-in (excluded out false) [:projectors test-projector-id :exclude-from-all?])) "and back in")
    (is (identical? out (excluded out true)) "it sets, never toggles")
    (is (identical? out (excluded out "yes")))
    (is (identical? state-with-projector
                    (:state (projector-handlers/handle {:event/type :projectors/set-exclude-from-all :projector-id :nope :exclude? true
                                                        :state state-with-projector}))))))

(deftest set-fit-clamps-and-is-undoable-test
  (let [set-fit (fn [state k v] (:state (projector-handlers/handle {:event/type :projectors/set-fit :projector-id test-projector-id
                                                                    :key k :value v :state state})))
        fit #(get-in % [:projectors test-projector-id :fit])
        out (set-fit state-with-projector :min-fps 30)]
    (is (= (assoc fit-guard/defaults :min-fps 30) (fit out)) "stored whole, the defaults for the rest")
    (testing "clamped to its range"
      (is (= [60 5] [(:min-fps (fit (set-fit out :min-fps 100))) (:min-fps (fit (set-fit out :min-fps 1)))]))
      (is (= 0.3 (:point-floor (fit (set-fit out :point-floor 0.1)))))
      (is (= 1.0 (:dim-floor (fit (set-fit out :dim-floor 3))))))
    (is (true? (:dim? (fit (set-fit out :dim? true)))))
    (is (false? (:reduce-points? (fit (set-fit out :reduce-points? false)))))
    (testing "a value of the wrong type, another key, an unknown projector or the value it has: nothing changes"
      (is (identical? out (set-fit out :min-fps "fast")))
      (is (identical? out (set-fit out :min-fps ##NaN)))
      (is (identical? out (set-fit out :dim? "yes")))
      (is (identical? out (set-fit out :colour 1)))
      (is (identical? out (set-fit out :min-fps 30)))
      (is (identical? out (:state (projector-handlers/handle {:event/type :projectors/set-fit :projector-id :nope
                                                              :key :min-fps :value 25 :state out})))))
    (testing "one undo step, named, saved as the projector's other settings are, and no engine restarts"
      (let [pipeline #(events/handle-event-pipeline (assoc %2 :state %1))
            start (-> state-with-projector history/mark-clean (assoc-in [:backend :streaming :running?] true))
            result (pipeline start {:event/type :projectors/set-fit :projector-id test-projector-id :key :min-fps :value 25})
            edited (:state result)
            tagged (:state (pipeline start {:event/type :projectors/set-tag :projector-id test-projector-id
                                            :tag :crowd-scanning :on? true}))]
        (is (= 25 (:min-fps (fit edited))))
        (is (= "Change Fit Guard" (history/undo-label (:history edited))))
        (is (some? (get-in tagged [:projectors test-projector-id :tags])))
        (is (= (boolean (get-in tagged [:project :dirty?])) (boolean (get-in edited [:project :dirty?])))
            "the show unsaved or not as a tag edit leaves it: :fit is saved with the projector, which the rig file saves")
        (is (nil? (:multi-engine/refresh result)) "fit is no part of an engine's fingerprint")
        (is (nil? (fit (:state (pipeline edited {:event/type :edit/undo})))))))))

(deftest set-enabled-turns-an-output-on-or-off-test
  (let [off (-> state-with-projector
                (assoc-in [:projectors test-projector-id :enabled?] false)
                (assoc-in [:projectors test-projector-id :safety] {:limit [-0.5 -0.5 0.5 0.5] :blocked []}))
        set-enabled (fn [state id on?] (:state (projector-handlers/handle {:event/type :projectors/set-enabled :projector-id id
                                                                           :enabled? on? :state state})))]
    (is (true? (get-in (set-enabled off test-projector-id true) [:projectors test-projector-id :enabled?])))
    (is (false? (get-in (set-enabled state-with-projector test-projector-id false) [:projectors test-projector-id :enabled?])))
    (is (identical? off (set-enabled off test-projector-id false)) "it sets, never toggles: off stays off")
    (is (identical? off (set-enabled off :nope true)) "an unknown projector")
    (is (identical? off (set-enabled off test-projector-id "yes")) "only true or false")
    (testing "while streaming, the engines follow"
      (is (contains? (get-in (events/handle-event-pipeline {:event/type :projectors/set-enabled :projector-id test-projector-id
                                                            :enabled? true :state (assoc-in off [:backend :streaming :running?] true)})
                             [:multi-engine/refresh :projectors])
                     test-projector-id)))))

(deftest new-projectors-are-in-all-without-listing-it-test
  (let [added (first (vals (get-in (projector-handlers/handle {:event/type :projectors/add-manual :name "Manual" :host "10.0.0.5"
                                                               :state sample-state})
                                   [:state :projectors])))
        found (get-in (projector-handlers/handle {:event/type :projectors/scan-complete
                                                  :devices [{:address "10.0.0.6" :unit-id "AB" :port 7255 :services [{:service-id 1}]}]
                                                  :state sample-state})
                      [:state :projectors :projector-10-0-0-6-1])]
    (doseq [p [added found]]
      (is (= {:zone-groups [] :exclude-from-all? false :tags #{} :enabled? false :scan-rate stream/DEFAULT_SCAN_RATE
              :lead-ms (:default fields/lead-ms)}
             (select-keys p [:zone-groups :exclude-from-all? :tags :enabled? :scan-rate :lead-ms]))))
    (is (= :all (first (rig/refs-for {:projectors {:p (assoc added :enabled? true)}} :p))) "and it plays All once it is on")))

(deftest handle-projectors-add-effect-test
  (testing "Adds calibration effect to projector's chain"
    (let [event {:event/type :projectors/add-effect
                 :projector-id test-projector-id
                 :effect {:effect-id :axis-transform
                          :params {:mirror-x? false
                                   :mirror-y? true
                                   :swap-axes? false}}
                 :state state-with-projector}
          result (projector-handlers/handle event)
          effects (get-in result [:state :chains :projector-effects test-projector-id :items])]
      (is (= 3 (count effects)))
      
      (let [new-effect (last effects)]
        (is (= :axis-transform (:effect-id new-effect)))
        (is (= false (get-in new-effect [:params :mirror-x?])))
        (is (= true (get-in new-effect [:params :mirror-y?])))
        (is (= false (get-in new-effect [:params :swap-axes?])))
        (is (uuid? (:id new-effect)))
        (is (true? (:enabled? new-effect))))
      
      (is (history/undoable-changed? (history/extract-document-state (:state event))
                                     (history/extract-document-state (:state result))))
      (is (false? (history/derive-dirty (:state event) (:state result))))))
  
  (testing "Adds corner-pin calibration effect"
    (let [event {:event/type :projectors/add-effect
                 :projector-id test-projector-id
                 :effect {:effect-id :corner-pin
                          :params {:tl-x -0.9 :tl-y 0.9
                                   :tr-x 0.9 :tr-y 0.9
                                   :bl-x -0.9 :bl-y -0.9
                                   :br-x 0.9 :br-y -0.9}}
                 :state state-with-projector}
          result (projector-handlers/handle event)
          effects (get-in result [:state :chains :projector-effects test-projector-id :items])
          new-effect (last effects)]
      (is (= :corner-pin (:effect-id new-effect)))
      (is (= -0.9 (get-in new-effect [:params :tl-x]))))))

(deftest handle-projectors-add-manual-with-valid-host-test
  (testing "Manual projector with valid host is created successfully"
    (let [event {:event/type :projectors/add-manual
                 :name "Test Projector"
                 :host "192.168.1.100"
                 :port 7255
                 :state sample-state}
          result (projector-handlers/handle event)
          projectors (get-in result [:state :projectors])]
      (is (= 1 (count projectors)) "Should create one projector")
      (let [projector (first (vals projectors))]
        (is (= "Test Projector" (:name projector)) "Should have correct name")
        (is (= "192.168.1.100" (:host projector)) "Should have valid host")
        (is (false? (:enabled? projector)) "added off, like a scanned one")
        (is (= (first (keys projectors)) (get-in result [:state :projector-ui :active-projector])) "its card selected")))))

(deftest add-manual-closes-and-clears-its-dialog-test
  (let [open (assoc-in sample-state [:ui :dialogs :add-projector-manual]
                       {:open? true :name "Stage left" :host "10.0.0.5" :port "7300"})
        result (projector-handlers/handle {:event/type :projectors/add-manual
                                           :name "Stage left" :host "10.0.0.5" :port 7300
                                           :state open})]
    (is (= 1 (count (get-in result [:state :projectors]))))
    (is (= {:open? false} (get-in result [:state :ui :dialogs :add-projector-manual]))
        "closed, so a second click can't add it again, and blank when it opens next")))

(deftest failed-scan-shows-a-notice-test
  (let [scanning (assoc-in sample-state [:projector-ui :scanning?] true)
        result (projector-handlers/handle {:event/type :projectors/scan-failed
                                           :error "Network is unreachable"
                                           :state scanning})
        {:keys [id] :as notice} (get-in result [:state :ui :notice])]
    (is (false? (get-in result [:state :projector-ui :scanning?])) "Scan is back")
    (is (= {:text "Could not scan the network: Network is unreachable" :level :error}
           (dissoc notice :id)))
    (is (= {:event {:event/type :ui/clear-notice :id id} :delay-ms 6000}
           (:dispatch-later result))
        "it goes after 6 s, as an open or save failure's")
    (testing "without a reason"
      (is (= "Could not scan the network"
             (get-in (projector-handlers/handle {:event/type :projectors/scan-failed :error nil :state scanning})
                     [:state :ui :notice :text]))))))

(deftest handle-projectors-add-manual-without-a-host-throws-test
  (doseq [host [nil "" "   "]]
    (is (thrown? AssertionError (projector-handlers/handle {:event/type :projectors/add-manual :name "Invalid Projector"
                                                             :host host :port 7255 :state sample-state}))
        (pr-str host))))

(deftest handle-scan-complete-skips-invalid-devices-test
  (is (= (:projectors sample-state)
         (get-in (projector-handlers/handle {:event/type :projectors/scan-complete
                                             :devices [{:address nil :host-name "BadDevice" :port 7255 :unit-id "XYZ"
                                                        :services [{:service-id 0 :name "Output" :flags {}}]}]
                                             :state sample-state})
                 [:state :projectors]))
      "a device without an address adds no laser"))

(deftest handle-projectors-update-settings-host-test
  (doseq [[why updates expected] [["a valid host is set" {:host "192.168.1.200"} {:host "192.168.1.200"}]
                                  ["a nil host is ignored; the other updates still apply" {:host nil :name "Renamed"}
                                   {:host "192.168.1.100" :name "Renamed"}]
                                  ["a blank host is ignored instead of throwing" {:host ""} {:host "192.168.1.100"}]
                                  ["so is a whitespace one" {:host "   "} {:host "192.168.1.100"}]
                                  ["without a host the rest applies" {:name "Updated Name" :port 7256}
                                   {:host "192.168.1.100" :name "Updated Name" :port 7256}]]]
    (is (= expected (select-keys (get-in (projector-handlers/handle {:event/type :projectors/update-settings
                                                                     :projector-id test-projector-id
                                                                     :updates updates :state state-with-projector})
                                         [:state :projectors test-projector-id])
                                 (keys expected)))
        why)))

(deftest hosts-of-one-unit-are-stored-as-typed-test
  (doseq [host ["10.0.0.5" "127.0.0.1" "localhost" "truss.local" "::1" "fe80::1" "192.168.7.255"]]
    (let [edited (projector-handlers/handle {:event/type :projectors/update-settings :projector-id test-projector-id
                                             :updates {:host host} :state state-with-projector})
          added (projector-handlers/handle {:event/type :projectors/add-manual :name "Manual" :host host :state sample-state})]
      (is (= host (get-in edited [:state :projectors test-projector-id :host])))
      (is (= [host] (map :host (vals (get-in added [:state :projectors])))))
      (is (= [nil nil] (map #(get-in % [:state :ui :notice]) [edited added])) host))))

(def ^:private wired-network
  {:name "en0" :up? true :loopback? false :broadcasts ["10.0.0.255"] :networks [{:address "10.0.0.176" :prefix 24}]})

(def ^:private refused-hosts
  [["255.255.255.255" "255.255.255.255 is a broadcast address: more than one laser can take what is sent there. Enter the laser's own address."]
   [" 10.0.0.255 " "10.0.0.255 is a broadcast address: more than one laser can take what is sent there. Enter the laser's own address."]
   ["239.255.0.1" "239.255.0.1 is a multicast address: more than one laser can take what is sent there. Enter the laser's own address."]])

(deftest a-typed-host-more-than-one-laser-takes-is-refused-test
  (doseq [[host text] refused-hosts]
    (testing (str host " in a laser's settings: the old host stays, the other updates apply, and nothing is asked")
      (let [state (assoc-in state-with-projector [:rig-ui :last-scan] {:at-ms 1 :networks [wired-network]})
            result (projector-handlers/handle {:event/type :projectors/update-settings :projector-id test-projector-id
                                               :updates {:host host :name "Renamed"} :state state})
            {:keys [id] :as notice} (get-in result [:state :ui :notice])]
        (is (= {:host "192.168.1.100" :name "Renamed"}
               (select-keys (get-in result [:state :projectors test-projector-id]) [:host :name])))
        (is (= {:text text :level :warning} (dissoc notice :id)))
        (is (= {:event {:event/type :ui/clear-notice :id id} :delay-ms 6000} (:dispatch-later result)))
        (is (not (contains? result :projectors/check)))))
    (testing (str host " in Add Manual: nothing is added and the form, which says why, stays open as typed")
      (let [form {:open? true :host host :port "7255"}
            state (-> sample-state
                      (assoc-in [:rig-ui :last-scan] {:at-ms 1 :networks [wired-network]})
                      (assoc-in [:ui :dialogs :add-projector-manual] form))]
        (doseq [event [{:event/type :projectors/submit-manual-form}
                       {:event/type :projectors/add-manual :name "All" :host host :port 7255}]
                :let [result (projector-handlers/handle (assoc event :state state))]]
          (is (= (:projectors sample-state) (get-in result [:state :projectors])))
          (is (= form (get-in result [:state :ui :dialogs :add-projector-manual])))
          (is (nil? (get-in result [:state :ui :notice])))
          (is (not (contains? result :projectors/check))))))))

(deftest a-directed-broadcast-is-known-from-the-newest-interface-list-test
  (let [wide (assoc wired-network :networks [{:address "10.0.0.176" :prefix 16}] :broadcasts ["10.0.255.255"])
        host-after (fn [rig-ui]
                     (get-in (projector-handlers/handle {:event/type :projectors/update-settings :projector-id test-projector-id
                                                         :updates {:host "10.0.0.255"} :state (assoc state-with-projector :rig-ui rig-ui)})
                             [:state :projectors test-projector-id :host]))]
    (is (= "10.0.0.255" (host-after {})) "no list read yet: stored, and the driver's open refuses it")
    (is (= "192.168.1.100" (host-after {:reach {:b {:at-ms 5 :networks [wired-network]}}})) "an address check read one")
    (is (= "10.0.0.255" (host-after {:last-scan {:at-ms 9 :networks [wide]} :reach {:b {:at-ms 5 :networks [wired-network]}}})))
    (is (= "192.168.1.100" (host-after {:last-scan {:at-ms 5 :networks [wide]} :reach {:b {:at-ms 9 :networks [wired-network]}}})))
    (is (= "192.168.1.100" (host-after {:last-scan {:at-ms 9 :failed? true} :reach {:b {:at-ms 5 :networks [wired-network]}
                                                                                    :c {:state :checking}}}))
        "a failed scan and a check under way carry none")))

(deftest a-scanned-broadcast-host-is-kept-off-as-it-came-test
  (let [result (projector-handlers/handle {:event/type :projectors/scan-complete :state sample-state
                                           :devices [{:address "255.255.255.255" :host-name "Odd" :port 7255 :services []}]})]
    (is (= [["255.255.255.255" false]] (map (juxt :host :enabled?) (vals (get-in result [:state :projectors])))))))

(deftest handle-projectors-update-settings-validates-port-test
  (doseq [[port expected] [[7300 7300] [1 1] [65535 65535]
                           [0 7255] [65536 7255] [-1 7255] [nil 7255] ["7300" 7255] [72.5 7255]]]
    (testing (pr-str port)
      (let [event {:event/type :projectors/update-settings
                   :projector-id test-projector-id
                   :updates {:port port}
                   :state (assoc-in state-with-projector [:projectors test-projector-id :port] 7255)}]
        (is (= expected
               (get-in (projector-handlers/handle event) [:state :projectors test-projector-id :port])))))))

(deftest scan-rate-is-clamped-test
  (doseq [[rate expected] [[25000 25000] [40000 40000] [500 1000] [200000 100000]
                           [27500.4 27500]
                           [nil 30000] ["25000" 30000] [##NaN 30000]]]
    (testing (pr-str rate)
      (let [event {:event/type :projectors/update-settings
                   :projector-id test-projector-id
                   :updates {:scan-rate rate :name "Renamed"}
                   :state (assoc-in state-with-projector [:projectors test-projector-id :scan-rate] 30000)}
            projector (get-in (projector-handlers/handle event) [:state :projectors test-projector-id])]
        (is (= expected (:scan-rate projector)) "clamped to 1 000-100 000; a non-number is dropped")
        (is (= "Renamed" (:name projector)) "the other updates still apply")))))

(deftest lead-ms-clamps-test
  (doseq [[lead expected] [[40 40] [5 5] [250 250] [1 5] [1000 250] [12.6 13]
                           [nil 30] ["40" 30] [##NaN 30] [##Inf 30]]]
    (testing (pr-str lead)
      (let [event {:event/type :projectors/update-settings
                   :projector-id test-projector-id
                   :updates {:lead-ms lead :name "Renamed"}
                   :state (assoc-in state-with-projector [:projectors test-projector-id :lead-ms] 30)}
            projector (get-in (projector-handlers/handle event) [:state :projectors test-projector-id])]
        (is (= expected (:lead-ms projector)) "clamped to 5-250 ms; a non-number is dropped")
        (is (= "Renamed" (:name projector)))))))

(deftest new-projectors-default-to-25k-test
  (let [event {:event/type :projectors/add-manual :name "Manual" :host "10.0.0.5" :state sample-state}]
    (is (= [25000] (map :scan-rate (vals (get-in (projector-handlers/handle event) [:state :projectors])))))))

(def state-with-streaming-running
  "State with streaming active and a disabled projector."
  (-> state-with-projector
      (assoc-in [:projectors test-projector-id :enabled?] false)
      (assoc-in [:backend :streaming :running?] true)))

(def state-with-streaming-stopped
  "State with streaming stopped and a disabled projector."
  (-> state-with-projector
      (assoc-in [:projectors test-projector-id :enabled?] false)
      (assoc-in [:backend :streaming :running?] false)))

(defn- through-pipeline [event]
  (events/handle-event-pipeline event))

(deftest handle-projectors-enable-all-by-ip-triggers-refresh-when-streaming-test
  (let [host "192.168.1.100"
        proj-id-1 (keyword (str "projector-" (str/replace host "." "-") "-0"))
        proj-id-2 (keyword (str "projector-" (str/replace host "." "-") "-1"))
        state-with-projs (-> base-state
                             (assoc-in [:projectors proj-id-1]
                                       {:name "Output A"
                                        :host host
                                        :enabled? false
                                        :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}})
                             (assoc-in [:projectors proj-id-2]
                                       {:name "Output B"
                                        :host host
                                        :enabled? false
                                        :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}})
                             (assoc-in [:backend :streaming :running?] true))]
    
    (testing "Enable all by IP requests a refresh when streaming is running"
      (let [event {:event/type :projectors/enable-all-by-ip
                   :address host
                   :state state-with-projs}
            result (through-pipeline event)]
        (is (= #{proj-id-1 proj-id-2} (set (keys (get-in result [:multi-engine/refresh :projectors]))))
            "Should request a refresh when streaming is running")
        (is (true? (get-in result [:state :projectors proj-id-1 :enabled?]))
            "Should enable first projector")
        (is (true? (get-in result [:state :projectors proj-id-2 :enabled?]))
            "Should enable second projector")))
    
    (testing "Enable all by IP does NOT request a refresh when streaming is stopped"
      (let [state-stopped (assoc-in state-with-projs [:backend :streaming :running?] false)
            event {:event/type :projectors/enable-all-by-ip
                   :address host
                   :state state-stopped}
            result (through-pipeline event)]
        (is (nil? (:multi-engine/refresh result))
            "Should NOT request a refresh when streaming is stopped")))))

(deftest handle-projectors-enable-all-by-ip-no-refresh-when-no-matching-projectors-test
  (testing "Enable all by IP requests no refresh when no projectors match"
    (let [event {:event/type :projectors/enable-all-by-ip
                 :address "10.0.0.1"
                 :state state-with-streaming-running}
          result (through-pipeline event)]
      (is (nil? (:multi-engine/refresh result))
          "Should not request a refresh when no projectors match"))))

(def ^:private unit-l "0A 1B 2C 3D 4E 5F 60 71 82 93 A4 B5 C6 D7 E8 F9")
(def ^:private unit-r "1F 2E 3D 4C 5B 6A 79 88 97 A6 B5 C4 D3 E2 F1 00")

(defn- scanned
  [address unit-id & service-ids]
  {:address address :host-name "DAC" :unit-id unit-id :port 7255 :status {} :protocol-version {:major 1 :minor 0}
   :services (mapv (fn [s] {:service-id s :name (str "Head " s)}) service-ids) :relays []})

(def ^:private placed-rig
  (-> base-state
      (assoc-in [:projectors :projector-10-0-0-5-1]
                {:name "Laser L" :host "10.0.0.5" :port 7255 :service-id 1 :unit-id unit-l
                 :stable-id [:unit unit-l 1] :enabled? true :zone-groups [:graphics] :tags #{}})
      (assoc-in [:projectors :projector-10-0-0-9-1]
                {:name "Laser R" :host "10.0.0.9" :port 7255 :service-id 1 :unit-id unit-r
                 :stable-id [:unit unit-r 1] :enabled? true :tags #{}})
      (assoc-in [:chains :projector-effects :projector-10-0-0-5-1 :items]
                [{:id #uuid "00000000-0000-0000-0000-0000000000c1" :effect-id :rgb-curves :enabled? true
                  :params {:r-curve-points [[0.0 0.2] [1.0 1.0]]}}])
      (assoc-in [:rig :order] [:projector-10-0-0-9-1 :projector-10-0-0-5-1])))

(defn- scan [state & devices]
  (projector-handlers/handle {:event/type :projectors/scan-complete :devices (vec devices) :state state}))

(deftest scan-moves-a-known-unit-to-its-new-ip-test
  (let [result (scan placed-rig (scanned "10.0.0.57" unit-l 1) (scanned "10.0.0.9" unit-r 1))
        state (:state result)]
    (is (= (assoc (get-in placed-rig [:projectors :projector-10-0-0-5-1]) :host "10.0.0.57")
           (get-in state [:projectors :projector-10-0-0-5-1]))
        "the same projector: its name, groups and tags kept, only the address changed")
    (is (= (get-in placed-rig [:chains :projector-effects]) (get-in state [:chains :projector-effects]))
        "its calibration kept")
    (is (= [:projector-10-0-0-9-1 :projector-10-0-0-5-1] (get-in state [:rig :order])) "and its place")
    (is (= #{:projector-10-0-0-5-1 :projector-10-0-0-9-1} (set (keys (:projectors state))))
        "not a new, disabled projector")
    (is (= 7300 (get-in (scan placed-rig (assoc (scanned "10.0.0.57" unit-l 1) :port 7300))
                        [:state :projectors :projector-10-0-0-5-1 :port]))
        "its port moves with it")))

(deftest scan-move-is-not-undone-and-not-unsaved-test
  (let [pipeline #(:state (events/handle-event-pipeline (assoc %2 :state %1)))
        clean (history/mark-clean placed-rig)
        renamed (pipeline clean {:event/type :projectors/update-settings :projector-id :projector-10-0-0-9-1
                                 :updates {:name "Stage R"}})
        scanned-state (pipeline renamed {:event/type :projectors/scan-complete
                                         :devices [(scanned "10.0.0.57" unit-l 1)]})
        undone (pipeline scanned-state {:event/type :edit/undo})]
    (is (= "10.0.0.57" (get-in scanned-state [:projectors :projector-10-0-0-5-1 :host])))
    (is (= 1 (count (get-in scanned-state [:history :undo-stack]))) "the scan is no undo step")
    (is (= "Laser R" (get-in undone [:projectors :projector-10-0-0-9-1 :name])) "Undo takes back the rename")
    (is (= "10.0.0.57" (get-in undone [:projectors :projector-10-0-0-5-1 :host])) "and leaves the move")
    (is (false? (get-in undone [:project :dirty?])) "which isn't an unsaved change")
    (is (false? (get-in (pipeline clean {:event/type :projectors/scan-complete
                                         :devices [(scanned "10.0.0.57" unit-l 1)]})
                        [:project :dirty?]))
        "a scan never makes a saved show unsaved")))

(deftest scan-gives-a-new-unit-a-free-id-test
  (let [moved-away (assoc-in placed-rig [:projectors :projector-10-0-0-5-1 :host] "10.0.0.57")
        state (:state (scan moved-away (scanned "10.0.0.5" "99 88 77 66" 1)))
        new-one (get-in state [:projectors :projector-10-0-0-5-1-2])]
    (is (= {:name "Head 1" :host "10.0.0.5" :service-id 1 :enabled? false :stable-id [:unit "99 88 77 66" 1]}
           (select-keys new-one [:name :host :service-id :enabled? :stable-id]))
        "a different unit at Laser L's old address is a new laser, off")
    (is (= "Laser L" (get-in state [:projectors :projector-10-0-0-5-1 :name])) "and never takes Laser L's id")
    (is (= [:rgb-curves :corner-pin] (mapv :effect-id (get-in state [:chains :projector-effects :projector-10-0-0-5-1-2 :items])))
        "with the default calibration")))

(deftest scan-shows-a-notice-for-moves-test
  (let [result (scan placed-rig (scanned "10.0.0.57" unit-l 1))]
    (is (= {:text "Laser L moved to 10.0.0.57 (same unit)." :level :info} (dissoc (get-in result [:state :ui :notice]) :id)))
    (is (= 6000 (get-in result [:dispatch-later :delay-ms])) "it goes after 6 s"))
  (is (= "2 lasers have new addresses: Laser L, Laser R."
         (get-in (scan placed-rig (scanned "10.0.0.57" unit-l 1) (scanned "10.0.0.91" unit-r 1)) [:state :ui :notice :text])))
  (is (nil? (get-in (scan placed-rig (scanned "10.0.0.5" unit-l 1)) [:state :ui :notice])) "nothing moved: no notice")
  (is (= "Two devices report the same unit id (10.0.0.5, 10.0.0.6): matched by IP."
         (get-in (scan base-state (scanned "10.0.0.6" "unit" 1) (scanned "10.0.0.5" "unit" 1)) [:state :ui :notice :text]))))

(deftest host-edit-moves-a-host-identity-test
  (let [state (assoc-in placed-rig [:projectors :hand] {:name "Hand" :host "10.0.0.20" :stable-id [:host "10.0.0.20" 0]
                                                         :enabled? true})
        edit (fn [id host] (get-in (projector-handlers/handle {:event/type :projectors/update-settings :projector-id id
                                                               :updates {:host host} :state state})
                                   [:state :projectors id :stable-id]))]
    (is (= [:host "10.0.0.21" 0] (edit :hand "10.0.0.21")) "an identity by address follows a new address")
    (is (= [:unit unit-l 1] (edit :projector-10-0-0-5-1 "10.0.0.21")) "a unit's doesn't")))

(deftest new-projectors-have-a-stable-id-test
  (is (= [[:host "10.0.0.5" 0]]
         (map :stable-id (vals (get-in (projector-handlers/handle {:event/type :projectors/add-manual :name "Manual"
                                                                   :host "10.0.0.5" :state sample-state})
                                       [:state :projectors])))))
  (is (= {:projector-10-0-0-5-1 [:unit unit-l 1] :projector-10-0-0-5-2 [:unit unit-l 2]}
         (update-vals (get-in (scan base-state (scanned "10.0.0.5" unit-l 1 2)) [:state :projectors]) :stable-id))))

(defn- start-scan
  [state]
  (let [{:keys [state] scan :projectors/scan} (projector-handlers/handle {:event/type :projectors/scan-network :state state})]
    [state scan]))

(defn- completed
  [scan-id & devices]
  {:event/type :projectors/scan-complete :scan-id scan-id :devices (vec devices) :warnings []})

(defn- piped
  [state event]
  (events/handle-event-pipeline (assoc event :state state :time 0)))

(deftest scan-records-a-new-id-test
  (let [[s1 scan1] (start-scan placed-rig)
        [s2 scan2] (start-scan s1)
        id1 (get-in s1 [:projector-ui :scan-id])
        id2 (get-in s2 [:projector-ui :scan-id])]
    (is (uuid? id1))
    (is (true? (get-in s1 [:projector-ui :scanning?])) "Scanning...")
    (is (= {:broadcast-address "255.255.255.255" :scan-id id1} scan1) "the effect is given it, to send back")
    (is (and (uuid? id2) (not= id1 id2)) "each Scan a new one")
    (is (= id2 (:scan-id scan2)))))

(deftest only-the-scan-in-progress-completes-test
  (let [[a scan-a] (start-scan placed-rig)
        [b scan-b] (start-scan a)
        found-a (completed (:scan-id scan-a) (scanned "10.0.0.57" unit-l 1))
        found-b (completed (:scan-id scan-b) (scanned "10.0.0.58" unit-l 1))
        host #(get-in % [:projectors :projector-10-0-0-5-1 :host])]
    (testing "an older scan's result, once another scan started: no commit, no notice, nothing"
      (is (= {} (piped b found-a)))
      (is (= {} (piped b (assoc found-a :event/type :projectors/scan-failed :error "Network is unreachable")))))
    (testing "the scan in progress completes, and Scan is back"
      (let [done (:state (piped b found-b))]
        (is (= "10.0.0.58" (host done)))
        (is (false? (get-in done [:projector-ui :scanning?])))
        (is (= [(scanned "10.0.0.58" unit-l 1)] (get-in done [:projector-ui :discovered-devices])))
        (testing "then the same result again, or the older scan's: nothing"
          (is (= {} (piped done found-b)))
          (is (= {} (piped done found-a))))))
    (testing "the other way round: the newer scan answers first, the older one later"
      (let [done (:state (piped b found-b))]
        (is (= {} (piped done found-a)))
        (is (= "10.0.0.58" (host done)) "the newer scan's address stays")))
    (testing "the scan in progress fails: its notice, and Scan is back"
      (let [failed (:state (piped b (assoc found-b :event/type :projectors/scan-failed :error "Network is unreachable")))]
        (is (false? (get-in failed [:projector-ui :scanning?])))
        (is (= "Could not scan the network: Network is unreachable" (get-in failed [:ui :notice :text])))
        (is (= {} (piped failed found-b)) "and its result can't come after")))
    (testing "a result without a scan id (made by hand) counts only while no scan runs"
      (is (= {} (piped b (dissoc found-b :scan-id))))
      (is (= "10.0.0.57" (host (:state (piped placed-rig (dissoc found-a :scan-id)))))))))

(def ^:private removable-state
  (-> base-state
      (assoc-in [:projectors :p1] {:name "Laser L" :host "10.0.0.5" :port 7255 :service-id 1
                                   :enabled? true})
      (assoc-in [:projectors :p2] {:name "Laser R" :host "10.0.0.6" :port 7255 :service-id 1
                                   :enabled? true})
      (assoc-in [:chains :projector-effects :p1 :items] [{:id (random-uuid) :effect-id :rgb-curves :params {}}])
      (assoc-in [:chains :projector-effects :p2 :items] [])
      (assoc-in [:ui :projector-effect-ui-state :p1] {:active-curve-channel :r})
      (assoc-in [:list-ui [:projector-effects :p1]] {:selected-ids #{}})
      (assoc-in [:virtual-projectors :vp1] {:name "VP" :parent-projector-id :p1})
      (assoc-in [:virtual-projectors :vp2] {:name "VP2" :parent-projector-id :p2})
      (assoc-in [:projector-ui :active-projector] :p1)
      (assoc-in [:projector-ui :calibrating-projector-id] :p1)
      (assoc-in [:projector-ui :discovered-devices]
                [{:address "10.0.0.5" :services [{:service-id 1 :name "A"} {:service-id 2 :name "B"}]}
                 {:address "10.0.0.6" :services [{:service-id 1 :name "C"}]}])))

(deftest request-remove-projector-asks-first-test
  (let [dialog (get-in (projector-handlers/handle {:event/type :projectors/request-remove :projector-id :p1
                                                   :state removable-state})
                       [:state :ui :dialogs :confirm])]
    (is (:open? dialog))
    (is (= "Remove Laser L?" (:title dialog)))
    (is (= "Its safety zone, blocked areas and calibration go too; Undo brings them back. If it's still on the network, the next scan finds it again, turned off."
           (:message dialog)))
    (is (= {:event/type :projectors/remove :projector-id :p1} (:confirm-event dialog)))))

(deftest remove-projector-cleans-up-test
  (let [state (:state (projector-handlers/handle {:event/type :projectors/remove :projector-id :p1
                                                  :state removable-state}))]
    (is (nil? (get-in state [:projectors :p1])))
    (is (some? (get-in state [:projectors :p2])) "the other projector stays")
    (is (not (contains? (get-in state [:chains :projector-effects]) :p1)))
    (is (not (contains? (get-in state [:ui :projector-effect-ui-state]) :p1)))
    (is (not (contains? (:list-ui state) [:projector-effects :p1])))
    (is (= #{:vp2} (set (keys (:virtual-projectors state)))) "its virtual projectors go with it")
    (is (nil? (get-in state [:projector-ui :active-projector])))
    (is (nil? (get-in state [:projector-ui :calibrating-projector-id])))
    (is (= [{:address "10.0.0.5" :services [{:service-id 2 :name "B"}]}
            {:address "10.0.0.6" :services [{:service-id 1 :name "C"}]}]
           (get-in state [:projector-ui :discovered-devices]))
        "its output leaves the Discover list")))

(deftest remove-unknown-projector-changes-nothing-test
  (is (identical? removable-state
                  (:state (projector-handlers/handle {:event/type :projectors/remove :projector-id :nope
                                                      :state removable-state})))))

(deftest remove-lets-go-of-its-selected-virtual-projector-test
  (let [remove-p1 #(:state (projector-handlers/handle {:event/type :projectors/remove :projector-id :p1 :state %}))
        selected-vp #(get-in (remove-p1 (assoc-in removable-state [:projector-ui :active-virtual-projector] %))
                             [:projector-ui :active-virtual-projector])]
    (is (nil? (selected-vp :vp1)) "Laser L's virtual projector went with it")
    (is (= :vp2 (selected-vp :vp2)) "Laser R's stays selected")
    (is (= {:p2 1} (get-in (remove-p1 (assoc-in removable-state [:projector-ui :identify] {:p1 5 :p2 1}))
                           [:projector-ui :identify]))
        "its Identify flash goes, another's stays")
    (is (= :p2 (get-in (remove-p1 (assoc-in removable-state [:projector-ui :active-projector] :p2))
                       [:projector-ui :active-projector]))
        "and another selected card stays selected")))

(deftest remove-takes-the-laser-out-of-the-order-test
  (let [placed (assoc-in removable-state [:rig :order] [:p2 :p1])]
    (is (= [:p2] (get-in (projector-handlers/handle {:event/type :projectors/remove :projector-id :p1 :state placed})
                         [:state :rig :order]))
        "so a scan that finds it again puts it after the placed ones")
    (testing "one undo step, which puts it back in its place"
      (let [removed (:state (events/handle-event-pipeline {:event/type :projectors/remove :projector-id :p1
                                                           :state placed}))
            undone (:state (events/handle-event-pipeline {:event/type :edit/undo :state removed}))]
        (is (= [:p2] (get-in removed [:rig :order])))
        (is (= [:p2 :p1] (get-in undone [:rig :order])))
        (is (some? (get-in undone [:projectors :p1])))))))

(deftest remove-retargets-the-lasers-pins-test
  (let [pinned (-> removable-state
                   (tg/with-cue [0 0] {:name "Intro" :target :auto.laser/p1
                                                          :items []})
                   (tg/with-cue [1 0] {:name "Drop" :items [{:id "i" :type :preset :preset-id :circle
                                                                               :target :auto.laser/p1}]})
                   (tg/with-cue [2 0] {:name "Other" :items [{:id "j" :type :preset :preset-id :circle
                                                                                :target :auto.laser/p2}]}))
        removed (fn [& {:as opts}] (:state (projector-handlers/handle (merge {:event/type :projectors/remove :projector-id :p1
                                                                             :state pinned}
                                                                            opts))))]
    (testing "asked first: how many cues are pinned to it, and where they go (left pinned by default)"
      (let [dialog (get-in (projector-handlers/handle {:event/type :projectors/request-remove :projector-id :p1 :state pinned})
                           [:state :ui :dialogs :confirm])
            options (mapv :value (get-in dialog [:choice :options]))]
        (is (= (str "Its safety zone, blocked areas and calibration go too; Undo brings them back. If it's still on the network, the next scan finds it again, turned off. "
                    "2 cues are pinned to it.")
               (:message dialog)))
        (is (= "A1 Intro · A2 Drop" (:details dialog)))
        (is (= {:key :retarget-to :label "Replace references with:"} (select-keys (:choice dialog) [:key :label])))
        (is (= :keep (:choice-value dialog)))
        (is (= [:keep :all :auto/left] (take 3 options)))
        (is (some #{:auto.laser/p2} options) "another laser can take them")
        (is (not (some #{:auto.laser/p1} options)) "never the laser that goes")
        (is (= :inherit (peek options)))
        (is (= {:event/type :projectors/remove :projector-id :p1} (:confirm-event dialog)))))
    (testing "removed, its cues go where you chose"
      (let [state (removed :retarget-to :auto/left)]
        (is (= :auto/left (get-in state (tg/cue-path state [0 0] :target))))
        (is (= :auto/left (get-in state (tg/cue-path state [1 0] :items 0 :target))))
        (is (= :auto.laser/p2 (get-in state (tg/cue-path state [2 0] :items 0 :target))) "another laser's stay")
        (is (empty? (refs/cues-using (get-in state [:chains :cue-chains]) (get-in state [:grid :cues]) :auto.laser/p1))
            "and nothing names it any more")
        (is (= "Removed Laser L · references in 2 cues now name Left" (get-in state [:ui :notice :text])))))
    (testing "with no choice made, to All; Nothing lets them inherit"
      (is (= :all (get-in (removed) (tg/cue-path (removed) [0 0] :target))))
      (is (= :all (get-in (removed :retarget-to :auto.laser/p1) (tg/cue-path (removed :retarget-to :auto.laser/p1) [1 0] :items 0 :target)))
          "not to itself")
      (is (not (contains? (get-in (removed :retarget-to :inherit) (tg/cue-path (removed :retarget-to :inherit) [1 0] :items 0)) :target))))
    (testing "a laser no cue is pinned to asks as before, and removes as before"
      (is (nil? (get-in (projector-handlers/handle {:event/type :projectors/request-remove :projector-id :p1 :state removable-state})
                        [:state :ui :dialogs :confirm :choice])))
      (is (nil? (get-in (projector-handlers/handle {:event/type :projectors/remove :projector-id :p1 :state removable-state})
                        [:state :ui :notice]))))))

(deftest a-show-pinned-to-the-laser-counts-test
  (let [id #uuid "00000000-0000-0000-0000-0000000000aa"
        pinned (assoc-in removable-state [:chains :shows id]
                         {:editor-type :timeline :target :auto.laser/p1 :tracks [] :items []})
        dialog (get-in (projector-handlers/handle {:event/type :projectors/request-remove :projector-id :p1 :state pinned})
                       [:state :ui :dialogs :confirm])
        state (:state (projector-handlers/handle {:event/type :projectors/remove :projector-id :p1
                                                  :retarget-to :auto/left :state pinned}))]
    (is (= (str "Its safety zone, blocked areas and calibration go too; Undo brings them back. If it's still on the network, the next scan finds it again, turned off. "
                "1 show is pinned to it.")
           (:message dialog)))
    (is (= :retarget-to (get-in dialog [:choice :key])))
    (is (= :auto/left (get-in state [:chains :shows id :target])))
    (is (= "Removed Laser L · references in 1 show now name Left" (get-in state [:ui :notice :text])))))

(deftest effect-only-pin-gets-a-retarget-choice-test
  (let [nested {:id "rr" :effect-id :reroute :enabled? true
                :params {:table {:auto.laser/p1 :auto/right :auto/left :auto.laser/p1}}
                :keyframe-modulator {:enabled? false :keyframes [{:position 0.0 :params {:table {:auto/odd :auto.laser/p1}}}]}}
        state (tg/with-fx removable-state [3 2] {:active? false :items [{:id "g" :type :group :items [nested]}]})
        ask (fn [event] (get-in (:state event) [:ui :dialogs :confirm]))
        removing (ask (projector-handlers/handle {:event/type :projectors/request-remove :projector-id :p1 :state state}))
        forgetting (ask (rig-handlers/handle {:event/type :rig/request-forget :projector-id :p1 :state state}))
        removed (fn [target] (:state (projector-handlers/handle {:event/type :projectors/remove :projector-id :p1
                                                                 :retarget-to target :state state})))
        pattern-of (fn [s] (get-in s (tg/fx-path s [3 2] :items 0 :items 0)))]
    (testing "both questions count the effect cell, list no cue, and ask where its references go"
      (is (= "Its safety zone, blocked areas and calibration go too; Undo brings them back. If it's still on the network, the next scan finds it again, turned off. 1 effect cell refers to it."
             (:message removing)))
      (is (= "Its calibration and safety zone leave the rig. A scan that finds it again adds it as a new laser. 1 effect cell refers to it."
             (:message forgetting)))
      (doseq [dialog [removing forgetting]]
        (is (nil? (:details dialog)))
        (is (= {:key :retarget-to :label "Replace references with:"} (select-keys (:choice dialog) [:key :label])))
        (is (= :keep (:choice-value dialog)))
        (is (not (some #{:auto.laser/p1} (map :value (get-in dialog [:choice :options])))) "never the laser that goes")))
    (testing "removed: its references name the laser chosen"
      (let [s (removed :auto.laser/p2)]
        (is (= {:table {:auto.laser/p2 :auto/right :auto/left :auto.laser/p2}} (:params (pattern-of s))))
        (is (= [{:position 0.0 :params {:table {:auto/odd :auto.laser/p2}}}] (get-in (pattern-of s) [:keyframe-modulator :keyframes])))
        (is (= "Removed Laser L · references in 1 effect cell now name Laser R" (get-in s [:ui :notice :text])))))
    (testing "or cleared: the Reroute drops every entry naming it"
      (let [s (removed :inherit)]
        (is (= {:table {}} (:params (pattern-of s))))
        (is (= [{:position 0.0 :params {:table {}}}] (get-in (pattern-of s) [:keyframe-modulator :keyframes])))
        (is (= "Removed Laser L · references in 1 effect cell cleared: targets inherit, steps and Reroutes drop it"
               (get-in s [:ui :notice :text])))))))

(deftest remove-projector-stops-its-engine-test
  (let [result (events/handle-event-pipeline {:event/type :projectors/remove :projector-id :p1
                                              :state (assoc-in removable-state [:backend :streaming :running?] true)})]
    (is (= #{:p2} (set (keys (get-in result [:multi-engine/refresh :projectors]))))
        "while streaming, the engines are refreshed without it")
    (is (= "Remove Projector" (get-in result [:state :history :undo-stack 0 :description]))
        "one undo step")))

(def ^:private outputting-state
  (-> base-state
      (assoc-in [:projectors :p1] {:name "Laser L" :host "10.0.0.5" :port 7255 :service-id 1 :enabled? true})
      (assoc-in [:projectors :p2] {:name "Laser R" :host "10.0.0.6" :port 7255 :service-id 1 :enabled? false})
      (assoc-in [:backend :streaming :running?] true)))

(deftest outputting-is-streaming-and-wanted-test
  (is (guard/outputting? outputting-state :p1))
  (is (not (guard/outputting? outputting-state :p2)) "turned off")
  (is (not (guard/outputting? (assoc-in outputting-state [:backend :streaming :running?] false) :p1))
      "streaming is off")
  (is (not (guard/outputting? outputting-state :nope))))

(deftest identify-sets-its-end-time-test
  (let [result (projector-handlers/handle {:event/type :projectors/identify :projector-id :p1 :time 1000
                                           :state outputting-state})]
    (is (= 4000 (get-in result [:state :projector-ui :identify :p1])))
    (is (= {:event {:event/type :projectors/identify-ended :projector-id :p1 :until 4000} :delay-ms 3000}
           (:dispatch-later result)))
    (testing "pressing it again restarts the 3 seconds"
      (is (= 6000 (get-in (projector-handlers/handle {:event/type :projectors/identify :projector-id :p1 :time 3000
                                                      :state (:state result)})
                          [:state :projector-ui :identify :p1]))))))

(deftest identify-without-a-time-ends-after-now-test
  (let [before (System/currentTimeMillis)
        until (get-in (projector-handlers/handle {:event/type :projectors/identify :projector-id :p1
                                                  :state outputting-state})
                      [:state :projector-ui :identify :p1])]
    (is (<= (+ before 3000) until) "3 seconds from the wall clock, not from 1970")))

(deftest estop-refuses-the-test-pattern-and-identify-test
  (let [dark (assoc-in outputting-state [:vibe-runtime :estop?] true)
        handle #(projector-handlers/handle (assoc % :state %2))]
    (is (= {:state dark} (handle {:event/type :projectors/identify :projector-id :p1 :time 20000} dark))
        "Identify changes nothing (R13)")
    (is (nil? (get-in (handle {:event/type :projectors/toggle-calibration :projector-id :p1} dark)
                      [:state :projector-ui :calibrating-projector-id]))
        "the test pattern doesn't turn on")
    (is (nil? (get-in (handle {:event/type :projectors/toggle-calibration :projector-id :p1}
                              (assoc-in dark [:projector-ui :calibrating-projector-id] :p1))
                      [:state :projector-ui :calibrating-projector-id]))
        "but it turns off")
    (is (nil? (get-in (handle {:event/type :projectors/toggle-calibration :projector-id :p2}
                              (assoc-in dark [:projector-ui :calibrating-projector-id] :p1))
                      [:state :projector-ui :calibrating-projector-id]))
        "another laser's press only turns it off")))

(deftest identify-ended-clears-only-its-own-test
  (let [s (assoc-in outputting-state [:projector-ui :identify :p1] 6000)]
    (is (= 6000 (get-in (projector-handlers/handle {:event/type :projectors/identify-ended :projector-id :p1 :until 4000
                                                    :state s})
                        [:state :projector-ui :identify :p1]))
        "an older flash's end leaves a newer flash alone")
    (is (not (contains? (get-in (projector-handlers/handle {:event/type :projectors/identify-ended :projector-id :p1
                                                            :until 6000 :state s})
                                [:state :projector-ui :identify])
                        :p1)))))

(deftest identify-needs-an-outputting-laser-test
  (doseq [[label s id] [["turned off" outputting-state :p2]
                        ["not streaming" (assoc-in outputting-state [:backend :streaming :running?] false) :p1]
                        ["unknown" outputting-state :nope]]]
    (let [result (projector-handlers/handle {:event/type :projectors/identify :projector-id id :time 1000 :state s})]
      (is (identical? s (:state result)) label)
      (is (nil? (:dispatch-later result)) label))))

(deftest identify-asks-while-a-cue-plays-test
  (let [playing (-> outputting-state
                    (assoc-in [:playback :playing?] true)
                    (assoc-in [:playback :active-cues] {[0 0] {:run 1}}))
        asked (projector-handlers/handle {:event/type :projectors/identify :projector-id :p1 :time 1000 :state playing})]
    (is (nil? (get-in asked [:state :projector-ui :identify :p1])) "nothing flashes yet")
    (is (= "Identify Laser L?" (get-in asked [:state :ui :dialogs :confirm :title])))
    (is (= "It shows the test pattern for 3 seconds instead of the show."
           (get-in asked [:state :ui :dialogs :confirm :message])))
    (is (= {:event/type :projectors/identify :projector-id :p1 :confirmed? true}
           (get-in asked [:state :ui :dialogs :confirm :confirm-event]))
        "the parked event carries no state or time")
    (is (= 4000 (get-in (projector-handlers/handle {:event/type :projectors/identify :projector-id :p1 :time 1000
                                                    :confirmed? true :state playing})
                        [:state :projector-ui :identify :p1]))
        "confirmed, it flashes")))

(def ^:private small {:limit [-0.5 -0.5 0.5 0.5] :blocked []})

(defn- with-zone [state id zone] (assoc-in state [:projectors id :safety] zone))

(defn- drag
  [path coordinates & {:as more}]
  (merge {:event/type :projectors/drag-safety :projector-id :p1 :path path :coordinates coordinates} more))

(defn- handled
  [state event]
  (projector-handlers/handle (assoc event :state state)))

(deftest a-drag-is-stored-as-normalize-stores-a-zone-test
  (is (identical? base-state (:state (handled base-state (assoc (drag [:limit] {0 -0.5}) :projector-id :p0))))
      "a missing projector changes nothing")
  (let [s (assoc-in base-state [:projectors :p1] {:name "Laser L"})]
    (is (= {:limit [-0.5 -1.0 1.0 0.25] :blocked []}
           (get-in (handled s (drag [:limit] {0 -1/2 3 1/4})) [:state :projectors :p1 :safety]))
        "the default zone, with the numbers it moved, as doubles")
    (testing "one that isn't a zone as it is stored (an edge past the other) is refused"
      (is (identical? s (:state (handled s (drag [:limit] {0 1 2 -1}))))))))

(deftest shrinking-a-live-zone-applies-at-once-test
  (let [live (with-zone outputting-state :p1 small)
        result (handled live (drag [:limit] {0 -0.4}))]
    (is (= [-0.4 -0.5 0.5 0.5] (get-in result [:state :projectors :p1 :safety :limit])))
    (is (not (get-in result [:state :ui :dialogs :confirm :open?])))))

(deftest growing-a-live-zone-asks-first-test
  (let [live (with-zone outputting-state :p1 small)
        result (handled live (drag [:limit] {0 -0.6}))]
    (is (= small (get-in result [:state :projectors :p1 :safety])) "nothing changes yet")
    (is (= "Allow light in a larger area?" (get-in result [:state :ui :dialogs :confirm :title])))
    (is (= "Laser L is on. Light can reach places it couldn't before."
           (get-in result [:state :ui :dialogs :confirm :message])))
    (is (= "Allow" (get-in result [:state :ui :dialogs :confirm :confirm-label])))
    (testing "while the question is open, another widening is dropped"
      (let [again (handled (:state result) (drag [:limit] {0 -0.9 1 -0.9 2 0.9 3 0.9}))]
        (is (= (get-in result [:state :ui :dialogs :confirm]) (get-in again [:state :ui :dialogs :confirm])))
        (is (= small (get-in again [:state :projectors :p1 :safety])))))))

(deftest parked-event-carries-no-state-test
  (let [live (with-zone outputting-state :p1 small)
        question (get-in (handled live (drag [:limit] {0 -0.6} :time 123 :fx/event "x" :interaction/type :stop
                                             :history/gesture-id #uuid "00000000-0000-0000-0000-0000000000a6"))
                         [:state :ui :dialogs :confirm])]
    (is (= {:event/type :projectors/drag-safety :review-id (get-in question [:safety-review :id]) :confirmed? true}
           (:confirm-event question))
        "its Allow names its question, nothing else")
    (is (= {:event/type :projectors/drag-safety :projector-id :p1 :path [:limit] :coordinates {0 -0.6}}
           (get-in question [:safety-review :intent]))
        "the edit it asks about, as plain data: no state, time, JavaFX event or press")))

(deftest allowed-growth-applies-test
  (let [live (with-zone outputting-state :p1 small)
        asked (:state (handled live (drag [:limit] {0 -0.6})))]
    (is (= [-0.6 -0.5 0.5 0.5]
           (get-in (handled asked {:event/type :projectors/drag-safety :confirmed? true
                                   :review-id (get-in asked [:ui :dialogs :confirm :safety-review :id])})
                   [:state :projectors :p1 :safety :limit])))
    (testing ":confirmed? true without its question is no permission: it asks"
      (let [s (:state (handled live (drag [:limit] {0 -0.6} :confirmed? true)))]
        (is (= small (get-in s [:projectors :p1 :safety])))
        (is (true? (get-in s [:ui :dialogs :confirm :open?])))))))

(deftest growing-an-off-laser-applies-at-once-test
  (let [off (with-zone (assoc-in outputting-state [:backend :streaming :running?] false) :p1 small)]
    (is (= [-1.0 -1.0 1.0 1.0] (get-in (handled off (drag [:limit] {0 -1 1 -1 2 1 3 1}))
                                       [:state :projectors :p1 :safety :limit])))))

(deftest add-blocked-area-test
  (let [live (with-zone outputting-state :p1 {:limit [-0.8 -0.6 0.8 1.0]})
        added (:state (projector-handlers/handle {:event/type :projectors/add-blocked-area :projector-id :p1 :state live}))]
    (is (= [[-0.2 0.1 0.2 0.3]] (mapv (fn [r] (mapv #(/ (Math/round (* % 1e9)) 1e9) r))
                                      (get-in added [:projectors :p1 :safety :blocked])))
        "0.4 by 0.2 in the middle of the limit, at once: it only shrinks the area")
    (testing "at 8 it does nothing"
      (let [full (with-zone outputting-state :p1 {:blocked (vec (repeat 8 [0 0 0.1 0.1]))})]
        (is (identical? full (:state (projector-handlers/handle {:event/type :projectors/add-blocked-area
                                                                 :projector-id :p1 :state full}))))))))

(deftest removing-a-blocked-area-asks-when-live-test
  (let [zone {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.2 -0.2 0.2 0.2] [0.5 0.5 0.6 0.6]]}
        remove (fn [s] (projector-handlers/handle {:event/type :projectors/remove-blocked-area :projector-id :p1 :index 1 :state s}))
        live (remove (with-zone outputting-state :p1 zone))]
    (is (= zone (get-in live [:state :projectors :p1 :safety])))
    (is (= "Laser L is on. Light can reach Blocked 2 again." (get-in live [:state :ui :dialogs :confirm :message])))
    (is (= {:event/type :projectors/remove-blocked-area :review-id (get-in live [:state :ui :dialogs :confirm :safety-review :id])
            :confirmed? true}
           (get-in live [:state :ui :dialogs :confirm :confirm-event]))
        "a question of its own (follow-up B3): its Allow answers it only")
    (is (= {:event/type :projectors/remove-blocked-area :projector-id :p1 :index 1}
           (get-in live [:state :ui :dialogs :confirm :safety-review :intent])))
    (testing "off, it applies at once"
      (is (= [[-0.2 -0.2 0.2 0.2]]
             (get-in (remove (with-zone (assoc-in outputting-state [:backend :streaming :running?] false) :p1 zone))
                     [:state :projectors :p1 :safety :blocked]))))))

(deftest copy-and-mirror-safety-test
  (let [zone {:limit [-0.7 -0.9 0.8 0.95] :blocked [[-0.9 -1.0 -0.5 -0.4]]}
        s (-> outputting-state
              (with-zone :p1 zone)
              (assoc-in [:projectors :p3] {:name "Laser C" :host "10.0.0.7" :port 7255 :enabled? true})
              (assoc-in [:backend :streaming :running?] false))
        copied (:state (projector-handlers/handle {:event/type :projectors/copy-safety :from :p1 :to [:p2 :p3] :state s}))
        mirrored (:state (projector-handlers/handle {:event/type :projectors/copy-safety :from :p1 :to [:p2] :mirror? true :state s}))]
    (is (= zone (get-in copied [:projectors :p2 :safety])))
    (is (= zone (get-in copied [:projectors :p3 :safety])))
    (is (= {:limit [-0.8 -0.9 0.7 0.95] :blocked [[0.5 -1.0 0.9 -0.4]]} (get-in mirrored [:projectors :p2 :safety])))
    (testing "to live lasers it would widen, one question for all of them"
      (let [live (-> s
                     (assoc-in [:backend :streaming :running?] true)
                     (assoc-in [:projectors :p2 :enabled?] true)
                     (with-zone :p2 small)
                     (with-zone :p3 small))
            asked (projector-handlers/handle {:event/type :projectors/copy-safety :from :p1 :to [:p2 :p3] :state live})]
        (is (= "Allow light in a larger area on Laser R and Laser C?"
               (get-in asked [:state :ui :dialogs :confirm :title])))
        (is (= small (get-in asked [:state :projectors :p2 :safety])))
        (is (= zone (get-in (projector-handlers/handle (assoc (get-in asked [:state :ui :dialogs :confirm :confirm-event])
                                                              :state (:state asked)))
                            [:state :projectors :p3 :safety]))
            "its Allow, answering the question it asked (follow-up B3)")))))

(deftest safety-events-on-a-missing-projector-change-nothing-test
  (doseq [event [{:event/type :projectors/add-blocked-area :projector-id :nope}
                 {:event/type :projectors/remove-blocked-area :projector-id :nope :index 0}
                 {:event/type :projectors/copy-safety :from :nope :to [:p1]}
                 {:event/type :projectors/set-safety-coordinate :projector-id :nope :path [:limit 0] :value -0.4}
                 {:event/type :projectors/drag-safety :projector-id :nope :path [:limit] :coordinates {0 -0.4}}
                 {:event/type :projectors/reset-safety :projector-id :nope}]]
    (is (identical? outputting-state (:state (projector-handlers/handle (assoc event :state outputting-state))))
        (str (:event/type event)))))

(deftest a-drag-leaves-a-zone-that-cant-be-read-test
  (let [s (with-zone (assoc-in outputting-state [:backend :streaming :running?] false) :p1 {:limit [0 0]})]
    (is (identical? s (:state (handled s (drag [:limit] {0 -0.5 1 -0.5 2 0.5 3 0.5})))))))

(deftest whole-zone-writes-are-retired-test
  (let [live (with-zone outputting-state :p1 small)]
    (doseq [event [{:event/type :projectors/set-safety :projector-id :p1 :safety {:limit [-1 -1 1 1]}}
                   {:event/type :projectors/set-safety :projector-id :p1 :safety {:limit [-1 -1 1 1]} :confirmed? true}]]
      (is (= {} (handled live event)) (str "no handler takes " (pr-str (dissoc event :event/type)))))
    (is (not (contains? show-lock/safety-edits :projectors/set-safety)))
    (is (not (contains? history-handlers/event-descriptions :projectors/set-safety)))))

(def ^:private two-rows
  {:limit [-0.5 -0.5 0.5 0.5] :blocked [[-0.2 -0.2 0.2 0.2] [0.3 0.3 0.4 0.4]]})

(defn- coord
  [path value & {:as more}]
  (merge {:event/type :projectors/set-safety-coordinate :projector-id :p1 :path path :value value} more))

(defn- handle-all
  [state events]
  (reduce #(:state (projector-handlers/handle (assoc %2 :state %1))) state events))

(deftest coordinate-intent-validates-current-zone-test
  (let [off (assoc-in outputting-state [:backend :streaming :running?] false)
        zone-of #(get-in % [:projectors :p1 :safety])]
    (testing "two fields from one render: each is set in the zone stored then, in either order"
      (doseq [[label s0 events expected]
              [["the limit's x0 and y1" (with-zone off :p1 small)
                [(coord [:limit 0] -0.4) (coord [:limit 3] 0.3)]
                {:limit [-0.4 -0.5 0.5 0.3] :blocked []}]
               ["the limit and a blocked area" (with-zone off :p1 two-rows)
                [(coord [:limit 1] -0.4) (coord [:blocked 1 2] 0.45 :row-version 0)]
                {:limit [-0.5 -0.4 0.5 0.5] :blocked [[-0.2 -0.2 0.2 0.2] [0.3 0.3 0.45 0.4]]}]
               ["two fields of one row" (with-zone off :p1 two-rows)
                [(coord [:blocked 0 0] -0.3 :row-version 0) (coord [:blocked 0 3] 0.25 :row-version 0)]
                {:limit [-0.5 -0.5 0.5 0.5] :blocked [[-0.3 -0.2 0.2 0.25] [0.3 0.3 0.4 0.4]]}]]
              order [identity reverse]]
        (let [s (handle-all s0 (order events))]
          (is (= expected (zone-of s)) label)
          (is (= (get-in s0 [:projectors :p2]) (get-in s [:projectors :p2])) (str label ": the other projector stays")))))
    (testing "the same field twice: the later one"
      (is (= [-0.3 -0.5 0.5 0.5]
             (:limit (zone-of (handle-all (with-zone off :p1 small) [(coord [:limit 0] -0.4) (coord [:limit 0] -0.3)]))))))
    (testing "the value it has already: nothing happens"
      (let [s (with-zone off :p1 small)]
        (is (identical? s (:state (projector-handlers/handle (assoc (coord [:limit 0] -0.5) :state s))))))
      (testing "and a zone that is the default without being written isn't written"
        (let [s (update-in off [:projectors :p1] dissoc :safety)]
          (is (identical? s (:state (projector-handlers/handle (assoc (coord [:limit 2] 1.0) :state s))))))))
    (testing "a zone left as the default can be edited"
      (is (= {:limit [-0.5 -1.0 1.0 1.0] :blocked []}
             (zone-of (handle-all (update-in off [:projectors :p1] dissoc :safety) [(coord [:limit 0] -0.5)])))))
    (testing "refused, the zone and everything else as it was"
      (let [s (with-zone off :p1 two-rows)]
        (doseq [[label event]
                [["no vector" (coord '(:limit 0) -0.4)]
                 ["a keyword" (coord :limit -0.4)]
                 ["no path" (coord nil -0.4)]
                 ["too short" (coord [:limit] -0.4)]
                 ["one key too many" (coord [:limit 0 0] -0.4)]
                 ["a blocked area's, too short" (coord [:blocked 0] -0.4 :row-version 0)]
                 ["a blocked area's, too long" (coord [:blocked 0 0 0] -0.4 :row-version 0)]
                 ["anywhere else in the state" (coord [:projectors :p2 :safety] -0.4)]
                 ["another key of the zone" (coord [:limits 0] -0.4)]
                 ["a fifth corner" (coord [:limit 4] -0.4)]
                 ["a negative corner" (coord [:limit -1] -0.4)]
                 ["a corner that isn't an integer" (coord [:limit 0.0] -0.4)]
                 ["a corner as text" (coord [:limit "0"] -0.4)]
                 ["the row after the last" (coord [:blocked 2 0] -0.4 :row-version 0)]
                 ["a negative row" (coord [:blocked -1 0] -0.4 :row-version 0)]
                 ["a row that isn't an integer" (coord [:blocked 0.0 0] -0.3 :row-version 0)]
                 ["a blocked area's fifth corner" (coord [:blocked 0 4] -0.3 :row-version 0)]
                 ["another row layout" (coord [:blocked 0 0] -0.3 :row-version 7)]
                 ["no row layout" (coord [:blocked 0 0] -0.3)]
                 ["text" (coord [:limit 0] "-0.4")]
                 ["nil" (coord [:limit 0] nil)]
                 ["NaN" (coord [:limit 0] ##NaN)]
                 ["infinity" (coord [:limit 0] ##Inf)]
                 ["minus infinity" (coord [:limit 0] ##-Inf)]
                 ["past 1" (coord [:limit 2] 1.5)]
                 ["past -1" (coord [:limit 0] -1.01)]
                 ["x0 past x1: the edges would swap" (coord [:limit 0] 0.6)]
                 ["a blocked area's y1 under its y0" (coord [:blocked 0 3] -0.3 :row-version 0)]
                 ["a limit with no width: it can't be read" (coord [:limit 0] 0.5)]
                 ["a limit with no height: it can't be read" (coord [:limit 3] -0.5)]
                 ["a projector that isn't there" (assoc (coord [:limit 0] -0.4) :projector-id :nope)]]]
          (is (identical? s (:state (projector-handlers/handle (assoc event :state s)))) label)))
      (testing "a zone that can't be read: only Reset replaces it"
        (let [s (with-zone off :p1 {:limit [0 0]})]
          (is (identical? s (:state (projector-handlers/handle (assoc (coord [:limit 3] 0.3) :state s)))))
          (is (= {:limit [-1.0 -1.0 1.0 1.0] :blocked []}
                 (zone-of (handle-all s [{:event/type :projectors/reset-safety :projector-id :p1}])))))))
    (testing "a ninth blocked area from an older rig stays, edited or not"
      (let [nine {:limit [-1.0 -1.0 1.0 1.0] :blocked (vec (for [i (range 9)] [(* 0.1 i) 0.0 (+ 0.05 (* 0.1 i)) 0.05]))}
            s (handle-all (with-zone off :p1 nine) [(coord [:blocked 8 3] 0.1 :row-version 0) (coord [:limit 0] -0.9)])]
        (is (= 9 (count (:blocked (zone-of s)))))
        (is (= [0.8 0.0 0.85 0.1] (mapv #(/ (Math/round (* % 1e9)) 1e9) (get-in (zone-of s) [:blocked 8]))))
        (is (= (subvec (:blocked nine) 0 8) (subvec (:blocked (zone-of s)) 0 8)))))
    (testing "through the pipeline: an old row's edit never lands on another row"
      (let [s0 (with-zone off :p1 two-rows)
            v0 (guard/rows-version s0 :p1)
            old-edits [(coord [:blocked 0 0] -0.3 :row-version v0) (coord [:blocked 0 3] 0.25 :row-version v0)]
            old-edit (first old-edits)
            old-second-row (coord [:blocked 1 0] 0.35 :row-version v0)
            untouched? (fn [s label]
                         (doseq [event old-edits]
                           (is (= s (pipeline/run-event s event)) (str label ": the old edit changes nothing")))
                         (is (= s (pipeline/run-event s old-second-row)) (str label ": no row is made")))]
        (testing "after Blocked 1 is removed (Blocked 2 is first now)"
          (let [removed (pipeline/run-event s0 {:event/type :projectors/remove-blocked-area :projector-id :p1 :index 0})]
            (is (= [[0.3 0.3 0.4 0.4]] (:blocked (zone-of removed))))
            (untouched? removed "removed")
            (is (= [[0.25 0.3 0.4 0.4]]
                   (:blocked (zone-of (pipeline/run-event removed (coord [:blocked 0 0] 0.25 :row-version (guard/rows-version removed :p1))))))
                "an edit from the editor as it is now lands")))
        (testing "after a whole zone with as many rows (copied from another laser)"
          (untouched? (pipeline/run-event (with-zone s0 :p2 (update two-rows :blocked (comp vec reverse)))
                                    {:event/type :projectors/copy-safety :from :p2 :to [:p1]})
                      "replaced"))
        (testing "after Undo puts back the rows"
          (let [edited (pipeline/run-event s0 (coord [:blocked 1 2] 0.45 :row-version v0))
                undone (pipeline/run-event edited {:event/type :edit/undo})]
            (is (= v0 (guard/rows-version edited :p1)) "an edit of one number keeps the rows")
            (is (= two-rows (zone-of undone)))
            (untouched? undone "undone")))
        (testing "a change to the limit only (a copied zone with the same blocked areas) keeps the rows' layout"
          (let [limited (pipeline/run-event (with-zone s0 :p2 (assoc two-rows :limit [-0.6 -0.5 0.5 0.5]))
                                      {:event/type :projectors/copy-safety :from :p2 :to [:p1]})]
            (is (= [-0.6 -0.5 0.5 0.5] (:limit (zone-of limited))))
            (is (= v0 (guard/rows-version limited :p1)))
            (is (not= (guard/geometry-version s0 :p1) (guard/geometry-version limited :p1)))
            (is (= [[-0.3 -0.2 0.2 0.2] [0.3 0.3 0.4 0.4]] (:blocked (zone-of (pipeline/run-event limited old-edit))))
                "an edit from before still lands on its row")))
        (testing "a projector removed loses its versions; put back, it gets new ones"
          (let [stamped (pipeline/run-event s0 (coord [:limit 0] -0.4))
                gone (pipeline/run-event stamped {:event/type :projectors/remove :projector-id :p1})
                back (pipeline/run-event gone {:event/type :edit/undo})]
            (is (pos? (guard/geometry-version stamped :p1)))
            (is (not (contains? (get-in gone [:projector-ui :safety-versions :by-id]) :p1)))
            (is (< (guard/geometry-version stamped :p1) (guard/geometry-version back :p1)))
            (is (not= v0 (guard/rows-version back :p1)))
            (untouched? back "put back")))
        (testing "a projector removed: nothing makes it again"
          (let [gone (pipeline/run-event s0 {:event/type :projectors/remove :projector-id :p1})]
            (doseq [event [old-edit (coord [:limit 0] -0.4) {:event/type :projectors/reset-safety :projector-id :p1}]]
              (is (not (contains? (:projectors (pipeline/run-event gone event)) :p1)) (pr-str (:path event))))))))))

(defn- allow
  [state]
  {:event/type :ui/confirm :review-id (get-in state [:ui :dialogs :confirm :safety-review :id])})

(def ^:private changed-text "Safety zone changed; review the edit again")

(deftest drag-sets-what-it-moved-in-the-zone-stored-now-test
  (let [off (assoc-in outputting-state [:backend :streaming :running?] false)
        zone-of #(get-in % [:projectors :p1 :safety])]
    (testing "a field's edit that landed after the editor drew, then a drag of another edge: both stay"
      (is (= {:limit [-0.4 -0.5 0.3 0.5] :blocked []}
             (zone-of (handle-all (with-zone off :p1 small) [(coord [:limit 0] -0.4) (drag [:limit] {2 0.3})])))))
    (testing "a corner sets its two numbers, each move again; a blocked area moved, its four, on its row"
      (is (= {:limit [-0.5 -0.5 0.4 0.7] :blocked []}
             (zone-of (handle-all (with-zone off :p1 small) [(drag [:limit] {2 0.6 3 0.7}) (drag [:limit] {2 0.4 3 0.7})]))))
      (is (= {:limit [-0.5 -0.5 0.5 0.5] :blocked [[-0.2 -0.2 0.2 0.2] [0.25 0.25 0.35 0.35]]}
             (zone-of (handle-all (with-zone off :p1 two-rows) [(drag [:blocked 1] {0 0.25 1 0.25 2 0.35 3 0.35} :row-version 0)])))))
    (testing "the value it has already: nothing"
      (let [s (with-zone off :p1 small)]
        (is (identical? s (:state (projector-handlers/handle (assoc (drag [:limit] {2 0.5}) :state s)))))))
    (testing "refused, the zone and everything else as it was"
      (let [s (with-zone off :p1 two-rows)]
        (doseq [[label event] [["no path" (drag nil {0 -0.4})]
                               ["a number's path" (drag [:limit 0] {0 -0.4})]
                               ["a row that isn't there" (drag [:blocked 2] {0 0.1} :row-version 0)]
                               ["another row layout" (drag [:blocked 0] {0 -0.3} :row-version 7)]
                               ["no row layout" (drag [:blocked 0] {0 -0.3})]
                               ["no numbers" (drag [:limit] {})]
                               ["numbers not in a map" (drag [:limit] [[0 -0.4]])]
                               ["a fifth corner" (drag [:limit] {4 -0.4})]
                               ["NaN" (drag [:limit] {0 ##NaN})]
                               ["past 1" (drag [:limit] {2 1.5})]
                               ["text" (drag [:limit] {0 "-0.4"})]
                               ["x0 past x1" (drag [:limit] {0 0.6})]
                               ["a projector that isn't there" (assoc (drag [:limit] {0 -0.4}) :projector-id :nope)]]]
          (is (identical? s (:state (projector-handlers/handle (assoc event :state s)))) label)))
      (testing "a zone that can't be read stays as it is"
        (let [s (with-zone off :p1 {:limit [0 0]})]
          (is (identical? s (:state (projector-handlers/handle (assoc (drag [:limit] {2 0.3}) :state s))))))))
    (testing "a drag of a blocked area keeps the rows' layout: a field from before still lands on its row"
      (let [s0 (with-zone off :p1 two-rows)
            v0 (guard/rows-version s0 :p1)
            moved (pipeline/run-event s0 (drag [:blocked 0] {0 -0.3 1 -0.3 2 0.1 3 0.1} :row-version v0))]
        (is (= v0 (guard/rows-version moved :p1)))
        (is (not= (guard/geometry-version s0 :p1) (guard/geometry-version moved :p1)))
        (is (= [[-0.3 -0.3 0.1 0.1] [0.35 0.3 0.4 0.4]]
               (:blocked (zone-of (pipeline/run-event moved (coord [:blocked 1 0] 0.35 :row-version v0))))))))))

(deftest a-drag-asks-a-question-of-its-own-test
  (let [live (with-zone outputting-state :p1 small)
        zone-of #(get-in % [:projectors :p1 :safety])
        question #(get-in % [:ui :dialogs :confirm])
        wider (drag [:limit] {2 0.75})
        asked (pipeline/run-event live wider)
        id (get-in asked [:ui :dialogs :confirm :safety-review :id])]
    (testing "a drag that widens a live laser's zone asks, and changes nothing yet"
      (is (= small (zone-of asked)))
      (is (= {:open? true
              :title "Allow light in a larger area?"
              :message "Laser L is on. Light can reach places it couldn't before."
              :confirm-label "Allow"
              :confirm-event {:event/type :projectors/drag-safety :review-id id :confirmed? true}
              :safety? true
              :safety-review {:id id :geometry 0
                              :intent {:event/type :projectors/drag-safety :projector-id :p1 :path [:limit] :coordinates {2 0.75}}}}
             (question asked)))
      (is (= asked (pipeline/run-event asked (drag [:limit] {3 0.8}))) "another widening while it asks is dropped"))
    (testing "its Allow sets what it moved, in the zone it asked about"
      (let [allowed (pipeline/run-event asked (allow asked))]
        (is (= [-0.5 -0.5 0.75 0.5] (:limit (zone-of allowed))))
        (is (= {:open? false} (question allowed)))
        (is (= "Change Safety Zone" (history/undo-label (:history allowed))))))
    (testing "a field's edit before it asked: the drag lands beside it, Allow and all"
      (let [first-edit (pipeline/run-event live (coord [:limit 0] -0.4))
            asked (pipeline/run-event first-edit wider)]
        (is (= [-0.4 -0.5 0.75 0.5] (:limit (zone-of (pipeline/run-event asked (allow asked))))))))
    (testing "a field's edit while it asks, then the Allow: it writes nothing, and says so"
      (let [tightened (pipeline/run-event asked (coord [:limit 0] -0.4))
            stale (pipeline/run-event tightened (allow asked))]
        (is (= [-0.4 -0.5 0.5 0.5] (:limit (zone-of tightened))) "the edit applies while it asks")
        (is (= [-0.4 -0.5 0.5 0.5] (:limit (zone-of stale))) "the old Allow neither undoes it nor widens the zone")
        (is (= {:open? false} (question stale)))
        (is (= changed-text (get-in stale [:ui :notice :text])))
        (is (= (get-in tightened [:history :undo-stack]) (get-in stale [:history :undo-stack])) "and adds no undo step")))
    (testing "a bare :confirmed? is no permission, nor an answer to no question"
      (let [s (pipeline/run-event live (assoc wider :confirmed? true))]
        (is (= small (zone-of s)))
        (is (true? (:open? (question s)))))
      (is (= live (pipeline/run-event live {:event/type :projectors/drag-safety :review-id id :confirmed? true}))))))

(deftest removing-a-blocked-area-asks-a-question-of-its-own-test
  (let [three {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.8 -0.8 -0.7 -0.7] [-0.2 -0.2 0.2 0.2] [0.5 0.5 0.6 0.6]]}
        live (with-zone outputting-state :p1 three)
        zone-of #(get-in % [:projectors :p1 :safety])
        off #(assoc-in % [:backend :streaming :running?] false)
        remove (fn [index] {:event/type :projectors/remove-blocked-area :projector-id :p1 :index index :row-version 0})
        asked (pipeline/run-event live (remove 1))]
    (is (= three (zone-of asked)) "it asks first")
    (testing "its Allow removes the area it asked about"
      (is (= [[-0.8 -0.8 -0.7 -0.7] [0.5 0.5 0.6 0.6]] (:blocked (zone-of (pipeline/run-event asked (allow asked)))))))
    (testing "Blocked 1 removed while it asks: the Allow removes no other area, and says so"
      (let [shifted (pipeline/run-event (off asked) {:event/type :projectors/remove-blocked-area :projector-id :p1 :index 0})
            stale (pipeline/run-event (assoc-in shifted [:backend :streaming :running?] true) (allow asked))]
        (is (= [[-0.2 -0.2 0.2 0.2] [0.5 0.5 0.6 0.6]] (:blocked (zone-of shifted))))
        (is (= [[-0.2 -0.2 0.2 0.2] [0.5 0.5 0.6 0.6]] (:blocked (zone-of stale))))
        (is (= changed-text (get-in stale [:ui :notice :text])))
        (testing "and its button, from the layout before, removes nothing either"
          (is (= (zone-of shifted) (zone-of (pipeline/run-event shifted (remove 1))))))))))

(deftest copy-asks-a-question-of-its-own-test
  (let [zone {:limit [-0.7 -0.9 0.8 0.95] :blocked []}
        live (-> outputting-state
                 (with-zone :p1 zone)
                 (assoc-in [:projectors :p2 :enabled?] true)
                 (with-zone :p2 small))
        off #(assoc-in % [:backend :streaming :running?] false)
        on #(assoc-in % [:backend :streaming :running?] true)
        zone-of (fn [s id] (get-in s [:projectors id :safety]))
        copy {:event/type :projectors/copy-safety :from :p1 :to [:p2]}
        asked (pipeline/run-event live copy)
        id (get-in asked [:ui :dialogs :confirm :safety-review :id])]
    (is (= small (zone-of asked :p2)) "it asks first")
    (is (= {:id id :intent copy :zones {:p2 zone} :geometries {:p2 0}}
           (get-in asked [:ui :dialogs :confirm :safety-review])))
    (testing "its Allow copies the zone it asked about"
      (is (= zone (zone-of (pipeline/run-event asked (allow asked)) :p2))))
    (testing "the zone it copies changed while it asks: the Allow copies nothing, and says so"
      (let [wider (on (pipeline/run-event (off asked) (coord [:limit 1] -1.0)))
            stale (pipeline/run-event wider (allow asked))]
        (is (= -1.0 (get-in (zone-of wider :p1) [:limit 1])))
        (is (= small (zone-of stale :p2)))
        (is (= {:open? false} (get-in stale [:ui :dialogs :confirm])))
        (is (= changed-text (get-in stale [:ui :notice :text])))))
    (testing "the zone it copies onto changed: nothing copied"
      (let [tightened (pipeline/run-event asked (assoc (coord [:limit 0] -0.4) :projector-id :p2))
            stale (pipeline/run-event tightened (allow asked))]
        (is (= [-0.4 -0.5 0.5 0.5] (:limit (zone-of stale :p2))))
        (is (= changed-text (get-in stale [:ui :notice :text])))))
    (testing "a bare :confirmed? is no permission: it asks"
      (let [s (pipeline/run-event live (assoc copy :confirmed? true))]
        (is (= small (zone-of s :p2)))
        (is (true? (get-in s [:ui :dialogs :confirm :open?])))))))

(deftest writers-on-a-missing-projector-change-nothing-test
  (let [s (-> outputting-state
              (assoc-in [:virtual-projectors :vp1] {:name "VP" :parent-projector-id :p1 :zone-groups []})
              (assoc-in [:backend :output :drivers] (driver/descriptors)))]
    (doseq [event [{:event/type :projectors/update-settings :projector-id :nope :updates {:name "Renamed"}}
                   {:event/type :projectors/update-driver-config :projector-id :nope :key :host :value "127.0.0.1"}
                   {:event/type :projectors/set-enabled :projector-id :nope :enabled? false}
                   {:event/type :projectors/set-exclude-from-all :projector-id :nope :exclude? true}
                   {:event/type :projectors/set-tag :projector-id :nope :tag :graphics :on? true}
                   {:event/type :projectors/set-fit :projector-id :nope :key :min-fps :value 20}
                   {:event/type :projectors/toggle-zone-group :projector-id :nope :zone-group-id :graphics}
                   {:event/type :projectors/vp-toggle-zone-group :vp-id :nope :zone-group-id :graphics}
                   {:event/type :projectors/add-effect :projector-id :nope :effect {:effect-id :rgb-curves}}
                   {:event/type :projectors/toggle-calibration :projector-id :nope}
                   {:event/type :projectors/identify :projector-id :nope :time 1000}]]
      (is (true? (identical? s (:state (projector-handlers/handle (assoc event :state s))))) (str (:event/type event))))
    (testing "a projector that is there still takes them"
      (is (= "Renamed" (get-in (projector-handlers/handle {:event/type :projectors/update-settings :projector-id :p1
                                                           :updates {:name "Renamed"} :state s})
                               [:state :projectors :p1 :name])))
      (is (= :p1 (get-in (projector-handlers/handle {:event/type :projectors/toggle-calibration :projector-id :p1 :state s})
                         [:state :projector-ui :calibrating-projector-id])))
      (is (nil? (get-in (projector-handlers/handle {:event/type :projectors/toggle-calibration :projector-id :nope
                                                    :state (assoc-in s [:projector-ui :calibrating-projector-id] :nope)})
                        [:state :projector-ui :calibrating-projector-id]))
          "and the test pattern of one that isn't can still be turned off"))))

(defn- piped-state
  [state event]
  (:state (events/handle-event-pipeline (assoc event :state state :time 1000))))

(deftest undo-of-add-leaves-no-phantom-projector-test
  (let [saved (history/mark-clean base-state)
        added (piped-state saved {:event/type :projectors/add-manual :name "Stage L" :host "10.0.0.5" :port 7255})
        id (get-in added [:projector-ui :active-projector])
        undone (piped-state added {:event/type :edit/undo})
        late (piped-state undone {:event/type :projectors/update-settings :projector-id id :updates {:name "Renamed"}})
        redone (piped-state undone {:event/type :edit/redo})]
    (is (= "Stage L" (get-in added [:projectors id :name])) "Add selects the new projector")
    (is (= {} (:projectors undone)))
    (is (nil? (get-in undone [:projector-ui :active-projector])) "Undo: nothing is selected")
    (is (= {} (:projectors late)) "an edit that comes for it after makes no projector")
    (is (= (:history undone) (:history late)) "nor an undo step")
    (is (false? (get-in late [:project :dirty?])) "nor an unsaved change")
    (testing "Redo brings it back, and leaves it to a click to select it"
      (is (= "Stage L" (get-in redone [:projectors id :name])))
      (is (nil? (get-in redone [:projector-ui :active-projector]))))))

(deftest undo-lets-go-of-what-named-a-gone-projector-test
  (let [saved (history/mark-clean (assoc-in base-state [:projectors :q] {:name "Laser Q" :host "10.0.0.9" :zone-groups []}))
        added (piped-state saved {:event/type :projectors/add-manual :name "Stage L" :host "10.0.0.5" :port 7255})
        id (get-in added [:projector-ui :active-projector])
        busy (-> added
                 (piped-state {:event/type :projectors/toggle-calibration :projector-id id})
                 (assoc-in [:projector-ui :identify] {id 99999 :q 99999})
                 (assoc-in [:virtual-projectors :vp] {:name "VP" :parent-projector-id id :zone-groups []})
                 (assoc-in [:projector-ui :active-virtual-projector] :vp))
        undone (piped-state busy {:event/type :edit/undo})
        ui-keys [:active-projector :active-virtual-projector :calibrating-projector-id :identify]]
    (is (= {:active-projector id :active-virtual-projector :vp :calibrating-projector-id id :identify {id 99999 :q 99999}}
           (select-keys (:projector-ui busy) ui-keys)))
    (is (= {:active-projector nil :active-virtual-projector nil :calibrating-projector-id nil :identify {:q 99999}}
           (select-keys (:projector-ui undone) ui-keys))
        "the selection, the selected virtual projector, the test pattern and Identify let go of it; Q's flash stays")
    (is (= [0 1] [(count (get-in undone [:history :undo-stack])) (count (get-in undone [:history :redo-stack]))])
        "the Add's step, and no other")
    (testing "a selection that still exists stays, Undo after Undo, and on an abort"
      (let [q-selected (piped-state saved {:event/type :projectors/select-projector :projector-id :q})
            renamed (piped-state q-selected {:event/type :projectors/update-settings :projector-id :q :updates {:name "Q2"}})
            back (piped-state renamed {:event/type :edit/undo})
            press #uuid "00000000-0000-0000-0000-0000000014a1"
            aborted (-> q-selected
                        (piped-state {:event/type :history/begin-transaction :label "Edit" :history/gesture-id press})
                        (piped-state {:event/type :projectors/update-settings :projector-id :q :updates {:name "Q3"}
                                :history/gesture-id press})
                        (piped-state {:event/type :history/abort-transaction :history/gesture-id press}))]
        (is (= ["Laser Q" :q] [(get-in back [:projectors :q :name]) (get-in back [:projector-ui :active-projector])]))
        (is (= ["Laser Q" :q] [(get-in aborted [:projectors :q :name]) (get-in aborted [:projector-ui :active-projector])]))))
    (testing "an abort that takes a projector away lets go of it too"
      (let [press #uuid "00000000-0000-0000-0000-0000000014a2"
            begun (piped-state saved {:event/type :history/begin-transaction :label "Add" :history/gesture-id press})
            during (piped-state begun {:event/type :projectors/add-manual :name "Stage L" :host "10.0.0.5" :port 7255
                                 :history/gesture-id press})
            aborted (piped-state during {:event/type :history/abort-transaction :history/gesture-id press})]
        (is (some? (get-in during [:projector-ui :active-projector])))
        (is (= #{:q} (set (keys (:projectors aborted)))))
        (is (nil? (get-in aborted [:projector-ui :active-projector])))))))

(deftest late-chain-writes-make-no-orphan-calibration-test
  (let [s0 (history/mark-clean state-with-projector)
        removed (piped-state s0 {:event/type :projectors/remove :projector-id test-projector-id})
        at {:domain :projector-effects :entity-key test-projector-id}
        items [{:id #uuid "00000000-0000-0000-0000-0000000000e1" :effect-id :rgb-curves :enabled? true :params {}}]
        late [(merge at {:event/type :chain/set-items :items items})
              (merge at {:event/type :chain/update-param :effect-path [0] :param-key :gamma :value 0.9})
              (merge at {:event/type :chain/update-spatial-params :effect-path [1] :point-id :tl :x -0.8 :y 0.8
                         :param-map {:tl {:x :tl-x :y :tl-y}}})
              (merge at {:event/type :chain/add-curve-point :effect-path [0] :channel :r :x 0.5 :y 0.4})
              (merge at {:event/type :chain/set-ui-mode :effect-path [0] :mode :visual})]]
    (is (not (contains? (get-in removed [:chains :projector-effects]) test-projector-id)))
    (doseq [event late]
      (testing (str (:event/type event))
        (let [effects (events/handle-event-pipeline (assoc event :state removed :time 2000))
              after (or (:state effects) removed)]
          (is (nil? (:state effects)) "nothing to commit")
          (is (not (contains? (get-in after [:chains :projector-effects]) test-projector-id)) "no orphan chain")
          (is (= [(get-in removed [:project :dirty?]) (:history removed)] [(get-in after [:project :dirty?]) (:history after)])
              "no unsaved change, no undo step"))))
    (testing "a projector that is there still takes them"
      (is (= items (get-in (piped-state s0 (first late)) [:chains :projector-effects test-projector-id :items])))
      (is (= 0.9 (get-in (piped-state s0 (second late)) [:chains :projector-effects test-projector-id :items 0 :params :gamma]))))))

(deftest late-keyframe-and-modulator-writes-make-no-orphan-calibration-test
  (let [pin-id #uuid "00000000-0000-0000-0000-000000000002"
        s0 (history/mark-clean state-with-projector)
        removed (piped-state s0 {:event/type :projectors/remove :projector-id test-projector-id})
        at {:domain :projector-effects :entity-key test-projector-id}
        by-place (assoc at :effect-path [1])
        by-instance (assoc at :effect-instance-id pin-id)
        late [(merge by-place {:event/type :keyframe/toggle-enabled :enabled? true})
              (merge by-place {:event/type :keyframe/update-setting :setting-key :period :fx/event 2.0})
              (merge by-place {:event/type :keyframe/select :keyframe-idx 0})
              (merge by-place {:event/type :keyframe/add :position 0.5})
              (merge by-place {:event/type :keyframe/move :keyframe-idx 0 :new-position 0.2})
              (merge by-place {:event/type :keyframe/delete :keyframe-idx 0})
              (merge by-place {:event/type :keyframe/update-param :keyframe-idx 0 :param-key :tl-x :value -0.9})
              (merge by-place {:event/type :keyframe/update-spatial-params :keyframe-idx 0 :point-id :tl :x -0.8 :y 0.8
                               :param-map {:tl {:x :tl-x :y :tl-y}}})
              (merge by-place {:event/type :keyframe/set-interpolation :keyframe-idx 0 :interpolation :step})
              (merge by-place {:event/type :keyframe/set-driver :driver :pos-x})
              (merge by-place {:event/type :keyframe/set-edge-behavior :edge-behavior :wrap})
              (merge by-place {:event/type :keyframe/set-normalize :normalize? true})
              (merge by-instance {:event/type :keyframe/update-color-param :keyframe-idx 0 :color [0.1 0.2 0.3]})
              (merge by-instance {:event/type :modulator/toggle :param-key :tl-x :param-spec {:min -1.0 :max 1.0} :fx/event true})
              (merge by-instance {:event/type :modulator/set-type :param-key :tl-x :mod-type :square
                                  :param-spec {:min -1.0 :max 1.0}})
              (merge by-instance {:event/type :modulator/update-param :param-key :tl-x :mod-param-key :max :fx/event 0.9})
              (merge by-instance {:event/type :modulator/update-static-value :param-key :tl-x :fx/event 0.5})
              (merge by-instance {:event/type :chain/update-color-param :color [0.1 0.2 0.3]})]]
    (doseq [event late]
      (testing (str (:event/type event))
        (let [effects (events/handle-event-pipeline (assoc event :state removed :time 2000))
              after (or (:state effects) removed)]
          (is (nil? (:state effects)) "nothing to commit")
          (is (not (contains? (get-in after [:chains :projector-effects]) test-projector-id)) "no orphan chain")
          (is (= [(get-in removed [:project :dirty?]) (:history removed)] [(get-in after [:project :dirty?]) (:history after)])
              "no unsaved change, no undo step"))))
    (testing "nor into a chain left for it in the state"
      (let [orphaned (assoc-in removed [:chains :projector-effects test-projector-id]
                               (get-in s0 [:chains :projector-effects test-projector-id]))]
        (doseq [event late]
          (is (nil? (:state (events/handle-event-pipeline (assoc event :state orphaned :time 2000))))
              (str (:event/type event))))))
    (testing "a projector that is there still takes them"
      (is (true? (get-in (piped-state s0 (first late))
                         [:chains :projector-effects test-projector-id :items 1 :keyframe-modulator :enabled?])))
      (is (= :sine (get-in (piped-state s0 (nth late 13))
                           [:chains :projector-effects test-projector-id :items 1 :params :tl-x :type]))))))

(defn- reopened
  [state]
  (let [dir (test-files/temp-dir! "projector-ids")]
    (try
      (let [zip (str (io/file dir "show.zip"))
            rig-path (str (io/file dir "rig.edn"))
            saved? (:saved? (persistent/write-project! zip (persistent/project-files state)))
            contents (persistent/read-project zip)
            _ (rig-store/write! rig-path (rig-file/rig-document state))
            {:keys [status doc]} (rig-store/read! rig-path)]
        {:saved? saved?
         :show (when (and contents (persistent/apply-loaded-project state contents zip))
                 (set (keys (get-in contents ["hardware.edn" :projectors]))))
         :rig (when (= :ok status) (set (keys (:projectors doc))))})
      (finally
        (test-files/delete-tree! dir)))))

(deftest ipv6-scan-gives-ids-that-read-back-test
  (let [state (:state (scan base-state (scanned "fe80::1" unit-l 1) (scanned "2001:db8::5" nil)))
        ids #{:projector-fe80--1-1 :projector-2001-db8--5-0}]
    (is (= ids (set (keys (:projectors state)))))
    (is (every? #(= % (edn/read-string (pr-str %))) (keys (:projectors state))))
    (is (= {:saved? true :show ids :rig ids} (reopened state))
        "the show is saved and opens again, and the rig file reads back")
    (testing "IPv4 hosts keep the ids they had"
      (is (= #{:projector-10-0-0-5-1 :projector-10-0-0-5-2}
             (set (keys (get-in (scan base-state (scanned "10.0.0.5" unit-l 1 2)) [:state :projectors]))))))
    (testing "found again at another IPv6 address, a laser keeps its projector"
      (let [moved (:state (scan state (scanned "fe80::7" unit-l 1)))]
        (is (= ids (set (keys (:projectors moved)))))
        (is (= "fe80::7" (get-in moved [:projectors :projector-fe80--1-1 :host])))))))

(def ^:private fields-descriptor
  {:id :test/fields :name "Test fields" :transport :other
   :fields [{:key :host :label "Host" :type :host :required? true}
            {:key :port :label "Port" :type :int :min 1 :max 65535 :default 7266}
            {:key :mode :label "Mode" :type :choice :options [[:a "A"] [:b "B"]] :default :a}
            {:key :fast? :label "Fast" :type :boolean}]
   :capabilities {:scan-rate {:min 5000 :max 30000 :default 30000}}
   :discover? false :addon nil})

(def ^:private driver-state
  (assoc-in base-state [:backend :output :drivers]
            (assoc (driver/descriptors) :test/fields fields-descriptor)))

(defn- add-manual [state event]
  (projector-handlers/handle (assoc event :event/type :projectors/add-manual :state state)))

(defn- only-projector [result]
  (let [[[id p] & more] (seq (get-in result [:state :projectors]))]
    (assert (nil? more))
    [id p]))

(deftest add-manual-lsps-projector-test
  (let [open (assoc-in driver-state [:ui :dialogs :add-projector-manual] {:open? true :driver :lsps})
        result (add-manual open {:driver :lsps :name "Bridge" :driver-config {:host "127.0.0.1" :port "7266"}})
        [id p] (only-projector result)]
    (is (= {:name "Bridge" :driver :lsps
            :driver-config {:host "127.0.0.1" :port 7266 :max-packet-bytes 1400 :listen-replies? false}
            :stable-id [:manual :lsps id]
            :zone-groups [] :exclude-from-all? false :tags #{} :enabled? false :scan-rate 25000 :lead-ms 30}
           p)
        "a driver projector: no :host, :port or :output-config, the field defaults filled in")
    (is (= id (get-in result [:state :projector-ui :active-projector])) "selected")
    (is (= 2 (count (get-in result [:state :chains :projector-effects id :items]))) "with the default calibration")
    (is (= {:open? false} (get-in result [:state :ui :dialogs :add-projector-manual])) "the dialog closed and cleared")
    (testing "without a name, it is its driver's short name and the first number no projector's name has"
      (is (= "LSPS 1"
             (:name (second (only-projector (add-manual driver-state {:driver :lsps :driver-config {:host " 10.0.0.9 " :port 7300}}))))))
      (is (= "LSPS 1"
             (:name (second (only-projector (add-manual driver-state {:driver :lsps :name "  " :driver-config {:host "10.0.0.9"}}))))))
      (let [taken (assoc driver-state :projectors {:a {:name "LSPS 1"} :b {:name "LSPS 3"} :c {:name "IDN 2"}})
            new-name (fn [state event]
                       (let [before (set (keys (:projectors state)))]
                         (some (fn [[id p]] (when-not (before id) (:name p)))
                               (get-in (add-manual state event) [:state :projectors]))))]
        (is (= "LSPS 2" (new-name taken {:driver :lsps :driver-config {:host "h"}})) "unique among the projectors")
        (is (= "Test fields 1" (new-name taken {:driver :test/fields :driver-config {:host "h"}}))
            "a driver without a :short-name: its name")))
    (testing "fields that don't coerce, or a driver that isn't installed, add nothing"
      (doseq [[label event] [["no host" {:driver :lsps :driver-config {:port "7266"}}]
                             ["a port out of range" {:driver :lsps :driver-config {:host "h" :port "99999"}}]
                             ["a packet size that isn't a number" {:driver :lsps :driver-config {:host "h" :max-packet-bytes "big"}}]
                             ["not installed" {:driver :acme/nova :driver-config {:serial "NV-00123"}}]]]
        (is (identical? driver-state (:state (add-manual driver-state event))) label)))
    (testing "it starts at the driver's default scan rate, in its range"
      (is (= 30000 (:scan-rate (second (only-projector (add-manual driver-state {:driver :test/fields :driver-config {:host "h"}})))))))))

(deftest add-manual-idn-unchanged-test
  (doseq [event [{:name "Stage left" :host "10.0.0.5" :port 7300}
                 {:name "Stage left" :host "10.0.0.5" :port 7300 :driver :idn}]]
    (testing (pr-str event)
      (is (= {:name "Stage left" :host "10.0.0.5" :port 7300 :service-id nil :service-name nil :unit-id nil
              :stable-id [:host "10.0.0.5" 0] :zone-groups [] :exclude-from-all? false :tags #{}
              :enabled? false :scan-rate 25000 :lead-ms 30 :output-config {:color-bit-depth 8 :xy-bit-depth 16}}
             (second (only-projector (add-manual driver-state event))))
          "today's shape exactly: no :driver, no :driver-config")))
  (is (thrown? AssertionError (add-manual driver-state {:driver :idn :host " "})) "and still a host"))

(deftest two-adds-in-one-millisecond-add-two-projectors-test
  (let [t 1700000000000
        add (fn [state event] (:state (add-manual state (assoc event :time t))))
        idn (-> driver-state
                (add {:name "Stage L" :host "10.0.0.5"})
                (add {:name "Stage R" :host "10.0.0.6"}))
        all (add idn {:driver :lsps :name "Bridge" :driver-config {:host "127.0.0.1"}})]
    (is (= {:projector-1700000000000 "Stage L" :projector-1700000000000-2 "Stage R"}
           (update-vals (:projectors idn) :name)))
    (is (= [[:rgb-curves :corner-pin] [:rgb-curves :corner-pin]]
           (mapv #(mapv :effect-id (get-in idn [:chains :projector-effects % :items]))
                 [:projector-1700000000000 :projector-1700000000000-2]))
        "each with its own calibration")
    (is (= :projector-1700000000000-2 (get-in idn [:projector-ui :active-projector])) "the second selected")
    (is (= [:manual :lsps :projector-1700000000000-3] (get-in all [:projectors :projector-1700000000000-3 :stable-id]))
        "another driver's too, with a stable id of its own")
    (testing "the dialog's Add, through the pipeline, at its event's time"
      (let [submit #(:state (events/handle-event-pipeline
                             {:event/type :projectors/submit-manual-form :time t
                              :state (assoc-in % [:ui :dialogs :add-projector-manual] {:open? true :host "10.0.0.7"})}))]
        (is (= #{:projector-1700000000000 :projector-1700000000000-2}
               (set (keys (:projectors (submit (submit driver-state)))))))))))

(defn- submit-form
  [state]
  (events/handle-event-pipeline {:event/type :projectors/submit-manual-form :state state :time 1000}))

(deftest submit-manual-form-adds-the-open-form-once-test
  (let [open (fn [form] (assoc-in driver-state [:ui :dialogs :add-projector-manual] (assoc form :open? true)))
        typed (fn [state event]
                (:state (events/handle-event-pipeline (merge {:event/type :ui/update-dialog-data :dialog-id :add-projector-manual}
                                                             event {:state state}))))
        added #(vals (get-in % [:state :projectors]))]
    (testing "the form as it is now, not as the button showed it"
      (let [result (submit-form (typed (open {:host "10.0.0.5"}) {:updates {:host "10.0.0.6" :name "Stage left" :port "7300"}}))
            [p & more] (added result)]
        (is (nil? more))
        (is (= {:name "Stage left" :host "10.0.0.6" :port 7300 :enabled? false} (select-keys p [:name :host :port :enabled?])))
        (is (= {:open? false} (get-in result [:state :ui :dialogs :add-projector-manual])) "closed and cleared")
        (is (= "Add Projector" (history/undo-label (get-in result [:state :history]))))
        (testing "a second submit, after the first closed the dialog, adds nothing"
          (is (= (:state result) (:state (submit-form (:state result))))))))
    (testing "an IDN projector's name and port, as the dialog shows them"
      (doseq [[label form expected] [["no name: its host; no port: 7255" {:host "10.0.0.7"} {:name "10.0.0.7" :port 7255}]
                                     ["a blank name; a port with spaces" {:host "10.0.0.7" :name "  " :port " 7301 "}
                                      {:name "10.0.0.7" :port 7301}]
                                     ["a number that is no port: 7255" {:host "10.0.0.7" :port "70000"} {:name "10.0.0.7" :port 7255}]
                                     ["text: 7255" {:host "10.0.0.7" :port "abc"} {:name "10.0.0.7" :port 7255}]]]
        (is (= expected (select-keys (first (added (submit-form (open form)))) [:name :port])) label)))
    (testing "another driver's fields as typed last, coerced"
      (let [s (-> (open {:driver :lsps :driver-config {:host "10.0.0.1"}})
                  (typed {:updates {:name "Bridge"}})
                  (typed {:event/type :projectors/set-manual-field :key :host :value " 127.0.0.1 "}))
            [p & more] (added (submit-form s))]
        (is (nil? more))
        (is (= {:name "Bridge" :driver :lsps :driver-config {:host "127.0.0.1" :port 7266 :max-packet-bytes 1400 :listen-replies? false}}
               (select-keys p [:name :driver :driver-config])))))
    (testing "a form that can't be added adds nothing, and stays open as typed"
      (doseq [[label form] [["no host" {:name "Stage left" :port "7300"}]
                            ["a blank host" {:host "   "}]
                            ["a driver field that doesn't coerce" {:driver :lsps :driver-config {:host "h" :port "99999"}}]
                            ["a required driver field left empty" {:driver :lsps :driver-config {:port "7266"}}]
                            ["a driver that isn't installed" {:driver :acme/nova :driver-config {:serial "NV-00123"}}]]]
        (let [s (open form)]
          (is (= s (:state (submit-form s))) label))))
    (testing "with the dialog closed, nothing, whatever its form holds"
      (let [s (assoc-in driver-state [:ui :dialogs :add-projector-manual] {:open? false :host "10.0.0.5"})]
        (is (= s (:state (submit-form s))))))))

(defn- with-lsps
  []
  (-> driver-state
      (assoc-in [:projectors :b] {:name "Bridge" :driver :lsps
                                  :driver-config {:host "127.0.0.1" :port 7266 :max-packet-bytes 1400}
                                  :stable-id [:manual :lsps :b] :zone-groups [] :exclude-from-all? false
                                  :tags #{} :enabled? true :scan-rate 25000})
      (assoc-in [:projectors :t] {:name "Fields" :driver :test/fields :driver-config {:host "h"}
                                  :stable-id [:manual :test/fields :t] :enabled? true :scan-rate 30000})
      (assoc-in [:projectors :a] {:name "IDN" :host "10.0.0.5" :port 7255 :enabled? true})))

(defn- edit-config [state id k v]
  (:state (projector-handlers/handle {:event/type :projectors/update-driver-config :projector-id id :key k :value v :state state})))

(deftest update-driver-config-validates-test
  (let [s (with-lsps)
        config #(get-in % [:projectors %2 :driver-config])]
    (testing "a field edit: only an {:ok v} applies"
      (doseq [[id k input expected] [[:b :port "7300" 7300]
                                     [:b :port 7301 7301]
                                     [:b :port "99999" 7266]
                                     [:b :port "seven" 7266]
                                     [:b :host "  " "127.0.0.1"]
                                     [:b :host " 10.0.0.9 " "10.0.0.9"]
                                     [:t :mode :b :b]
                                     [:t :mode "b" "b-is-not-a-value"]
                                     [:t :mode :c nil]
                                     [:t :fast? true true]
                                     [:t :fast? "maybe" nil]]]
        (testing (pr-str [id k input])
          (let [after (edit-config s id k input)]
            (if (= "b-is-not-a-value" expected)
              (is (identical? s after) "a choice is one of its values")
              (if (= (get-in s [:projectors id :driver-config k]) expected)
                (is (identical? s after) "unchanged")
                (is (= expected (get (config after id) k)))))))))
    (testing "an unset optional field goes, so its default applies"
      (is (= {:host "h"} (config (edit-config (edit-config s :t :port "7400") :t :port "") :t))))
    (testing "a key no field has, an IDN projector, an unknown one, a driver that isn't installed: nothing"
      (is (identical? s (edit-config s :b :colour "red")))
      (is (identical? s (edit-config s :a :port "7300")))
      (is (identical? s (edit-config s :nope :port "7300")))
      (let [missing (assoc-in s [:projectors :b :driver] :acme/nova)]
        (is (identical? missing (edit-config missing :b :port "7300")) "its settings are kept as they are (OD-10)")))))

(deftest update-driver-config-replaces-settings-that-arent-a-map-test
  (testing "lane B review: a :driver-config that isn't a map (a hand-edited rig file's) reads as none, so a field edit writes a fresh map"
    (doseq [bad ["port=1" 5 [:port 1]]]
      (let [s (assoc-in (with-lsps) [:projectors :b :driver-config] bad)
            config #(get-in % [:projectors :b :driver-config])]
        (is (= {:host "10.0.0.9"} (config (edit-config s :b :host "10.0.0.9"))) (pr-str bad))
        (is (= {} (config (edit-config s :b :port ""))) (str (pr-str bad) ": unsetting a field writes one too"))
        (is (identical? s (edit-config s :b :port "99999")) "an invalid value still changes nothing")))
    (testing "none, as before: unsetting a field writes nothing"
      (let [s (update-in (with-lsps) [:projectors :b] dissoc :driver-config)]
        (is (identical? s (edit-config s :b :port "")))))))

(deftest update-driver-config-is-undoable-test
  (let [pipeline #(events/handle-event-pipeline (assoc %2 :state %1))
        start (-> (with-lsps) history/mark-clean (assoc-in [:backend :streaming :running?] true))
        result (pipeline start {:event/type :projectors/update-driver-config :projector-id :b :key :port :value "7300"})
        edited (:state result)]
    (is (= 7300 (get-in edited [:projectors :b :driver-config :port])))
    (is (= "Change Output Settings" (history/undo-label (:history edited))))
    (is (= (get-in edited [:projectors :b]) (get-in result [:multi-engine/refresh :projectors :b]))
        "while streaming, its engine restarts with the new config")
    (let [undone (pipeline edited {:event/type :edit/undo})]
      (is (= 7266 (get-in undone [:state :projectors :b :driver-config :port])) "Undo puts it back")
      (is (= 7266 (get-in undone [:multi-engine/refresh :projectors :b :driver-config :port]))
          "and the engine follows"))
    (testing "an invalid value is no undo step"
      (is (nil? (history/undo-label (:history (:state (pipeline start {:event/type :projectors/update-driver-config
                                                                        :projector-id :b :key :port :value "0"})))))))))

(deftest driver-never-changes-after-creation-test
  (let [s (with-lsps)
        update-settings #(:state (projector-handlers/handle {:event/type :projectors/update-settings :projector-id %2
                                                             :updates %3 :state %1}))]
    (is (nil? (get-in (update-settings s :a {:driver :lsps :name "Renamed"}) [:projectors :a :driver]))
        "an IDN projector stays IDN")
    (is (= "Renamed" (get-in (update-settings s :a {:driver :lsps :name "Renamed"}) [:projectors :a :name]))
        "the other updates still apply")
    (is (= :lsps (get-in (update-settings s :b {:driver :acme/nova}) [:projectors :b :driver])))
    (is (= (get-in s [:projectors :b :driver-config])
           (get-in (update-settings s :b {:driver-config {:port 1}}) [:projectors :b :driver-config]))
        "its settings change only through update-driver-config, which checks them")
    (is (identical? s (edit-config s :b :driver :idn)) "update-driver-config has no :driver field")
    (is (identical? s (edit-config s :a :driver :lsps)))))

(deftest manual-driver-projector-stable-id-test
  (let [first-added (:state (add-manual driver-state {:driver :lsps :name "A" :driver-config {:host "127.0.0.1"}}))
        _ (Thread/sleep 2)
        both (:state (add-manual first-added {:driver :lsps :name "B" :driver-config {:host "127.0.0.1"}}))
        sids (into {} (map (fn [[id p]] [id (:stable-id p)])) (:projectors both))]
    (is (= 2 (count sids)))
    (is (every? (fn [[id sid]] (= [:manual :lsps id] sid)) sids) "each its own id: never shared, never a host")
    (is (= sids (rig/settled-ids (:projectors both))))
    (testing "a scan never moves, upgrades or replaces them"
      (let [scanned-state (:state (scan both (scanned "127.0.0.1" nil) (scanned "10.0.0.5" unit-l 1)))]
        (is (= (:projectors both) (select-keys (:projectors scanned-state) (keys sids))))
        (is (= 4 (count (:projectors scanned-state))) "the IDN devices are new projectors of their own, even the one on the bridge's host")))
    (testing "two that share one (a copied file) are settled apart by their own ids, not to [:host nil 0]"
      (let [copied (assoc-in (:projectors both) [(first (keys sids)) :stable-id] (val (second (seq sids))))]
        (is (= sids (rig/settled-ids copied)))))
    (is (= "Added by hand: a scan doesn't look for it" (rig/identity-label (val (first (:projectors both))))))))

(deftest scan-rate-clamps-to-driver-capabilities-test
  (let [s (with-lsps)
        rate (fn [id r] (get-in (projector-handlers/handle {:event/type :projectors/update-settings :projector-id id
                                                            :updates {:scan-rate r} :state s})
                                [:state :projectors id :scan-rate]))]
    (is (= [5000 30000 20000] [(rate :t 2000) (rate :t 40000) (rate :t 20000)]) "into the driver's 5 000–30 000")
    (is (= [1000 100000] [(rate :b 500) (rate :b 200000)]) "LSPS: 1 000–100 000")
    (is (= [1000 100000] [(rate :a 500) (rate :a 200000)]) "IDN as before")
    (is (= 30000 (rate :t "fast")) "a non-number is dropped")
    (testing "a driver that isn't installed: only the core's range"
      (is (= 40000 (get-in (projector-handlers/handle {:event/type :projectors/update-settings :projector-id :t
                                                       :updates {:scan-rate 40000}
                                                       :state (update-in s [:backend :output :drivers] dissoc :test/fields)})
                           [:state :projectors :t :scan-rate]))))))

(deftest live-lsps-projector-asks-before-a-larger-zone-test
  (let [live (-> (with-lsps)
                 (assoc-in [:projectors :b :safety] small)
                 (assoc-in [:backend :streaming :running?] true))
        result (projector-handlers/handle {:event/type :projectors/drag-safety :projector-id :b :path [:limit]
                                           :coordinates {0 -1.0 1 -1.0 2 1.0 3 1.0} :state live})]
    (is (guard/outputting? live :b) "wanted without a host")
    (is (= small (get-in result [:state :projectors :b :safety])) "not applied yet")
    (is (true? (get-in result [:state :ui :dialogs :confirm :open?])) "a larger safety area on a laser that outputs asks first")))

(def ^:private nova-descriptor
  {:id :acme/nova :name "Acme Nova (test)" :short-name "Nova" :transport :usb
   :fields [{:key :serial :label "Serial" :type :string :required? true :summary? true}
            {:key :brightness :label "Brightness" :type :int :default 50}]
   :capabilities {:scan-rate {:min 1000 :max 30000 :default 30000}}
   :discover? true :addon nil})

(def ^:private zeta-descriptor
  {:id :zeta/beam :name "Zeta beam (test)" :transport :network
   :fields [{:key :host :label "Host" :type :host} {:key :port :label "Port" :type :int :default 7300}]
   :discover? true :addon nil})

(def ^:private discovery-state
  (assoc-in base-state [:backend :output :drivers]
            (assoc (driver/descriptors) :acme/nova nova-descriptor :zeta/beam zeta-descriptor)))

(defn- nova
  [key & outputs]
  {:driver :acme/nova :device-key key :name (str "Nova " key)
   :outputs (mapv (fn [o] {:output-id o :name (str "Output " o) :driver-config {:serial key :output o}}) outputs)})

(defn- zeta [key host]
  {:driver :zeta/beam :device-key key :outputs [{:output-id 0 :driver-config {:host host}}]})

(defn- scan-d
  ([state devices] (scan-d state devices []))
  ([state devices warnings]
   (projector-handlers/handle {:event/type :projectors/scan-complete :devices (vec devices) :warnings warnings :state state})))

(def ^:private nova-id :projector-acme-nova-NV-00123-0)

(deftest scan-creates-driver-projectors-test
  (let [result (scan-d discovery-state [(nova "NV-00123" 0) (zeta "0x1A2B" "10.0.0.9") (nova "10.0.0.9" 2)])
        ps (get-in result [:state :projectors])]
    (is (= #{:projector-acme-nova-NV-00123-0 :projector-zeta-beam-0x1A2B-0 :projector-acme-nova-10-0-0-9-2}
           (set (keys ps)))
        "each id from the driver, the device key and the output index")
    (is (= {:name "Nova NV-00123" :driver :acme/nova
            :driver-config {:serial "NV-00123" :output 0}
            :stable-id [:device :acme/nova "NV-00123" 0]
            :zone-groups [] :exclude-from-all? false :tags #{} :enabled? false :scan-rate 30000 :lead-ms 30}
           (get ps nova-id))
        "a found projector: off, the output's own config, its device identity, no :host")
    (is (= {:name "0x1A2B" :driver-config {:host "10.0.0.9"} :scan-rate 25000}
           (select-keys (get ps :projector-zeta-beam-0x1A2B-0) [:name :driver-config :scan-rate]))
        "named after its key without a name; the core's scan rate without :capabilities")
    (is (not-any? #(contains? % :host) (vals ps)))
    (is (= 2 (count (get-in result [:state :chains :projector-effects nova-id :items]))) "the default calibration")
    (is (= [(nova "NV-00123" 0) (zeta "0x1A2B" "10.0.0.9") (nova "10.0.0.9" 2)]
           (get-in result [:state :projector-ui :discovered-devices])))
    (is (some? (:history/backfill result)))
    (testing "a device with more outputs: one projector each, named after both"
      (is (= {:projector-acme-nova-NV-7-0 "Nova NV-7 · Output 0" :projector-acme-nova-NV-7-1 "Nova NV-7 · Output 1"}
             (update-vals (get-in (scan-d discovery-state [(nova "NV-7" 0 1)]) [:state :projectors]) :name))))
    (testing "unique: a taken id gets -2, -3 …"
      (let [taken (assoc-in discovery-state [:projectors nova-id]
                            {:name "By hand" :driver :acme/nova :driver-config {:serial "NV-00123"}
                             :stable-id [:manual :acme/nova nova-id] :enabled? true})
            ps (get-in (scan-d taken [(nova "NV-00123" 0) (nova "NV.00123" 0)]) [:state :projectors])]
        (is (= #{nova-id :projector-acme-nova-NV-00123-0-2 :projector-acme-nova-NV-00123-0-3} (set (keys ps))))
        (is (= "By hand" (get-in ps [nova-id :name])) "the one added by hand is never taken for it")))
    (testing "not undone, not an unsaved change"
      (let [clean (history/mark-clean discovery-state)
            after (:state (events/handle-event-pipeline {:event/type :projectors/scan-complete
                                                         :devices [(nova "NV-00123" 0)] :warnings [] :state clean}))]
        (is (contains? (:projectors after) nova-id))
        (is (= (get-in after [:projectors nova-id]) (get-in after [:project :saved-document :projectors nova-id]))
            "new outputs are backfilled into the saved baseline")
        (is (empty? (get-in after [:history :undo-stack])))
        (is (false? (get-in after [:project :dirty?])))))))

(defn- set-up-nova
  []
  (-> (:state (scan-d discovery-state [(nova "NV-00123" 0) (zeta "0x1A2B" "10.0.0.9")]))
      (assoc-in [:projectors nova-id :name] "Stage left")
      (assoc-in [:projectors nova-id :enabled?] true)
      (assoc-in [:projectors nova-id :zone-groups] [:graphics])
      (assoc-in [:projectors nova-id :scan-rate] 21000)
      (assoc-in [:projectors :projector-zeta-beam-0x1A2B-0 :name] "Stage right")
      (assoc-in [:chains :projector-effects nova-id :items]
                [{:id #uuid "00000000-0000-0000-0000-0000000000d1" :effect-id :rgb-curves :enabled? true
                  :params {:r-curve-points [[0.0 0.3] [1.0 1.0]]}}])
      (assoc-in [:rig :order] [:projector-zeta-beam-0x1A2B-0 nova-id])))

(deftest rescan-keeps-driver-projector-test
  (let [s (set-up-nova)
        result (scan-d s [(nova "NV-00123" 0) (zeta "0x1A2B" "10.0.0.9")])
        after (:state result)]
    (is (= (:projectors s) (:projectors after)) "the same projectors: names, groups, on, settings")
    (is (= (get-in s [:chains :projector-effects]) (get-in after [:chains :projector-effects])) "calibration kept")
    (is (= (get-in s [:rig :order]) (get-in after [:rig :order])) "and the places")
    (is (nil? (:history/backfill result)) "nothing to write")
    (is (nil? (get-in after [:ui :notice])))))

(deftest moved-driver-device-is-matched-test
  (let [s (assoc-in (set-up-nova) [:projectors :projector-zeta-beam-0x1A2B-0 :driver-config :port] 7400)
        result (scan-d s [(nova "NV-00123" 0) (zeta "0x1A2B" "10.0.0.20")])
        after (:state result)
        zeta-id :projector-zeta-beam-0x1A2B-0]
    (is (= (assoc (get-in s [:projectors zeta-id]) :driver-config {:host "10.0.0.20"})
           (get-in after [:projectors zeta-id]))
        "the new config replaces the old one; everything outside :driver-config stays")
    (is (= (dissoc (:projectors s) zeta-id) (dissoc (:projectors after) zeta-id)) "the others as they were")
    (is (= 2 (count (:projectors after))) "no new projector")
    (is (= {:text "Stage right moved (same device)." :level :info} (select-keys (get-in after [:ui :notice]) [:text :level])))
    (testing "a scan's move is no undo step and leaves the show saved"
      (let [pipeline #(:state (events/handle-event-pipeline (assoc %2 :state %1)))
            clean (history/mark-clean s)
            renamed (pipeline clean {:event/type :projectors/update-settings :projector-id nova-id :updates {:name "SL"}})
            moved (pipeline renamed {:event/type :projectors/scan-complete :devices [(zeta "0x1A2B" "10.0.0.20")] :warnings []})
            undone (pipeline moved {:event/type :edit/undo})]
        (is (= "10.0.0.20" (get-in undone [:projectors zeta-id :driver-config :host])) "Undo leaves the move")
        (is (= {:host "10.0.0.20"} (get-in undone [:project :saved-document :projectors zeta-id :driver-config]))
            "the baseline moved with it")
        (is (= "Stage left" (get-in undone [:projectors nova-id :name])) "and takes back the rename")
        (is (false? (get-in undone [:project :dirty?])))))))

(deftest scan-warnings-show-a-notice-test
  (let [scanning (assoc-in discovery-state [:projector-ui :scanning?] true)
        result (scan-d scanning [(zeta "0x1A2B" "10.0.0.9")] ["Acme Nova: libnova not found" "Zeta: no answer within 3 s"])
        {:keys [id] :as notice} (get-in result [:state :ui :notice])]
    (is (= {:text "Acme Nova: libnova not found; Zeta: no answer within 3 s" :level :warning} (dissoc notice :id))
        "one :warning notice")
    (is (= {:event {:event/type :ui/clear-notice :id id} :delay-ms 6000} (:dispatch-later result)))
    (is (false? (get-in result [:state :projector-ui :scanning?])))
    (is (contains? (get-in result [:state :projectors]) :projector-zeta-beam-0x1A2B-0) "what was found is still added")
    (testing "with a move's notice: both, as a warning"
      (is (= {:text "Stage right moved (same device). Acme Nova: libnova not found" :level :warning}
             (select-keys (get-in (scan-d (set-up-nova) [(zeta "0x1A2B" "10.0.0.20")] ["Acme Nova: libnova not found"])
                                  [:state :ui :notice])
                          [:text :level]))))
    (testing "no warnings: no notice"
      (is (nil? (get-in (scan-d scanning [(zeta "0x1A2B" "10.0.0.9")] []) [:state :ui :notice])))
      (is (nil? (get-in (projector-handlers/handle {:event/type :projectors/scan-complete :devices [] :state scanning})
                        [:state :ui :notice]))
          "nor without :warnings"))))

(def ^:private two-novas
  (assoc discovery-state :projectors
         (update-vals {:n1a {:name "1A" :driver :acme/nova :driver-config {} :stable-id [:device :acme/nova "NV-1" 0] :enabled? false}
                       :n1b {:name "1B" :driver :acme/nova :driver-config {} :stable-id [:device :acme/nova "NV-1" 1] :enabled? false}
                       :n2 {:name "2" :driver :acme/nova :driver-config {} :stable-id [:device :acme/nova "NV-2" 0] :enabled? false}
                       :z1 {:name "Z" :driver :zeta/beam :driver-config {} :stable-id [:device :zeta/beam "NV-1" 0] :enabled? false}
                       :idn {:name "IDN" :host "10.0.0.5" :service-id 1 :stable-id [:host "10.0.0.5" 1] :enabled? false}}
                      #(assoc % :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}))))

(deftest enable-device-test
  (let [enable (fn [state event] (projector-handlers/handle (assoc event :event/type :projectors/enable-device :state state)))
        on (fn [state] (into #{} (keep (fn [[id p]] (when (:enabled? p) id))) (:projectors state)))
        turned-on (:state (enable two-novas {:driver :acme/nova :device-key "NV-1" :enabled? true}))]
    (is (= #{:n1a :n1b} (on turned-on)) "every output of that device, and only those")
    (is (= #{} (on (:state (enable turned-on {:driver :acme/nova :device-key "NV-1" :enabled? false})))) "and off again")
    (testing "IDN's enable-all-by-ip cannot turn a hostless driver output on"
      (is (empty? (on (:state (projector-handlers/handle {:event/type :projectors/enable-all-by-ip :address nil
                                                         :state two-novas}))))))
    (doseq [event [{:driver :acme/nova :device-key "NV-9" :enabled? true}
                   {:driver :acme/nova :device-key "NV-1" :enabled? "yes"}
                   {:driver :acme/nova :device-key "NV-1"}
                   {:driver :idn :device-key "10.0.0.5" :enabled? true}]]
      (is (identical? two-novas (:state (enable two-novas event))) (str "nothing: " (pr-str event))))
    (testing "through the pipeline: one undo step, and the engines follow while streaming"
      (let [live (assoc-in two-novas [:backend :streaming :running?] true)
            result (events/handle-event-pipeline {:event/type :projectors/enable-device :driver :acme/nova
                                                  :device-key "NV-1" :enabled? true :state live})]
        (is (= (get-in result [:state :projectors]) (get-in result [:multi-engine/refresh :projectors]))
            "a refresh, with the new projectors")
        (is (true? (get-in result [:multi-engine/refresh :projectors :n1b :enabled?])))
        (is (= "Turn Device On or Off" (history/undo-label (get-in result [:state :history]))))))))

(deftest remove-driver-projector-leaves-the-device-list-test
  (let [s (:state (scan-d discovery-state [(nova "NV-7" 0 1) (zeta "0x1A2B" "10.0.0.9")]))
        after (:state (projector-handlers/handle {:event/type :projectors/remove :projector-id :projector-acme-nova-NV-7-0 :state s}))]
    (is (= [(update (nova "NV-7" 0 1) :outputs #(vec (rest %))) (zeta "0x1A2B" "10.0.0.9")]
           (get-in after [:projector-ui :discovered-devices]))
        "its output leaves the scan's list; the device's other output and other devices stay")))

(def ^:private words-networks
  [{:name "en0" :up? true :loopback? false :broadcasts ["192.168.1.255"]}])

(deftest scan-result-is-kept-test
  (let [scanning (update sample-state :projector-ui assoc :scanning? true :scan-id :s1)
        complete (fn [state devices]
                   (:state (projector-handlers/handle {:event/type :projectors/scan-complete :scan-id :s1 :time 5000
                                                       :devices devices :warnings [] :networks words-networks
                                                       :timeout-ms 3000 :os :windows :state state})))
        unit {:address "10.0.0.5" :host-name "Truss" :port 7255 :unit-id "U1" :driver :idn
              :services [{:service-id 1 :name "A"} {:service-id 2 :name "B"}]}]
    (is (= {:at-ms 5000 :failed? false :found 0 :new 0 :moved 0 :timeout-ms 3000 :networks words-networks :os :windows}
           (get-in (complete scanning []) [:rig-ui :last-scan]))
        "an empty scan is kept, with this computer's networks, so the header can say what to check")
    (is (= {:found 2 :new 2}
           (select-keys (get-in (complete scanning [unit]) [:rig-ui :last-scan]) [:found :new]))
        "a unit's two laser outputs count as two, both new")
    (is (= {:found 3}
           (select-keys (get-in (complete scanning [{:driver :acme/nova :device-key "n1"
                                                    :outputs [{:output-id 1} {:output-id 2} {:output-id 3}]}])
                                [:rig-ui :last-scan])
                        [:found]))
        "a driver device counts its outputs")
    (is (= {:at-ms 7000 :failed? true :error "Network is unreachable" :os :macos}
           (get-in (projector-handlers/handle {:event/type :projectors/scan-failed :scan-id :s1 :time 7000
                                               :error "Network is unreachable" :os :macos :state scanning})
                   [:state :rig-ui :last-scan])))
    (testing "a stale scan's result keeps nothing"
      (is (= {} (projector-handlers/handle {:event/type :projectors/scan-complete :scan-id :old :time 5000
                                            :devices [] :state scanning}))))))

(defn- fl-handle [event] (projector-handlers/handle event))

(defn- fl-check-of [result id] (get-in result [:state :rig-ui :reach id]))

(defn- fl-with-idn
  [state id host]
  (assoc-in state [:projectors id] {:name (str "Laser " (name id)) :host host :port 7255 :service-id 1
                                    :enabled? true :zone-groups [] :tags #{}}))

(deftest add-manual-checks-the-address-test
  (let [result (fl-handle {:event/type :projectors/add-manual :name "Truss" :host "10.0.0.5" :port 7300
                           :time 1000 :state sample-state})
        [id] (keys (get-in result [:state :projectors]))
        {:keys [check-id] :as reach} (fl-check-of result id)]
    (is (= {:state :checking :batch nil :host "10.0.0.5" :port 7300} (dissoc reach :check-id)))
    (is (uuid? check-id))
    (is (= [{:projector-id id :check-id check-id :host "10.0.0.5" :port 7300}] (:projectors/check result))
        "one check of the address it was given"))
  (testing "an add-on driver's laser: no IDN check"
    (with-redefs [driver/coerce-config (fn [_ c] {:config c})]
      (let [result (fl-handle {:event/type :projectors/add-manual :driver :lsps :driver-config {}
                               :state (assoc-in sample-state [:backend :output :drivers :lsps] {:fields []})})]
        (is (nil? (:projectors/check result)))))))

(deftest host-edit-checks-again-test
  (let [s0 (fl-with-idn sample-state :p "10.0.0.5")
        edit #(fl-handle {:event/type :projectors/update-settings :projector-id :p :updates % :state s0})]
    (is (= [{:host "10.0.0.6" :port 7255}] (map #(select-keys % [:host :port]) (:projectors/check (edit {:host "10.0.0.6"})))))
    (is (= [{:host "10.0.0.5" :port 7300}] (map #(select-keys % [:host :port]) (:projectors/check (edit {:port 7300})))))
    (is (nil? (:projectors/check (edit {:name "Renamed"}))) "a rename checks nothing")
    (is (nil? (:projectors/check (edit {:host "10.0.0.5"}))) "the same host again checks nothing")))

(deftest check-address-menu-event-test
  (let [s0 (fl-with-idn sample-state :p "10.0.0.5")]
    (is (= 1 (count (:projectors/check (fl-handle {:event/type :projectors/check-address :projector-id :p :state s0})))))
    (is (nil? (:projectors/check (fl-handle {:event/type :projectors/check-address :projector-id :gone :state s0}))))))

(defn- fl-checking
  [state id check-id batch]
  (assoc-in state [:rig-ui :reach id] {:state :checking :check-id check-id :batch batch :host "10.0.0.5" :port 7255}))

(deftest stale-check-result-changes-nothing-test
  (let [s0 (-> sample-state (fl-with-idn :p "10.0.0.5") (fl-checking :p :c2 nil))]
    (is (= {} (fl-handle {:event/type :projectors/check-result :projector-id :p :check-id :c1
                          :reach {:state :silent :address "10.0.0.5"} :state s0}))
        "an older check's answer, once another started")
    (is (= :silent (:state (fl-check-of (fl-handle {:event/type :projectors/check-result :projector-id :p :check-id :c2
                                                    :reach {:state :silent :address "10.0.0.5"} :state s0})
                                        :p))))))

(deftest check-result-for-a-removed-laser-changes-nothing-test
  (let [s0 (-> sample-state (fl-with-idn :p "10.0.0.5") (fl-checking :p :c1 nil))
        removed (:state (fl-handle {:event/type :projectors/remove :projector-id :p :state s0}))]
    (is (nil? (get-in removed [:rig-ui :reach :p])) "Remove forgets its check")
    (is (= {} (fl-handle {:event/type :projectors/check-result :projector-id :p :check-id :c1
                          :reach {:state :answering :address "10.0.0.5" :outputs []} :state removed})))))

(deftest check-never-turns-a-laser-on-or-off-test
  (doseq [enabled? [true false]
          running? [true false]
          reach [{:state :answering :address "10.0.0.5" :unit-name "Truss" :outputs [{:service-id 1 :name "L"}]}
                 {:state :answering :address "10.0.0.5" :outputs [{:service-id 3 :name "L"}]}
                 {:state :silent :address "10.0.0.5"}
                 {:state :failed :error "x" :class "java.net.UnknownHostException"}]]
    (let [s0 (-> sample-state (fl-with-idn :p "10.0.0.5")
                 (assoc-in [:projectors :p :enabled?] enabled?)
                 (assoc-in [:backend :streaming :running?] running?))
          checked (fl-handle {:event/type :projectors/check-address :projector-id :p :state s0})
          check-id (get-in checked [:state :rig-ui :reach :p :check-id])
          after (:state (fl-handle {:event/type :projectors/check-result :projector-id :p :check-id check-id
                                    :reach reach :state (:state checked)}))]
      (is (= (dissoc s0 :rig-ui) (dissoc (:state checked) :rig-ui)) "a check changes only its reach")
      (is (= (dissoc s0 :rig-ui :ui) (dissoc after :rig-ui :ui)) (pr-str enabled? running? (:state reach)))
      (is (= (get-in s0 [:backend :streaming]) (get-in after [:backend :streaming]))))))

(deftest answering-without-its-output-is-marked-test
  (let [s0 (-> sample-state (fl-with-idn :p "10.0.0.5") (fl-checking :p :c1 nil))
        reach #(fl-check-of (fl-handle {:event/type :projectors/check-result :projector-id :p :check-id :c1
                                        :reach {:state :answering :address "10.0.0.5" :outputs %} :state s0})
                            :p)]
    (is (= 1 (:missing-output (reach [{:service-id 3 :name "Other"}]))) "the unit answers, without output 1")
    (is (nil? (:missing-output (reach [{:service-id 1 :name "Laser"}]))))
    (is (nil? (:missing-output (reach []))) "no service map: nothing to say")))

(deftest a-unit-our-own-stream-occupies-is-not-anothers-test
  (let [s0 (-> sample-state (fl-with-idn :p "10.0.0.5") (fl-with-idn :q "10.0.0.5") (fl-checking :p :c1 nil))
        occupied? (fn [running? on]
                    (let [state (-> (reduce #(assoc-in %1 [:projectors %2 :enabled?] (contains? on %2)) s0 (keys (:projectors s0)))
                                    (assoc-in [:backend :streaming :running?] running?))
                          status (:status (fl-check-of (fl-handle {:event/type :projectors/check-result :projector-id :p :check-id :c1
                                                                   :reach {:state :answering :address "10.0.0.5" :outputs []
                                                                           :status {:excluded true :occupied true}}
                                                                   :state state})
                                                       :p))]
                      (is (:excluded status) "the other bits stay")
                      (:occupied status)))]
    (is (true? (occupied? false #{:p :q})) "Stream is off: someone else's")
    (is (true? (occupied? true #{})) "neither laser on it is on")
    (is (= :streaming (occupied? true #{:p})) "this laser's stream, or what keeps it dark")
    (is (= :streaming (occupied? true #{:q})) "another of ours on the same unit")))

(deftest stream-on-notice-names-the-silent-lasers-test
  (let [s0 (-> sample-state (fl-with-idn :a "10.0.0.5") (fl-with-idn :b "10.0.0.6")
               (assoc-in [:projectors :a :name] "Truss") (assoc-in [:projectors :b :name] "Balcony")
               (fl-checking :a :ca :batch1) (fl-checking :b :cb :batch1)
               (assoc-in [:backend :streaming :running?] true))
        result (fn [state id check-id r] (fl-handle {:event/type :projectors/check-result :projector-id id :check-id check-id
                                                     :reach r :state state}))
        one (result s0 :a :ca {:state :silent :address "10.0.0.5"})
        two (result (:state one) :b :cb {:state :failed :error "x" :class "java.net.UnknownHostException"})]
    (is (= {:id [:check-notice :batch1] :level :warning
            :text "Truss (10.0.0.5) didn't answer at Stream on. It may not get the show: check its cable, or a firewall."}
           (get-in one [:state :ui :notice])))
    (is (= "2 lasers didn't answer at Stream on: Truss, Balcony. They may not get the show: check their cables, or a firewall."
           (get-in two [:state :ui :notice :text]))
        "one notice per batch, rewritten as each result comes")
    (is (nil? (get-in (result s0 :a :ca {:state :answering :address "10.0.0.5" :outputs []}) [:state :ui :notice]))
        "nothing when it answers")
    (is (nil? (get-in (result (assoc-in s0 [:backend :streaming :running?] false) :a :ca {:state :silent :address "10.0.0.5"})
                      [:state :ui :notice]))
        "nor once Stream is off again")))

(deftest stream-on-notice-says-a-refused-host-is-dark-test
  (let [s0 (-> sample-state (fl-with-idn :a "10.0.0.255") (fl-with-idn :b "239.0.0.1") (fl-with-idn :c "10.0.0.6")
               (assoc-in [:projectors :a :name] "Truss") (assoc-in [:projectors :b :name] "Balcony")
               (assoc-in [:projectors :c :name] "Rear")
               (fl-checking :a :ca :batch1) (fl-checking :b :cb :batch1) (fl-checking :c :cc :batch1)
               (assoc-in [:backend :streaming :running?] true))
        silent (fn [state [id check-id address]]
                 (:state (fl-handle {:event/type :projectors/check-result :projector-id id :check-id check-id
                                     :reach {:state :silent :address address} :networks [wired-network] :state state})))
        said (fn [& results] (get-in (reduce silent s0 results) [:ui :notice :text]))
        a [:a :ca "10.0.0.255"]
        b [:b :cb "239.0.0.1"]
        c [:c :cc "10.0.0.6"]
        a-dark "Truss is dark: 10.0.0.255 is a broadcast address, not one laser's. Set its own address on its card."
        c-silent "Rear (10.0.0.5) didn't answer at Stream on. It may not get the show: check its cable, or a firewall."]
    (is (= a-dark (said a)))
    (is (= "2 lasers are dark: Truss, Balcony. Their hosts are broadcast or multicast addresses. Set each one's own address on its card."
           (said a b)))
    (is (= (str a-dark " " c-silent) (said a c) (said c a)) "each laser once, whichever result came first")))

(def ^:private first-light-state
  (-> base-state
      (assoc :projectors {:s1 {:name "Stage Left" :host "10.0.0.5" :port 7255 :service-id 1 :enabled? false}
                          :s2 {:name "Stage Right" :host "10.0.0.5" :port 7255 :service-id 2 :enabled? false
                               :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}}})
      (assoc-in [:rig :order] [:s1 :s2])))

(defn- first-light-allow
  [state]
  {:event/type :ui/confirm :review-id (get-in state [:ui :dialogs :confirm :safety-review :id])})

(deftest first-on-of-a-never-set-laser-asks-test
  (let [on (fn [id] {:event/type :projectors/set-enabled :projector-id id :enabled? true})]
    (testing "a laser whose zone is set goes on at once, streaming or not"
      (doseq [running? [false true]]
        (is (true? (get-in (pipeline/run-event (assoc-in first-light-state [:backend :streaming :running?] running?) (on :s2))
                           [:projectors :s2 :enabled?])))))
    (doseq [running? [false true]]
      (testing (str "a laser whose zone was never set asks first, streaming " running?)
        (let [s0 (assoc-in first-light-state [:backend :streaming :running?] running?)
              asked (pipeline/run-event s0 (on :s1))]
          (is (= (:projectors s0) (:projectors asked)) "nothing changes but the question")
          (is (= "Turn on Stage Left?" (get-in asked [:ui :dialogs :confirm :title])))
          (is (= (str "Its safety zone was never set, so it can draw anywhere it can reach. "
                      "Turning it on keeps the whole range as its zone. "
                      "To draw a smaller one first, choose Cancel and use SAFETY ZONE.")
                 (get-in asked [:ui :dialogs :confirm :message])))
          (is (= "Turn on" (get-in asked [:ui :dialogs :confirm :confirm-label])))
          (is (true? (get-in asked [:ui :dialogs :confirm :safety?])))
          (is (= :s1 (get-in asked [:projector-ui :active-projector])) "its SAFETY ZONE in view")
          (is (= 0 (pipeline/undo-depth asked)) "a question is no undo step")
          (testing "its Turn on turns it on and keeps the whole range as its zone, once"
            (let [allowed (pipeline/run-event asked (first-light-allow asked))]
              (is (= {:enabled? true :safety {:limit [-1.0 -1.0 1.0 1.0] :blocked []}}
                     (select-keys (get-in allowed [:projectors :s1]) [:enabled? :safety])))
              (is (= {:open? false} (get-in allowed [:ui :dialogs :confirm])))
              (is (= "Turn Projector On or Off" (history/undo-label (get-in allowed [:history]))))
              (is (= 1 (pipeline/undo-depth allowed)))
              (let [off-again (pipeline/run-event allowed {:event/type :projectors/set-enabled :projector-id :s1 :enabled? false})]
                (is (true? (get-in (pipeline/run-event off-again (on :s1)) [:projectors :s1 :enabled?]))
                    "it never asks again"))))
          (testing "Cancel leaves it off"
            (let [cancelled (pipeline/run-event asked {:event/type :ui/close-dialog :dialog-id :confirm})]
              (is (false? (get-in cancelled [:projectors :s1 :enabled?])))
              (is (not (rig/zone-set? (get-in cancelled [:projectors :s1])))))))))
    (testing "turning off never asks"
      (let [on-s1 (assoc-in first-light-state [:projectors :s1 :enabled?] true)
            off (pipeline/run-event on-s1 {:event/type :projectors/set-enabled :projector-id :s1 :enabled? false})]
        (is (false? (get-in off [:projectors :s1 :enabled?])))
        (is (not (get-in off [:ui :dialogs :confirm :open?])))))))

(deftest first-on-allow-applies-only-to-what-it-asked-test
  (let [on {:event/type :projectors/set-enabled :projector-id :s1 :enabled? true}
        asked (pipeline/run-event first-light-state on)]
    (testing "a zone drawn while it asks: stale, nothing turns on"
      (let [drawn (pipeline/run-event asked {:event/type :projectors/drag-safety :projector-id :s1 :path [:limit]
                                             :coordinates {0 -0.4}})
            stale (pipeline/run-event drawn (first-light-allow asked))]
        (is (rig/zone-set? (get-in drawn [:projectors :s1])))
        (is (false? (get-in stale [:projectors :s1 :enabled?])))
        (is (= guard/zone-changed-text (get-in stale [:ui :notice :text])))))
    (testing "the laser removed while it asks: nothing"
      (let [gone (pipeline/run-event asked {:event/type :projectors/remove :projector-id :s1})
            after (pipeline/run-event gone (first-light-allow asked))]
        (is (not (contains? (:projectors after) :s1)))
        (is (= (:projectors gone) (:projectors after)))))
    (testing "a bare :confirmed? is no permission: it asks again"
      (let [s (pipeline/run-event first-light-state (assoc on :confirmed? true))]
        (is (false? (get-in s [:projectors :s1 :enabled?])))
        (is (true? (get-in s [:ui :dialogs :confirm :open?])))))
    (testing "while another question is open, it asks nothing and changes nothing"
      (is (= (:projectors asked) (:projectors (pipeline/run-event asked {:event/type :projectors/set-enabled
                                                                         :projector-id :s1 :enabled? true})))))))

(deftest turning-every-output-on-asks-once-test
  (let [asked (pipeline/run-event first-light-state {:event/type :projectors/enable-all-by-ip :address "10.0.0.5"})]
    (is (= (:projectors first-light-state) (:projectors asked)))
    (is (= "Turn on 2 outputs of 10.0.0.5?" (get-in asked [:ui :dialogs :confirm :title])))
    (is (= "Stage Left has no safety zone yet, so it can draw anywhere it can reach. Turning it on keeps the whole range as its zone."
           (get-in asked [:ui :dialogs :confirm :message])))
    (is (= {:s1 nil} (get-in asked [:ui :dialogs :confirm :safety-review :zones])) "only the never-set one")
    (testing "its Turn on turns both on"
      (let [allowed (pipeline/run-event asked (first-light-allow asked))]
        (is (= [true true] (mapv #(get-in allowed [:projectors % :enabled?]) [:s1 :s2])))
        (is (= safety/default-safety (get-in allowed [:projectors :s1 :safety])))
        (is (= {:limit [-0.5 -0.5 0.5 0.5] :blocked []} (get-in allowed [:projectors :s2 :safety])) "a set zone stays")))
    (testing "a device's outputs, the same"
      (let [nova (-> base-state
                     (assoc :projectors {:n1 {:name "Nova 1" :driver :acme/nova :driver-config {}
                                              :stable-id [:device :acme/nova "NV-1" 0] :enabled? false}
                                         :n2 {:name "Nova 2" :driver :acme/nova :driver-config {}
                                              :stable-id [:device :acme/nova "NV-1" 1] :enabled? false}}))
            asked (pipeline/run-event nova {:event/type :projectors/enable-device :driver :acme/nova :device-key "NV-1"
                                            :enabled? true})]
        (is (= "Turn on 2 outputs of NV-1?" (get-in asked [:ui :dialogs :confirm :title])))
        (is (= "Nova 1 and Nova 2 have no safety zone yet, so they can draw anywhere they can reach. Turning them on keeps the whole range as their zones."
               (get-in asked [:ui :dialogs :confirm :message])))
        (is (= [true true] (mapv #(get-in (pipeline/run-event asked (first-light-allow asked)) [:projectors % :enabled?])
                                 [:n1 :n2])))))))

(deftest accept-whole-range-test
  (let [accept {:event/type :projectors/accept-whole-range :projector-id :s1}
        kept (pipeline/run-event first-light-state accept)]
    (is (= safety/default-safety (get-in kept [:projectors :s1 :safety])))
    (is (false? (get-in kept [:projectors :s1 :enabled?])) "it turns nothing on")
    (is (= "Keep Whole Range" (history/undo-label (:history kept))))
    (is (= (:projectors kept) (:projectors (pipeline/run-event kept accept))) "again: the same")
    (is (= (:projectors first-light-state)
           (:projectors (pipeline/run-event first-light-state (assoc accept :projector-id :s2))))
        "a zone already set is left alone")
    (is (= (:projectors first-light-state)
           (:projectors (pipeline/run-event first-light-state (assoc accept :projector-id :nope)))))
    (testing "it widens nothing, so the show lock lets it through"
      (is (= safety/default-safety
             (get-in (pipeline/run-event (assoc-in first-light-state [:ui :show-lock?] true) accept)
                     [:projectors :s1 :safety]))))))

(deftest update-settings-never-turns-a-laser-on-test
  (let [s (pipeline/run-event first-light-state {:event/type :projectors/update-settings :projector-id :s2
                                                 :updates {:enabled? true :name "SR"}})]
    (is (= "SR" (get-in s [:projectors :s2 :name])))
    (is (false? (get-in s [:projectors :s2 :enabled?])) ":enabled? is dropped, as :driver is")))

(deftest copy-from-a-never-set-zone-is-refused-test
  (let [copy {:event/type :projectors/copy-safety :from :s1 :to [:s2]}]
    (is (= (:projectors first-light-state) (:projectors (pipeline/run-event first-light-state copy)))
        "nothing to copy but the whole range")
    (is (= (get-in first-light-state [:projectors :s2 :safety])
           (get-in (pipeline/run-event first-light-state (assoc copy :from :s2 :to [:s1])) [:projectors :s1 :safety]))
        "from a set zone it copies")))

(deftest remove-leaves-pins-by-default-test
  (let [s (-> base-state
              (assoc :projectors {:p1 {:name "Truss 2" :host "10.0.0.1" :enabled? true}
                                  :p2 {:name "Stage" :host "10.0.0.2" :enabled? true}})
              (tg/with-cue [0 0] {:name "Intro" :target :auto.laser/p1 :items []})
              (tg/with-cue [1 0] {:name "Drop" :target :auto.laser/p1 :items []}))
        asked (pipeline/run-event s {:event/type :projectors/request-remove :projector-id :p1})
        dialog (get-in asked [:ui :dialogs :confirm])]
    (is (= :keep (:choice-value dialog)) "the preset: leave them pinned")
    (is (= {:value :keep :text "Leave them pinned (they draw nowhere)"} (first (get-in dialog [:choice :options]))))
    (let [removed (pipeline/run-event asked {:event/type :ui/confirm})]
      (is (not (contains? (:projectors removed) :p1)))
      (is (= [:auto.laser/p1 :auto.laser/p1] (mapv #(get-in removed (tg/cue-path removed % :target)) [[0 0] [1 0]]))
          "the cues keep naming the laser")
      (is (= "Removed Truss 2 · references in 2 cues stay pinned to it: they draw nowhere" (get-in removed [:ui :notice :text])))
      (testing "Undo brings it and its pins back"
        (is (contains? (:projectors (pipeline/run-event removed {:event/type :edit/undo})) :p1))))))

(deftest copy-onto-an-audience-laser-asks-off-the-air-test
  (let [s (-> base-state
              (assoc :projectors {:s2 {:name "Stage Left" :host "10.0.0.2" :enabled? true :safety {:limit [-0.9 -0.9 0.9 0.9] :blocked []}}
                                  :aud {:name "Truss 2" :host "10.0.0.3" :enabled? false :tags #{:crowd-scanning}
                                        :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}}
                                  :plain {:name "Stage 3" :host "10.0.0.4" :enabled? false
                                          :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}}}))
        copy {:event/type :projectors/copy-safety :from :s2 :to [:aud]}
        asked (pipeline/run-event s copy)]
    (is (= [-0.5 -0.5 0.5 0.5] (get-in asked [:projectors :aud :safety :limit])) "it asks first, Stream off")
    (is (= "Allow light in a larger area on Truss 2?" (get-in asked [:ui :dialogs :confirm :title])))
    (is (= "Truss 2 scans the audience. Light can reach places it couldn't before."
           (get-in asked [:ui :dialogs :confirm :message])))
    (is (= [-0.9 -0.9 0.9 0.9] (get-in (pipeline/run-event asked (first-light-allow asked)) [:projectors :aud :safety :limit])))
    (testing "a laser that isn't one, off the air: at once"
      (is (= [-0.9 -0.9 0.9 0.9] (get-in (pipeline/run-event s (assoc copy :to [:plain])) [:projectors :plain :safety :limit]))))))

(deftest looking-at-a-laser-is-remembered-for-the-session-test
  (let [looked #(get-in % [:rig-ui :looked-at])]
    (is (= #{:p1} (looked (pipeline/run-event outputting-state {:event/type :projectors/toggle-calibration :projector-id :p1})))
        "its test pattern, while it outputs")
    (is (= #{:p1} (looked (pipeline/run-event outputting-state {:event/type :projectors/identify :projector-id :p1 :time 1000})))
        "or Identify")
    (is (= #{} (looked (pipeline/run-event (assoc-in outputting-state [:backend :streaming :running?] false)
                                           {:event/type :projectors/toggle-calibration :projector-id :p1})))
        "a test pattern with Stream off lights nothing: not looked at")
    (testing "New keeps it"
      (let [s (pipeline/run-event outputting-state {:event/type :projectors/toggle-calibration :projector-id :p1})]
        (is (= #{:p1} (looked (persistent/default-show-state s nil))))))))

(deftest box-and-row-are-one-switch-test
  (let [keys-of (fn [p] [(contains? (set (:tags p)) :crowd-scanning) (boolean (some #{:crowd} (:zone-groups p)))])
        from {:neither {:tags #{} :zone-groups []}
              :t-only {:tags #{:crowd-scanning} :zone-groups []}
              :g-only {:tags #{} :zone-groups [:crowd]}
              :both {:tags #{:crowd-scanning} :zone-groups [:crowd]}}
        run (fn [start event]
              (let [s (assoc-in base-state [:projectors :p] (merge {:name "P" :host "10.0.0.1" :enabled? true} start))]
                (keys-of (get-in (:state (projector-handlers/handle (assoc event :projector-id :p :state s))) [:projectors :p]))))
        box-on {:event/type :projectors/set-tag :tag :crowd-scanning :on? true}
        box-off {:event/type :projectors/set-tag :tag :crowd-scanning :on? false}
        row {:event/type :projectors/toggle-zone-group :zone-group-id :crowd}]
    (testing "the crowd box and the Crowd row: [tag group] after each click, from each state"
      (is (= {:neither [[true true] [false false] [true true]]
              :t-only [[true true] [false false] [true true]]
              :g-only [[true true] [false false] [false false]]
              :both [[true true] [false false] [false false]]}
             (update-vals from (fn [start] [(run start box-on) (run start box-off) (run start row)])))))
    (testing "Graphics is paired the same way"
      (let [s (assoc-in base-state [:projectors :p] {:name "P" :host "10.0.0.1" :tags #{} :zone-groups []})
            on (:state (projector-handlers/handle {:event/type :projectors/set-tag :projector-id :p :tag :graphics :on? true :state s}))]
        (is (= {:tags #{:graphics} :zone-groups [:graphics]} (select-keys (get-in on [:projectors :p]) [:tags :zone-groups])))))
    (testing "a virtual projector's row too"
      (let [s (assoc-in base-state [:virtual-projectors :v] {:name "V" :parent-projector-id :p :zone-groups []})
            on (:state (projector-handlers/handle {:event/type :projectors/vp-toggle-zone-group :vp-id :v :zone-group-id :crowd :state s}))]
        (is (= {:tags #{:crowd-scanning} :zone-groups [:crowd]} (select-keys (get-in on [:virtual-projectors :v]) [:tags :zone-groups])))))
    (testing "a custom group is only membership"
      (let [s (assoc-in base-state [:projectors :p] {:name "P" :host "10.0.0.1" :tags #{} :zone-groups []})]
        (is (= {:tags #{} :zone-groups [:group-a]}
               (select-keys (get-in (:state (projector-handlers/handle {:event/type :projectors/toggle-zone-group :projector-id :p
                                                                         :zone-group-id :group-a :state s}))
                                    [:projectors :p])
                            [:tags :zone-groups])))))))
