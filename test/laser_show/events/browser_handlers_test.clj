(ns laser-show.events.browser-handlers-test
  "The file browser's events."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.handlers.browser :as browser]
            [laser-show.events.handlers.timing :as timing-handlers]
            [laser-show.events.helpers :as h]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.pipeline :as pipeline]
            [laser-show.timeline.shows :as shows]))

(def ^:private base (domains/build-initial-state))

(defn- handle [state event]
  (browser/handle (assoc event :state state)))

(deftest expand-lists-and-collapse-hides-test
  (let [{:keys [state] :as r} (handle base {:event/type :browser/open :kind :folder :path "/shows/Club"})]
    (is (contains? (get-in state [:ui :browser :expanded]) "/shows/Club"))
    (is (= [{:path "/shows/Club" :on-result {:event/type :browser/listed :path "/shows/Club" :request 1}}]
           (:browser/list r)))
    (let [listed (:state (handle state {:event/type :browser/listed :path "/shows/Club" :request 1
                                        :entries [{:name "Tunnel.edn" :kind :cue :path "/shows/Club/Tunnel.edn"}]}))]
      (is (= {:entries [{:name "Tunnel.edn" :kind :cue :path "/shows/Club/Tunnel.edn"}]}
             (get-in listed [:ui :browser :listings "/shows/Club"])))
      (is (empty? (get-in listed [:ui :browser :pending])))
      (is (not (contains? (get-in (:state (handle listed {:event/type :browser/open :kind :folder :path "/shows/Club"}))
                                  [:ui :browser :expanded])
                          "/shows/Club"))))))

(deftest stale-listing-ignored-test
  (let [s1 (:state (handle base {:event/type :browser/open :kind :folder :path "/a"}))
        s2 (:state (handle s1 {:event/type :browser/refresh}))]
    (is (= 2 (get-in s2 [:ui :browser :pending "/a"])))
    (testing "the first listing comes back after the refresh asked again: dropped"
      (is (= s2 (:state (handle s2 {:event/type :browser/listed :path "/a" :request 1 :entries []})))))
    (testing "the newest is kept"
      (is (= {:entries []} (get-in (:state (handle s2 {:event/type :browser/listed :path "/a" :request 2 :entries []}))
                                   [:ui :browser :listings "/a"]))))
    (testing "an error is kept as the folder's listing"
      (is (= {:error "a isn't there."} (get-in (:state (handle s2 {:event/type :browser/listed :path "/a" :request 2 :error "a isn't there."}))
                                               [:ui :browser :listings "/a"]))))))

(deftest refresh-lists-the-open-folders-test
  (let [s (-> base (assoc-in [:ui :browser :expanded] #{"/a" "/b"}))]
    (is (= #{"/a" "/b"} (set (map :path (:browser/list (handle s {:event/type :browser/refresh}))))))
    (is (= ["/a"] (map :path (:browser/list (handle s {:event/type :browser/refresh :path "/a"})))))
    (is (nil? (:browser/list (handle s {:event/type :browser/refresh :path "/closed"}))) "a folder not open isn't listed")))

(deftest pin-keeps-places-in-the-machine-settings-test
  (let [r (handle base {:event/type :browser/pinned :file-path "/shows/Club"})]
    (is (= ["/shows/Club"] (get-in r [:state :config :places])))
    (is (= ["/shows/Club"] (:places (persistent/settings-document (:state r)))) "settings.edn carries them")
    (is (contains? (get-in r [:state :ui :browser :expanded]) "/shows/Club") "opened, and listed")
    (is (= ["/shows/Club"] (map :path (:browser/list r))))
    (is (= [] (get-in (handle (:state r) {:event/type :browser/unpin :path "/shows/Club"}) [:state :config :places]))))
  (testing "pinned again, or with .. in it: once, in its normal form"
    (is (= ["/shows/Club"] (-> base
                               (handle {:event/type :browser/pinned :file-path "/shows/Club"}) :state
                               (handle {:event/type :browser/pinned :file-path "/shows/x/../Club"}) :state
                               (get-in [:config :places])))))
  (testing "a folder pinned already: it opens, the one chosen, not the last"
    (let [s (assoc-in base [:config :places] ["/a" "/b"])
          r (handle s {:event/type :browser/pinned :file-path "/a"})]
      (is (= ["/a" "/b"] (get-in r [:state :config :places])))
      (is (= ["/a"] (map :path (:browser/list r))))))
  (testing "the chooser cancelled: nothing"
    (is (= base (:state (handle base {:event/type :browser/pinned :file-path nil}))))))

(deftest pinned-folders-read-safe-test
  (is (= [] (ex/pinned-folders {})))
  (doseq [bad ["/a" 7 {:a 1} nil]]
    (is (= [] (ex/pinned-folders {:config {:places bad}})) (pr-str bad)))
  (is (= ["/a"] (ex/pinned-folders {:config {:places ["/a" 7 nil]}}))))

(deftest open-a-show-goes-through-open-recent-test
  (is (= {:event/type :file/open-recent :file-path "/shows/Club.zip"}
         (:dispatch (handle base {:event/type :browser/open :path "/shows/Club.zip" :kind :show}))))
  (is (contains? (get-in (handle base {:event/type :browser/open :path "/a" :kind :folder}) [:state :ui :browser :expanded]) "/a")))

(deftest file-saved-names-the-file-and-lists-its-folder-test
  (let [r (handle base {:event/type :browser/file-saved :path "/shows/Club/Tunnel 2.edn" :name "Tunnel"})]
    (is (= "Saved Tunnel as Tunnel 2.edn in Club." (get-in r [:state :ui :notice :text])))
    (is (= {:event/type :browser/refresh :path "/shows/Club"} (:dispatch r))))
  (is (= "Couldn't save Red in Club: disk full."
         (get-in (handle base {:event/type :browser/file-saved :error "Couldn't save Red in Club: disk full."}) [:state :ui :notice :text]))))

(def ^:private tunnel {:kind :cue :path "/a/Tunnel.edn" :name "Tunnel.edn" :modified 1})

(def ^:private ring {:kind :cue :path "/a/Ring.edn" :name "Ring.edn" :modified 1})

(def ^:private circle-cue
  {:items [{:type :preset :id (random-uuid) :preset-id :circle :params {} :effects [] :enabled? true}]})

(def ^:private streaming (assoc-in base [:backend :streaming :running?] true))

(defn- answer [{:keys [state] :as r} result]
  (handle state (merge (get-in r [:browser/read-item :on-result]) result)))

(defn- playing-live []
  (:state (answer (handle streaming {:event/type :browser/play-live :item tunnel}) {:cue circle-cue})))

(defn- on-lasers? [state]
  (contains? (ex/active-cues state) shows/browser-key))

(deftest play-on-screen-lights-no-laser-test
  (let [asked (handle streaming {:event/type :browser/play :item tunnel})
        {:keys [state]} (answer asked {:cue circle-cue})]
    (is (= tunnel (get-in asked [:browser/read-item :item])))
    (is (= circle-cue (get-in state [:ui :browser :playing :cue])))
    (is (= (:playback streaming) (:playback state)))
    (testing "pressed again: stopped"
      (is (nil? (get-in (:state (handle state {:event/type :browser/play :item tunnel})) [:ui :browser :playing]))))
    (testing "another item takes its place, and the first's late answer is dropped"
      (let [next-asked (handle (:state asked) {:event/type :browser/play :item ring})
            late (:state (handle (:state next-asked) (merge (get-in asked [:browser/read-item :on-result]) {:cue circle-cue})))]
        (is (= "Ring.edn" (get-in late [:ui :browser :playing :name])))
        (is (nil? (get-in late [:ui :browser :playing :cue])))))
    (testing "one that can't be read says so"
      (let [{:keys [state]} (answer asked {:error "Tunnel.edn isn't a cue."})]
        (is (nil? (get-in state [:ui :browser :playing])))
        (is (= "Tunnel.edn isn't a cue." (get-in state [:ui :notice :text])))))))

(deftest play-on-the-lasers-goes-through-the-show-clock-test
  (let [state (playing-live)
        {:keys [runtime]} (show-time/step (assoc show-time/initial-runtime :t0-ns 0) state {} 0.0)]
    (is (true? (get-in state [:playback :playing?])))
    (is (= [[shows/browser-key circle-cue]] (mapv (juxt :cell :cue-chain) (show-time/active-runs state runtime))))
    (testing "pressed again: stopped"
      (let [{:keys [state]} (handle state {:event/type :browser/play-live :item tunnel})]
        (is (not (on-lasers? state)))
        (is (false? (get-in state [:playback :playing?])))))
    (testing "closing the browser, or its Stop, stops it"
      (is (not (on-lasers? (:state (pipeline/event-effects (h/show-panel state :main/files) {:event/type :ui/toggle-panel :place :main :slot :left})))))
      (is (not (on-lasers? (:state (handle state {:event/type :browser/stop}))))))
    (testing "another item stops the first at once"
      (is (not (on-lasers? (:state (handle state {:event/type :browser/play-live :item ring}))))))
    (testing "let go by E-STOP, a press asks to play again"
      (let [let-go (update state :playback cue-timing/let-go-all)]
        (is (some? (:browser/read-item (handle let-go {:event/type :browser/play-live :item tunnel}))))))))

(deftest play-on-the-lasers-is-refused-in-the-dark-test
  (doseq [[why dark] {"streaming off" #(assoc-in % [:backend :streaming :running?] false)
                      "E-STOP" #(assoc-in % [:vibe-runtime :estop?] true)
                      "BLACKOUT" #(assoc-in % [:vibe-runtime :blackout?] true)}]
    (testing (str why ", when pressed")
      (let [r (handle (dark streaming) {:event/type :browser/play-live :item tunnel})]
        (is (nil? (:browser/read-item r)))
        (is (some? (get-in r [:state :ui :notice])))))
    (testing (str why ", while its file was read")
      (let [r (answer (update (handle streaming {:event/type :browser/play-live :item tunnel}) :state dark) {:cue circle-cue})]
        (is (not (on-lasers? (:state r))))
        (is (some? (get-in r [:state :ui :notice]))))))
  (testing "Stop pressed while its file was read"
    (let [r (answer (update (handle streaming {:event/type :browser/play-live :item tunnel}) :state
                            #(:state (timing-handlers/handle {:event/type :transport/stop :state %})))
                    {:cue circle-cue})]
      (is (not (on-lasers? (:state r))))
      (is (not (true? (get-in r [:state :playback :playing?])))))))

(deftest a-new-show-drops-what-the-browser-was-starting-test
  (let [asked (handle streaming {:event/type :browser/play-live :item tunnel})
        fresh (persistent/default-show-state (:state asked))]
    (is (nil? (get-in fresh [:ui :browser :live])))
    (is (not (on-lasers? (:state (answer (assoc asked :state fresh) {:cue circle-cue})))))))
