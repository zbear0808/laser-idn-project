(ns laser-show.input.djlink-adapter-test
  "The beat-link adapter in laser-show.input.djlink: make-listeners' listeners
   fed beat-link's own objects, parsed from packets built per the protocol
   analysis (djlink-packets), and crate-digger's metadata from the test stick.
   It checks the :djlink/status and :djlink/decks the coalescer would send,
   and the positions. No socket and no finder runs."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.djlink.decks :as decks]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.djlink-fixtures :as fx]
            [laser-show.input.djlink-packets :as packets])
  (:import [java.io File]
           [org.deepsymmetry.beatlink BeatListener CdjStatus$TrackSourceSlot DeviceAnnouncementListener
            DeviceUpdateListener LifecycleListener PrecisePositionListener Util]
           [org.deepsymmetry.beatlink.data DataReference SignatureListener SignatureUpdate TrackMetadata
            TrackMetadataListener TrackMetadataUpdate TrackPositionListener]
           [org.deepsymmetry.cratedigger Database]))

(def ^:private now-ms 1000)

(use-fixtures :each
  (fn [t]
    (#'djlink/forget-heard!)
    (try
      (with-redefs-fn {#'djlink/now-ms (constantly now-ms)} t)
      (finally
        (#'djlink/forget-heard!)))))

(def ^:private stick-pdb "test-resources/rekordbox/usb-pdb/PIONEER/rekordbox/export.pdb")

(defn- stick-metadata
  ^TrackMetadata [source-player rekordbox-id]
  (with-open [db (Database. (File. ^String stick-pdb))]
    (TrackMetadata. (DataReference. (int source-player) CdjStatus$TrackSourceSlot/USB_SLOT (int rekordbox-id)) db nil)))

(defn- metadata-update
  ^TrackMetadataUpdate [player metadata]
  (let [ctor (doto (.getDeclaredConstructor TrackMetadataUpdate (into-array Class [Integer/TYPE TrackMetadata]))
               (.setAccessible true))]
    (.newInstance ctor (object-array [(int player) metadata]))))

(defn- adapter-listeners []
  (#'djlink/make-listeners :s1 (fn [_])))

(defn- found! [listeners opts]
  (.deviceFound ^DeviceAnnouncementListener (:device listeners) (packets/->device-announcement opts)))

(defn- lost! [listeners opts]
  (.deviceLost ^DeviceAnnouncementListener (:device listeners) (packets/->device-announcement opts)))

(defn- status! [listeners opts]
  (.received ^DeviceUpdateListener (:status listeners) (packets/->cdj-status opts)))

(defn- mixer! [listeners opts]
  (.received ^DeviceUpdateListener (:status listeners) (packets/->mixer-status opts)))

(defn- beat! [listeners opts]
  (.newBeat ^BeatListener (:beat listeners) (packets/->beat opts)))

(defn- precise! [listeners opts]
  (.positionReported ^PrecisePositionListener (:precise listeners) (packets/->precise-position opts)))

(defn- metadata-from! [listeners player source-player rekordbox-id]
  (.metadataChanged ^TrackMetadataListener (:metadata listeners)
                    (metadata-update player (some->> rekordbox-id (stick-metadata source-player)))))

(defn- metadata! [listeners player rekordbox-id]
  (metadata-from! listeners player player rekordbox-id))

(defn- signature! [listeners player signature]
  (.signatureChanged ^SignatureListener (:signature listeners) (SignatureUpdate. (int player) signature)))

(defn- moved! [listeners player update]
  (.movementChanged ^TrackPositionListener (get-in listeners [:positions player]) update))

(defn- sent []
  (into {} (map (juxt :event/type identity))
        (first (djlink/changes nil @@#'djlink/!snapshot (djlink/positions)))))

(defn- sent-decks []
  (:decks (:djlink/decks (sent))))

(def ^:private demo-track-1
  {:title "Demo Track 1" :artist "Loopmasters" :duration-ms 172000})

(deftest packets-parse-as-the-analysis-says-test
  (testing "CDJ status"
    (let [s (packets/->cdj-status {:player 2 :playing? true :master? true :synced? true :on-air? true
                                   :slot :sd :rekordbox-id 7 :bpm 127.5 :pitch 1.06 :beat 33 :beat-within-bar 3})]
      (is (= [2 "CDJ-3000" true true true true true] [(.getDeviceNumber s) (.getDeviceName s) (.isTrackLoaded s)
                                                      (.isPlaying s) (.isTempoMaster s) (.isSynced s) (.isOnAir s)]))
      (is (= [2 CdjStatus$TrackSourceSlot/SD_SLOT 7] [(.getTrackSourcePlayer s) (.getTrackSourceSlot s) (.getRekordboxId s)]))
      (is (= [12750 33 3] [(.getBpm s) (.getBeatNumber s) (.getBeatWithinBar s)]))
      (is (< (abs (- 1.06 (Util/pitchToMultiplier (.getPitch s)))) 1e-6))
      (is (false? (.isPreNexusCdj s)))
      (is (false? (.isPlayingBackwards s))))
    (let [s (packets/->cdj-status {:player 3})]
      (is (= [true false false false] [(.isTrackLoaded s) (.isPlaying s) (.isTempoMaster s) (.isOnAir s)]) "paused"))
    (let [s (packets/->cdj-status {:player 3 :loaded? false :playing? true})]
      (is (= [false false CdjStatus$TrackSourceSlot/NO_TRACK 0xffff -1]
             [(.isTrackLoaded s) (.isPlaying s) (.getTrackSourceSlot s) (.getBpm s) (.getBeatNumber s)])
          "nothing loaded plays nothing")))
  (testing "beat"
    (let [b (packets/->beat {:player 2 :bpm 120 :pitch 0.97 :beat-within-bar 4})]
      (is (= [2 "CDJ-3000" 12000 4] [(.getDeviceNumber b) (.getDeviceName b) (.getBpm b) (.getBeatWithinBar b)]))
      (is (= [500 1000 500 2000 2500 4000] [(.getNextBeat b) (.getSecondBeat b) (.getNextBar b)
                                            (.getFourthBeat b) (.getSecondBar b) (.getEighthBeat b)]))
      (is (< (abs (- 0.97 (Util/pitchToMultiplier (.getPitch b)))) 1e-6))))
  (testing "mixer status"
    (let [m (packets/->mixer-status {:master? true :bpm 126 :beat-within-bar 2})]
      (is (= [0x21 "DJM-900NXS2" 12600 true 2] [(.getDeviceNumber m) (.getDeviceName m) (.getBpm m)
                                                (.isTempoMaster m) (.getBeatWithinBar m)]))
      (is (= 1.0 (Util/pitchToMultiplier (.getPitch m))))))
  (testing "absolute position"
    (let [p (packets/->precise-position {:player 2 :ms 61234 :track-length-s 200 :pitch 1.0326 :bpm 131.6})]
      (is (= [2 61234 200] [(.getDeviceNumber p) (.getPlaybackPosition p) (.getTrackLength p)]))
      (is (< (abs (- 1.0326 (Util/pitchToMultiplier (.getPitch p)))) 1e-6))
      (is (< (abs (- 131.6 (.getEffectiveTempo p))) 1e-9))))
  (testing "device announcement"
    (let [a (packets/->device-announcement {:player 2 :peers 3})]
      (is (= [2 "CDJ-3000" 3] [(.getDeviceNumber a) (.getDeviceName a) (.getPeerCount a)])))
    (let [a (packets/->device-announcement {:player 0x21 :name "DJM-V10" :mixer? true})]
      (is (= [0x21 "DJM-V10"] [(.getDeviceNumber a) (.getDeviceName a)])))))

(deftest the-fixtures-have-the-adapters-shapes-test
  (testing "djlink-fixtures and the simulated decks stand in for these maps: the same keys"
    (let [status (packets/->cdj-status {:player 2})]
      (is (= (set (keys (fx/status 2))) (set (keys (#'djlink/status->map status)))))
      (is (= (fx/status 2 :source [2 "USB_SLOT" 1]) (#'djlink/status->map status)))
      (is (= (set (keys (fx/strobe-metadata 2))) (set (keys (#'djlink/metadata->map (stick-metadata 2 1)))))
          "and the adapter's metadata names the track it is for")
      (is (= [2 "USB_SLOT" 1] (:source (#'djlink/metadata->map (stick-metadata 2 1))))
          "in the status's :source shape")
      (is (= (set (keys (fx/position)))
             (set (keys (#'djlink/position->map
                         (packets/precise-position-update (packets/->precise-position {:player 2}) status)))))))))

(deftest a-player-on-the-network-becomes-a-deck-test
  (let [l (adapter-listeners)]
    (found! l {:player 2})
    (status! l {:player 2 :rekordbox-id 1})
    (is (= {:event/type :djlink/status :devices [{:number 2 :name "CDJ-3000"}]} (:djlink/status (sent))))
    (is (= {2 {:player 2 :model "CDJ-3000" :loaded? true :track nil :bpm 128.0 :playing? false :on-air? false
               :master? false :started-at nil :caps {:precise? false :metadata? false :beats? false}}}
           (sent-decks))
        "loaded and paused, its metadata not in yet")
    (metadata! l 2 1)
    (is (= {:track demo-track-1 :bpm 128.0 :caps {:precise? false :metadata? true :beats? false}}
           (select-keys (get (sent-decks) 2) [:track :bpm :caps])))
    (testing "playing, on air, the tempo master"
      (status! l {:player 2 :rekordbox-id 1 :playing? true :on-air? true :master? true})
      (is (= {:playing? true :on-air? true :master? true :started-at now-ms}
             (select-keys (get (sent-decks) 2) [:playing? :on-air? :master? :started-at]))))
    (testing "paused again: still master, started-at kept"
      (status! l {:player 2 :rekordbox-id 1 :playing? false :master? true})
      (is (= {:playing? false :on-air? false :master? true :started-at now-ms}
             (select-keys (get (sent-decks) 2) [:playing? :on-air? :master? :started-at]))))))

(defn- deck-bpm []
  (:bpm (get (sent-decks) 2)))

(deftest the-deck-bpm-is-the-tempo-it-plays-at-test
  (let [l (adapter-listeners)
        playing (fn [opts] (status! l (merge {:player 2 :rekordbox-id 1 :playing? true} opts)) (deck-bpm))]
    (is (= 134.6 (playing {:bpm 127.0 :pitch 1.06})) "the status's BPM x pitch, before any metadata: 134.62")
    (metadata! l 2 1)
    (is (= 134.6 (deck-bpm)) "the track's metadata tempo (128) changes nothing")
    (is (= 126.0 (playing {:bpm 140.0 :pitch 0.9})) "a new tempo and pitch")
    (is (= 135.7 (playing {:bpm 128.0 :pitch 1.06 :playing? false})) "paused, it keeps the pitch in effect")
    (testing "nothing known shows nothing"
      (is (nil? (playing {:bpm nil :pitch 1.06})) "an unknown BPM is 0xffff on the wire")
      (is (nil? (playing {:bpm 0 :pitch 1.0})))
      (is (nil? (playing {:bpm 128.0 :pitch 0.0})) "stopped by the fader")
      (is (nil? (playing {:loaded? false}))))
    (testing "a CDJ-3000's position packets leave it alone"
      (playing {:bpm 128.0 :pitch 1.0})
      (precise! l {:player 2 :pitch 1.5 :bpm 192.0})
      (is (= 128.0 (deck-bpm))))))

(deftest a-track-without-a-tempo-has-no-bpm-test
  (let [l (adapter-listeners)]
    (status! l {:player 1 :rekordbox-id 3 :bpm nil})
    (metadata! l 1 3)
    (is (= {:track {:title "HORN" :duration-ms 7000} :bpm nil}
           (select-keys (get (sent-decks) 1) [:track :bpm]))
        "HORN.wav: no artist and tempo 0 on the stick")))

(deftest a-new-track-drops-the-last-ones-metadata-test
  (let [l (adapter-listeners)]
    (status! l {:player 2 :rekordbox-id 1 :playing? true})
    (metadata! l 2 1)
    (signature! l 2 "sig-1")
    (is (= (assoc demo-track-1 :signature "sig-1") (:track (get (sent-decks) 2))))
    (status! l {:player 2 :rekordbox-id 2})
    (is (= {:track nil :playing? false :started-at now-ms}
           (select-keys (get (sent-decks) 2) [:track :playing? :started-at]))
        "another rekordbox id is another track")
    (metadata! l 2 2)
    (is (= {:title "Demo Track 2" :artist "Loopmasters" :duration-ms 128000} (:track (get (sent-decks) 2))))
    (testing "the same id from another slot is another track too"
      (status! l {:player 2 :rekordbox-id 2 :slot :sd})
      (is (nil? (:track (get (sent-decks) 2)))))
    (testing "unloaded, and the metadata gone"
      (metadata! l 2 2)
      (status! l {:player 2 :loaded? false})
      (metadata! l 2 nil)
      (is (= {:loaded? false :track nil :bpm nil :playing? false}
             (select-keys (get (sent-decks) 2) [:loaded? :track :bpm :playing?])))
      (is (nil? (get-in @@#'djlink/!snapshot [:players 2 :metadata]))))))

(deftest metadata-before-the-status-that-loads-it-test
  (testing "an instant double: beat-link's hot cache can deliver the metadata before our status listener runs"
    (let [l (adapter-listeners)]
      (status! l {:player 2 :rekordbox-id 1 :playing? true})
      (metadata! l 2 1)
      (signature! l 2 "sig-1")
      (metadata-from! l 2 3 2)
      (signature! l 2 "sig-2")
      (is (nil? (:track (get (sent-decks) 2))) "not shown against the old track's status")
      (status! l {:player 2 :source-player 3 :rekordbox-id 2})
      (is (= {:title "Demo Track 2" :artist "Loopmasters" :duration-ms 128000 :signature "sig-2"}
             (:track (get (sent-decks) 2)))))))

(deftest a-track-loaded-from-another-player-test
  (let [l (adapter-listeners)]
    (status! l {:player 2 :source-player 3 :rekordbox-id 1})
    (is (= [3 "USB_SLOT" 1] (get-in @@#'djlink/!snapshot [:players 2 :status :source])))))

(deftest beats-and-absolute-positions-are-capabilities-test
  (let [l (adapter-listeners)]
    (status! l {:player 2 :rekordbox-id 1 :playing? true})
    (metadata! l 2 1)
    (beat! l {:player 2 :beat-within-bar 3})
    (is (= {:precise? false :metadata? true :beats? true} (:caps (get (sent-decks) 2))))
    (is (= :beat-estimated (decks/quality (:caps (get (sent-decks) 2)))))
    (precise! l {:player 2 :ms 61234})
    (is (= :exact (decks/quality (:caps (get (sent-decks) 2)))))
    (testing "the mixer's beats make no deck"
      (beat! l {:player 0x21 :name "DJM-900NXS2"})
      (is (= [2] (keys (sent-decks)))))))

(deftest a-mixer-on-the-network-test
  (let [l (adapter-listeners)]
    (status! l {:player 1})
    (is (false? (:mixer? (:djlink/decks (sent)))))
    (found! l {:player 0x21 :name "DJM-900NXS2" :mixer? true})
    (mixer! l {:master? true})
    (is (true? (:mixer? (:djlink/decks (sent)))))
    (is (= [1] (keys (sent-decks))) "a mixer is no deck")
    (is (= [{:number 0x21 :name "DJM-900NXS2"}] (:devices (:djlink/status (sent)))))))

(deftest a-precise-position-becomes-a-position-entry-test
  (let [l (adapter-listeners)
        status (packets/->cdj-status {:player 2 :rekordbox-id 1 :playing? true})
        position (packets/->precise-position {:player 2 :ms 61234 :pitch 1.0326})
        update (packets/precise-position-update position status)]
    (moved! l 2 update)
    (let [entry (get (djlink/positions) 2)]
      (is (= {:ms 61234 :at-ns (.getTimestamp position) :playing? true :reverse? false :precise? true}
             (dissoc entry :pitch)))
      (is (< (abs (- 1.0326 (:pitch entry))) 1e-6) "pitch as a multiplier")
      (is (< (abs (- (+ 61234 (* 1.0326 500)) (decks/position-at entry (+ (.getTimestamp position) 500000000))))
             1e-3)
          "the position moves at the pitch"))
    (testing "paused"
      (moved! l 2 (packets/precise-position-update (packets/->precise-position {:player 2 :ms 70000})
                                                   (packets/->cdj-status {:player 2 :rekordbox-id 1})))
      (is (= {:ms 70000 :playing? false} (select-keys (get (djlink/positions) 2) [:ms :playing?]))))
    (testing "no movement known: the entry goes"
      (moved! l 2 nil)
      (is (nil? (get (djlink/positions) 2))))))

(deftest a-lost-player-takes-its-deck-and-position-test
  (let [l (adapter-listeners)]
    (found! l {:player 2})
    (found! l {:player 3})
    (status! l {:player 2})
    (status! l {:player 3})
    (moved! l 2 (packets/precise-position-update (packets/->precise-position {:player 2})
                                                 (packets/->cdj-status {:player 2})))
    (lost! l {:player 2})
    (is (= [3] (keys (sent-decks))))
    (is (= [{:number 3 :name "CDJ-3000"}] (:devices (:djlink/status (sent)))))
    (is (nil? (get (djlink/positions) 2)))))

(deftest the-virtual-cdj-stopping-is-a-lost-network-test
  (let [requests (atom [])]
    (with-redefs [djlink/submit! (fn [request _] (swap! requests conj request))]
      (.stopped ^LifecycleListener (:lifecycle (adapter-listeners)) nil))
    (is (= [{:op :lost :session :s1}] @requests))))
