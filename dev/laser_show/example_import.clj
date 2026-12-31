(ns laser-show.example-import
  "Ship BEYOND workspace pages as the example shows (resources/examples/SOURCES.md), from
   proj-beyond-fb's convert-workspace-idn projects: import! writes the first eight,
   add-keyboard! adds the keyboard workspace's cues, and default-show! writes the default
   show's cues from them. Dev only."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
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

(defn- named-cue
  [cue-name cue]
  (-> cue
      (update :items (fn [items] (mapv #(dissoc % :target) items)))
      (assoc :name cue-name)))

(defn- named-cues
  [id cues current]
  (let [bend (bend-cues id)
        named (into {} (for [[cell cue] (update-vals cues without-bend)]
                         [cell (if (and (= cell bend) (not (one-warp-line? cue)))
                                 (get current cell)
                                 (named-cue (cue-name id cell cue) cue))]))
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

(def keyboard-pages
  "The converter's project for each page of keyboardworkspace.BeyondWorkspace that has cues
   the examples lacked (SOURCES.md § The keyboard workspace), {example file-name-without-.zip}."
  {:boxes-1 "007-Boxes 1"
   :waves-1 "009-Waves 1"
   :cones-1 "011-Cones 1"
   :fans-of-beams-1 "013-Fans of Beams 1"
   :sheets-2 "008-Sheets 2"
   :waves-2 "010-Waves 2"
   :boxes-2 "012-Boxes 2"
   :fans-of-beams-2 "014-Fans of Beams 2"
   :hot-beams-1 "015-Hot Beams 1"
   :hot-beams-2 "016-Hot Beams 2"
   :nice-lasers "002-nice laser page"
   :vox "003-vox page"
   :keyboard "000-keyboard page"
   :live-control "001-live control page mar 2025"
   :auto-cues "005-auto cues"})

(def keyboard-names
  "The cues add-keyboard! takes from each of keyboard-pages, {id {[col row] name}}: those no
   example had, each once."
  {:boxes-1
   {[2 1] "Beam Square" [3 1] "Glinting Hexagon" [7 1] "Unrolling Square" [1 2] "Jumping Square"
    [2 2] "Four Turning Squares" [3 2] "Pinwheel" [5 2] "Purple Card" [6 2] "Triangle Kaleidoscope"
    [1 3] "Two Purple Squares" [2 3] "Four Bobbing Squares" [3 3] "Two Rainbow Triangles"
    [5 3] "Green Beam Squares" [6 3] "Tunnel" [7 3] "Blue and Yellow Square" [1 4] "Red Propellers"
    [2 4] "Rising Diamonds" [4 4] "Dashed Card" [5 4] "Square Weave" [6 4] "Colour Frames"
    [7 4] "Tilting Squares"}
   :waves-1
   {[5 0] "Square Curtains" [6 0] "Blue Mountains" [1 1] "Blue Ribbon" [5 1] "Pink Wings" [6 1] "Red Curtains"
    [0 2] "Twisted Ribbon" [1 2] "Green Diagonal" [2 2] "Pink Steps" [3 2] "Orange Flower"
    [4 2] "Drifting Curve" [5 2] "Wavy Frame" [6 2] "Blue to Red" [7 2] "Green Beam Wave" [0 3] "Blue S"
    [1 3] "Orange Petals" [2 3] "Rainbow Ribbon" [3 3] "White Swell" [4 3] "Wavy Diamond" [5 3] "Yellow Arches"
    [6 3] "Closing Ripples" [0 4] "Red Bend" [1 4] "White Curtains" [2 4] "Red and Blue Star"
    [3 4] "Pink Green Wave" [4 4] "Late Ribbons" [5 4] "Blue Green Ripple" [6 4] "Tumbling Loop"
    [7 4] "Blue Gate"}
   :cones-1
   {[3 1] "Green White Arc" [1 2] "Orange Beam Ring" [4 2] "Three Beam Rings" [0 3] "Rainbow Beam Ring"
    [1 3] "Scattered Rings" [2 3] "Tracing Beam Ring" [7 3] "Ring Tunnel"}
   :fans-of-beams-1
   {[0 0] "Rainbow Fan" [1 0] "Rainbow Scissors" [2 0] "Falling Fans" [3 0] "Sliding Uprights"
    [4 0] "Beam Staircase" [6 0] "Crossing Fans" [0 1] "Swapping Uprights" [1 1] "Opening Ring"
    [2 1] "Swinging Yellow" [3 1] "Pink Fan" [4 1] "Green Arcs" [5 1] "Curling Beams" [6 1] "Growing Fans"
    [7 1] "Folding Fans" [0 2] "Colour Barrel" [1 2] "Passing Fan" [2 2] "Cyan Uprights" [3 2] "Red Uprights"
    [4 2] "Green Uprights" [5 2] "Orange Corners" [6 2] "High Low Fan" [7 2] "Four Uprights" [0 3] "Split Fans"
    [1 3] "Closing Fans" [3 3] "Pink Uprights" [4 3] "Three Turning Fans" [5 3] "Bobbing Fan" [7 3] "Fan Square"
    [0 4] "Fan Dancers" [1 4] "Teal Columns" [2 4] "White Fans" [3 4] "Beam Slinky" [4 4] "Rainbow Triangle"
    [5 4] "Pink Yellow Ring" [6 4] "Low Yellow Fan" [7 4] "Rising Arch"}
   :sheets-2
   {[0 0] "Flashing Pair" [2 0] "Yellow Pair" [4 0] "Darting Dash" [5 0] "Four Dashes" [4 1] "Blue Yellow Turn"
    [5 1] "Yellow Blinkers" [6 1] "Colour Shoal" [0 2] "Green Purple Baton" [1 2] "Blue Yellow Baton"
    [2 2] "Fading Rainbow Baton" [3 2] "Red Purple Split" [4 2] "Cyan Blue Split" [5 2] "Fading Split"
    [6 2] "Magenta Baton" [7 2] "Climbing Dash" [0 3] "Striped Pair" [1 3] "Turning Stripe"
    [3 3] "Bouncing Stripe" [4 3] "Tumbling Stripe" [5 3] "Pink Spark" [6 3] "Blue Scissors"
    [0 4] "Growing Turn" [1 4] "Orange and Purple" [2 4] "Pinwheel Burst" [3 4] "Rainbow Dash"
    [4 4] "Spinning Baton" [5 4] "Swinging Line" [6 4] "Fading Colours"}
   :waves-2
   {[1 0] "Sawtooth" [2 0] "Jagged Wave" [3 0] "Square Wave" [4 0] "Two Springs" [6 0] "Spinning Spring"
    [0 1] "Rainbow Sine" [1 1] "Pink Beam Wave" [3 1] "Green Blue Trail" [4 1] "Purple Zigzags"
    [5 1] "Climbing Square Wave" [6 1] "Colour Trail" [0 2] "Purple Zigzag" [1 2] "Lifting Line"
    [2 2] "White Swing" [3 2] "Purple Swing" [5 2] "Red Sine" [6 2] "Green Loops" [7 2] "White Curve"
    [0 3] "Rough Blue Wave" [1 3] "Purple Flash Wave" [2 3] "Red White Blue" [3 3] "Red Green Sine"
    [4 3] "Pulsing Spikes" [5 3] "Hopping Zigzag" [6 3] "Crossing Curves" [7 3] "Striped Ripple"
    [2 4] "Curling Baton" [3 4] "Gold Zigzag" [4 4] "Magenta Swell" [5 4] "Red Dashes" [6 4] "Blue Steps"}
   :boxes-2
   {[0 0] "Rainbow Corners" [3 0] "Eight Petals" [7 0] "Triangle Pair" [0 1] "Exploding Square"
    [1 1] "White Triangles" [2 1] "Crossing Triangle" [3 1] "Three Tumbling Squares" [6 1] "Bouncing Star"
    [7 1] "Triangle Shower" [2 2] "Folding Lines" [3 2] "Rising Square" [4 2] "Notched Hexagon"
    [5 2] "Drawn Corner" [6 2] "Drawn Square" [7 2] "Green Corners" [0 3] "Shrinking Square"
    [1 3] "Growing Colours" [3 3] "Green Pulse" [4 3] "Red Bracket" [5 3] "Red Triangles"
    [7 3] "Falling Triangle" [0 4] "Blue Flash Squares" [1 4] "Spiky Triangle" [3 4] "Purple Triangle"
    [5 4] "Blue Triangle" [6 4] "Drifting Square" [7 4] "Colour Pentagon"}
   :fans-of-beams-2
   {[0 0] "White Pair" [2 0] "Red and Blue Fans" [3 0] "Yellow and Blue" [4 0] "Beam Ellipse"
    [5 0] "Breathing Fan" [6 0] "Pulsing Fans" [7 0] "Turning Fan" [0 1] "Growing Dashes" [0 2] "Beam Helix"
    [1 2] "Blue Helix" [2 2] "Green Trail" [3 2] "Flying Fans" [4 2] "Flash Wave" [5 2] "Blue Comets"
    [6 2] "Green Blue Fans" [7 2] "Red Sparks" [0 3] "Dot Wave" [1 3] "Spinning Dot Grid" [2 3] "Dot Grid"
    [3 3] "Rippling Dot Grid" [4 3] "Settling Wave" [5 3] "Orange Green Wave" [6 3] "Rolling Wave"
    [0 4] "Lifting Fan" [1 4] "Blue Running Light" [2 4] "Colour Hops" [4 4] "Purple Baton"
    [5 4] "Colour Blinds" [6 4] "Wiping Fan" [7 4] "Confetti"}
   :hot-beams-1
   {[0 0] "Red Burst" [1 0] "Four Spinning Beams" [2 0] "Yellow Corners" [3 0] "Blue Rollers"
    [4 0] "Rainbow Row" [5 0] "Yellow Pairs" [6 0] "White Top Pair" [7 0] "Red Edge Pair" [0 1] "Purple Corners"
    [1 1] "Blue Hopper" [2 1] "Yellow Four" [3 1] "Pink Corners" [4 1] "Teal Spark" [5 1] "Blue Hops"
    [6 1] "Rainbow Equaliser" [7 1] "Orange Hopper" [0 2] "Colour Dot" [1 2] "Dashed Arch" [2 2] "Pink Columns"
    [3 2] "Yellow Orbit" [4 2] "Cyan Scatter" [5 2] "Rainbow Bars" [6 2] "Blue Streamers" [7 2] "Red Clusters"
    [0 3] "Olive Dot" [1 3] "Low Purple Dots" [3 3] "Colour Starburst" [5 3] "Pink Pair" [6 3] "Changing Pair"
    [7 3] "Rising Blue Pair" [0 4] "Yellow Pair" [1 4] "Pink Top Dot" [2 4] "Colour Row"
    [3 4] "Red Pulse Corners" [4 4] "Blue Triangle Beams" [6 4] "Orange and Yellow" [7 4] "Corner Colours"}
   :hot-beams-2
   {[0 0] "Spiral Flower" [1 0] "White Flower" [2 0] "Red Spiral" [3 0] "Blue Hexagon Beams" [4 0] "Orange Star"
    [5 0] "Purple Spiral" [6 0] "Shrinking Beam Ring" [7 0] "Rising Ring" [0 1] "Red Cyan Cluster"
    [2 1] "Flower Burst" [3 1] "Star Burst" [4 1] "Purple Pop" [6 1] "Beam Triangle" [7 1] "Pulsing Four"
    [0 2] "Orange Purple Loop" [1 2] "Four Hopping Beams" [3 2] "Fading Pair" [4 2] "Turning Four"
    [5 2] "Rising Pair" [6 2] "Orbiting Pair" [7 2] "Red and White Fours" [0 3] "Fading Drifter"
    [1 3] "Fading Jumper" [2 3] "Drifting Beam" [3 3] "Wandering Beam" [4 3] "High Low Beam"
    [5 3] "Sliding Beam" [6 3] "Bouncing Beam" [7 3] "Fading Beam" [0 4] "Starfield" [1 4] "Colour Pairs"
    [2 4] "Colour Rain" [3 4] "Random Beam" [4 4] "Random Beam 2" [5 4] "Five Random Beams"
    [6 4] "Ten Random Beams" [7 4] "Rainbow Random Beams"}
   :nice-lasers
   {[0 0] "Slow Shape 1" [1 0] "Slow Shape 2" [2 0] "Slow Shape 3" [3 0] "Slow Shape 4" [4 0] "Abstract 1"
    [5 0] "Abstract 2" [6 0] "Abstract 3" [7 0] "Abstract 4" [2 1] "Slow Beam 1" [3 1] "Slow Beam 2"
    [4 1] "Slow Beam 3" [5 1] "Slow Beam 4" [6 1] "Wave 1" [7 1] "Wave 2" [0 2] "Wave 3" [1 2] "Wave 4"
    [4 2] "Fast Beam 1" [5 2] "Fast Beam 2" [6 2] "Fast Beam 3" [7 2] "Fast Beam 4" [0 3] "Beam Wave 1"
    [1 3] "Beam Wave 2" [2 3] "Beam Wave 3" [3 3] "Beam Wave 4" [6 3] "Beat Beam 1" [7 3] "Beat Beam 2"
    [0 4] "Beat Beam 3" [1 4] "Beat Beam 4" [2 4] "Beat Shape 1" [3 4] "Beat Shape 2" [4 4] "Beat Shape 3"
    [5 4] "Beat Shape 4" [0 5] "Flash Down 1" [1 5] "Flash Down 2" [2 5] "Flash Roto 1" [3 5] "Flash Roto 2"
    [4 5] "Piano Circle 1" [5 5] "Piano Circle 2" [6 5] "Piano Circle 3" [7 5] "Piano Circle 4"
    [2 6] "Sweep Left" [3 6] "Sweep Right" [4 6] "Open" [5 6] "Close" [6 6] "Piano Beam 1" [7 6] "Piano Beam 2"
    [0 7] "Piano Beam 3" [1 7] "Piano Beam 4"}
   :vox
   {[0 0] "Beat Fork" [1 0] "Beat Split" [0 1] "Beat Slide" [1 1] "Beat Slam" [2 1] "Beat Run"
    [0 2] "Beat Boomin" [1 2] "Beat Eyes" [2 2] "Beat Face" [3 2] "Beat Clap" [0 3] "Build Elevate"
    [1 3] "Build Twist" [2 3] "Build Wings" [3 3] "Build Scan" [4 3] "Build Energy" [0 4] "Drop Cross"
    [1 4] "Drop Arc" [2 4] "Drop Stars" [3 4] "Drop Star Chase 2" [4 4] "Drop Star Dance" [5 4] "Starfield Hit"
    [6 4] "Drop Stars White" [0 5] "Chaos Hit" [1 5] "Left Chaos Hit" [2 5] "Right Chaos Hit"
    [3 5] "Circular Hit" [4 5] "Geo Hit" [5 5] "Strobe" [6 5] "Shake" [7 5] "Starfield Hit Held"
    [0 6] "Static 1" [1 6] "Static 2" [2 6] "Static 3" [3 6] "Static 4" [4 6] "Fan Left" [5 6] "Fan Middle Left"
    [6 6] "Fan Middle Right" [7 6] "Fan Right" [0 7] "Calm Waves" [1 7] "Hypno Cones" [2 7] "Chill Sky"
    [3 7] "Calm Stars" [4 7] "Surrounding Stars" [5 7] "Wild Wave" [6 7] "Calm Jelly" [7 7] "Vibey Wave"}
   :keyboard
   {[0 0] "Beat Beam 3" [1 0] "Slow Shape 1" [2 0] "Calm Stars" [1 1] "Hypno Cones" [3 1] "Sweep Up Line"
    [5 1] "Beat Beam 2" [6 1] "Beat Sine" [7 1] "Fast Beam 1" [1 2] "Beat Beam 3 Column" [2 2] "Beat Beam 4"
    [3 2] "Beat Boomin" [4 2] "Beat Beam" [5 2] "Rainbow Chain" [6 2] "Chill Sky" [6 3] "Sweep Left Line"
    [7 3] "Sweep Down Line" [0 4] "Sweep Right Line" [1 4] "Beat Shape 2" [2 4] "Beat Shape 1" [3 4] "Red Baton"
    [4 4] "Red and White Sweep" [5 4] "Abstract 4" [6 4] "Red Wings" [7 4] "Fast Beam 4" [1 5] "Sweep Up Beams"
    [3 5] "Red Drifter" [4 5] "Red Drifter 2" [5 5] "Two White Drifters" [6 5] "Three White Drifters"
    [7 5] "Slow Beam" [1 6] "Centre Beam" [2 6] "Sweep Left Beams" [3 6] "Sweep Down Beams"
    [4 6] "Sweep Right Beams" [5 6] "Abstract 2" [6 6] "Beat Face" [0 7] "Beam Pair Left"
    [1 7] "Beam Pair Middle" [2 7] "Beam Pair Right" [3 7] "Shake"}
   :live-control
   {[4 0] "Beat Beam 2" [5 0] "Beat Beam 2 Fast" [6 0] "Beat Beam 2 Wide" [1 1] "Rainbow Fan" [5 1] "Notes 1"
    [6 1] "Hypno Cones" [7 1] "Fast Beam 1" [1 2] "Fast Beam 1 Double" [2 2] "Hypno Cones Held"
    [4 2] "Beat Beam 3" [5 2] "Slow Shape 1" [7 2] "Notes 2" [2 3] "Drop Arc" [5 3] "Drop Cross"
    [6 3] "Beat Beam" [1 4] "Notes 3" [5 4] "Beat Face" [6 4] "Starfield Hit" [2 5] "Slow Shape 2"
    [3 5] "White Drifter" [4 5] "Fading Drifter" [5 5] "Two Drifters" [0 6] "Fast Beam 4" [5 6] "Notes 5"
    [7 6] "Beam Pair Left" [0 7] "Beam Pair Middle" [1 7] "Beam Pair Right" [2 7] "Fake Blackout"
    [3 7] "Trip Lines"}
   :auto-cues
   {[4 0] "Fan Waves Upward" [3 2] "Slow Shape 4" [7 2] "Drop Star Chase 2"}})

(defn add-keyboard!
  "Add keyboard-names' cues to their examples from the converter's projects of keyboard-pages
   in dir, beside the other cues each example has, which stay as they are. Returns {id paths}."
  [dir]
  (into {} (for [[id file] keyboard-pages
                 :let [{:keys [files reason]} (persistent/open-project (str (io/file dir (str file ".zip"))))
                       _ (when reason (throw (ex-info (str file ": " reason) {:id id})))
                       new-cues (slot-cues files)
                       added (into {} (for [[cell cue-name] (keyboard-names id)]
                                        [cell (named-cue cue-name (or (get new-cues cell)
                                                                      (throw (ex-info (str "No cue at " id " " cell) {:id id :cell cell}))))]))
                       contents (-> files
                                    (assoc-in ["content.edn" :chains :cue-chains] (merge (slot-cues (examples/read-example id)) added))
                                    (update-in ["hardware.edn" :zone-groups] select-keys (keys (:zone-groups (domains/build-initial-state))))
                                    default-show/with-slot-ids)]]
             [id (default-show/export-example! id (persistent/default-show-state (domains/build-initial-state) contents))])))

(def split-pages
  "The converter's --split copies project for each of examples/split-examples (SOURCES.md
   § Split across zones), {id workspace-folder/file-name-without-.zip}."
  {:split-sheets-1 "Stock workspace (split)/000-Sheets 1"
   :split-sheets-2 "Stock workspace (split)/001-Sheets 2"
   :split-waves-1 "Stock workspace (split)/002-Waves 1"
   :split-waves-2 "Stock workspace (split)/003-Waves 2"
   :split-cones-1 "Stock workspace (split)/004-Cones 1"
   :split-cones-2 "Stock workspace (split)/005-Cones 2"
   :split-boxes-1 "Stock workspace (split)/006-Boxes 1"
   :split-boxes-2 "Stock workspace (split)/007-Boxes 2"
   :split-fans-of-beams-1 "Stock workspace (split)/008-Fans of Beams 1"
   :split-fans-of-beams-2 "Stock workspace (split)/009-Fans of Beams 2"
   :split-hot-beams-1 "Stock workspace (split)/010-Hot Beams 1"
   :split-hot-beams-2 "Stock workspace (split)/011-Hot Beams 2"
   :split-keys-2 "Stock workspace (split)/013-Keys 2"
   :split-keys-3 "Stock workspace (split)/014-Keys 3"
   :split-mixed-1 "Stock workspace (split)/015-Mixed 1"
   :split-mixed-2 "Stock workspace (split)/016-Mixed 2"
   :split-classic-statics "Stock workspace (split)/018-Classic Statics"
   :split-simples "Stock workspace (split)/020-Simples"
   :split-simples-texture "Stock workspace (split)/021-Simples Texture"
   :split-simples-lined-points "Stock workspace (split)/022-Simples Lined Points"
   :split-simples-point "Stock workspace (split)/023-Simples Point"
   :split-waves-bcp-1 "Stock workspace (split)/024-Waves BCP 1"
   :split-sheets-bcp-1 "Stock workspace (split)/025-Sheets BCP 1"
   :split-sheets-bcp-2 "Stock workspace (split)/026-Sheets BCP 2"
   :split-sheets-bcp-3 "Stock workspace (split)/027-Sheets BCP 3"
   :split-waves-bcp-2 "Stock workspace (split)/028-Waves BCP 2"
   :split-spokes-bcp-1 "Stock workspace (split)/033-Spokes BCP 1"
   :split-spokes-bcp-2 "Stock workspace (split)/034-Spokes BCP 2"
   :split-points-bcp-1 "Stock workspace (split)/036-Points BCP 1"
   :split-points-bcp-2 "Stock workspace (split)/037-Points BCP 2"
   :split-points-bcp-3 "Stock workspace (split)/038-Points BCP 3"
   :split-mixed-3-bcp "Stock workspace (split)/039-Mixed 3 _BCP_"
   :split-brush-beams "Stock workspace (split)/040-Brush Beams"
   :split-brush-beams-2 "Stock workspace (split)/041-Brush Beams 2"
   :split-brush-gobos "Stock workspace (split)/042-Brush Gobos"
   :split-bckgrnds-3 "Stock workspace (split)/059-Bckgrnds 3"
   :split-abstracts-2 "Stock workspace (split)/062-Abstracts 2"
   :split-abstracts-3 "Stock workspace (split)/063-Abstracts 3"
   :split-brush-abstracts-1 "Stock workspace (split)/072-Brush Abstracts 1"
   :split-brush-abstracts-2 "Stock workspace (split)/073-Brush Abstracts 2"
   :split-brush-abstracts-3 "Stock workspace (split)/074-Brush Abstracts 3"
   :split-brush-abstracts-bonus "Stock workspace (split)/075-Brush Abstracts Bonus"
   :split-nice-lasers "Keyboard workspace (split)/002-nice laser page"
   :split-vox "Keyboard workspace (split)/003-vox page"
   :split-keyboard "Keyboard workspace (split)/000-keyboard page"
   :split-live-control "Keyboard workspace (split)/001-live control page mar 2025"
   :split-auto-cues "Keyboard workspace (split)/005-auto cues"})

(def ^:private split-name #"(.+) \(split \d+\)")

(defn- split-refs
  [cue]
  (into #{} (filter #(and (keyword? %) (or (#{:auto/left :auto/right} %) (str/starts-with? (name %) "beyond-zone-"))))
        (keep :target (:items cue))))

(defn- split-cues
  [cues named]
  (let [free (fn [taken n] (first (remove taken (cons n (map #(str n " " %) (iterate inc 2))))))]
    (:cues
     (reduce (fn [{:keys [taken] :as acc} [cell cue]]
               (let [refs (split-refs cue)
                     [_ beyonds] (re-matches split-name (:name cue))
                     n (free taken (or (get named cell) (str/replace beyonds #"\s+" " ")))]
                 (-> acc
                     (update :taken conj n)
                     (assoc-in [:cues cell]
                               (-> cue
                                   (assoc :name n)
                                   (update :items (partial mapv #(if (refs (:target %)) % (dissoc % :target)))))))))
             {:taken #{} :cues {}}
             (sort-by (fn [[[col row]]] [row col])
                      (filter (fn [[_ cue]] (re-matches split-name (str (:name cue)))) cues))))))

(defn add-split!
  "Export each of examples/split-examples from the converter's --split copies projects in dir:
   only the cues it split, at their cells, each under its unsplit example's name for that cell,
   else BEYOND's. Their parts keep Left, Right and the numbered zone groups; the rest follow
   the cue. Returns {id paths}."
  [dir]
  (into {} (for [{:keys [id]} examples/split-examples
                 :let [{:keys [files reason]} (persistent/open-project (str (io/file dir (str (split-pages id) ".zip"))))
                       _ (when reason (throw (ex-info (str id ": " reason) {:id id})))
                       whole (keyword (str/replace-first (name id) "split-" ""))
                       named (when (examples/example whole) (update-vals (slot-cues (examples/read-example whole)) :name))
                       cues (split-cues (slot-cues files) named)
                       groups (into (set (keys (:zone-groups (domains/build-initial-state)))) (mapcat split-refs) (vals cues))
                       contents (-> files
                                    (assoc-in ["content.edn" :chains :cue-chains] cues)
                                    (update-in ["hardware.edn" :zone-groups] select-keys groups)
                                    default-show/with-slot-ids)]]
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
