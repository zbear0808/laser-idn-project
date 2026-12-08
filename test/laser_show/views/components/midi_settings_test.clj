(ns laser-show.views.components.midi-settings-test
  "The MIDI card's Channel Filter field, as its description says: a list of
   channels 0-15 sets the filter, blank listens to all channels, and any
   bad or out-of-range channel is refused, so the field shows the filter
   that is set again."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.midi-settings :as midi-settings]))

(defn- card
  [midi]
  (midi-settings/midi-settings-section
   {:fx/context (fx/create-context (update-in (domains/build-initial-state) [:backend :input :midi] merge midi))}))

(defn- node
  [desc id]
  (first (filter #(and (map? %) (= id (:id %))) (tree-seq coll? seq desc))))

(defn- field
  [desc]
  (first (filter #(and (map? %) (= commit-field/commit-field (:fx/type %)) (= "midi-channel-filter-field" (:id %)))
                 (tree-seq coll? seq desc))))

(deftest channel-filter-field-commits-a-channel-list-test
  (let [f (field (card {:channel-filter #{2 1}}))
        commit (:on-commit f)
        set-to (fn [channels] {:event/type :input/midi-set-channel-filter :channels channels})]
    (is (some? f) "a commit field: Enter or focus loss applies it, refused text is put back")
    (is (= "1, 2" (:text f)) "it shows the filter that is set, numbered 0-15 as MIDI sends them")
    (is (= "" (:text (field (card {:channel-filter nil})))) "all channels")
    (is (= (set-to #{0 15}) (commit "0, 15")))
    (is (= (set-to #{1 2}) (commit " 1 2 ")))
    (is (= (set-to #{1 2}) (commit "1,,2")))
    (testing "blank listens to all channels again"
      (is (= (set-to nil) (commit "")))
      (is (= (set-to nil) (commit "   "))))
    (testing "a bad or out-of-range channel refuses the whole edit"
      (doseq [typed ["16" "-1" "," "1, x" "1, 16" "x" "1.5" "NaN"]]
        (is (nil? (commit typed)) (pr-str typed))))
    (is (some? (node (card {}) "midi-channel-filter-field")))))
