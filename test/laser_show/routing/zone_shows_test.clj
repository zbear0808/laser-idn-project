(ns laser-show.routing.zone-shows-test
  "Shows saved since zones Z4 open as saved and route as they did
   (plans/2026-12-03-zones-revisions.md ZV0, §5.1, §7.0). One show that uses
   zones, two of its own zone maps and a zone label, as
   persistent/project-files saved it at 426648c2 (zone_shows/zones.edn), and
   what every laser drew of each of its cues then
   (zone_shows/golden-426648c2.edn): each cue played alone, as
   legacy-shows-test plays its shows, and looked at at beats 0, 1.5 and
   7.25, on legacy-shows-test's rig and on that rig with Lasers 2 and 3 off
   (one laser), under five zone maps. record-fixtures! wrote both once, at
   426648c2.

   A change that means such a show to route otherwise adds the entries it
   changes to expected-changes, each with why and what that laser draws
   now; every other entry must stay as recorded. When one doesn't, a
   contact sheet of what the cue draws now goes to
   test-results/zone-shows/<rig>-<map>-<col>-<row>.png, named in the
   failure."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.routing.legacy-shows-test :as legacy]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.contact-sheet :as contact-sheet]))

(def ^:private fixture-dir "test/laser_show/routing/zone_shows/")

(def ^:private show-file "zones.edn")

(def ^:private golden-file "golden-426648c2.edn")

(def map-ids
  "The maps every cue is played under: the three built-ins, then the show's
   own two."
  [:map/left-right :map/odd-even :map/unison :map/custom-1 :map/custom-2])

(def cells
  "The show's cues."
  [[0 0] [1 0] [2 0] [3 0]])

(def rigs
  "The rigs the show is opened on: legacy-shows-test's (Lasers 1-3 in E,
   Laser 2 the split middle, Crowd excluded from All), and that rig with
   Lasers 2 and 3 off, so E is Laser 1 alone."
  {:legacy legacy/rig-state
   :one-laser #(-> (legacy/rig-state)
                   (assoc-in [:projectors :p2 :enabled?] false)
                   (assoc-in [:projectors :p3 :enabled?] false))})


;; The show as 426648c2 made and saved it

(defn- item
  "A preset as the cue editor adds it, with a fixed id, drawing into
   target."
  [preset-id n target]
  (cond-> (assoc (cue-chains/create-preset-instance preset-id)
                 :id (parse-uuid (format "00000000-0000-4000-8000-0000000005%02d" n)))
    target (assoc :target target)))

(defn- pattern
  "A cue's zone pattern as its Pattern chip adds it (style's preset, on the
   cue's clock), with a fixed id and params merged over it."
  [style n params]
  (-> (zone-patterns/preset-instance style :cue)
      (assoc :id (parse-uuid (format "00000000-0000-4000-8000-0000000006%02d" n)))
      (update :params merge params)))

(defn- authored-state
  "The show of §7.0 on legacy-shows-test's rig: in [0 0] a circle in zone
   A, a square in B, a triangle in C and a star in D; in [1 0] a circle in
   A and B at once; in [2 0] a circle in A under Shift's preset (A-D, a
   step a beat); in [3 0] a circle under a step grid over rows A, B and C.
   Quad sends zone C to Center over Left / Right's lanes, and Unison copy
   has Unison's one lane. Zone A is labelled Beams."
  []
  (-> (legacy/rig-state)
      (assoc-in [:chains :cue-chains]
                {[0 0] {:items [(item :circle 0 :zone/a) (item :square 1 :zone/b)
                                (item :triangle 2 :zone/c) (item :star 3 :zone/d)]}
                 [1 0] {:items [(item :circle 4 [:zone/a :zone/b])]}
                 [2 0] {:items [(item :circle 5 :zone/a)]
                        :zone-patterns [(pattern :shift 0 {})]}
                 [3 0] {:items [(item :circle 6 nil)]
                        :zone-patterns [(pattern :steps 1 {:zones [:zone/a :zone/b :zone/c]
                                                           :steps [[:zone/a] [] [:zone/b] [:zone/a :zone/b]
                                                                   [:zone/c] [:zone/a :zone/b :zone/c]]})]}})
      (assoc-in [:chains :effect-chains] {})
      (assoc :zone-maps {:map/custom-1 {:name "Quad" :lanes [:auto/left :auto/right] :overrides {:zone/c :auto/center}}
                         :map/custom-2 {:name "Unison copy" :lanes [:all] :overrides {}}})
      (assoc-in [:zones :labels] {:zone/a "Beams"})
      (assoc-in [:zone-map :active] :map/left-right)))


;; Opening and playing it

(defn fixture-files
  "The show's files, {filename data}, as 426648c2 saved them."
  []
  (edn/read-string (slurp (io/resource (str "laser_show/routing/zone_shows/" show-file)))))

(defn open-on
  "The state after File > Open of files on the rig rig-id names (rigs)."
  [rig-id files]
  (persistent/apply-loaded-project ((get rigs rig-id)) files "zones.zip"))

(defn- under [opened map-id]
  (assoc-in opened [:zone-map :active] map-id))

(defn routes
  "{[rig map cell beat projector] digest} of what every laser draws of each
   of files' cues (legacy-shows-test's play, and its digest with :regions,
   nil when nothing reaches the laser), on each rig and under each map."
  [files]
  (into (sorted-map)
        (for [rig-id (sort (keys rigs))
              :let [opened (open-on rig-id files)]
              map-id map-ids
              cell cells
              [beat {:keys [lasers]}] (legacy/digests (legacy/play (under opened map-id) cell))
              [pid d] lasers]
          [[rig-id map-id cell beat pid] d])))

(defn- write-edn! [file header data]
  (io/make-parents (io/file file))
  (with-open [w (io/writer file)]
    (binding [*out* w
              *print-namespace-maps* false
              *print-length* nil
              *print-level* nil]
      (doseq [line header] (println ";;" line))
      (data))))

(defn record-fixtures!
  "Write zones.edn (authored-state's files, persistent/project-files) and
   golden-426648c2.edn (routes of them). Run once, at 426648c2, before
   anything changed how a zone routes; never again."
  []
  (let [files (persistent/project-files (authored-state))]
    (write-edn! (str fixture-dir show-file)
                ["A show that uses zones, saved by persistent/project-files at 426648c2"
                 "(laser-show.routing.zone-shows-test/record-fixtures!): legacy-shows-test's rig,"
                 "four cues drawing into zones A-D, a Shift and a step grid, two maps of its own"
                 "and zone A labelled Beams."]
                #(pprint/pprint files))
    (write-edn! (str fixture-dir golden-file)
                ["What every laser drew of zones.edn's cues at 426648c2, {[rig map cell beat laser]"
                 "digest} (laser-show.routing.zone-shows-test/record-fixtures!): each frame's"
                 "points, the hash of its numbers in steps of 1/65536 and how many halves it"
                 "draws; nil when nothing reached that laser."]
                #(do (println "{")
                     (doseq [[k d] (routes (edn/read-string (slurp (str fixture-dir show-file))))]
                       (println (pr-str k) (pr-str d)))
                     (println "}")))))

(defn- golden []
  (edn/read-string (slurp (io/resource (str "laser_show/routing/zone_shows/" golden-file)))))

(def ^:private both-halves-rows
  "ZV1 (Q-Z2 B, Q-ZV5 A): the laser whose halves zones A and B are draws
   [1 0]'s circle on A + B, and [3 0]'s step that lights A and B (beat
   1.5), once in each half: 2P + 2 points, 2 halves. On one laser under
   the maps whose A and B are Left and Right or Odd and Even; on the legacy
   rig the split middle, Laser 2, under those that are Left and Right."
  (into {}
        (for [[rig-id pid map-ids now] [[:one-laser :p1 [:map/left-right :map/odd-even :map/custom-1]
                                         {:points 132 :hash -1103803028 :regions 2}]
                                        [:legacy :p2 [:map/left-right :map/custom-1]
                                         {:points 132 :hash -1776470405 :regions 2}]]
              map-id map-ids
              [cell beats] [[[1 0] [0.0 1.5 7.25]] [[3 0] [1.5]]]
              beat beats]
          [[rig-id map-id cell beat pid] {:why :both-halves :now now}])))

(def ^:private past-the-lanes-rows
  "ZV2 (Q-Z1 C, Q-ZV1 A): the zones past a map's lanes go nowhere, so only
   light goes. [0 0]'s triangle (C) and star (D) are dark under Left /
   Right and Odd / Even, its star under Quad (whose override sends C to
   Center), and its square, triangle and star under Unison copy (one lane,
   All, and no Past the lanes). [2 0]'s Shift is dark on D (beat 7.25)
   under all four, and on B (beat 1.5) under Unison copy; [3 0]'s step
   that lights B (7.25) is dark under Unison copy. Unison sends every zone
   to All as before."
  (let [circle {:points 65 :hash -45502775 :regions 0}
        square {:points 65 :hash -1313776259 :regions 0}]
    (merge
     (into {}
           (for [[rig-id map-id pid now] [[:legacy :map/left-right :p1 circle]
                                          [:legacy :map/left-right :p2 {:points 132 :hash -1077078677 :regions 2}]
                                          [:legacy :map/left-right :p3 square]
                                          [:legacy :map/odd-even :p1 circle]
                                          [:legacy :map/odd-even :p2 square]
                                          [:legacy :map/odd-even :p3 circle]
                                          [:legacy :map/custom-1 :p2 {:points 198 :hash -1278437242 :regions 2}]
                                          [:legacy :map/custom-1 :p3 square]
                                          [:legacy :map/custom-2 :p1 circle]
                                          [:legacy :map/custom-2 :p2 circle]
                                          [:legacy :map/custom-2 :p3 circle]
                                          [:one-laser :map/left-right :p1 {:points 132 :hash 201639229 :regions 2}]
                                          [:one-laser :map/odd-even :p1 {:points 132 :hash 201639229 :regions 2}]
                                          [:one-laser :map/custom-1 :p1 {:points 198 :hash 111498948 :regions 2}]
                                          [:one-laser :map/custom-2 :p1 circle]]
                 beat [0.0 1.5 7.25]]
             [[rig-id map-id [0 0] beat pid] {:why :past-the-lanes :now now}]))
     (into {}
           (for [[rig-id map-id cell beat pids] [[:legacy :map/left-right [2 0] 7.25 [:p2 :p3]]
                                                 [:legacy :map/odd-even [2 0] 7.25 [:p2]]
                                                 [:legacy :map/custom-1 [2 0] 7.25 [:p2 :p3]]
                                                 [:legacy :map/custom-2 [2 0] 1.5 [:p1 :p2 :p3]]
                                                 [:legacy :map/custom-2 [2 0] 7.25 [:p1 :p2 :p3]]
                                                 [:legacy :map/custom-2 [3 0] 7.25 [:p1 :p2 :p3]]
                                                 [:one-laser :map/left-right [2 0] 7.25 [:p1]]
                                                 [:one-laser :map/odd-even [2 0] 7.25 [:p1]]
                                                 [:one-laser :map/custom-1 [2 0] 7.25 [:p1]]
                                                 [:one-laser :map/custom-2 [2 0] 1.5 [:p1]]
                                                 [:one-laser :map/custom-2 [2 0] 7.25 [:p1]]
                                                 [:one-laser :map/custom-2 [3 0] 7.25 [:p1]]]
                 pid pids]
             [[rig-id map-id cell beat pid] {:why :past-the-lanes :now nil}])))))

(def expected-changes
  "The golden's entries that a change since 426648c2 means to route
   otherwise: {[rig map cell beat laser] {:why (the change) :now (the
   digest it draws now, nil for nothing)}}, each phase's rows recorded
   from its build once its contact sheets showed the change."
  (merge both-halves-rows past-the-lanes-rows))


;; The tests

(deftest zone-shows-open-as-saved-test
  (let [files (fixture-files)
        content (get files "content.edn")
        opened (open-on :legacy files)]
    (testing "the fixture is the show of §7.0"
      (is (= [:zone/a :zone/b :zone/c :zone/d] (mapv :target (get-in content [:chains :cue-chains [0 0] :items]))))
      (is (= [:zone/a :zone/b :zone/c :zone/d] (get-in content [:chains :cue-chains [2 0] :zone-patterns 0 :params :zones]))
          "426648c2's Shift preset")
      (is (= #{:map/custom-1 :map/custom-2} (set (keys (:zone-maps content)))))
      (is (= {:zone/a "Beams"} (get-in content [:zones :labels])))
      (is (= :map/left-right (get-in files ["project-metadata.edn" :zone-map :active]))))
    (is (false? (get-in opened [:project :dirty?])) "not unsaved")
    (is (empty? (get-in opened [:history :undo-stack])) "no undo step")
    (is (nil? (get-in opened [:ui :notice])) "and no notice")
    (is (= (get-in content [:chains :cue-chains]) (get-in opened [:chains :cue-chains])) "its cues as saved")
    (is (= (:zone-maps content) (:zone-maps opened)) "its zone maps")
    (is (= (:zones content) (:zones opened)) "its zone labels")
    (is (= :map/left-right (get-in opened [:zone-map :active])) "the map it reopens on")
    (is (= files (persistent/project-files opened)) "and saving it again gives the same files")))

(defn- sheet!
  "A contact sheet of what the cue at cell of files draws now on rig-id
   under map-id, for a failure; or why there is none."
  [files rig-id map-id [col row :as cell]]
  (try
    (str " (what the cue draws now: "
         (contact-sheet/cue-sheet! (str "test-results/zone-shows/" (name rig-id) "-" (name map-id) "-" col "-" row ".png")
                                   cell {:state (under (open-on rig-id files) map-id) :beats legacy/beats})
         ")")
    (catch Exception e
      (str " (no contact sheet: " (ex-message e) ")"))))

(deftest zone-shows-route-as-recorded-test
  (let [files (fixture-files)
        expected (golden)
        got (routes files)
        differs? (fn [k] (not= (get expected k) (get got k)))
        unexpected (fn [k] (if (contains? expected-changes k)
                             (not= (get-in expected-changes [k :now]) (get got k))
                             (differs? k)))
        sheets (into {}
                     (for [[rig-id map-id cell] (distinct (map #(subvec % 0 3) (filter unexpected (keys got))))]
                       [[rig-id map-id cell] (sheet! files rig-id map-id cell)]))]
    (is (= (set (keys expected)) (set (keys got))) "every laser, map, cue and beat was recorded")
    (is (empty? (remove #(contains? expected %) (keys expected-changes))) "every expected change names a recorded entry")
    (doseq [[k d] got
            :let [sheet (get sheets (subvec k 0 3))]]
      (if-let [{:keys [why now]} (get expected-changes k)]
        (do (is (differs? k) (str (pr-str k) " was to change (" (name why) ")"))
            (is (= now d) (str (pr-str k) " draws what its row says (" (name why) ")" sheet)))
        (is (= (get expected k) d) (str (pr-str k) " as at 426648c2" sheet))))))
