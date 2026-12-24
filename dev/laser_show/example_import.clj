(ns laser-show.example-import
  "Ship eight BEYOND workspace pages as the example shows (resources/examples/SOURCES.md):
   (import! dir) reads proj-beyond-fb's convert-workspace-idn projects in dir, drops each
   cue's BEYOND zone target and the zone groups made for it, names each cue (names) and
   exports each example; (default-show!) then puts default-cues into the default show,
   beside its vibes and effects, and exports it. Dev only."
  (:require [clojure.java.io :as io]
            [laser-show.animation.warp :as warp]
            [laser-show.default-show :as default-show]
            [laser-show.state.domains :as domains]
            [laser-show.state.examples :as examples]
            [laser-show.state.persistent :as persistent]))

(def pages
  "The converter's project for each example, {id file-name-without-.zip}."
  {:sheets-1 "000-Sheets 1"
   :waves-1 "002-Waves 1"
   :cones-1 "004-Cones 1"
   :boxes-1 "006-Boxes 1"
   :fans-of-beams-1 "008-Fans of Beams 1"
   :mixed-2 "016-Mixed 2"
   :classic-statics "018-Classic Statics"
   :abstracts-2 "062-Abstracts 2"})

(def names
  "Each example's cue names, {id {[col row] name}}, given from what each cue draws here
   (SOURCES.md § Cue names). A Classic Statics cue not listed keeps BEYOND's name; every
   other page's cue must be listed."
  {:sheets-1
   {[0 0] "Sweeping Line" [1 0] "Dotted Line" [2 0] "Green and White" [3 0] "Rocking Line"
    [4 0] "Green Sweep" [5 0] "Green Divider" [6 0] "Double Line" [7 0] "Bobbing Line"
    [0 1] "Blue Green Slide" [1 1] "Red Corner" [2 1] "Rainbow Wave" [3 1] "Magenta Slide"
    [4 1] "Green Dashes" [5 1] "Red Spin" [6 1] "Half Sweep" [7 1] "Turning Dash"
    [0 2] "Growing Line" [1 2] "Bend" [2 2] "Blinking Dash" [3 2] "Low Line"
    [4 2] "Colour Bars" [5 2] "Ember Lines" [6 2] "Yellow Dashes" [7 2] "Vertical Line"
    [0 3] "Descending Line" [1 3] "Hexagon" [2 3] "Colour Chain" [3 3] "Spinning Dash"
    [4 3] "Dotted Upright" [5 3] "Double Half Line" [6 3] "Split Dash" [7 3] "Seesaw"
    [0 4] "Falling Dashes" [1 4] "Upright Dash" [2 4] "Flip" [3 4] "Running Dashes"
    [4 4] "Rising Rainbow" [5 4] "Diagonal Wipe" [6 4] "Upright Line" [7 4] "Cross"}
   :waves-1
   {[0 0] "Top and Bottom" [1 0] "Blue Fade" [2 0] "Purple and Green" [3 0] "Dashed Circle"
    [4 0] "Changing Bar" [7 0] "Sinking Line" [0 1] "Orange Corner" [2 1] "Rainbow Line"
    [3 1] "Ring Snake" [4 1] "Opening Eye"}
   :cones-1
   {[0 0] "Flashing Ring" [1 0] "Orbiting Ring" [3 0] "Ring in Ring" [4 0] "Twirling Rings"
    [5 0] "Popping Rings" [6 0] "Sliding Ring" [7 0] "Rolling Ring" [0 1] "Dashed Rings"
    [1 1] "Fire Ring" [2 1] "Leaping Ring" [4 1] "Circling Ring" [5 1] "Smallest Ring"
    [6 1] "Flipping Ring" [7 1] "Fading Ring" [0 2] "Growing Rainbow" [2 2] "Three Rings"
    [3 2] "Drifting Ring" [5 2] "Pin Ring" [6 2] "Confetti Ring" [7 2] "Rings in a Ring"
    [3 3] "Orange Ring" [4 3] "Full Ring" [5 3] "Opening Ring" [6 3] "Rainbow Rise"
    [0 4] "Shifting Ring" [2 4] "Yellow and Green" [3 4] "Pink and Purple" [5 4] "Rainbow Train"
    [6 4] "Breathing Ring" [7 4] "Pink Ring"}
   :boxes-1
   {[0 0] "Spinning Triangle" [1 0] "Twirling Square" [2 0] "Turning Square" [3 0] "Tumbling Triangle"
    [4 0] "Little Triangle" [5 0] "Stretching Box" [6 0] "Rocking Square" [7 0] "Corner Trace"
    [0 1] "Red to White" [1 1] "Purple Line" [0 2] "RGB Triangles" [7 2] "Wobbling Square"
    [0 3] "Rainbow Scatter" [0 4] "Square and Triangle"}
   :fans-of-beams-1
   {[6 3] "Spinning Dash"}
   :mixed-2
   {[1 1] "Triangle and Rainbow"}
   :classic-statics
   {[3 0] "Falling Diagonal" [7 0] "Tall Rectangle" [7 2] "4 Boxes" [7 5] "Square"
    [1 6] "Square 2" [7 6] "Steep Diagonal" [1 7] "Small Squiggle"}
   :abstracts-2
   {[3 3] "Twilight Ring" [3 4] "Colour Dots"}})

(defn- bent-handles
  [{:keys [amount squareness]}]
  (into {}
        (for [j (range warp/handle-size) i [1 2]
              :let [x-key (warp/handle-key :x i j)
                    y-key (warp/handle-key :y i j)
                    x (warp/handle-identity x-key)
                    off (- 1.0 (* x x))]
              entry [[x-key (+ x (* 0.5 squareness x off))]
                     [y-key (+ (warp/handle-identity y-key) (* amount off))]]]
          entry)))

(defn bend->warp
  "The converter's Bend, {:amount :squareness} (y + amount·(1 - x²), x +
   (squareness/2)·x·(1 - x²)), as the Warp that draws the same, its keyframes too; any
   other effect as it is."
  [effect]
  (if (= :bend (:effect-id effect))
    (cond-> (-> effect (assoc :effect-id :warp) (update :params bent-handles))
      (:keyframe-modulator effect)
      (update-in [:keyframe-modulator :keyframes] (partial mapv #(update % :params bent-handles))))
    effect))

(defn- without-bend
  [cue]
  (update cue :items (partial mapv (fn [item] (update item :effects (partial mapv bend->warp))))))

(def bend-cues
  "The cues whose BEYOND Bend surface warp the converter once wrote as chords, {id [col row]}:
   a new conversion of one replaces it only as one line with a Warp effect."
  {:sheets-1 [1 2] :classic-statics [0 4]})

(def default-cues
  "The default show's cues, {[col row] [example [col row]]}, each under its example's name."
  {[0 0] [:classic-statics [4 0]] [1 0] [:classic-statics [5 0]] [2 0] [:classic-statics [2 1]] [3 0] [:classic-statics [3 1]]
   [4 0] [:classic-statics [6 3]] [5 0] [:classic-statics [4 4]] [6 0] [:classic-statics [3 2]] [7 0] [:classic-statics [2 0]]
   [0 1] [:boxes-1 [0 0]] [1 1] [:boxes-1 [2 0]] [2 1] [:boxes-1 [3 0]] [3 1] [:boxes-1 [4 0]]
   [4 1] [:boxes-1 [7 2]] [5 1] [:boxes-1 [0 4]] [6 1] [:boxes-1 [0 2]] [7 1] [:mixed-2 [1 1]]
   [0 2] [:cones-1 [3 0]] [1 2] [:cones-1 [4 0]] [2 2] [:cones-1 [4 1]] [3 2] [:cones-1 [3 3]]
   [4 2] [:cones-1 [7 4]] [5 2] [:cones-1 [3 4]] [6 2] [:cones-1 [2 2]] [7 2] [:cones-1 [7 2]]
   [0 3] [:sheets-1 [0 0]] [1 3] [:sheets-1 [4 0]] [2 3] [:sheets-1 [6 1]] [3 3] [:sheets-1 [0 2]]
   [4 3] [:sheets-1 [1 2]] [5 3] [:sheets-1 [4 2]] [6 3] [:sheets-1 [5 2]] [7 3] [:sheets-1 [2 4]]})

(defn- one-warp-line?
  [{:keys [items]}]
  (and (= 1 (count items))
       (= :horizontal-line (:preset-id (first items)))
       (some #(= :warp (:effect-id %)) (:effects (first items)))
       (not-any? #(= :corner-pin (:effect-id %)) (:effects (first items)))))

(defn- cue-name
  [id cell cue]
  (or (get-in names [id cell])
      (when (= :classic-statics id) (:name cue))
      (throw (ex-info (str "No name for " id " " cell) {:id id :cell cell}))))

(defn- named-cues
  [id cues current]
  (let [bend (bend-cues id)
        named (into {} (for [[cell cue] (update-vals cues without-bend)]
                         [cell (if (and (= cell bend) (not (one-warp-line? cue)))
                                 (get current cell)
                                 (-> cue
                                     (update :items (fn [items] (mapv #(dissoc % :target) items)))
                                     (assoc :name (cue-name id cell cue))))]))
        taken (frequencies (map :name (vals named)))]
    (when-let [twice (seq (keep (fn [[n k]] (when (< 1 k) n)) taken))]
      (throw (ex-info (str id " names two cues alike: " (vec twice)) {:id id})))
    named))

(defn- slot-cells
  [contents]
  (let [cells (get-in contents ["content.edn" :chains :effect-chains])]
    (into {} (keep (fn [[slot id]] (some->> (get cells id) (vector slot))))
          (get-in contents ["project-metadata.edn" :grid :effects]))))

(defn- slot-cues
  [contents]
  (let [cues (get-in contents ["content.edn" :chains :cue-chains])]
    (into {} (keep (fn [[slot id]] (some->> (get cues id) (vector slot))))
          (get-in contents ["project-metadata.edn" :grid :cues]))))

(defn- example-contents
  [id contents]
  (let [cues (get-in contents ["content.edn" :chains :cue-chains])
        groups (into #{} (keep :target) (mapcat :items (vals cues)))
        current (slot-cues (examples/read-example id))]
    (-> contents
        (assoc-in ["content.edn" :chains :cue-chains] (named-cues id cues current))
        (update-in ["hardware.edn" :zone-groups] #(apply dissoc % groups))
        default-show/with-slot-ids)))

(defn import!
  "Export each example in pages from the converter's project of it in dir, its cues named by
   names, without BEYOND zone targets or the groups made for them. Returns {id paths}.
   (import! \"../proj-beyond-fb/_temp/ws-waves\")"
  [dir]
  (into {} (for [[id file] pages
                 :let [contents (example-contents id (persistent/read-project (str (io/file dir (str file ".zip")))))]]
             [id (default-show/export-example! id (persistent/default-show-state (domains/build-initial-state) contents))])))

(defn default-show!
  "Export the default show with default-cues on its cue grid, read from the examples, and its
   vibes and effects as they are. Returns the paths."
  []
  (let [shown (persistent/read-default-show)
        cues (into {} (for [[cell [id at]] default-cues]
                        [cell (or (get (slot-cues (examples/read-example id)) at)
                                  (throw (ex-info (str "No cue at " id " " at) {:id id :cell at})))]))
        effects (slot-cells shown)]
    (default-show/export! (persistent/default-show-state (domains/build-initial-state)
                                                         (-> shown
                                                             (assoc-in ["content.edn" :chains :cue-chains] cues)
                                                             (assoc-in ["content.edn" :chains :effect-chains] effects)
                                                             default-show/with-slot-ids))
                          default-show/dir)))
