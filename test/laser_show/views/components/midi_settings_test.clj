(ns laser-show.views.components.midi-settings-test
  "The MIDI card's Channel Filter field, as its description says: a list of
   channels 1-16 sets the filter, blank listens to all channels, and any
   bad or out-of-range channel is refused, so the field shows the filter
   that is set again."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.midi-settings :as midi-settings]))

(defn- card
  ([midi] (card midi #{}))
  ([midi saved]
   (midi-settings/midi-settings-section
    {:fx/context (desc/context (-> (domains/build-initial-state)
                                   (update-in [:backend :input :midi] merge midi)
                                   (assoc-in [:config :midi :devices] saved)))})))

(defn- field
  [tree]
  (desc/by-id tree "midi-channel-filter-field"))

(deftest channel-filter-field-commits-a-channel-list-test
  (let [f (field (card {:channel-filter #{2 1}}))
        commit (:on-commit f)
        set-to (fn [channels] {:event/type :input/midi-set-channel-filter :channels channels})]
    (is (= commit-field/commit-field (:fx/type f)) "a commit field: Enter or focus loss applies it, refused text is put back")
    (is (= "2, 3" (:text f)) "it shows the filter that is set, numbered 1-16 as Identify and the bindings are")
    (is (= "" (:text (field (card {:channel-filter nil})))) "all channels")
    (is (= (set-to #{0 15}) (commit "1, 16")) "0-based, as MIDI sends them")
    (is (= (set-to #{1 2}) (commit " 2 3 ")))
    (is (= (set-to #{1 2}) (commit "2,,3")))
    (testing "blank listens to all channels again"
      (is (= (set-to nil) (commit "")))
      (is (= (set-to nil) (commit "   "))))
    (testing "a bad or out-of-range channel refuses the whole edit"
      (doseq [typed ["0" "17" "-1" "," "1, x" "1, 17" "x" "1.5" "NaN"]]
        (is (nil? (commit typed)) (pr-str typed))))))

(deftest enabled-box-sends-the-state-it-was-toggled-to-test
  (let [box (some #(when (= "midi-enabled" (get-in % [:desc :id])) %) (desc/descs (card {:enabled? false})))
        change (:on-change box)]
    (is (some? change) "an applied-control, bound to the toggle it was given")
    (when change
      (is (= {:event/type :input/midi-enable} (change true)))
      (is (= {:event/type :input/midi-disable} (change false))
          "a second click before a render turns MIDI off, never on again"))))

(def ^:private row-type @#'midi-settings/midi-device-row)

(defn- rows
  [& args]
  (for [d (desc/descs (apply card args)) :when (= row-type (:fx/type d))]
    (let [row (desc/descs (row-type d))]
      [(:device-name d)
       (some #(when (= :button (:fx/type %)) [(:text %) (get-in % [:on-action :event/type])]) row)
       (mapv :text (filter #(= :label (:fx/type %)) row))])))

(deftest a-pulled-input-has-a-row-that-can-stop-the-wait-test
  (is (= [["APC40" ["Disconnect" :input/midi-disconnect-device] ["APC40" "Unplugged: connects when it is back"]]
          ["Keys" ["Connect" :input/midi-connect-device] ["Keys"]]
          ["Pad" ["Disconnect" :input/midi-disconnect-device] ["Pad"]]]
         (sort (rows {:available-devices ["Keys" "Pad"] :connected-devices #{"Pad"} :pulled-devices #{"APC40"}}))))
  (testing "back, but it won't open"
    (is (= [["APC40" ["Disconnect" :input/midi-disconnect-device] ["APC40" "Couldn't open it: trying again"]]]
           (rows {:available-devices ["APC40"] :connected-devices #{} :pulled-devices #{"APC40"}}))))
  (testing "Disconnect All stops the wait too"
    (doseq [[pulled off?] [[#{"APC40"} false] [#{} true]]]
      (is (= off? (:disable (desc/by-id (card {:pulled-devices pulled}) "midi-disconnect-all-button")))))))

(deftest a-saved-input-that-is-absent-has-a-row-that-forgets-it-test
  (is (= [["APC40" ["Disconnect" :input/midi-disconnect-device] ["APC40" "Not found or in use: tried again at each start"]]
          ["Keys" ["Disconnect" :input/midi-disconnect-device] ["Keys"]]
          ["Pad" ["Disconnect" :input/midi-disconnect-device] ["Pad" "Unplugged: connects when it is back"]]]
         (sort (rows {:available-devices [] :connected-devices #{"Keys"} :pulled-devices #{"Pad"}} #{"APC40" "Keys" "Pad"})))
      "each once, a connected one that no Refresh has listed too")
  (is (= [["APC40" ["Connect" :input/midi-connect-device] ["APC40"]]]
         (rows {:available-devices ["APC40"]} #{"APC40"}))
      "plugged in since")
  (testing "Disconnect All is there for it"
    (doseq [[saved off?] [[#{"APC40"} false] [#{} true] [5 true]]]
      (is (= off? (:disable (desc/by-id (card {} saved) "midi-disconnect-all-button"))) (pr-str saved)))))
