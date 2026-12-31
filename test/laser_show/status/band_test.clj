(ns laser-show.status.band-test
  "The status band's one state: every row of its table, and what holds for every
   combination of its inputs."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.status.band :as band]
            [laser-show.status.problems :as problems]))

(def ^:private live
  {:running? true :state :streaming :status-text "Streaming to 4 of 4" :errors [] :all-failing? false})
(def ^:private off
  {:running? false :state :stopped :status-text "Not streaming" :errors [] :all-failing? false})
(def ^:private idle
  {:running? true :state :idle :status-text "No projectors enabled" :errors [] :all-failing? false})
(def ^:private failing
  {:running? true :state :error :status-text "Streaming to 3 of 4 · 1 error" :errors ["one"] :all-failing? false})
(def ^:private all-failing
  (assoc failing :status-text "0 of 4 streaming · 4 errors" :all-failing? true))

(def ^:private base
  {:connection live :lasers 4 :enabled 4 :lit 0 :dark nil :locked? false :learn nil :live [] :last-scan nil})

(defn- rows
  [statuses]
  (problems/output-rows {:running? true
                         :statuses statuses
                         :order [:left :balcony]
                         :cards {:left {:name "Stage Left" :host "10.0.0.4" :port 7255}
                                 :balcony {:name "Balcony" :host "balcony-laser.invalid" :port 7255}}}))

(def ^:private lost {:state :error :error "java.net.UnknownHostException: balcony-laser.invalid"
                     :cause {:class "java.net.UnknownHostException" :message "balcony-laser.invalid"}})
(def ^:private low {:state :streaming :low? true :load {:guard-fps 14 :min-fps 20}})

(def ^:private estop {:state :estop :held 0 :chip "E-STOP" :line "E-STOP · hold E-STOP 1 s to clear it"})
(def ^:private blackout {:state :blackout :held 1 :chip "BLACKOUT · 1 cue held" :line "BLACKOUT · 1 cue held · Space brings them back"})
(def ^:private stopped {:state :stopped :held 2 :chip "STOPPED · 2 cues held" :line "STOPPED · 2 cues held"})

(def ^:private to-projectors {:event/type :ui/set-active-tab :tab-id :projectors})
(defn- card [id] {:event/type :ui/reveal-projector :projector-id id})

(deftest band-table-test
  (doseq [[why inputs expected]
          [["first run" {:connection off :lasers 0 :enabled 0}
            [:off :off "LASERS OFF" "No laser yet: Scan finds one, or Add Manual…" to-projectors]]
           ["a laser added and removed since a scan that found one" {:connection off :lasers 0 :enabled 0 :last-scan {:at-ms 0 :found 1}}
            [:off :off "LASERS OFF" "No laser yet: Scan finds one, or Add Manual…" to-projectors]]
           ["none On, Stream on, nothing plays" {:connection idle :enabled 0}
            [:off :off "LASERS OFF" "No laser is On" to-projectors]]
           ["none On, Stream off" {:connection off :enabled 0}
            [:off :off "LASERS OFF" "No laser is On" to-projectors]]
           ["On, with no host" {:connection idle}
            [:off :off "LASERS OFF" "The lasers that are On have no host" to-projectors]]
           ["none On while a cue plays" {:connection idle :enabled 0 :lit 1}
            [:no-output :attention "NO OUTPUT" "A cue plays, but no laser is On" to-projectors]]
           ["no laser while a cue plays" {:connection off :lasers 0 :enabled 0 :lit 1}
            [:no-output :attention "NO OUTPUT" "A cue plays, but there is no laser yet" to-projectors]]
           ["no host while a cue plays" {:connection idle :lit 1}
            [:no-output :attention "NO OUTPUT" "A cue plays, but the lasers that are On have no host" to-projectors]]
           ["Stream off while 2 cues play" {:connection off :lit 2}
            [:no-output :attention "NO OUTPUT" "2 cues play, but Stream is off" nil]]
           ["Stream off, nothing plays" {:connection off}
            [:off :off "LASERS OFF" "Stream is off" nil]]
           ["all streaming" {:lit 1} [:live :live "LIVE" nil nil]]
           ["one failing" {:connection failing :live (rows {:left {:state :streaming} :balcony lost})}
            [:degraded :attention "DEGRADED" "Balcony: can't find balcony-laser.invalid on the network" (card :balcony)]]
           ["all failing" {:connection all-failing :live (rows {:left {:state :error :error "E-stop active"} :balcony lost})}
            [:no-output :fault "NO OUTPUT" "Stage Left: E-stop active (+1)" (card :left)]]
           ["a failure goes before a warning that is earlier in the rig" {:connection failing :live (rows {:left low :balcony lost})}
            [:degraded :attention "DEGRADED" "Balcony: can't find balcony-laser.invalid on the network (+1)" (card :balcony)]]
           ["below its minimum" {:live (rows {:left low})}
            [:degraded :attention "DEGRADED" "Stage Left draws 14 fps (its minimum is 20)" (card :left)]]
           ["Stop holds 2 cues" {:dark stopped} [:held :attention "STOPPED" "2 cues held" nil]]
           ["every laser fails, and Stop holds cues" {:dark stopped :connection all-failing :live (rows {:balcony lost})}
            [:no-output :fault "NO OUTPUT" "Balcony: can't find balcony-laser.invalid on the network" (card :balcony)]]
           ["BLACKOUT" {:dark blackout} [:blackout :dark "BLACKOUT" "1 cue held · Space brings them back" nil]]
           ["E-STOP" {:dark estop :connection off :lit 1} [:estop :dark "E-STOP" "hold E-STOP 1 s to clear it" nil]]
           ["show lock" {:locked? true}
            [:locked :lock "SHOW LOCK" "Edits are refused; playing isn't. Unlock it on Perform" {:event/type :ui/set-active-tab :tab-id :perform}]]
           ["Stream just pressed" {:connection (assoc live :state :starting :status-text "Starting…")}
            [:starting :off "STARTING" nil nil]]
           ["one still starts" {:connection (assoc live :state :mixed)} [:starting :off "STARTING" nil nil]]
           ["Stream just stopped" {:connection (assoc off :state :stopping)} [:starting :off "STOPPING" nil nil]]]]
    (testing why
      (is (= expected ((juxt :state :tone :word :text :action) (band/band (merge base inputs))))))))

(deftest no-laser-yet-says-the-scan-found-none-test
  (let [text (fn [last-scan] (:text (band/band (assoc base :connection off :lasers 0 :enabled 0 :last-scan last-scan))))]
    (is (re-matches #"No laser answered the scan at \d\d:\d\d" (text {:at-ms 0 :found 0})))
    (is (re-matches #"The scan at \d\d:\d\d failed" (text {:at-ms 0 :failed? true :error "boom"})))))

(deftest the-lock-and-a-learn-show-in-every-state-test
  (let [learn {:target {:type :trigger-cue :target [:cue 1]} :slot [1 2] :title nil :learn-id 7 :document-id 8}
        said #(select-keys (band/band (merge base %)) [:state :lock? :learn])]
    (is (= {:state :locked :lock? false :learn nil} (said {:locked? true})) "the word says it")
    (is (= {:state :degraded :lock? true :learn nil} (said {:locked? true :live (rows {:left low})})))
    (is (= {:state :live :lock? false
            :learn {:text "LEARNING · Cue C2 · press a key or pad"
                    :cancel {:event/type :input/cancel-learn :learn-id 7 :document-id 8}}}
           (said {:learn learn})))
    (is (= "LEARNING · Morph · move a fader or knob"
           (:text (:learn (said {:learn (assoc learn :target {:type :macro :slot :slider-2} :slot nil)})))))))

(deftest learn-label-test
  (is (= "Effect D1" (band/learn-label {:type :trigger-effect :target [:fx 1]} [0 3] nil)))
  (is (= "HIT" (band/learn-label {:type :vibe :role :hit} nil nil)))
  (is (= "One More Time" (band/learn-label {:type :trigger-cue :target [:show 1]} nil "One More Time")))
  (is (= "a cue" (band/learn-label {:type :trigger-cue :target [:cue 1]} nil nil)) "placed nowhere"))

(deftest the-tooltip-lists-every-reason-whole-test
  (is (= (str "Balcony: can't find balcony-laser.invalid on the network. Check its host name. (java.net.UnknownHostException: balcony-laser.invalid)\n"
              "Stage Left draws 14 fps (its minimum is 20). Simplify the cue, or lower its minimum.")
         (:tooltip (band/band (assoc base :connection failing :live (rows {:left low :balcony lost})))))))

(def ^:private navigates #{:ui/set-active-tab :ui/reveal-projector})

(defn- holds?
  [{:keys [connection dark locked? live]}
   {:keys [state tone word action count dot lock?]}]
  (and (= (= :estop state) (= estop dark))
       (= (= :blackout state) (= blackout dark))
       (= (= :fault tone) (and (:all-failing? connection) (not (contains? #{estop blackout} dark))))
       (= count (:status-text connection))
       (= dot (:state connection))
       (string? word)
       (or (not= :live state) (= :streaming dot))
       (or (not= :degraded state) (boolean (some (comp #{:output :input :sync} :group) live)))
       (= lock? (and locked? (not= :locked state)))
       (or (nil? action) (contains? navigates (:event/type action)))))

(defn- row [group level]
  {:id [group level] :group group :level level :text "x" :fix nil :raw nil :go (card :a) :actions []})

(def ^:private connections
  (concat (map #(vector (assoc live :state %) []) [:starting :mixed :streaming :idle])
          (map #(vector (assoc off :state %) []) [:stopped :stopping])
          [[failing [(row :output :error)]] [all-failing [(row :output :error)]]]))

(defn- every-input []
  (for [[connection own] connections
        lit [0 1]
        dark [nil estop blackout stopped]
        locked? [true false]
        other [[] [(row :output :warning)] [(row :input :warning)] [(row :sync :warning)] [(row :rig :warning)] [(row :file :error)]]]
    (assoc base :connection connection :lit lit :dark dark :locked? locked? :live (into own other))))

(deftest band-invariants-exhaustive-test
  (is (= 768 (count (every-input))))
  (is (= [] (into [] (comp (remove #(holds? % (band/band %))) (take 3)) (every-input)))))

(deftest dark-words-come-from-dark-test
  (doseq [state [:estop :blackout :stopped]
          [line word text] [["ANY WORD · then · the rest" "ANY WORD" "then · the rest"] ["ALONE" "ALONE" nil]]]
    (is (= [word text] ((juxt :word :text) (band/band (assoc base :dark {:state state :held 1 :line line})))))))
