(ns laser-show.status.problems-test
  "The problem rows: a laser's while it fails, warns or draws too slowly, the rig file's
   and Check rig's; and the failures kept until they are dismissed or put right."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.status.problems :as problems]))

(def ^:private rig
  {:running? true
   :order [:b :a]
   :cards {:a {:name "Laser L" :host "10.0.0.5" :port 7255} :b {:name "Laser R" :host "10.0.0.6" :port 7255}}})

(deftest output-rows-test
  (let [rows #(problems/output-rows (assoc rig :statuses %))
        open {:event/type :ui/reveal-projector :projector-id :a}]
    (testing "a failure: the sentence, what to do, the raw text, its card and a way to turn it off"
      (is (= [{:id [:laser :a :error] :group :output :level :error
               :text "Laser L: 10.0.0.5 doesn't answer"
               :fix "Check its power and cable, and that it's on this computer's network."
               :raw "java.net.NoRouteToHostException: No route to host"
               :go open
               :actions [{:label "Open card" :event open}
                         {:label "Turn off" :event {:event/type :projectors/set-enabled :projector-id :a :enabled? false}}]}]
             (rows {:a {:state :error :error "java.net.NoRouteToHostException: No route to host"
                        :cause {:class "java.net.NoRouteToHostException" :message "No route to host"}} :b {:state :streaming}}))))
    (is (= [["Laser L: Corner Pin skipped" :warning] ["Laser L draws 14 fps (its minimum is 20)" :warning]]
           (mapv (juxt :text :level)
                 (rows {:a {:state :streaming :warning "Corner Pin skipped" :low? true :load {:guard-fps 14 :min-fps 20}}}))))
    (is (= [[:laser :b :error] [:laser :a :error] [:laser :old :error]]
           (mapv :id (rows (zipmap [:a :old :b] (repeat {:state :error :error "gone"})))))
        "in rig order, then one the rig no longer has")
    (is (= [] (rows {:a {:state :streaming :fps 60.0} :b {:state :starting}})) "nothing wrong")
    (is (= [] (problems/output-rows (assoc rig :running? false :statuses {:a {:state :error :error "gone"}})))
        "Stream off: an old error is no problem now")))

(deftest live-file-and-check-rows-test
  (is (= [] (problems/rig-file-rows {:status :saved :error nil})))
  (is (= [["Rig not saved: No space left on device" :file :error [:rig/retry-write :ui/set-active-tab]]]
         (mapv (juxt :text :group :level (comp #(mapv (comp :event/type :event) %) :actions))
               (problems/rig-file-rows {:status :write-failed :error "No space left on device"}))))
  (testing "Check rig's rows only open the card: their fixes stay on Projectors"
    (let [go {:event/type :ui/reveal-projector :projector-id :a}]
      (is (= [{:id [:rig :zone-never-set :a] :group :rig :level :warning :text "Never set." :fix nil :raw nil :go go
               :actions [{:label "Open card" :event go}]}]
             (problems/check-rows [{:id [:rig :zone-never-set :a] :kind :zone-never-set :level :warning :projector-id :a :text "Never set." :go go
                                    :actions [{:label "Keep the whole range" :event {:event/type :projectors/accept-whole-range :projector-id :a}}]}]))))))

(deftest input-and-sync-rows-test
  (let [said (partial mapv (juxt :id :group :level :text))]
    (is (= [[[:midi-missing "APC40"] :input :warning "MIDI input APC40 isn't connected: it connects when it is back"]
            [[:midi-missing "Launchpad"] :input :warning "MIDI input Launchpad isn't connected: it connects when it is back"]]
           (said (problems/midi-rows {:enabled? true :missing-devices #{"Launchpad" "APC40"}}))))
    (is (= [] (problems/midi-rows {:enabled? false :missing-devices #{"APC40"}})) "MIDI is off")
    (is (= [] (problems/midi-rows {:enabled? true :missing-devices #{}})))
    (is (= [[[:djlink] :sync :warning "CDJ network: No players found"]]
           (said (problems/djlink-rows {:state :error :error "No players found"}))))
    (is (= [] (mapcat problems/djlink-rows [{:state :offline :error nil} {:state :starting :error nil} {:state :online :error nil}])))))

(defn- stored [k]
  {:id k :group :file :level :error :text (str k) :fix nil :raw nil :go nil :actions []})

(deftest stored-rows-test
  (let [open (stored [:file :open "/a.zip"])
        osc (stored [:osc :listen])]
    (is (= [(assoc open :at-ms 1000 :count 1)] (problems/add-stored [] open 1000)))
    (is (= [(assoc open :text "again" :at-ms 2000 :count 2) (assoc osc :at-ms 1500 :count 1)]
           (-> [] (problems/add-stored open 1000) (problems/add-stored osc 1500) (problems/add-stored (assoc open :text "again") 2000)))
        "the same failure again: one row, the newest, counted")
    (let [rows (reduce (fn [rows n] (problems/add-stored rows (stored [:n n]) n)) [] (range 21))]
      (is (= 20 (count rows)) "at most 20")
      (is (= [[:n 20] [:n 1]] [(:id (first rows)) (:id (peek rows))]) "the oldest goes")
      (is (= rows (problems/without rows [:n 99])))
      (is (= 19 (count (problems/without rows [:n 7])))))))

(deftest list-rows-and-summary-test
  (let [row (fn [id level] (assoc (stored id) :level level))]
    (is (= [:laser :kept :note] (mapv :id (problems/list-rows [(row :note :info) (row :laser :warning)] [(row :kept :error)])))
        "what holds now, then what was kept, then the notes")
    (is (= {:text "2 problems" :tone :fault} (problems/summary [(row :a :warning) (row :b :error) (row :c :info)])))
    (is (= {:text "1 problem" :tone :attention} (problems/summary [(row :a :warning)])))
    (is (= {:text "No problems · 1 note" :tone :off} (problems/summary [(row :a :info)])))
    (is (= {:text "No problems" :tone :off} (problems/summary [])))))

(def ^:private lights-nothing
  #{:ui/reveal-projector :ui/set-active-tab :projectors/scan-network :file/open :file/save-as
    :rig/retry-write :timing/carabiner-connect :addons/open-folder})

(deftest no-row-can-start-light-test
  (let [rows (concat (problems/output-rows (assoc rig :statuses {:a {:state :error :error "x"} :b {:state :streaming :warning "w"}}))
                     (problems/rig-file-rows {:status :write-failed :error "x"})
                     (map #(% "x") [problems/startup problems/recovery-failed problems/settings-unsaved problems/scan-failed
                                    problems/scan-warnings problems/osc-failed problems/midi-failed problems/carabiner-failed])
                     (map #(% "/a.zip" "x") [problems/open-failed problems/save-failed problems/addon-refused problems/install-failed]))]
    (doseq [{:keys [id text level go actions]} rows]
      (testing id
        (is (some? id))
        (is (string? text))
        (is (#{:error :warning} level))
        (doseq [{:event/keys [type] :keys [enabled?]} (cond->> (map :event actions) go (cons go))]
          (is (or (lights-nothing type) (and (= :projectors/set-enabled type) (false? enabled?))) (str type)))))))
