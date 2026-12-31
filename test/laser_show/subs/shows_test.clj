(ns laser-show.subs.shows-test
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects.calibration]
   [laser-show.animation.effects.color]
   [laser-show.animation.effects.intensity]
   [laser-show.animation.effects.points]
   [laser-show.animation.effects.shape]
   [laser-show.animation.effects.zone]
   [laser-show.events.handlers :as handlers]
   [laser-show.output.driver]
   [laser-show.subs.shows :as show-subs]
   [laser-show.test-support.grid :as tg]
   [laser-show.test-support.subs :refer [base-state context]]
   [laser-show.timeline.shows :as shows]))

(def ^:private table-ids
  (mapv #(parse-uuid (str "00000000-0000-0000-0000-0000000000a" %)) (range 1 5)))

(defn- table-state
  []
  (let [[a b c d] table-ids
        show (fn [name len & {:as more}]
               (merge {:name name :editor-type :timeline :timeline/tempo-bpm 120.0
                       :items [{:id 1 :track-id 1 :timeline/start 0.0 :timeline/duration len}]}
                      more))]
    (-> base-state
        (assoc-in [:chains :shows] {a (show "Alpha" 128.0 :show/info {:artist "Daft Punk"} :timeline/chase :mtc)
                                    b (show "Bravo" 64.0 :show/info {:artist "deadmau5"})
                                    c (show "Charlie" 32.0 :show/info {:artist "Daft Punk"} :timeline/chase :mtc
                                            :timeline/tc-start 600.0)
                                    d (dissoc (show "Delta" 64.0) :timeline/tempo-bpm)})
        (assoc-in [:timing :bpm] 120.0))))

(deftest visible-show-rows-test
  (let [[a b c d] table-ids
        ctx (context (table-state))
        before (fx/sub-ctx ctx show-subs/visible-show-rows)]
    (is (= [a b c d] (mapv :id before)) "by title, ascending, by default")
    (is (= (fx/sub-ctx ctx show-subs/visible-show-rows) (shows/sort-rows (shows/rows (get-in (table-state) [:chains :shows]))
                                                                    {:column :title :dir :asc} nil)))
    (testing "sorted by title: playback and tempo don't re-run it"
      (let [ctx' (fx/swap-context ctx assoc-in [:playback :active-cues (shows/play-key a)] {:run (random-uuid) :timeline? true})]
        (is (identical? before (fx/sub-ctx ctx' show-subs/visible-show-rows)) "a show starts playing"))
      (let [ctx' (fx/swap-context ctx assoc-in [:timing :bpm] 240.0)]
        (is (identical? before (fx/sub-ctx ctx' show-subs/visible-show-rows)) "the global BPM changes"))
      (let [ctx' (fx/swap-context ctx assoc-in [:ui :shows :selected] #{b})]
        (is (identical? before (fx/sub-ctx ctx' show-subs/visible-show-rows)) "the selection changes")))
    (testing "sorted by duration: the BPM moves the unlocked show"
      (let [by-dur (fx/swap-context ctx assoc-in [:ui :shows :sort] {:column :duration-s :dir :asc})
            rows (fx/sub-ctx by-dur show-subs/visible-show-rows)
            faster (fx/swap-context by-dur assoc-in [:timing :bpm] 480.0)]
        (is (= [c b d a] (mapv :id rows)) "Delta 32 s at 120, after Bravo's 32 s by title")
        (is (not (identical? rows (fx/sub-ctx faster show-subs/visible-show-rows))))
        (is (= [d c b a] (mapv :id (fx/sub-ctx faster show-subs/visible-show-rows))) "Delta 8 s at 480")
        (is (identical? rows (fx/sub-ctx (fx/swap-context by-dur assoc-in [:playback :active-cues (shows/play-key a)] {:run (random-uuid)})
                                         show-subs/visible-show-rows))
            "playback still doesn't")))
    (testing "searching by duration follows the BPM too"
      (let [by-dur (fx/swap-context ctx update-in [:ui :shows] assoc :scope :duration :query "0:32")]
        (is (= [b d] (mapv :id (fx/sub-ctx by-dur show-subs/visible-show-rows))))
        (is (= [b] (mapv :id (fx/sub-ctx (fx/swap-context by-dur assoc-in [:timing :bpm] 60.0) show-subs/visible-show-rows))))))
    (testing "query, scope and sort"
      (is (= [a c] (mapv :id (fx/sub-ctx (fx/swap-context ctx assoc-in [:ui :shows :query] "daft") show-subs/visible-show-rows))))
      (is (= [d c b a] (mapv :id (fx/sub-ctx (fx/swap-context ctx assoc-in [:ui :shows :sort] {:column :title :dir :desc})
                                             show-subs/visible-show-rows))))
      (is (= [] (fx/sub-ctx (fx/swap-context ctx assoc-in [:ui :shows :query] "zzz") show-subs/visible-show-rows))))
    (testing "an edit to a show re-runs it"
      (let [ctx' (fx/swap-context ctx assoc-in [:chains :shows d :name] "Aardvark")]
        (is (= [d a b c] (mapv :id (fx/sub-ctx ctx' show-subs/visible-show-rows))))))
    (testing "show-rows ignores the BPM"
      (let [rows (fx/sub-ctx ctx show-subs/show-rows)]
        (is (identical? rows (fx/sub-ctx (fx/swap-context ctx assoc-in [:timing :bpm] 90.0) show-subs/show-rows)))))
    (testing "the header values and the selection"
      (is (= {:query "" :scope :all :sort {:column :title :dir :asc}} (fx/sub-ctx ctx show-subs/show-table-ui)))
      (is (= #{} (fx/sub-ctx ctx show-subs/show-selection)))
      (is (= #{a} (fx/sub-ctx (fx/swap-context ctx assoc-in [:ui :shows :selected] #{a}) show-subs/show-selection))))))

(deftest show-table-status-test
  (let [[a b c d] table-ids
        ctx (context (table-state))
        status #(fx/sub-ctx % show-subs/show-table-status)]
    (is (= {:total 4 :visible 4 :on-tc 2 :selected-visible 0 :query-problem nil} (status ctx)))
    (let [ctx' (fx/swap-context ctx update-in [:ui :shows] assoc :query "daft" :selected #{a b})]
      (is (= {:total 4 :visible 2 :on-tc 2 :selected-visible 1 :query-problem nil} (status ctx'))
          "b is selected but filtered out"))
    (let [ctx' (fx/swap-context ctx update-in [:ui :shows] assoc :scope :duration :query "5:")]
      (is (= {:total 4 :visible 0 :on-tc 2 :selected-visible 0 :query-problem :unparsed} (status ctx'))))
    (let [ctx' (fx/swap-context ctx update-in [:ui :shows] assoc :scope :bpm :query "120-128" :selected #{c d})]
      (is (= {:total 4 :visible 3 :on-tc 2 :selected-visible 1 :query-problem nil} (status ctx'))
          "the unlocked show has no BPM"))
    (is (= {:total 0 :visible 0 :on-tc 0 :selected-visible 0 :query-problem nil}
           (status (context (assoc-in base-state [:chains :shows] {})))))))

(defn- through-handler
  [ctx event]
  (let [s (fx/sub-val ctx identity)]
    (fx/swap-context ctx (constantly (or (:state (handlers/handle-event (assoc event :state s))) s)))))

(deftest visible-show-rows-ignores-status-and-editing-test
  (let [[_ b] table-ids
        ctx (context (table-state))
        before (fx/sub-ctx ctx show-subs/visible-show-rows)
        editing (through-handler ctx {:event/type :shows/start-edit :show-id b :column :artist})]
    (testing "sorted by title"
      (is (identical? before (fx/sub-ctx (through-handler ctx {:event/type :shows/play :show-id b}) show-subs/visible-show-rows))
          "a show starts")
      (is (= {:show-id b :column :artist :invalid? false} (fx/sub-ctx editing show-subs/show-editing)))
      (let [typed (through-handler editing {:event/type :shows/edit-draft :show-id b :column :artist :text "deadmau5Z"})]
        (is (identical? before (fx/sub-ctx typed show-subs/visible-show-rows)) "a keystroke")
        (is (= (fx/sub-ctx editing show-subs/show-editing) (fx/sub-ctx typed show-subs/show-editing)) "show-editing keeps its value")
        (is (= "deadmau5Z" (fx/sub-ctx typed show-subs/show-edit-draft))))
      (is (identical? before (fx/sub-ctx (through-handler ctx {:event/type :timing/set-bpm :bpm 140.0}) show-subs/visible-show-rows))
          "the tempo"))
    (testing "sorted by duration, the tempo moves the unlocked show"
      (let [by-dur (through-handler ctx {:event/type :shows/set-sort :column :duration-s :dir :asc})
            rows (fx/sub-ctx by-dur show-subs/visible-show-rows)]
        (is (not (identical? rows (fx/sub-ctx (through-handler by-dur {:event/type :timing/set-bpm :bpm 480.0})
                                              show-subs/visible-show-rows))))))))

(deftest show-row-status-test
  (let [[a b c] table-ids
        ctx (context (-> (table-state)
                         (assoc-in [:playback :active-cues (shows/play-key a)] {:run (random-uuid) :timeline? true})
                         (assoc-in [:playback :active-cues (shows/play-key c)] {:chasing? true :timeline? true})))]
    (is (= {a :manual c :timecode} (fx/sub-ctx ctx show-subs/show-row-status)) "grid cues aren't in it")
    (is (nil? (get (fx/sub-ctx ctx show-subs/show-row-status) b)))
    (is (nil? (fx/sub-ctx ctx show-subs/show-editing)))
    (is (= "" (fx/sub-ctx ctx show-subs/show-edit-draft)))))

(deftest show-timecode-problem-test
  (let [[a b c d] (map #(parse-uuid (str "00000000-0000-0000-0000-0000000000f" %)) (range 1 5))
        show (fn [start len & {:as more}]
               (merge {:editor-type :timeline :timeline/tempo-bpm 120.0 :timeline/tc-start start :timeline/tc-fps 25
                       :items [{:id 1 :track-id 1 :timeline/start 0.0 :timeline/duration len}]}
                      more))
        library {a (show 0.0 600.0 :name "A" :timeline/chase :mtc)
                 b (show 299.0 600.0 :name "B")
                 c (dissoc (show 900.0 8.0) :timeline/tempo-bpm)
                 d (show 300.0 600.0 :name "D")}
        ctx (context (assoc-in base-state [:chains :shows] library))
        problem #(fx/sub-ctx %1 show-subs/show-timecode-problem %2)]
    (is (= {:reason :overlap :with a :range {:start 0.0 :end 300.0 :fps 25}} (problem ctx b)) "would overlap A")
    (is (= {:reason :no-bpm} (problem ctx c)))
    (is (nil? (problem ctx d)) "the ends touch")
    (is (nil? (problem ctx a)) "already following: nothing to warn of")
    (is (nil? (problem ctx #uuid "00000000-0000-0000-0000-0000000000ff")) "no such show")
    (let [ctx' (fx/swap-context ctx assoc-in [:chains :shows a :timeline/chase] nil)]
      (is (nil? (problem ctx' b)) "A off: B is free")
      (is (= {:reason :empty} (problem (fx/swap-context ctx' assoc-in [:chains :shows b :items] []) b))))))

(deftest a-show-that-follows-nothing-is-edited-alone-test
  (let [[_ b] table-ids
        ctx (context (table-state))
        row-problems (fn [ctx] (mapv #(fx/sub-ctx ctx show-subs/show-timecode-problem %) table-ids))
        checked (atom [])
        check shows/timecode-problem]
    (with-redefs [shows/timecode-problem (fn [library id] (swap! checked conj id) (check library id))]
      (let [before (row-problems ctx)]
        (is (= table-ids @checked))
        (reset! checked [])
        (is (= before (row-problems (fx/swap-context ctx assoc-in [:chains :shows b :name] "Renamed"))))
        (is (= [b] @checked) "the other rows' problems aren't worked out again")))))

(deftest show-timecode-problem-names-a-start-that-cant-be-read-test
  (let [[a b c] (map #(parse-uuid (str "00000000-0000-0000-0000-0000000000f" %)) (range 5 8))
        show (fn [start & {:as more}]
               (merge {:editor-type :timeline :timeline/tempo-bpm 120.0 :timeline/tc-start start :timeline/tc-fps 25
                       :items [{:id 1 :track-id 1 :timeline/start 0.0 :timeline/duration 8.0}]}
                      more))
        ctx (context (assoc-in base-state [:chains :shows] {a (show "1:00")
                                                            b (show ##NaN :timeline/chase :mtc)
                                                            c (show 0.0 :timeline/chase :mtc)}))
        problem #(fx/sub-ctx ctx show-subs/show-timecode-problem %)]
    (is (= {:reason :bad-start} (problem a)))
    (is (= {:reason :bad-start} (problem b)) "following, and dark: the table says why")
    (is (nil? (problem c)) "following, with a start")))

(def ^:private np-u #uuid "00000000-0000-0000-0000-0000000005b1")

(def ^:private np-v #uuid "00000000-0000-0000-0000-0000000005b2")

(def ^:private np-show
  {:name "One More Time" :editor-type :timeline :show/info {:artist "Daft Punk"}
   :timeline/tempo-bpm 122.7 :timeline/tc-start 3600.0 :timeline/tc-fps 25
   :tracks [] :items [] :timeline/length 656.0})

(defn- np-state [manual intents playing?]
  (-> base-state
      (assoc-in [:chains :shows] {np-u np-show
                                  np-v (assoc np-show :name "Strobe" :show/info {} :timeline/chase :mtc)})
      (assoc-in [:ui :shows :manual] manual)
      (assoc-in [:playback :active-cues] intents)
      (assoc-in [:playback :playing?] playing?)))

(deftest now-playing-examples-test
  (let [r #uuid "00000000-0000-0000-0000-0000000005c1"
        ku (shows/play-key np-u)
        kv (shows/play-key np-v)
        np (fn [manual intents & [playing?]]
             (fx/sub-ctx (context (np-state manual intents (if (some? playing?) playing? true))) show-subs/now-playing))]
    (is (nil? (np nil {})) ":manual nil, no intents: nil")
    (is (= {:show-id np-u :title "One More Time" :artist "Daft Punk"
            :source :manual :state :playing :held? false
            :length 656.0 :bpm 122.7 :approx? false
            :tc-start 3600.0 :fps 25 :loop? false :loop-bars nil}
           (np np-u {ku {:run r}}))
        ":manual u with an intent: the whole shape")
    (is (= :paused (:state (np np-u {ku {:run r :paused? true}}))))
    (is (= {:show-id np-v :source :timecode :state :playing}
           (select-keys (np np-u {kv {:chasing? true :timeline? true}}) [:show-id :source :state]))
        ":manual u ended, timecode drives v")
    (is (= {:show-id np-u :source :manual :state :stopped :held? false}
           (select-keys (np np-u {}) [:show-id :source :state :held?]))
        ":manual u ended, nothing else")
    (is (true? (:held? (np np-u {ku {:run r}} false))) "Stop holds it")
    (testing "the show played by hand wins over timecode while it plays"
      (is (= :manual (:source (np np-u {ku {:run r} kv {:chasing? true}})))))
    (testing "the first show timecode drives, in key-order, when several are"
      (is (= np-u (:show-id (np nil {kv {:chasing? true} ku {:chasing? true}})))))
    (testing "an unlocked show: the global BPM, approximate; untitled; looping"
      (let [s (-> (np-state np-u {ku {:run r}} true)
                  (update-in [:chains :shows np-u] dissoc :timeline/tempo-bpm :name)
                  (assoc-in [:chains :shows np-u :loop] {:enabled? true :start 0.0 :duration 4.0})
                  (assoc-in [:timing :bpm] 128.0))
            whole (assoc-in s [:chains :shows np-u :loop :duration] 656.0)]
        (is (= {:bpm 128.0 :approx? true :title "Untitled" :loop? true :loop-bars "1"}
               (select-keys (fx/sub-ctx (context s) show-subs/now-playing) [:bpm :approx? :title :loop? :loop-bars])))
        (is (nil? (:loop-bars (fx/sub-ctx (context whole) show-subs/now-playing))) "a loop over the whole show names no bars")))
    (testing "a name that isn't text: untitled, no throw"
      (let [s (assoc-in (np-state np-u {ku {:run r}} true) [:chains :shows np-u :name] 42)]
        (is (= "Untitled" (:title (fx/sub-ctx (context s) show-subs/now-playing))))))
    (testing "a locked tempo of ##Inf or 0 is no lock: the global BPM, approximate"
      (doseq [bad [##Inf 0.0]]
        (let [s (-> (np-state np-u {ku {:run r}} true)
                    (assoc-in [:chains :shows np-u :timeline/tempo-bpm] bad)
                    (assoc-in [:timing :bpm] 128.0))]
          (is (= {:bpm 128.0 :approx? true} (select-keys (fx/sub-ctx (context s) show-subs/now-playing) [:bpm :approx?]))
              (pr-str bad)))))
    (testing "a tc-start that isn't a finite number is no timecode start (tc/tc-start): nil"
      (doseq [bad [##NaN ##-Inf "3600"]]
        (let [s (assoc-in (np-state np-u {ku {:run r}} true) [:chains :shows np-u :timeline/tc-start] bad)]
          (is (nil? (:tc-start (fx/sub-ctx (context s) show-subs/now-playing))) (pr-str bad)))))
    (testing "a length that isn't a finite number reads as 0 (shows/length-beats)"
      (doseq [bad [##NaN ##Inf ##-Inf "656"]]
        (let [s (assoc-in (np-state np-u {ku {:run r}} true) [:chains :shows np-u :timeline/length] bad)]
          (is (= 0.0 (:length (fx/sub-ctx (context s) show-subs/now-playing))) (pr-str bad)))))
    (testing ":manual names a show that's gone: nil"
      (is (nil? (np #uuid "00000000-0000-0000-0000-0000000005ff" {})))))
  (testing "a position change inside the intent leaves it identical"
    (let [r #uuid "00000000-0000-0000-0000-0000000005c1"
          ku (shows/play-key np-u)
          ctx (context (np-state np-u {ku {:run r}} true))
          v1 (fx/sub-ctx ctx show-subs/now-playing)
          ctx' (fx/swap-context ctx assoc-in [:playback :active-cues ku :seek] {:id r :beat 4.0})]
      (is (identical? v1 (fx/sub-ctx ctx' show-subs/now-playing))))))

(deftest playing-shows-test
  (let [r #uuid "00000000-0000-0000-0000-0000000005c1"
        ku (shows/play-key np-u)
        kv (shows/play-key np-v)
        ps #(fx/sub-ctx (context %) show-subs/playing-shows)]
    (is (= [{:show-id np-u :title "One More Time"} {:show-id np-v :title "Strobe"}]
           (ps (np-state nil {kv {:chasing? true} ku {:run r} (tg/ck 0 0) {:run r}} true)))
        "shows only, in key-order")
    (is (= [] (ps (np-state nil {ku {:run r}} false))) "none while Stop holds them")
    (is (= [] (ps (np-state nil {} true))))))

(def ^:private cdj-a #uuid "00000000-0000-0000-0000-0000000006a1")

(def ^:private cdj-b #uuid "00000000-0000-0000-0000-0000000006a2")

(def ^:private cdj-c #uuid "00000000-0000-0000-0000-0000000006a3")

(defn- cdj-state
  []
  (-> base-state
      (assoc-in [:chains :shows] {cdj-a (assoc np-show :name "Strobe" :timeline/chase :djlink
                                               :show/track {:title "Strobe" :artist "deadmau5" :isrc "X"}
                                               :show/anchor-ms 120.0)
                                  cdj-b (-> np-show (assoc :name "Bare" :timeline/chase :djlink)
                                            (dissoc :timeline/tempo-bpm))
                                  cdj-c (assoc np-show :name "TC" :timeline/chase :mtc)})
      (assoc-in [:backend :djlink] {:state :online
                                    :decks {2 {:show-id cdj-a :playing? true :master? true}
                                            3 {:show-id cdj-b :playing? true}}
                                    :driving 2})))

(deftest show-sync-and-cdj-deck-test
  (let [ctx (context (cdj-state))]
    (is (= {:player 2 :show-id cdj-a :playing? true} (fx/sub-ctx ctx show-subs/djlink-driving)))
    (is (= [:djlink :djlink :mtc] (mapv #(fx/sub-ctx ctx show-subs/show-sync %) [cdj-a cdj-b cdj-c])))
    (is (= 2 (fx/sub-ctx ctx show-subs/show-cdj-deck cdj-a)) "the driving deck plays a's track")
    (is (nil? (fx/sub-ctx ctx show-subs/show-cdj-deck cdj-b)) "deck 3 has b loaded, but doesn't drive")
    (testing "the deck's show is no CDJ show (switched to Off): no deck"
      (is (nil? (fx/sub-ctx (fx/swap-context ctx update-in [:chains :shows cdj-a] dissoc :timeline/chase)
                            show-subs/show-cdj-deck cdj-a))))
    (testing "nobody drives"
      (let [ctx' (fx/swap-context ctx assoc-in [:backend :djlink :driving] nil)]
        (is (nil? (fx/sub-ctx ctx' show-subs/djlink-driving)))
        (is (nil? (fx/sub-ctx ctx' show-subs/show-cdj-deck cdj-a)))))
    (testing "a deck change that isn't the driving deck's show keeps the value"
      (let [v (fx/sub-ctx ctx show-subs/djlink-driving)
            ctx' (fx/swap-context ctx update-in [:backend :djlink :decks] assoc-in [3 :playing?] false)
            ctx'' (fx/swap-context ctx' assoc-in [:backend :djlink :decks 2 :on-air?] true)]
        (is (identical? v (fx/sub-ctx ctx' show-subs/djlink-driving)))
        (is (= v (fx/sub-ctx ctx'' show-subs/djlink-driving)))))))

(deftest show-cdj-problem-test
  (let [ctx (context (cdj-state))
        problem #(fx/sub-ctx %1 show-subs/show-cdj-problem %2)]
    (is (nil? (problem ctx cdj-a)) "a track and a tempo")
    (is (= {:reason :no-track} (problem ctx cdj-b)) "the track comes first")
    (is (= {:reason :no-bpm}
           (problem (fx/swap-context ctx assoc-in [:chains :shows cdj-b :show/track] {:title "Bare"}) cdj-b)))
    (is (nil? (problem ctx cdj-c)) "a timecode show: the timecode problem's to say")
    (is (nil? (problem ctx #uuid "00000000-0000-0000-0000-0000000006ff")) "no such show")))

(deftest show-alignment-test
  (let [ctx (context (cdj-state))
        align #(fx/sub-ctx %1 show-subs/show-alignment %2)]
    (is (= {:anchor-ms 120.0 :track {:title "Strobe" :artist "deadmau5"} :bpm 122.7} (align ctx cdj-a))
        "the track as title and artist only")
    (is (= {:anchor-ms 0.0 :track nil :bpm nil} (align ctx cdj-b)) "no anchor: 0; no track; no tempo")
    (is (nil? (align ctx #uuid "00000000-0000-0000-0000-0000000006ff")))
    (testing "an edit to another show, or to a's clips, keeps a's value"
      (let [v (align ctx cdj-a)]
        (is (identical? v (align (fx/swap-context ctx assoc-in [:chains :shows cdj-b :name] "X") cdj-a)))
        (is (identical? v (align (fx/swap-context ctx assoc-in [:chains :shows cdj-a :items] [{:id 9}]) cdj-a)))))
    (testing "a nudge changes it"
      (is (= 130.0 (:anchor-ms (align (fx/swap-context ctx assoc-in [:chains :shows cdj-a :show/anchor-ms] 130.0)
                                      cdj-a)))))
    (testing "an anchor that isn't finite reads as none"
      (doseq [bad [##NaN ##Inf]]
        (is (= 0.0 (:anchor-ms (align (fx/swap-context ctx assoc-in [:chains :shows cdj-a :show/anchor-ms] bad)
                                      cdj-a)))
            (pr-str bad))))))

(deftest now-playing-cdj-test
  (let [ctx (context (cdj-state))
        np #(select-keys (fx/sub-ctx % show-subs/now-playing) [:show-id :source :state :deck :title])]
    (is (= {:show-id cdj-a :source :djlink :state :playing :deck 2 :title "Strobe"} (np ctx))
        "the driving deck's CDJ show, before any intent")
    (testing "a CDJ show a chase drives while the driving deck says nothing of it: no deck"
      (let [ctx' (-> ctx
                     (fx/swap-context assoc-in [:backend :djlink :driving] nil)
                     (fx/swap-context assoc-in [:playback :active-cues (shows/play-key cdj-b)] {:chasing? true :timeline? true}))]
        (is (= {:show-id cdj-b :source :djlink :state :playing :deck nil :title "Bare"} (np ctx')))))
    (testing "a timecode show stays :timecode, without :deck"
      (let [s (-> (cdj-state)
                  (assoc-in [:backend :djlink :driving] nil)
                  (assoc-in [:playback :active-cues (shows/play-key cdj-c)] {:chasing? true :timeline? true}))
            v (fx/sub-ctx (context s) show-subs/now-playing)]
        (is (= :timecode (:source v)))
        (is (not (contains? v :deck)))))
    (testing "the show played by hand still wins while it plays"
      (let [s (-> (cdj-state)
                  (assoc-in [:ui :shows :manual] cdj-c)
                  (assoc-in [:playback :active-cues (shows/play-key cdj-c)] {:run (random-uuid)}))]
        (is (= :manual (:source (fx/sub-ctx (context s) show-subs/now-playing))))))
    (testing "a deck change elsewhere leaves it identical"
      (let [v (fx/sub-ctx ctx show-subs/now-playing)]
        (is (identical? v (fx/sub-ctx (fx/swap-context ctx assoc-in [:backend :djlink :decks 3 :playing?] false)
                                      show-subs/now-playing)))))))

(deftest show-timecode-problem-names-every-problem-of-a-follower-test
  (let [[a b c] (map #(parse-uuid (str "00000000-0000-0000-0000-0000000000e" %)) (range 1 4))
        show (fn [start & {:as more}]
               (merge {:editor-type :timeline :timeline/tempo-bpm 120.0 :timeline/tc-start start :timeline/tc-fps 25
                       :timeline/chase :mtc
                       :items [{:id 1 :track-id 1 :timeline/start 0.0 :timeline/duration 600.0}]}
                      more))
        ctx (context (assoc-in base-state [:chains :shows]
                               {a (show 0.0 :name "A")
                                b (show 100.0 :name "B")
                                c (dissoc (show 900.0) :timeline/tempo-bpm)}))
        problem #(fx/sub-ctx ctx show-subs/show-timecode-problem %)]
    (is (= :no-bpm (:reason (problem c))) "a follower a file left with no tempo")
    (is (= #{:overlap} (set (map (comp :reason problem) [a b]))) "two followers a file left overlapping: one is named")))
