(ns laser-show.views.components.trigger-bank-test
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.trigger-bank :as trigger-bank]))

(deftest binding-label-test
  (is (= "MIDI Ch 1 Note 36" (trigger-bank/binding-label {:source :midi :channel 0 :note 36})))
  (is (= "MIDI Ch 1 Note 36" (trigger-bank/binding-label {:source :midi :note 36})) "no channel: the first")
  (is (= "OSC /pad/1" (trigger-bank/binding-label {:source :osc :id "/pad/1"})))
  (is (= "Key Space" (trigger-bank/binding-label {:source :keyboard :id :space})))
  (is (= "Key 1" (trigger-bank/binding-label {:source :keyboard :id :digit1})))
  (is (= "{:source :gamepad, :id :a}" (trigger-bank/binding-label {:source :gamepad :id :a}))
      "any other source: the key itself"))

(deftest binding-label-names-the-controller-test
  (is (= "APC40 mkII · Ch 1 Note 36" (trigger-bank/binding-label {:source :midi :device "APC40 mkII" :channel 0 :note 36})))
  (is (= "MIDI Ch 1 Note 36" (trigger-bank/binding-label {:source :midi :channel 0 :note 36})) "a key with no device")
  (is (= "Key Space" (trigger-bank/binding-label {:source :keyboard :id :space})))
  (is (= "APC40 mkII · Ch 1 CC 7" (trigger-bank/fader-label [:midi "APC40 mkII" 0 7])) "a fader learned on it")
  (is (= "MIDI Ch 1 CC 7" (trigger-bank/binding-label [:midi 0 7])) "an input store key: the fader's control"))

(deftest bindings-text-test
  (is (= "MIDI Ch 1 Note 36 · Key Space" (trigger-bank/bindings-text [{:source :midi :channel 0 :note 36} {:source :keyboard :id :space}])))
  (is (= "" (trigger-bank/bindings-text [])) "none: nothing"))

(deftest fader-label-test
  (is (= "MIDI Ch 1 CC 7" (trigger-bank/fader-label [:midi 0 7])))
  (is (= "MIDI Ch 16 CC 1" (trigger-bank/fader-label [:midi 15 1])))
  (is (= "OSC /fader/1" (trigger-bank/fader-label [:osc "/fader/1"])))
  (is (= "OSC CC 5" (trigger-bank/fader-label [:osc 0 5])) "a mapped OSC address's control")
  (is (= "Gamepad 1 trigger left" (trigger-bank/fader-label [:gamepad 0 :trigger-left])))
  (is (= "[:keyboard 0 :k]" (trigger-bank/fader-label [:keyboard 0 :k])) "any other: the key itself"))

(deftest learn-menu-items-test
  (let [target {:type :trigger-cue :target (tg/ck 1 2)}
        clear {:event/type :input/clear-cell-triggers :target-action target}
        context (fx/create-context (assoc-in (domains/build-initial-state) [:project :document-id] :doc))
        items #(trigger-bank/learn-menu-items context (merge {:id-prefix "cell-b3" :noun "Control" :target target
                                                              :bindings [] :clear clear} %))
        texts #(mapv :text (items %))]
    (is (= ["Learn Control…" "Cancel Learning" "Clear Control"] (texts {})))
    (is (= ["cell-b3-learn" "cell-b3-cancel-learn" "cell-b3-clear"] (mapv :id (items {}))))
    (is (= [true true] (mapv :disable (rest (items {})))) "nothing to cancel or clear")
    (is (= :doc (get-in (first (items {})) [:on-action :document-id])) "Learn starts into the open show")
    (is (= "Clear Control (MIDI Ch 1 Note 36)"
           (nth (texts {:bindings [{:source :midi :channel 0 :note 36}]}) 2)))
    (is (= "Clear Controls (MIDI Ch 1 Note 36, Key Space)"
           (nth (texts {:bindings [{:source :midi :channel 0 :note 36} {:source :keyboard :id :space}]}) 2))
        "two or more controls: plural")
    (is (= {:event/type :zone-step/clear-control}
           (:on-action (nth (items {:clear {:event/type :zone-step/clear-control}}) 2)))
        "Clear sends the caller's event")
    (is (= {:event/type :input/start-learn :target-action {:type :macro :slot :slider-1} :capture :continuous :document-id :doc}
           (:on-action (first (items {:target {:type :macro :slot :slider-1} :capture :continuous}))))
        "a fader's Learn waits for a value that moves")
    (is (not (contains? (:on-action (first (items {}))) :capture)) "no :capture: the start event's own")
    (is (= "Clear Fader (MIDI Ch 1 CC 7)" (nth (texts {:noun "Fader" :bindings [[:midi 0 7]]}) 2))
        "a fader's Clear names its control")))
