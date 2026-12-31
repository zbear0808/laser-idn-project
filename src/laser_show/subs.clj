(ns laser-show.subs
  "The UI's derived state, read through cljfx's context: the app's, the grids' and the effects'
   subs. Each domain's are in laser-show.subs.<domain> (input, timeline,
   rekordbox, projectors, routing, vibes, shows). Pure fns over raw state
   live in laser-show.state.extractors."
  (:require [cljfx.api :as fx]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.item-tree :as item-tree]
            [laser-show.animation.presets :as presets]
            [laser-show.common.build-info :as build-info]
            [laser-show.common.text :as phrases]
            [laser-show.common.util :as u]
            [laser-show.css.core :as css]
            [laser-show.dev-config :as dev-config]
            [laser-show.routing.rig :as rig]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.grid :as grid]
            [laser-show.state.panels :as panels]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.faders :as faders]))

(defn bpm [context]
  (fx/sub-val context ex/bpm))

(defn playing? [context]
  (fx/sub-val context ex/playing?))

(defn grid-size
  "[cols rows] of the cue grid (extractors/grid-size), described again only
   when its layout changes."
  [context]
  (ex/cue-grid-size (fx/sub-val context grid/layout :cues)))

(def max-cue-rows
  "The most rows the cue grid has (extractors/max-cue-rows), for its view's row places."
  ex/max-cue-rows)

(def effects-grid-rows
  "The effects grid's rows (extractors/effects-grid-size)."
  (second ex/effects-grid-size))

(defn effects-grid-size
  "[cols rows] of the effects grid (extractors/effects-grid-size)."
  [_context]
  ex/effects-grid-size)

(defn- selected-grid-cell
  [context]
  (fx/sub-val context get-in [:grid :selected-cell]))

(defn- selected-effects-cell
  [context]
  (fx/sub-val context get-in [:effects :selected-cell]))

(defn active-tab [context]
  (fx/sub-val context ex/active-tab))

(defn- clipboard [context]
  (fx/sub-val context ex/clipboard))

(defn can-paste?
  "Is a Paste into target (:cue-chain-items, :item-effects, :cue-chain,
   :effects-cell, :step-grid) on? When the clip fits it (clipboard/accepts?),
   and while nothing is copied yet (the paste then reads the OS clipboard)."
  [context target]
  (let [clip (fx/sub-ctx context clipboard)]
    (or (nil? clip) (clipboard/accepts? clip target))))

(defn notice
  "The status bar's notice, {:id :text :level}, or nil."
  [context]
  (fx/sub-val context get-in [:ui :notice]))

(defn project-dirty? [context]
  (fx/sub-val context ex/project-dirty?))

(defn can-undo?
  [context]
  (boolean (seq (fx/sub-val context get-in [:history :undo-stack]))))

(defn can-redo?
  [context]
  (boolean (seq (fx/sub-val context get-in [:history :redo-stack]))))

(defn undo-label
  "Get the description of the action that will be undone, or nil."
  [context]
  (:description (peek (fx/sub-val context get-in [:history :undo-stack]))))

(defn redo-label
  "Get the description of the action that will be redone, or nil."
  [context]
  (:description (peek (fx/sub-val context get-in [:history :redo-stack]))))

(defn window-config [context]
  (fx/sub-val context ex/window-config))

(defn panel
  "Side panel id as the user left it: {:size n-or-nil :hidden? bool} (state.panels)."
  [context id]
  (panels/panel (fx/sub-val context get-in [:config :window :panels]) id))

(defn panel-shown?
  "Whether side panel id shows."
  [context id]
  (panels/shown? (fx/sub-val context get-in [:config :window :panels]) id))

(defn global-trigger-mode
  "The global trigger mode: :default (each cue's own), :toggle or
   :retrigger (every cue)."
  [context]
  (fx/sub-val context get-in [:config :cue :trigger-mode]))

(defn document-id
  "The open show's identity ([:project :document-id]), which a control that
   starts work for the show (a learn) sends with its event."
  [context]
  (fx/sub-val context get-in [:project :document-id]))

(defn- cell-selected?
  [context action-type col row]
  (= [col row] (case action-type
                 :trigger-cue (fx/sub-ctx context selected-grid-cell)
                 :trigger-effect (fx/sub-ctx context selected-effects-cell))))

(defn- ilda-files-of [cue-chains shows]
  (->> (ilda/files-in [(map :items (vals cue-chains)) (map :items (vals shows))])
       vals
       (sort-by (juxt (comp str :name) :sha))
       vec))

(defn ilda-files-in-use
  "The ILDA files the grid's cues and the shows' clips play (ilda/files-in),
   by name: [{:sha :name :frames} …], the preset bank's ILDA tab."
  [context]
  (ilda-files-of (fx/sub-val context get-in [:chains :cue-chains])
                 (fx/sub-val context get-in [:chains :shows])))

(defn cue-key-at
  "The key of the cue at [col row] ([:cue id], state.grid), or nil when the
   slot is empty."
  [context col row]
  (fx/sub-val context grid/key-at :cues [col row]))

(defn key-slot
  "The slot [col row] the cue or effect key k sits at, or nil."
  [context k]
  (fx/sub-val context grid/slot-of k))

(defn cue-chain-of
  "The cue key k names, or {:items []} when there is none."
  [context k]
  (if-let [p (grid/path k)]
    (fx/sub-val context get-in p {:items []})
    {:items []}))

(defn cue-cell-chain
  "Cue chain stored at [col row], or {:items []} when the cell is empty.
   Only depends on this cell's entry, not the whole :chains domain."
  [context col row]
  (fx/sub-ctx context cue-chain-of (fx/sub-ctx context cue-key-at col row)))

(defn cue-cells
  "The keys of the cues that hold a chain, #{[:cue id]}."
  [context]
  (into #{} (map grid/cue-key) (keys (fx/sub-val context get-in [:chains :cue-chains]))))

(defn show-ids
  "The ids of the Shows library's shows, a set."
  [context]
  (set (keys (fx/sub-val context get-in [:chains :shows]))))

(defn show-cue
  "The show id (a timeline cue map), or nil when the library has no such
   show: the timeline editor's, which tells a show that went from an empty
   one by it."
  [context id]
  (fx/sub-val context get-in (shows/show-path id)))

(defn- active-cue? [state cell]
  (contains? (ex/active-cues state) cell))

(defn- cue-cell-active?
  [context col row]
  (if-let [k (fx/sub-ctx context cue-key-at col row)]
    (fx/sub-val context active-cue? k)
    false))

(defn cell-display-data
  "The grid cell [col row] as it draws: {:col :row :name
   :preset-count :first-preset-id :active? :selected? :timeline? :has-content?},
   the content keys cue-chains/grid-content's (the rule a press follows)."
  [context col row]
  (let [cue-chain-data (fx/sub-ctx context cue-cell-chain col row)]
    (merge {:col col
            :row row
            :name (:name cue-chain-data)
            :active? (fx/sub-ctx context cue-cell-active? col row)
            :selected? (fx/sub-ctx context cell-selected? :trigger-cue col row)}
           (cue-chains/grid-content cue-chain-data))))

(defn- held-count [state]
  (if (ex/playing? state) 0 (count (ex/active-cues state))))

(defn held-cue-count
  "How many cues Stop holds: Stop leaves the cues' intents (Play resumes
   them). 0 while playing, or with no cue in play."
  [context]
  (fx/sub-val context held-count))

(defn output-held?
  "True while Stop holds cues (held-cue-count above 0): the output is blacked
   out, and the held cues' cells and the toolbar say so."
  [context]
  (pos? (fx/sub-ctx context held-cue-count)))

(defn- cues-held-text [n]
  (str n (if (= 1 n) " cue" " cues") " held"))

(defn dark-status
  "What keeps the show dark, for the toolbar's chip and Perform's banner: {:state
   (:estop, :blackout or :stopped) :held n :chip :tooltip :line}; nil while E-STOP
   and BLACKOUT are off and the show plays, or is stopped with nothing held."
  [context]
  (let [estop? (fx/sub-val context ex/estop?)
        blackout? (fx/sub-val context ex/blackout?)
        held (fx/sub-ctx context held-cue-count)]
    (cond
      estop?
      {:state :estop :held held
       :chip "E-STOP"
       :tooltip "Nothing lights until E-STOP is held for 1 s. Every cue stopped, and none comes back when it clears."
       :line "E-STOP · hold E-STOP 1 s to clear it"}

      blackout?
      (let [chip (if (zero? held) "BLACKOUT" (str "BLACKOUT · " (cues-held-text held)))]
        {:state :blackout :held held :chip chip
         :tooltip "Dark until something starts: a cue, a vibe key or Space brings these back with it."
         :line (if (zero? held)
                 "BLACKOUT · start something to bring the light back"
                 (str chip " · Space brings them back"))})

      (pos? held)
      (let [chip (str "STOPPED · " (cues-held-text held))]
        {:state :stopped :held held :chip chip :line chip
         :tooltip "Space brings them back. A cue you start now plays on its own, and these are let go."}))))

(defn estop-on?
  "Is E-STOP on?"
  [context]
  (fx/sub-val context ex/estop?))

(defn estop-control
  "The toolbar's E-STOP button: {:on? :held-at}, :held-at the ms the hold that
   clears it began, nil while none is down."
  [context]
  {:on? (fx/sub-ctx context estop-on?)
   :held-at (fx/sub-val context get-in [:vibe-runtime :held :estop :at])})

(defn blackout-on?
  "Is BLACKOUT on: pressed, and nothing started since?"
  [context]
  (fx/sub-val context ex/blackout?))

(defn cue-label-data
  "The label of the cue at [col row]: cue-chains/grid-content's {:first-preset-id
   :first-label :preset-count :timeline? :has-content?} with :name. Only that
   cell's chain: not whether it plays, nor the selection."
  [context col row]
  (let [cue (fx/sub-ctx context cue-cell-chain col row)]
    (assoc (cue-chains/grid-content cue) :name (:name cue))))

(defn active-cue-cells
  "The play keys of the cues that play now, a set."
  [context]
  (set (keys (fx/sub-val context ex/active-cues))))

(defn- cue-cells-in-grid-order
  [context]
  (->> (fx/sub-ctx context active-cue-cells)
       (keep #(fx/sub-ctx context key-slot %))
       (sort-by (fn [[col row]] [row col]))
       vec))

(defn playing-cues
  "The grid cues that play (not shows), in grid order, each as its label
   (cue-label-data) with :col :row. None while Stop holds them."
  [context]
  (if (fx/sub-ctx context playing?)
    (mapv (fn [[col row]]
            (-> (fx/sub-ctx context cue-label-data col row)
                (select-keys [:name :first-preset-id :first-label :preset-count :timeline?])
                (assoc :col col :row row)))
          (fx/sub-ctx context cue-cells-in-grid-order))
    []))

(defn fx-key-at
  "The key of the effect cell at [col row] ([:fx id], state.grid), or nil
   when the slot is empty."
  [context col row]
  (fx/sub-val context grid/key-at :effects [col row]))

(defn fx-chain-of
  "The effect cell key k names, or nil when there is none."
  [context k]
  (when-let [p (grid/path k)]
    (fx/sub-val context get-in p)))

(defn effect-cell-chain
  "Effect chain stored at [col row], or nil when the cell is empty.
   Only depends on this cell's entry, not the whole :chains domain."
  [context col row]
  (fx/sub-ctx context fx-chain-of (fx/sub-ctx context fx-key-at col row)))

(defn- effect-cell-items
  [context col row]
  (when-let [p (grid/path (fx/sub-ctx context fx-key-at col row) :items)]
    (fx/sub-val context get-in p)))

(defn stored-effect-cell
  "What the effects cell at [col row] stores, on or off
   (chains/stored-effect-content of its saved :items): {:has-content?
   :leaves}. Only depends on that cell's items."
  [context col row]
  (chains/stored-effect-content (fx/sub-ctx context effect-cell-items col row)))

(defn- effect-cells
  [context]
  (set (keys (fx/sub-val context get-in [:grid :effects]))))

(defn- effect-cell-holds-an-effect?
  [context col row]
  (let [leaves (:leaves (fx/sub-ctx context stored-effect-cell col row))]
    (boolean (and (seq leaves)
                  (not (and (= 1 (count leaves))
                            (faders/master-only?
                             {:items (fx/sub-ctx context effect-cell-items col row)})))))))

(defn- some-effect-cell?
  [context]
  (boolean (some (fn [[col row]] (fx/sub-ctx context effect-cell-holds-an-effect? col row))
                 (fx/sub-ctx context effect-cells))))

(defn effect-cell-holds-master?
  "Does the effects cell at [col row] hold a Master (vibes.faders/holds-master?)?"
  [context col row]
  (faders/holds-master? {:items (fx/sub-ctx context effect-cell-items col row)}))

(defn effect-cell-display-data
  "The effects cell [col row] as it draws: {:col :row :name :effect-count
   :first-effect-id :effect-ids :active? :selected? :has-effects? :has-content?
   :display-text}. A cell without content is empty: New fills it, no drag."
  [context col row]
  (let [cell-data (fx/sub-ctx context effect-cell-chain col row)
        {:keys [has-content? leaves]} (fx/sub-ctx context stored-effect-cell col row)
        first-effect (first leaves)
        effect-count (count leaves)
        selected? (fx/sub-ctx context cell-selected? :trigger-effect col row)]
    {:col col
     :row row
     :name (:name cell-data)
     :effect-count effect-count
     :first-effect-id (:effect-id first-effect)
     :effect-ids (mapv :effect-id leaves)
     :active? (:active? cell-data false)
     :selected? selected?
     :has-effects? (pos? effect-count)
     :has-content? has-content?
     :display-text (when first-effect
                     (str (name (:effect-id first-effect))
                          (when (> effect-count 1)
                            (str " +" (dec effect-count)))))}))

(defn effects-grid-empty?
  "True while no effects cell stores an effect, on or off, a Master alone
   (vibes.faders/master-only?) not counting, so a new project's grid still
   shows the Effects tab's hint."
  [context]
  (not (some-effect-cell? context)))

(defn effect-descriptors
  "{id descriptor} of every registered effect, its definition without its
   functions, as :registries/published last put them in [:backend
   :registries :effects]: at start and after a code reload."
  [context]
  (fx/sub-val context get-in [:backend :registries :effects]))

(defn modulator-descriptors
  "{type descriptor} of every registered modulator type, without its
   evaluator, as :registries/published last put them in [:backend
   :registries :modulators]."
  [context]
  (fx/sub-val context get-in [:backend :registries :modulators]))

(defn effect-descriptor
  "effect-id's descriptor (its name, parameters, hints), nil for an id no
   effect has; a re-registered effect renders again once published."
  [context effect-id]
  (get (fx/sub-ctx context effect-descriptors) effect-id))

(defn calibration-effects
  "The descriptors of the calibration effects (category :calibration, alone
   or with others), in effect-descriptors' order: what a projector's chain
   offers."
  [context]
  (filterv #(let [cat (:category %)]
              (if (set? cat) (contains? cat :calibration) (= :calibration cat)))
           (vals (fx/sub-ctx context effect-descriptors))))

(defn- offered?
  [scope d]
  (let [s (:scope d)]
    (or (nil? s) (contains? s scope))))

(defn effect-bank-categories
  "What an effect bank of scope (:item or :global) offers, {category
   [descriptor …]}; every effect in each of its categories but :calibration
   (projector-only)."
  [context scope]
  (reduce (fn [acc d]
            (let [cat (:category d)]
              (reduce #(update %1 %2 (fnil conj []) d) acc (disj (if (set? cat) cat #{cat}) :calibration))))
          {}
          (filter #(offered? scope %) (vals (fx/sub-ctx context effect-descriptors)))))

(defn project-folder
  "The folder the open show's file is in (extractors/project-folder), or nil."
  [context]
  (fx/sub-val context ex/project-folder))

(defn browser
  "The file browser's session state, [:ui :browser] (domains ui :browser)."
  [context]
  (fx/sub-val context get-in [:ui :browser]))

(defn browser-live-key
  "The item-key (services.audition) of the file browser's item playing on the lasers, or
   nil: stopping every cue stops it too."
  [context]
  (when (contains? (fx/sub-val context ex/active-cues) shows/browser-key)
    (fx/sub-val context get-in [:ui :browser :live :key])))

(defn pinned-folders
  "The folders pinned in the file browser's Places, in pin order."
  [context]
  (fx/sub-val context ex/pinned-folders))

(defn project-status
  "The project's status: {:has-project? :file :dirty? :last-saved :title},
   :title the window's."
  [context]
  (let [p (fx/sub-val context ex/project)
        file (:current-file p)
        dirty? (:dirty? p)]
    {:has-project? (some? file)
     :file file
     :dirty? dirty?
     :last-saved (:last-saved p)
     :title (str "Laser Show"
                 (when file (str " - " file))
                 (when dirty? " *"))}))

(defn- item-name
  [chain id]
  (when-let [item (u/seek #(= id (:id %)) (:items chain))]
    (or (phrases/own-name item)
        (when (:preset-id item)
          (or (presets/item-name item) (name (:preset-id item))))
        "Group")))

(defn key-cue-warning
  "The warning of the cue under play key k while it is too heavy for a
   laser (routing.compose/cue-warnings): {:projector :points :fps :min-fps
   :scan-rate :item :decimate :laser :item-name}, or nil."
  [context k]
  (when-let [w (fx/sub-val context get-in [:backend :streaming :cue-warnings k])]
    (let [chain (fx/sub-val context get-in (shows/cue-path k))
          item (when-let [id (get-in w [:item :id])] (item-name chain id))]
      (cond-> (assoc w :laser (rig/display-name (get (fx/sub-val context :projectors) (:projector w)) (:projector w)))
        item (assoc :item-name item)))))

(defn cue-warning
  "The warning of the grid cue at col, row (key-cue-warning)."
  [context col row]
  (when-let [k (fx/sub-ctx context cue-key-at col row)]
    (fx/sub-ctx context key-cue-warning k)))

(defn dialog-open?
  "Check if a specific dialog is open.
   
   Depends on: dialogs from ui domain"
  [context dialog-id]
  (get-in (fx/sub-val context ex/dialogs) [dialog-id :open?] false))

(defn dialog-data
  "Get data associated with a dialog.
   
   Depends on: dialogs from ui domain
   
   Returns the dialog map without :open? - all fields are at the same level as :open?."
  [context dialog-id]
  (dissoc (get (fx/sub-val context ex/dialogs) dialog-id) :open?))

(defn effect-editor-ui
  "What dialog-id, an effect editor, keeps for its parameter editor: {:ui-modes
   :selected-keyframes :marked-keyframes :keyframe-params}, each by effect (chain-paths/ui-key)."
  [context dialog-id]
  (select-keys (fx/sub-ctx context dialog-data dialog-id) [:ui-modes :selected-keyframes :marked-keyframes :keyframe-params]))

(def ^:private max-preview-side
  8)

(defn preview-grid-layout
  "The preview's [cols rows], the default when what is stored isn't two whole numbers in
   1 to 8."
  [context]
  (let [stored (get-in (fx/sub-val context :config) [:preview :grid-layout])]
    (if (and (vector? stored) (= 2 (count stored)) (every? #(and (int? %) (<= 1 (long %) (long max-preview-side))) stored))
      stored
      (get-in domains/config-initial [:preview :grid-layout]))))

(defn- preview-grid-cells
  [context]
  (get-in (fx/sub-val context :config) [:preview :grid-cells]))

(defn preview-cell-config
  "A grid cell's config by index: {:target ref} (nil: the master view)."
  [context cell-index]
  {:target (:target (get (fx/sub-ctx context preview-grid-cells) cell-index))})

(defn preview-show-labels?
  "Get whether to show zone labels on preview cells."
  [context]
  (get-in (fx/sub-val context :config) [:preview :show-labels?]))

(defn preview-zone-selector-open
  "Get the cell index whose zone selector popup is open, or nil if none."
  [context]
  (fx/sub-val context get-in [:ui :preview-zone-selector-open]))

(defn list-ui-state
  "A hierarchical list's UI state by component-id ([:cue-chain col row] …):
   {:selected-ids :last-selected-id :dragging-ids :drop-target-id :drop-position
   :renaming-id}. Its ids can be of items that are gone: list-ui drops those."
  [context component-id]
  (get (fx/sub-val context :list-ui)
       component-id
       {:selected-ids #{}
        :last-selected-id nil
        :dragging-ids nil
        :drop-target-id nil
        :drop-position nil
        :renaming-id nil}))

(defn list-ui
  "list-ui-state with only items selected that are in items, the list's own
   (item-tree/live-selection). Called with the component's context, not through
   fx/sub-ctx, whose cache would keep an entry for each edit of items."
  [context component-id items]
  (item-tree/live-selection (fx/sub-ctx context list-ui-state component-id) items))

(defn stylesheet-urls
  "Every stylesheet URL for scenes (css.core/all-stylesheet-urls),
   recomputed when [:styles :reload-trigger] changes."
  [context]
  (fx/sub-val context get-in [:styles :reload-trigger])
  (css/all-stylesheet-urls))

(defn dev-mode?
  "True when running with -Dlaser-show.dev=true. Constant for the life of the
   JVM, so it has no context dependencies."
  [_context]
  (dev-config/dev-mode?))

(defn app-version
  "This build's version (build-info/version): \"dev\" off the jar. Constant
   for the life of the JVM, so it has no context dependencies."
  [_context]
  (build-info/version))
