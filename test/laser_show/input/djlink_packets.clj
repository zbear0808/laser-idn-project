(ns laser-show.input.djlink-packets
  "Pro DJ Link packets built byte by byte from Deep Symmetry's analysis
   (https://djl-analysis.deepsymmetry.org/), for tests that parse them with
   beat-link's own constructors, with no socket or CDJ. A builder takes a map
   over its defaults and returns a DatagramPacket from loopback; pitch is a
   multiplier (1.06 is +6 %), BPM beats a minute."
  (:import [java.net DatagramPacket InetAddress]
           [java.nio.charset StandardCharsets]
           [org.deepsymmetry.beatlink Beat CdjStatus DeviceAnnouncement MixerStatus PrecisePosition Util]
           [org.deepsymmetry.beatlink.data TrackPositionUpdate]))

(def ^:private magic [0x51 0x73 0x70 0x74 0x31 0x57 0x6d 0x4a 0x4f 0x4c]) ; Pro DJ Link Packet Types: the ten bytes every packet starts with

(def ^:private kind-offset 0x0a) ; Pro DJ Link Packet Types: the kind follows the ten bytes
(def ^:private status-name-offset 0x0b) ; Pro DJ Link Beat Packets: the name begins at byte 0b
(def ^:private announce-name-offset 0x0c) ; Pro DJ Link CDJ Startup: the name follows a 00 at byte 0b
(def ^:private name-length 20) ; Pro DJ Link CDJ Startup: Device Name fills bytes 0c-1f, padded with 00
(def ^:private after-name 0x01) ; Pro DJ Link Beat Packets: as always, the byte after the name is 01
(def ^:private subtype-00 0x00) ; Pro DJ Link Beat Packets: subtype 00, the Device Number then lenr
(def ^:private subtype-offset 0x20) ; Pro DJ Link Beat Packets: the subtype at byte 20 follows the 01 after the name
(def ^:private device-offset 0x21) ; Pro DJ Link Beat Packets: Device Number D at byte 21
(def ^:private lenr-offset 0x22) ; Pro DJ Link Beat Packets: lenr at 22-23 counts the bytes after it
(def ^:private no-pitch 0x100000) ; Pro DJ Link Beat Packets: 00100000 is a pitch adjustment of 0 %

(def ^:private cdj-status-kind 0x0a) ; Pro DJ Link Packet Types: port 50002 kind 0a, CDJ Status
(def ^:private cdj-status-length 0xd4) ; Pro DJ Link CDJ Status Packets: Nexus players send d4 bytes
(def ^:private cdj-subtype 0x03) ; Pro DJ Link CDJ Status Packets: subtype 03 at byte 20
(def ^:private cdj-device-copy 0x24) ; Pro DJ Link CDJ Status Packets: D at bytes 21 and 24
(def ^:private cdj-fixed-one 0x26) ; Pro DJ Link CDJ Status Packets: byte 26 is 01
(def ^:private cdj-activity 0x27) ; Pro DJ Link CDJ Status Packets: A at byte 27, 01 when playing
(def ^:private cdj-source-player 0x28) ; Pro DJ Link CDJ Status Packets: Dr at byte 28, the track's source player
(def ^:private cdj-slot 0x29) ; Pro DJ Link CDJ Status Packets: Sr at byte 29, the slot the track was loaded from
(def ^:private cdj-track-type 0x2a) ; Pro DJ Link CDJ Status Packets: Tr at byte 2a, 01 a rekordbox track
(def ^:private cdj-rekordbox-id 0x2c) ; Pro DJ Link CDJ Status Packets: rekordbox at bytes 2c-2f
(def ^:private cdj-play-state-1 0x7b) ; Pro DJ Link CDJ Status Packets: P1 at byte 7b
(def ^:private cdj-flags 0x89) ; Pro DJ Link CDJ Status Packets: F at byte 89
(def ^:private cdj-play-state-2 0x8b) ; Pro DJ Link CDJ Status Packets: P2 at byte 8b, 7a playing, 7e stopped
(def ^:private cdj-pitches [0x8c 0x98 0xc0 0xc4]) ; Pro DJ Link CDJ Status Packets: Pitch1 to Pitch4 at 8c, 98, c0 and c4
(def ^:private cdj-master-valid 0x90) ; Pro DJ Link CDJ Status Packets: Mv at 90-91, 8000 with a rekordbox track, 7fff with none
(def ^:private cdj-bpm 0x92) ; Pro DJ Link CDJ Status Packets: BPM at 92-93, a hundred times the track's BPM, ffff with none
(def ^:private cdj-play-state-3 0x9d) ; Pro DJ Link CDJ Status Packets: P3 at byte 9d, 0d forward in CDJ mode, 01 paused
(def ^:private cdj-master-meaningful 0x9e) ; Pro DJ Link CDJ Status Packets: Mm at byte 9e, 01 for a master playing a rekordbox track
(def ^:private cdj-master-handoff 0x9f) ; Pro DJ Link CDJ Status Packets: Mh at byte 9f, normally ff
(def ^:private cdj-beat 0xa0) ; Pro DJ Link CDJ Status Packets: Beat at a0-a3, ffffffff without a rekordbox track
(def ^:private cdj-beat-within-bar 0xa6) ; Pro DJ Link CDJ Status Packets: Bb at byte a6, 1 to 4, 0 without a rekordbox track
(def ^:private cdj-nexus 0xcc) ; Pro DJ Link CDJ Status Packets: nx at byte cc, 1f for the CDJ-3000

(def ^:private flag-always 0x84) ; Pro DJ Link CDJ Status Packets: bits 7 and 2 of F are 1
(def ^:private flag-play 0x40) ; Pro DJ Link CDJ Status Packets: bit 6 of F, Play
(def ^:private flag-master 0x20) ; Pro DJ Link CDJ Status Packets: bit 5 of F, Master
(def ^:private flag-sync 0x10) ; Pro DJ Link CDJ Status Packets: bit 4 of F, Sync
(def ^:private flag-on-air 0x08) ; Pro DJ Link CDJ Status Packets: bit 3 of F, On-Air

(def ^:private play-state-1 {:no-track 0x00 :playing 0x03 :paused 0x05}) ; Pro DJ Link CDJ Status Packets: Known P1 values
(def ^:private slots {:none 0x00 :cd 0x01 :sd 0x02 :usb 0x03 :collection 0x04}) ; Pro DJ Link CDJ Status Packets: Known Sr values

(def ^:private beat-kind 0x28) ; Pro DJ Link Packet Types: port 50001 kind 28, Beat
(def ^:private beat-length 0x60) ; Pro DJ Link Beat Packets: beat packets are 60 bytes
(def ^:private beat-next-offsets [0x24 0x28 0x2c 0x30 0x34 0x38]) ; Pro DJ Link Beat Packets: nextBeat, 2ndBeat, nextBar, 4thBeat, 2ndBar, 8thBeat
(def ^:private beat-unused 0x3c) ; Pro DJ Link Beat Packets: bytes 3c-53 are ff
(def ^:private beat-unused-length 0x18) ; Pro DJ Link Beat Packets: bytes 3c-53 are ff
(def ^:private beat-pitch 0x54) ; Pro DJ Link Beat Packets: Pitch at 54-57
(def ^:private beat-bpm 0x5a) ; Pro DJ Link Beat Packets: BPM at 5a-5b
(def ^:private beat-bb 0x5c) ; Pro DJ Link Beat Packets: Bb at byte 5c
(def ^:private beat-device-copy 0x5f) ; Pro DJ Link Beat Packets: a copy of D at byte 5f

(def ^:private mixer-kind 0x29) ; Pro DJ Link Packet Types: port 50002 kind 29, Mixer Status
(def ^:private mixer-length 0x38) ; Pro DJ Link Mixer Status Packets: mixer status packets are 38 bytes
(def ^:private mixer-device-copy 0x24) ; Pro DJ Link Mixer Status Packets: the mixer's D at bytes 21 and 24
(def ^:private mixer-flags 0x27) ; Pro DJ Link Mixer Status Packets: the mixer's F at byte 27, f0 as tempo master, d0 not
(def ^:private mixer-pitches [0x28 0x30]) ; Pro DJ Link Mixer Status Packets: the mixer's pitch at 28-2b and 30-33, always 0 %
(def ^:private mixer-bpm-valid 0x2c) ; Pro DJ Link Mixer Status Packets: 80 00 at 2c-2d before the mixer's BPM
(def ^:private mixer-bpm 0x2e) ; Pro DJ Link Mixer Status Packets: the mixer's BPM at 2e-2f
(def ^:private mixer-master-handoff 0x36) ; Pro DJ Link Mixer Status Packets: the mixer's Mh at byte 36
(def ^:private mixer-beat-within-bar 0x37) ; Pro DJ Link Mixer Status Packets: the mixer's Bb at byte 37
(def ^:private djm-number 0x21) ; Pro DJ Link Mixer Status Packets: a DJM-2000 nexus as the only mixer is device 21

(def ^:private precise-kind 0x0b) ; Pro DJ Link Packet Types: port 50001 kind 0b, Absolute Position
(def ^:private precise-length 0x3c) ; Pro DJ Link Absolute Position Packets: lenr and 38 bytes after it
(def ^:private precise-after-name 0x02) ; Pro DJ Link Absolute Position Packets: 02, not 01, after the name
(def ^:private precise-track-length 0x24) ; Pro DJ Link Absolute Position Packets: TrackLength at 24-27, in whole seconds
(def ^:private precise-playhead 0x28) ; Pro DJ Link Absolute Position Packets: Playhead at 28-2b, in ms
(def ^:private precise-pitch 0x2c) ; Pro DJ Link Absolute Position Packets: Pitch at 2c-2f, signed, the pitch slider's percent times 100
(def ^:private precise-bpm 0x38) ; Pro DJ Link Absolute Position Packets: BPM at 38-3b, the effective tempo times 10

(def ^:private keep-alive-kind 0x06) ; Pro DJ Link Packet Types: port 50000 kind 06, Device keep-alive
(def ^:private keep-alive-length 0x36) ; Pro DJ Link CDJ Startup: keep-alive packets are 36 bytes
(def ^:private keep-alive-subtype 0x02) ; Pro DJ Link CDJ Startup: 01 02 after the name, then lenp
(def ^:private keep-alive-device 0x24) ; Pro DJ Link CDJ Startup: D at byte 24
(def ^:private keep-alive-device-type 0x25) ; Pro DJ Link CDJ Startup: byte 25 is 01 for a CDJ, 02 for a mixer
(def ^:private keep-alive-mac 0x26) ; Pro DJ Link CDJ Startup: MAC address at 26-2b
(def ^:private keep-alive-ip 0x2c) ; Pro DJ Link CDJ Startup: IP address at 2c-2f
(def ^:private keep-alive-peers 0x30) ; Pro DJ Link CDJ Startup: p at byte 30, the devices seen
(def ^:private keep-alive-device-type-copy 0x34) ; Pro DJ Link CDJ Startup: byte 34 repeats 01 or 02

(defn- put-bytes!
  [^bytes buf offset xs]
  (doseq [[i x] (map-indexed vector xs)]
    (aset-byte buf (+ (long offset) (long i)) (unchecked-byte x)))
  buf)

(defn- put-number!
  [^bytes buf offset width n]
  (put-bytes! buf offset (for [i (range (dec (long width)) -1 -1)]
                           (bit-and 0xff (bit-shift-right (long n) (* 8 (long i)))))))

(defn- put-name!
  [^bytes buf offset ^String device-name]
  (let [b (.getBytes device-name StandardCharsets/US_ASCII)]
    (put-bytes! buf offset (take name-length b))))

(def ^:private announce-port 50000) ; Pro DJ Link Packet Types: Port 50000 Packets
(def ^:private beat-port 50001) ; Pro DJ Link Packet Types: Port 50001 Packets
(def ^:private status-port 50002) ; Pro DJ Link Packet Types: Port 50002 Packets

(defn- packet
  [^bytes buf port]
  (DatagramPacket. buf (alength buf) (InetAddress/getLoopbackAddress) (int port)))

(defn- status-header!
  [length kind after-name subtype device device-name]
  (doto (byte-array length)
    (put-bytes! 0 magic)
    (put-bytes! kind-offset [kind])
    (put-name! status-name-offset device-name)
    (put-bytes! (+ status-name-offset name-length) [after-name])
    (put-bytes! subtype-offset [subtype])
    (put-bytes! device-offset [device])
    (put-number! lenr-offset 2 (- (long length) (+ lenr-offset 2)))))

(defn- raw-pitch
  [multiplier]
  (Math/round (* (double multiplier) no-pitch)))

(defn- raw-bpm
  [bpm]
  (Math/round (* 100.0 (double bpm))))

(def cdj-defaults
  "What a cdj-status packet says unless its opts say otherwise."
  {:player 1 :name "CDJ-3000" :loaded? true :playing? false :master? false :synced? false :on-air? false
   :slot :usb :rekordbox-id 1 :bpm 128.0 :pitch 1.0 :beat 1 :beat-within-bar 1})

(defn cdj-status
  "A CDJ's status packet (port 50002, 0xd4 bytes) for CdjStatus, over
   cdj-defaults and :source-player (the player); :slot is :usb, :sd, :cd or
   :collection. Unloaded (:loaded? false), it has no track, BPM or beat."
  [opts]
  (let [opts (merge cdj-defaults opts)
        {:keys [player name loaded? playing? master? synced? on-air? slot source-player rekordbox-id
                bpm pitch beat beat-within-bar]}
        (merge {:source-player (:player opts)} opts)
        playing? (and loaded? playing?)
        flags (cond-> flag-always
                playing? (bit-or flag-play)
                master? (bit-or flag-master)
                synced? (bit-or flag-sync)
                on-air? (bit-or flag-on-air))
        buf (status-header! cdj-status-length cdj-status-kind after-name cdj-subtype player name)]
    (put-bytes! buf cdj-device-copy [player])
    (put-bytes! buf cdj-fixed-one [0x01])
    (put-bytes! buf cdj-activity [(if playing? 1 0)])
    (put-bytes! buf cdj-flags [flags])
    (put-bytes! buf cdj-play-state-2 [(if playing? 0x7a 0x7e)])
    (doseq [offset cdj-pitches]
      (put-number! buf offset 4 (raw-pitch pitch)))
    (put-bytes! buf cdj-master-handoff [0xff])
    (put-bytes! buf cdj-nexus [0x1f])
    (if loaded?
      (doto buf
        (put-bytes! cdj-source-player [source-player])
        (put-bytes! cdj-slot [(slots slot)])
        (put-bytes! cdj-track-type [0x01])
        (put-number! cdj-rekordbox-id 4 rekordbox-id)
        (put-bytes! cdj-play-state-1 [(play-state-1 (if playing? :playing :paused))])
        (put-number! cdj-master-valid 2 0x8000)
        (put-number! cdj-bpm 2 (raw-bpm bpm))
        (put-bytes! cdj-play-state-3 [(if playing? 0x0d 0x01)])
        (put-bytes! cdj-master-meaningful [(if master? 1 0)])
        (put-number! cdj-beat 4 beat)
        (put-bytes! cdj-beat-within-bar [beat-within-bar]))
      (doto buf
        (put-bytes! cdj-track-type [0x00])
        (put-bytes! cdj-play-state-1 [(play-state-1 :no-track)])
        (put-number! cdj-master-valid 2 0x7fff)
        (put-number! cdj-bpm 2 0xffff)
        (put-number! cdj-beat 4 0xffffffff)))
    (packet buf status-port)))

(def ^:private beat-defaults
  {:player 1 :name "CDJ-3000" :bpm 128.0 :pitch 1.0 :beat-within-bar 1})

(defn beat
  "A beat packet (port 50001, 0x60 bytes) for Beat: over {:player 1
   :name \"CDJ-3000\" :bpm 128.0 :pitch 1.0 :beat-within-bar 1}; the
   upcoming beats and bars are spaced at bpm, 4 beats a bar."
  [opts]
  (let [{:keys [player name bpm pitch beat-within-bar]} (merge beat-defaults opts)
        beat-ms (/ 60000.0 (double bpm))
        to-bar (- 5 (long beat-within-bar))
        buf (status-header! beat-length beat-kind after-name subtype-00 player name)]
    (doseq [[offset beats] (map vector beat-next-offsets [1 2 to-bar 4 (+ to-bar 4) 8])]
      (put-number! buf offset 4 (Math/round (* beat-ms (long beats)))))
    (put-bytes! buf beat-unused (repeat beat-unused-length 0xff))
    (put-number! buf beat-pitch 4 (raw-pitch pitch))
    (put-number! buf beat-bpm 2 (raw-bpm bpm))
    (put-bytes! buf beat-bb [beat-within-bar])
    (put-bytes! buf beat-device-copy [player])
    (packet buf beat-port)))

(def ^:private mixer-defaults
  {:player djm-number :name "DJM-900NXS2" :bpm 128.0 :master? false :beat-within-bar 1})

(defn mixer-status
  "A mixer's status packet (port 50002, 0x38 bytes) for MixerStatus: over
   {:player 0x21 :name \"DJM-900NXS2\" :bpm 128.0 :master? false
   :beat-within-bar 1}."
  [opts]
  (let [{:keys [player name bpm master? beat-within-bar]} (merge mixer-defaults opts)
        buf (status-header! mixer-length mixer-kind after-name subtype-00 player name)]
    (put-bytes! buf mixer-device-copy [player])
    (put-bytes! buf mixer-flags [(if master? 0xf0 0xd0)])
    (doseq [offset mixer-pitches]
      (put-number! buf offset 4 no-pitch))
    (put-bytes! buf mixer-bpm-valid [0x80 0x00])
    (put-number! buf mixer-bpm 2 (raw-bpm bpm))
    (put-bytes! buf mixer-master-handoff [0xff])
    (put-bytes! buf mixer-beat-within-bar [beat-within-bar])
    (packet buf status-port)))

(def ^:private precise-defaults
  {:player 1 :name "CDJ-3000" :track-length-s 172 :ms 0 :pitch 1.0 :bpm 128.0})

(defn precise-position
  "An absolute position packet (port 50001, 0x3c bytes) for PrecisePosition:
   over {:player 1 :name \"CDJ-3000\" :track-length-s 172 :ms 0 :pitch 1.0
   :bpm 128.0}, bpm the effective tempo."
  [opts]
  (let [{:keys [player name track-length-s ms pitch bpm]} (merge precise-defaults opts)
        buf (status-header! precise-length precise-kind precise-after-name subtype-00 player name)]
    (put-number! buf precise-track-length 4 track-length-s)
    (put-number! buf precise-playhead 4 ms)
    (put-number! buf precise-pitch 4 (Math/round (* 10000.0 (- (double pitch) 1.0))))
    (put-number! buf precise-bpm 4 (Math/round (* 10.0 (double bpm))))
    (packet buf beat-port)))

(def ^:private announcement-defaults
  {:player 1 :name "CDJ-3000" :mixer? false :mac [0x00 0xe0 0x36 0x00 0x00 0x01] :ip [127 0 0 1] :peers 2})

(defn device-announcement
  "A device's keep-alive packet (port 50000, 0x36 bytes) for
   DeviceAnnouncement: over {:player 1 :name \"CDJ-3000\" :mixer? false
   :mac [6 bytes] :ip [4 bytes] :peers 2}."
  [opts]
  (let [{:keys [player name mixer? mac ip peers]} (merge announcement-defaults opts)
        device-type (if mixer? 0x02 0x01)]
    (packet (doto (byte-array keep-alive-length)
              (put-bytes! 0 magic)
              (put-bytes! kind-offset [keep-alive-kind 0x00])
              (put-name! announce-name-offset name)
              (put-bytes! (+ announce-name-offset name-length) [after-name keep-alive-subtype])
              (put-number! (+ announce-name-offset name-length 2) 2 keep-alive-length)
              (put-bytes! keep-alive-device [player])
              (put-bytes! keep-alive-device-type [device-type])
              (put-bytes! keep-alive-mac mac)
              (put-bytes! keep-alive-ip ip)
              (put-bytes! keep-alive-peers [peers])
              (put-bytes! keep-alive-device-type-copy [device-type]))
            announce-port)))

(defn ->cdj-status
  "beat-link's CdjStatus of opts' packet (cdj-status)."
  ^CdjStatus [opts]
  (CdjStatus. (cdj-status opts)))

(defn ->beat
  "beat-link's Beat of opts' packet (beat)."
  ^Beat [opts]
  (Beat. (beat opts)))

(defn ->mixer-status
  "beat-link's MixerStatus of opts' packet (mixer-status)."
  ^MixerStatus [opts]
  (MixerStatus. (mixer-status opts)))

(defn ->precise-position
  "beat-link's PrecisePosition of opts' packet (precise-position)."
  ^PrecisePosition [opts]
  (PrecisePosition. (precise-position opts)))

(defn ->device-announcement
  "beat-link's DeviceAnnouncement of opts' packet (device-announcement)."
  ^DeviceAnnouncement [opts]
  (DeviceAnnouncement. (device-announcement opts)))

(defn precise-position-update
  "The TrackPositionUpdate beat-link 8.0.0's TimeFinder makes of a
   PrecisePosition when status is the player's latest CdjStatus and no beat
   grid is known (TimeFinder's precise position listener, read with javap)."
  ^TrackPositionUpdate [^PrecisePosition position ^CdjStatus status]
  (TrackPositionUpdate. (.getTimestamp position) (long (.getPlaybackPosition position)) (int 0) true
                        (.isPlaying status) (Util/pitchToMultiplier (long (.getPitch position)))
                        (.isPlayingBackwards status) nil true false))
