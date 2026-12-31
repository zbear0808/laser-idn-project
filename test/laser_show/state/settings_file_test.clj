(ns laser-show.state.settings-file-test
  "settings.edn: read
   whatever it holds, written whole through a temp file, and a bad number in
   it costs nothing at start."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.handlers.djlink :as djlink-handlers]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.events.handlers.timing :as timing-handlers]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.settings-file :as settings-file]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.isolation :as isolation])
  (:import [java.io File]))

(def ^:private sf-doc
  {:window {:width 1440.0 :height 900.0 :panels {:zones/groups {:size 310.0} :main/preview {:size 0.4 :hidden? true}}}
   :midi {:enabled? true :devices #{"APC40 mkII"} :channel-filter nil
          :clock-transport? false :mmc? false :mmc-device-id nil :clock-input nil}
   :osc {:enabled? true :port 9000 :address-mappings {}}
   :djlink {:enabled? false :latency-ms 0}
   :timecode {:source :ltc :offset-ms 0 :freewheel-ms 500 :ltc {:device "Scarlett 2i2 USB" :channel 0} :mtc-input nil}
   :places ["/shows/Club" "/shows/Arena"]
   :link {:auto-connect? false :beat-sync? false :latency-ms -35}
   :tempo-source :link
   :gamepad {:enabled? false}
   :output {:lead-ms 15 :lead-test {:at-ms 1798545720000 :worst-ms 9.4 :lasers 16}}
   :keyboard {:enabled? false}})

(defn- sf-names [^File dir] (set (map #(.getName ^File %) (.listFiles dir))))

(deftest default-path-test
  (let [app (str (test-files/temp-dir! "settings-file-app"))]
    (isolation/with-system-properties {"laser-show.app-dir" app}
      #(is (= (str (io/file app "settings.edn")) (settings-file/default-path))))))

(deftest round-trip-test
  (test-files/with-temp-dir "settings-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "deep" "settings.edn"))]
        (is (contains? (settings-file/write! path sf-doc) :at))
        (is (= {:doc sf-doc :status :ok} (settings-file/read-file path)))
        (is (str/starts-with? (slurp path) ";; Written by Laser Show: this computer's settings."))
        (is (= #{"settings.edn"} (sf-names (io/file dir "deep"))) "no temp file left")
        (testing "the state it gives writes the same document back"
          (is (= sf-doc (persistent/settings-document
                         (persistent/apply-settings (domains/build-initial-state) (:doc (settings-file/read-file path)))))))))))

(deftest missing-and-garbage-read-as-empty-test
  (test-files/with-temp-dir "settings-file-test"
    (fn [^File dir]
      (is (= {:doc {} :status :missing} (settings-file/read-file (str (io/file dir "none.edn")))))
      (doseq [[i text] (map-indexed vector ["[1 2]" "{:midi" "" "nil" "\"text\""])]
        (let [path (str (io/file dir (str i ".edn")))]
          (spit path text)
          (is (= {:doc {} :status :unreadable} (settings-file/read-file path)) (pr-str text)))))))

(deftest unreadable-file-is-kept-aside-test
  (test-files/with-temp-dir "settings-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "settings.edn"))]
        (spit path "[1 2]")
        (is (= :unreadable (:status (settings-file/read-file path))))
        (is (= #{"settings.edn.unreadable"} (sf-names dir)) "renamed, so the next write starts fresh")
        (is (= "[1 2]" (slurp (io/file dir "settings.edn.unreadable"))) "as it was")
        (is (= :missing (:status (settings-file/read-file path))))))))

(deftest failed-write-keeps-the-file-test
  (test-files/with-temp-dir "settings-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "settings.edn"))
            blocker (io/file dir "blocker")]
        (settings-file/write! path sf-doc)
        (spit blocker "a file, not a folder")
        (is (= {:error "blocker is in the way"} (settings-file/write! (str (io/file blocker "settings.edn")) sf-doc)))
        (is (= sf-doc (:doc (settings-file/read-file path))) "the file as it was")
        (is (= #{"settings.edn" "blocker"} (sf-names dir)) "no temp file left")))))

(defn- sf-trouble
  [st]
  (state/init-state! st)
  (show-time/reset-runtime!)
  (or (some (fn [[what handle event]]
              (try (handle (assoc event :state st)) nil
                   (catch Throwable e (str what ": " (.getSimpleName (class e))))))
            [[":input/sync" input-handlers/handle {:event/type :input/sync}]
             [":djlink/sync" djlink-handlers/handle {:event/type :djlink/sync}]])
      (try (show-clock/tick! 100000000) nil
           (catch Throwable e (str "tick: " (.getSimpleName (class e)))))))

(defn- sf-live
  [doc]
  (:config (persistent/apply-settings (domains/build-initial-state) doc)))

(def ^:private sf-switches [:link :gamepad :keyboard :tempo-source])

(deftest input-settings-contract-test
  (let [defaults {:link {:auto-connect? true :beat-sync? true :latency-ms 0}
                  :gamepad {:enabled? true}
                  :keyboard {:enabled? true}
                  :tempo-source :manual}
        saved (select-keys sf-doc sf-switches)
        read #(select-keys (sf-live %) sf-switches)]
    (is (= defaults (select-keys (persistent/settings-document (domains/build-initial-state)) sf-switches))
        "what a new computer's settings.edn says")
    (is (= saved (read sf-doc)))
    (is (= defaults (read {})))
    (is (= (assoc-in defaults [:link :beat-sync?] false) (read {:link {:beat-sync? false}})) "a missing key is its default")
    (testing "bad values"
      (doseq [bad [##NaN ##Inf ##-Inf "7" nil :x]]
        (is (= 0 (get-in (sf-live {:link {:latency-ms bad}}) [:link :latency-ms])) (pr-str bad)))
      (is (= [500 -500 12] (map #(get-in (sf-live {:link {:latency-ms %}}) [:link :latency-ms]) [1e300 -501 12.7])))
      (is (= defaults (read {:link {:auto-connect? "false" :beat-sync? nil} :tempo-source "link"
                             :gamepad {:enabled? "no"} :keyboard {:enabled? nil}})))
      (is (= defaults (read {:link 5 :gamepad [false] :keyboard "off" :tempo-source nil})))
      (doseq [[midi osc] [[{:enabled? "yes" :devices 5 :channel-filter #{99}} {:enabled? 1 :port ##NaN :address-mappings []}]
                          [{:enabled? nil :devices ["Pad" 7] :channel-filter "1"} {:enabled? "true" :port 70000 :address-mappings "x"}]
                          [{:channel-filter [##Inf]} {:port "9000"}]]]
        (is (= (select-keys (sf-live {}) [:midi :osc]) (select-keys (sf-live {:midi midi :osc osc}) [:midi :osc])) (pr-str midi osc))))
    (testing "MIDI Clock's switches and inputs, and the CDJ network's switch"
      (let [read (fn [doc] (select-keys (sf-live doc) [:midi :djlink :timecode]))]
        (doseq [bad ["yes" 1 nil]]
          (is (= (read {}) (read {:midi {:clock-transport? bad :mmc? bad} :djlink {:enabled? bad}})) (pr-str bad)))
        (is (= (read {}) (read {:midi {:clock-input 5} :timecode {:mtc-input [:x]}})))
        (doseq [bad ['("USB" 0 1) ["USB"] "USB" 5 nil]]
          (is (= (read {}) (read {:timecode {:ltc bad}})) (pr-str bad)))
        (is (= {:clock-transport? true :mmc? true :clock-input "Drum machine"}
               (select-keys (:midi (read {:midi {:clock-transport? true :mmc? true :clock-input "Drum machine"}}))
                            [:clock-transport? :mmc? :clock-input])))))
    (testing "a key the app doesn't know is dropped"
      (doseq [device [:midi :osc :gamepad :keyboard :link :djlink :timecode]]
        (is (= (sf-live {}) (sf-live {device {:sync-enabled? false}})) (str device))))
    (testing "MIDI's and OSC's: a channel list is a set, and a mapping that isn't one is dropped, the others kept"
      (is (= #{1 2} (get-in (sf-live {:midi {:channel-filter [1 2]}}) [:midi :channel-filter])))
      (is (= {:enabled? true :port 9100 :address-mappings {"/fader1" {:type :control-change :control 1}}}
             (:osc (sf-live {:osc {:enabled? true :port 9100
                                   :address-mappings {"/fader1" {:type :control-change :control 1}
                                                      "/bad" {:type :explode} 7 {:type :note :note 1} "/x" 5
                                                      "/nan" {:type :control-change :control ##NaN}
                                                      "/y" {:type :control-change :control 1 :second-control 200}
                                                      "/n" {:type :note :note "1"} "/t" {:type :trigger}
                                                      "/odd" '(1 2 3) "/even" '(:type :note :note 1)}}})))))
    (testing "Auto-connect saved off: the start connects nothing"
      (let [auto-connect #(timing-handlers/handle {:event/type :timing/carabiner-auto-connect
                                                   :state (persistent/apply-settings (domains/build-initial-state) %)})]
        (is (= {} (auto-connect sf-doc)))
        (is (contains? (auto-connect {}) :link/connect))))))

(deftest every-bad-number-reads-safe-test
  (try
    (test-files/with-temp-dir "settings-file-test"
      (fn [^File dir]
        (let [path (str (io/file dir "settings.edn"))
              doc (assoc-in sf-doc [:djlink :enabled?] true)
              paths [[:djlink :latency-ms] [:timecode :offset-ms] [:timecode :freewheel-ms] [:timecode :ltc :channel]
                     [:osc :port] [:midi :mmc-device-id] [:link :latency-ms] [:window :width] [:window :height] [:window :panels]
                     [:window :panels :zones/groups] [:window :panels :zones/groups :size] [:window :panels :main/preview :hidden?]]
              failures (for [p paths
                             b [##NaN ##Inf "7" nil -1 1e300]
                             :let [_ (settings-file/write! path (assoc-in doc p b))
                                   st (persistent/apply-settings (domains/build-initial-state) (:doc (settings-file/read-file path)))
                                   r (sf-trouble st)]
                             :when r]
                         [p b r])]
          (is (nil? (sf-trouble (persistent/apply-settings (domains/build-initial-state) doc))) "the file as written")
          (is (empty? failures) (str/join "\n" (map pr-str failures)))
          (testing "a bad size or side panel is the default's"
            (doseq [[saved read] [[{:main/preview {:size 2.0}} nil]
                                  [{:main/preview {:size ##NaN}} nil]
                                  [{:zones/groups {:size ##Inf}} nil]
                                  [{:zones/groups {:size "7"}} nil]
                                  [{:zones/groups {:size -1}} nil]
                                  [{:zones/groups 310.0} nil]
                                  [{:zones/groups {:hidden? "no"}} nil]
                                  [{:zones/none {:size 310.0}} nil]
                                  [{:projectors/calibration {:hidden? true}} nil]
                                  [[1 2] nil]
                                  [{:zones/groups {:size 9000}} {:zones/groups {:size 420.0}}]
                                  [{:timeline/browser {:hidden? false}} {:timeline/browser {:hidden? false}}]
                                  [{:timeline/preset {:hidden? false :size 300.0}} {:timeline/preset {:hidden? false}}]]]
              (let [st (persistent/apply-settings (domains/build-initial-state)
                                                  (assoc sf-doc :window {:width 1440.0 :height 900.0 :panels saved}))]
                (is (= read (get-in st [:config :window :panels])) (pr-str saved))))
            (doseq [b [##NaN ##Inf "7" -1 nil]]
              (let [st (persistent/apply-settings (domains/build-initial-state)
                                                  (assoc sf-doc :window {:width b :height b}))]
                (is (= {:width domains/default-window-width :height domains/default-window-height}
                       (get-in st [:config :window]))
                    (pr-str b)))))
          (testing "a machine key that isn't a map is its default"
            (let [st (persistent/apply-settings (domains/build-initial-state) {:midi 5 :osc "x" :window [1 2]})]
              (doseq [k [:midi :osc :window]]
                (is (= (get-in (domains/build-initial-state) [:config k]) (get-in st [:config k])) (str k))))))))
    (finally
      (show-time/reset-runtime!))))
