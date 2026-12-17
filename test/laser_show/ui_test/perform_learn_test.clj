(ns laser-show.ui-test.perform-learn-test
  "Learning on the Perform tab: Learn all in the status line, which learns the five
   pads' keys in a row, the header's prompt and Cancel, a meter's menu learning its
   fader, and the meters' menus adding the Master and a Morph to the playing vibe."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.events :as input-events]
            [laser-show.input.learn :as learn]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.router :as router]
            [laser-show.input.store :as store]
            [laser-show.state.core :as state]
            [laser-show.state.grid :as grid]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.vibes.faders :as faders])
  (:import [javafx.scene.control MenuItem]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app fixtures/with-input-mapper)

(defn- pc-rt [& ks] (get-in (state/get-raw-state) (into [:vibe-runtime] ks)))
(defn- pc-vibes [& ks] (get-in (state/get-raw-state) (into [:config :vibes] ks)))
(defn- pc-undo-stack [] (get-in (state/get-raw-state) [:history :undo-stack]))
(defn- pc-undo-label [] (:description (peek (pc-undo-stack))))
(defn- pc-learning-target [] (:target (learn-attempt/binding-attempt (state/get-raw-state))))
(defn- pc-note-key [n] {:source :midi :channel 0 :note n})

(defn- pc-menu-item
  [selector id]
  (ui/menu-item selector {:id id}))

(defn- pc-item-state
  [selector id]
  (let [^MenuItem item (pc-menu-item selector id)]
    (ui/on-fx-thread #(vector (.getText item) (.isDisable item)))))

(defn- pc-role-name [role]
  ({:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :blackout "BLACKOUT"} role))

(deftest learn-all-binds-five-roles-in-order-test
  (let [robot (ui/robot)
        roles [:hit :accent :flash :vibe :blackout]
        learn-all! (fn []
                     (ui/click! robot "#vibe-learn-all")
                     (doseq [[i role] (map-indexed vector roles)]
                       (ui/wait-for! #(= {:type :vibe :role role} (pc-learning-target)))
                       (ui/assert-text! "#vibe-learn-prompt"
                                        (str "Press the key for " (pc-role-name role) " (" (inc i) " of 5)"))
                       (ui/assert-visible! "#vibe-wizard-cancel")
                       (is (not (ui/visible? "#vibe-learn-all")) "no second Learn all while one runs")
                       (router/dispatch! (fixtures/note :note-on (+ 36 i)))
                       (ui/wait-for! #(= {:type :vibe :role role}
                                         (get-in (state/get-raw-state) [:config :input :trigger-map (pc-note-key (+ 36 i))])))
                       (router/dispatch! (fixtures/note :note-off (+ 36 i))))
                     (ui/wait-for! #(nil? (pc-learning-target)))
                     (is (events/flush!)))]
    (fixtures/open-perform!)
    (ui/assert-visible! "#vibe-learn-hint")
    (learn-all!)
    (is (nil? (learn-attempt/active-learn (state/get-raw-state))) "it ends, nothing left learning")
    (is (nil? (router/learn-listener-id)) "and no listener")
    (ui/wait-for! #(not (ui/visible? "#vibe-learn-prompt")))
    (ui/assert-visible! "#vibe-learn-all")
    (ui/assert-text! "#vibe-pad-hit-keys" "MIDI Ch 1 Note 36")
    (ui/assert-text! "#vibe-pad-blackout-keys" "MIDI Ch 1 Note 40")
    (ui/assert-visible! "#vibe-learn-hint")
    (testing "again with the same keys: each binds as before, and no press plays its old role (K-15)"
      (learn-all!)
      (is (= 5 (count (get-in (state/get-raw-state) [:config :input :trigger-map]))))
      (is (empty? (pc-rt :held)))
      (is (zero? (pc-rt :started)) "no HIT, ACCENT or FLASH played")
      (is (false? (pc-rt :blackout?)) "BLACKOUT's own key didn't black the room out"))
    (testing "the faders learned too: no hint"
      (events/write-state! assoc-in [:config :input :macro-map] {[:midi 0 1] :slider-1 [:midi 0 2] :slider-2})
      (ui/wait-for! #(not (ui/visible? "#vibe-learn-hint"))))))

(deftest learn-all-cancel-ends-it-test
  (let [robot (ui/robot)]
    (fixtures/open-perform!)
    (ui/click! robot "#vibe-learn-all")
    (ui/wait-for! #(= {:type :vibe :role :hit} (pc-learning-target)))
    (ui/click! robot "#vibe-wizard-cancel")
    (ui/wait-for! #(nil? (learn-attempt/active-learn (state/get-raw-state))))
    (ui/wait-for! #(not (ui/visible? "#vibe-learn-prompt")))
    (ui/assert-visible! "#vibe-learn-all")))

(deftest old-learn-callback-cannot-disarm-next-step-test
  (let [robot (ui/robot)
        entered (promise)
        resume (promise)
        deliveries (atom 0)
        deliver-capture learn/deliver-capture!
        attempt #(learn-attempt/active-learn (state/get-raw-state))
        status #(ui/node-text "#vibe-learn-prompt")
        press! (fn [n]
                 (router/dispatch! (fixtures/note :note-on n))
                 (router/dispatch! (fixtures/note :note-off n)))]
    (with-redefs [learn/deliver-capture! (fn [gate event]
                                           (deliver-capture gate event)
                                           (when (= 1 (swap! deliveries inc))
                                             (deliver entered true)
                                             (deref resume 5000 nil)))]
      (try
        (fixtures/open-perform!)
        (ui/click! robot "#vibe-learn-all")
        (ui/wait-for! #(and (= {:type :vibe :role :hit} (pc-learning-target))
                            (= (:learn-id (attempt)) (router/learn-listener-id))))
        (let [hit-attempt (:learn-id (attempt))
              input-thread (future (router/dispatch! (fixtures/note :note-on 36)))]
          (is (deref entered 2000 false) "HIT's callback delivered, and is held before it returns")
          (ui/wait-for! #(and (= {:type :vibe :role :accent} (pc-learning-target))
                              (= (:learn-id (attempt)) (router/learn-listener-id))))
          (let [accent-attempt (:learn-id (attempt))]
            (is (not= hit-attempt accent-attempt))
            (deliver resume true)
            (is (deref input-thread 2000 false) "HIT's callback returned")
            (router/dispatch! (fixtures/note :note-off 36))
            (is (events/flush!))
            (is (= accent-attempt (router/learn-listener-id)) "ACCENT's listener survives HIT's callback")
            (ui/assert-text! "#vibe-learn-prompt" "Press the key for ACCENT (2 of 5)")
            (testing "36 again: HIT's already, the same step waits again, as an attempt of its own"
              (press! 36)
              (ui/wait-for! #(= "Press the key for ACCENT (2 of 5) · that key is HIT's already" (status)))
              (is (= :hit (get-in (attempt) [:wizard :refused])))
              (is (not= accent-attempt (:learn-id (attempt))))
              (is (= (:learn-id (attempt)) (router/learn-listener-id)))
              (is (= {(pc-note-key 36) {:type :vibe :role :hit}} (get-in (state/get-raw-state) [:config :input :trigger-map])) "no edit")
              (is (= 1 (count (pc-undo-stack)))))
            (testing "37 binds ACCENT and FLASH's step listens"
              (press! 37)
              (ui/wait-for! #(and (= {:type :vibe :role :flash} (pc-learning-target))
                                  (= (:learn-id (attempt)) (router/learn-listener-id))))
              (is (= {:type :vibe :role :accent} (get-in (state/get-raw-state) [:config :input :trigger-map (pc-note-key 37)])))
              (ui/assert-text! "#vibe-learn-prompt" "Press the key for FLASH (3 of 5)"))
            (doseq [[n role] [[38 :flash] [39 :vibe] [40 :blackout]]]
              (ui/wait-for! #(= {:type :vibe :role role} (pc-learning-target)))
              (press! n)
              (ui/wait-for! #(= {:type :vibe :role role} (get-in (state/get-raw-state) [:config :input :trigger-map (pc-note-key n)]))))
            (ui/wait-for! #(nil? (attempt)))
            (is (events/flush!))
            (is (nil? (router/learn-listener-id)) "no listener left")
            (is (= (zipmap (map pc-note-key [36 37 38 39 40]) (map #(hash-map :type :vibe :role %) [:hit :accent :flash :vibe :blackout]))
                   (get-in (state/get-raw-state) [:config :input :trigger-map])))
            (is (= (repeat 5 "Learn Control") (map :description (pc-undo-stack))) "five changed bindings, five steps")
            (is (empty? (pc-rt :held)))
            (is (zero? (pc-rt :started)) "no learning press played a role")
            (ui/wait-for! #(not (ui/visible? "#vibe-learn-prompt")))))
        (finally
          (deliver resume true))))))

(deftest learn-a-fader-binds-a-slot-test
  (let [robot (ui/robot)
        meter "#vibe-meter-slider-1"
        cc! (fn [control & vs] (doseq [v vs] (router/dispatch! (input-events/control-change :midi 0 control v))))
        macro-map #(get-in (state/get-raw-state) [:config :input :macro-map])
        learning-slider-1? #(= {:type :macro :slot :slider-1} (pc-learning-target))]
    (try
      (store/clear-continuous-values!)
      (fixtures/open-perform!)
      (is (= ["Clear Fader" true] (pc-item-state meter "vibe-meter-slider-1-clear")))
      (ui/right-click-node! robot (ui/query meter))
      (ui/click! robot "#vibe-meter-slider-1-learn")
      (ui/wait-for! learning-slider-1?)
      (ui/wait-for! #(ui/has-style-class? meter "vibe-meter-learning"))
      (ui/assert-text! "#vibe-learn-prompt" "Move the fader for INTENSITY")
      (is (= ["Cancel Learning" false] (pc-item-state meter "vibe-meter-slider-1-cancel-learn")))
      (testing "invariants 8 and 9: a note, and a fader's wiggle, bind nothing"
        (router/dispatch! (fixtures/note :note-on 36))
        (router/dispatch! (fixtures/note :note-off 36))
        (cc! 7 0.50 0.52)
        (is (events/flush!))
        (is (learning-slider-1?) "still waiting")
        (is (empty? (macro-map)))
        (is (empty? (get-in (state/get-raw-state) [:config :input :trigger-map]))))
      (cc! 1 0.10 0.31)
      (ui/wait-for! #(= {[:midi 0 1] :slider-1} (macro-map)))
      (ui/wait-for! #(nil? (pc-learning-target)))
      (ui/wait-for! #(not (ui/has-style-class? meter "vibe-meter-learning")))
      (ui/wait-for! #(not (ui/visible? "#vibe-learn-prompt")))
      (ui/wait-for! #(= ["Clear Fader (MIDI Ch 1 CC 1)" false] (pc-item-state meter "vibe-meter-slider-1-clear")))
      (is (= "Learn Fader" (pc-undo-label)))
      (testing "the fader is where the learn left it, at once, and follows the control through the mapper"
        (is (= {:slider-1 0.31} (faders/fader-values (store/get-all-continuous-values) (macro-map))))
        (cc! 1 0.4)
        (is (= {:slider-1 0.4} (faders/fader-values (store/get-all-continuous-values) (macro-map)))))
      (testing "learned again on another fader: the slot moves to it"
        (ui/fire-menu-item! meter {:id "vibe-meter-slider-1-learn"})
        (ui/wait-for! learning-slider-1?)
        (cc! 9 0.9 0.5)
        (ui/wait-for! #(= {[:midi 0 9] :slider-1} (macro-map)))
        (ui/wait-for! #(= ["Clear Fader (MIDI Ch 1 CC 9)" false] (pc-item-state meter "vibe-meter-slider-1-clear")))
        (is (= {:slider-1 0.5} (faders/fader-values (store/get-all-continuous-values) (macro-map)))))
      (testing "Clear"
        (ui/right-click-node! robot (ui/query meter))
        (ui/click! robot "#vibe-meter-slider-1-clear")
        (ui/wait-for! #(empty? (macro-map)))
        (ui/wait-for! #(= ["Clear Fader" true] (pc-item-state meter "vibe-meter-slider-1-clear")))
        (is (= "Clear Control" (pc-undo-label))))
      (finally
        (store/clear-continuous-values!)))))

(deftest fader-buttons-add-the-master-and-a-morph-test
  (let [master-item #(pc-item-state "#vibe-meter-slider-1" "vibe-add-master")]
    (fixtures/open-perform!)
    (is (= ["Add master intensity" true] (master-item)))
    (is (= "Master" (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 3] :name))) "a new project has its Master already")
    (testing "Add Morph names the vibe that plays"
      (events/dispatch! {:event/type :vibe/select :vibe :vibe-2})
      (ui/wait-for! #(= :vibe-2 (pc-rt :current)))
      (ui/wait-for! #(= ["Add Morph to Lines" false] (pc-item-state "#vibe-meter-slider-2" "vibe-add-morph")))
      (is (some? (ui/fire-menu-item! (ui/menu-items (pc-menu-item "#vibe-meter-slider-2" "vibe-add-morph"))
                                     {:id "vibe-add-morph-size"})))
      (ui/wait-for! #(let [k (grid/key-at (state/get-raw-state) :effects [1 3])]
                       (and (some? k) (= [k] (pc-vibes :library :vibe-2 :fx)))))
      (is (= "Lines · Morph: Size" (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [1 3] :name))))
      (is (= "Add Morph" (pc-undo-label))))
    (testing "the Master gone, Add master intensity puts one back"
      (events/write-state! tg/without-fx [0 3])
      (ui/wait-for! #(= ["Add master intensity" false] (master-item)))
      (ui/fire-menu-item! "#vibe-meter-slider-1" {:id "vibe-add-master"})
      (ui/wait-for! #(= "Master" (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 3] :name))))
      (is (true? (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 3] :active?))))
      (is (= "Add Master Intensity" (pc-undo-label)))
      (ui/wait-for! #(= ["Add master intensity" true] (master-item))))))
