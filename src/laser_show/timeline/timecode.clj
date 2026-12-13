(ns laser-show.timeline.timecode
  "Timecode maths for timelines: beats <-> seconds at a tempo, and seconds <->
   SMPTE timecode (24, 25, 29.97 drop-frame, 30 fps). Pure.
   
   Used by the editor ruler and readout, the inspector, and (Phase 5) the MTC
   chase."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(def frame-rates
  "Supported frame rates. 29.97 is drop-frame."
  [24 25 29.97 30])

(def default-fps
  "The frame rate of a show or an import that names none it can use."
  30)

(defn frame-rate?
  "Is fps one of frame-rates (as a number: 30.0 is 30)?"
  [fps]
  (boolean (and (number? fps) (some #(== % (double fps)) frame-rates))))

(defn- frame-rate
  [fps]
  (if (frame-rate? fps) fps default-fps))

(defn drop-frame? [fps] (== 29.97 (double fps)))

(defn- nominal-fps
  ^long [fps]
  (long (Math/round (double fps))))

(defn beats->seconds [beats bpm] (* (double beats) (/ 60.0 (double bpm))))

(defn seconds->beats [seconds bpm] (* (double seconds) (/ (double bpm) 60.0)))

(defn- frames->tc [^long frames fps]
  (let [n (nominal-fps fps)
        frames (if (drop-frame? fps)
                 (let [per-10min 17982
                       per-min 1798
                       d (quot frames per-10min)
                       r (mod frames per-10min)]
                   (+ frames (* 18 d) (if (> r 1) (* 2 (quot (- r 2) per-min)) 0)))
                 frames)
        f (mod frames n)
        total-s (quot frames n)]
    {:h (quot total-s 3600)
     :m (mod (quot total-s 60) 60)
     :s (mod total-s 60)
     :f f
     :drop? (drop-frame? fps)}))

(defn- tc->frames ^long [{:keys [h m s f]} fps]
  (let [n (nominal-fps fps)
        total-min (+ (* 60 (long h)) (long m))
        frames (+ (* n (+ (* 3600 (long h)) (* 60 (long m)) (long s))) (long f))]
    (if (drop-frame? fps)
      (- frames (* 2 (- total-min (quot total-min 10))))
      frames)))

(defn next-frame
  "The timecode one frame after t at fps, on a 24-hour clock: the frame
   after 23:59:59 and the last frame is 00:00:00:00 (ITU-R BR.780-2 §1.1);
   drop frames skipped at 29.97."
  [t fps]
  (let [day (tc->frames {:h 24 :m 0 :s 0 :f 0} fps)]
    (frames->tc (mod (inc (tc->frames t fps)) day) fps)))

(defn missing-drop-frame?
  "Is t a drop-frame address that doesn't exist: frames 00 and 01 of a
   minute's first second, but every tenth minute's (ITU-R BR.780-2 §1.3)?"
  [{:keys [m s f drop?]}]
  (boolean (and drop? (zero? (long s)) (< (long f) 2) (pos? (mod (long m) 10)))))

(defn seconds->tc
  "Timecode {:h :m :s :f :drop?} of the frame containing `seconds`."
  [seconds fps]
  (frames->tc (long (Math/floor (+ 1e-9 (* (max 0.0 (double seconds)) (double fps))))) fps))

(defn seconds->tc-ceil
  "Timecode {:h :m :s :f :drop?} of the first frame boundary at or after
   `seconds`, less 1 µs (the overlap rule's slack): a range's end, so a
   start typed as the end shown never overlaps it
   (plans/2026-11-25-timeline-shows/07@f4086ea1 §4.3)."
  [seconds fps]
  (frames->tc (long (Math/ceil (* (max 0.0 (- (double seconds) 1e-6)) (double fps)))) fps))

(defn tc->seconds
  "Seconds at the start of the frame for timecode tc."
  [tc fps]
  (/ (double (tc->frames tc fps)) (double fps)))

(defn format-tc
  "\"HH:MM:SS:FF\", with ';' before the frames for drop-frame."
  [{:keys [h m s f drop?]}]
  (format "%02d:%02d:%02d%s%02d" h m s (if drop? ";" ":") f))

(defn parse-tc
  "Parse \"HH:MM:SS:FF\" (or with ';') into a timecode map, or nil."
  [text fps]
  (when-let [[_ h m s f] (re-matches #"\s*(\d{1,2})[:;](\d{1,2})[:;](\d{1,2})[:;](\d{1,2})\s*" (str text))]
    (let [tc {:h (parse-long h) :m (parse-long m) :s (parse-long s) :f (parse-long f) :drop? (drop-frame? fps)}]
      (when (and (< (:m tc) 60) (< (:s tc) 60) (< (:f tc) (nominal-fps fps)))
        tc))))

(defn tc-start
  "show's timecode start, :timeline/tc-start, in seconds as a double: 0.0
   when it has none (missing or nil), nil when it is set but isn't a finite
   number. nil is no timecode start: the show has no timecode range
   (shows/tc-range) and never chases."
  [show]
  (let [v (:timeline/tc-start show)]
    (if (nil? v)
      0.0
      (some-> (cue-timing/finite v) double))))

(defn show-seconds
  "Show time at a timeline beat: :timeline/tc-start + the beats at the cue's
   tempo, a fallback chain: its locked tempo (:timeline/tempo-bpm) when
   usable (cue-timing/tempo), else global-bpm, an estimate, so :approx? is
   true. A start that is missing or isn't a finite number counts from 0,
   where tc-start reads it as no start."
  [cue beats global-bpm]
  (let [locked (cue-timing/tempo (:timeline/tempo-bpm cue))
        bpm (or locked global-bpm)]
    {:seconds (+ (double (or (tc-start cue) 0.0)) (beats->seconds beats bpm))
     :approx? (nil? locked)}))

(defn cue-fps
  "cue's timecode frame rate: its :timeline/tc-fps, read with frame-rate."
  [cue]
  (frame-rate (:timeline/tc-fps cue)))

(defn format-clock
  "\"mm:ss\" (or \"h:mm:ss\" past an hour) for ruler labels."
  [seconds]
  (let [s (long (Math/floor (double seconds)))
        h (quot s 3600) m (mod (quot s 60) 60) sec (mod s 60)]
    (if (pos? h)
      (format "%d:%02d:%02d" h m sec)
      (format "%02d:%02d" m sec))))
