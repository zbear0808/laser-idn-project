(ns laser-show.events.browser-handlers-test
  "The file browser's events (plans/2026-12-13-cue-browser/00-plan.md P3)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.handlers.browser :as browser]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.persistent :as persistent]))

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
