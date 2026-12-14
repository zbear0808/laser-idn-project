(ns laser-show.state.audience-rig-test
  "The pin under the safe-by-default plan (plans/2026-12-03-safe-by-default/01-contract.md
   §2, §4): one rig with every way a laser can be in the audience (the box
   only, the group only, both, neither, and the Graphics pair) routes as
   audience_rig_golden.edn says in every phase, a vibe's audience only ever
   grows, and the rig file opens as saved. The golden is today's routing,
   written once by record-golden!; never rewrite it to pass."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [laser-show.routing.rig :as rig]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.vibes.library :as library]))

(defn- audience-rig-fixture []
  (edn/read-string (slurp (io/resource "laser_show/state/audience_rig.edn"))))

(defn- audience-rig-doc []
  (get (audience-rig-fixture) "rig.edn"))

(defn- audience-rig-show
  []
  (let [{:keys [projectors virtual-projectors]} (audience-rig-doc)]
    (update (get (audience-rig-fixture) "show") "hardware.edn"
            assoc :projectors projectors :virtual-projectors virtual-projectors)))

(defn- audience-rig-open
  [state]
  (persistent/apply-loaded-project state (audience-rig-show) "audience.zip"))

(defn- audience-rig-loaded []
  (audience-rig-open (rig-file/apply-rig-document (domains/build-initial-state) (audience-rig-doc))))

(defn- audience-rig-hardware []
  (get (audience-rig-show) "hardware.edn"))

(defn- audience-rig-show-on
  [state hardware]
  (reduce-kv (fn [s id p]
               (if (contains? (:projectors s) id)
                 (assoc-in s [:projectors id :enabled?] (:enabled? p))
                 s))
             state
             (:projectors hardware)))

(defn- audience-rig-set-up []
  (let [hardware (audience-rig-hardware)
        state (audience-rig-open (domains/build-initial-state))]
    (-> (rig-file/set-up-from-show state hardware {} (rig-file/pin-map state hardware))
        (audience-rig-show-on hardware))))

(defn- audience-rig-import []
  (let [hardware (audience-rig-hardware)
        only-a (update (audience-rig-doc) :projectors select-keys [:a])
        state (audience-rig-open (rig-file/apply-rig-document (domains/build-initial-state) only-a))]
    (-> (rig-file/import-new-lasers state hardware {} (rig-file/pin-map state hardware))
        (audience-rig-show-on hardware))))

(defn- audience-rig-refs [state]
  (into (sorted-map) (rig/ref-entries (rig/rig-inputs state))))

(defn- audience-rig-now []
  {:refs (audience-rig-refs (audience-rig-loaded))
   :set-up-refs (audience-rig-refs (audience-rig-set-up))
   :import-refs (audience-rig-refs (audience-rig-import))
   :audience (into (sorted-set) (library/audience-groups (audience-rig-loaded)))})

(def ^:private golden-file "test/laser_show/state/audience_rig_golden.edn")

(defn record-golden!
  "Write audience_rig_golden.edn from today's routing. Run once, on the
   safe-by-default plan's P1 base; no later phase rewrites it."
  []
  (binding [*print-namespace-maps* false]
    (spit golden-file (str (pr-str (audience-rig-now)) "\n"))))

(defn- audience-rig-golden []
  (edn/read-string (slurp (io/resource "laser_show/state/audience_rig_golden.edn"))))

(deftest routing-is-kept-test
  (let [golden (audience-rig-golden)
        now (audience-rig-now)]
    (testing "the rig file as loaded routes as the golden says"
      (is (= (:refs golden) (:refs now))))
    (testing "Set up rig from the show, each laser given back the show's On"
      (is (= (:set-up-refs golden) (:set-up-refs now))))
    (testing "Import onto a rig holding Truss A only"
      (is (= (:import-refs golden) (:import-refs now))))))

(deftest audience-only-grows-test
  (let [then (:audience (audience-rig-golden))
        now (library/audience-groups (audience-rig-loaded))]
    (is (set/subset? then now)
        (str "refs that no longer count as the audience: " (set/difference then now)))))

(deftest rig-file-round-trip-test
  (let [doc (audience-rig-doc)
        saved (rig-file/rig-document (audience-rig-loaded))]
    (doseq [path rig-file/rig-paths]
      (testing (pr-str path)
        (is (= (get-in doc path) (get-in saved path)))))))
