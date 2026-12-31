# Visual editors

The drawn parameter editors (translate, corner pin, rotation, scale, warp, clip,
RGB curves, hue, hue shift, set colour, the keyframe timeline) are canvases
built on `laser-show.views.components.visual-editors.canvas-interaction/interactive-canvas`,
and sized by `laser-show.views.components.visual-editors.sizing/dims`.
This is the contract both keep, with that of the clock widgets, which redraw from the
show clock rather than from app state (§ Clock widgets), and the props of the
shared components the editors sit in (§ Shared components).

## Interaction state

- The canvas node is reused across renders and redraws from its props: it
  keeps no value of its own, and draws `:value`, or the preview of a drag
  in progress.
- Interaction state (the drag, the hover, the preview, the drag's press) is
  view-local: an atom in the Canvas's userData, read and written on the FX
  thread only. It never goes through the event queue, so each mouse event
  sees the state the one before it left.
- A mouse handler calls `render!` at once with the new state. The
  callbacks get the shown value: the drag's preview while there is one,
  else `:value`.
- A drag with an undo transaction is one press (`gesture/capture!`): its
  gesture id goes on the begin, on every event the press sends, and on its
  commit, so they are one undo step and nothing else joins it.
- A held arrow key is one undo step: what a plain arrow (no shortcut key or
  Alt) dispatches carries a `:history/coalesce-key`, a new one after each
  press and each key that changes drag-info (Tab), so two points nudged one
  after the other are two steps. A handler's own coalesce key wins.
- Every end of a press goes through one table (`press-end`): release, the
  canvas's blur, its window's, a menu asked for and the canvas going send
  the last value, then commit, then settle (show that value until app state
  brings it, or `settle-ns`; a canvas with no running pump drops it at once).
  Escape aborts that press only; a press history has already closed just
  ends. A context menu asked for during a press ends the press first.

## Options of interactive-canvas

Required: `:width`, `:height` (px), `:value`, and `:render!`, a fn of the
Canvas, the shown value and drag-info. `render!` starts by filling or clearing
the whole canvas: JavaFX then drops what is drawn there and not shown yet, so
the several draws a drag makes in one pulse don't pile up.

Every callback gets the shown value and drag-info, which also carries the
event's `:modifiers` (`{:shift? :shortcut? :alt?}`) and a mouse event's
`:click-count`. A callback's result may hold `:dispatch` (an event map or a
vector of them) and `:drag-updates` (keys merged into drag-info).

| Option | Called with | Returns, besides `:dispatch` and `:drag-updates` |
|---|---|---|
| `:on-press` | mx my button | `:drag-start` (truthy begins a drag), `:drag-id`, `:preview-value`, `:transaction-label` (the undo label) |
| `:on-drag` | mx my | `:drag-id`, `:preview-value`, `:held-after` |
| `:on-release` | — | — |
| `:on-hover` | mx my | `:hover-id`, `:hover-draw` (drawn over the value while the pointer stays), `:cursor` |
| `:on-context-menu` | mx my | nil for no menu, or `:menu` (entries `{:id :text :event :disable?}` or `:separator`) and `:menu-id` |
| `:on-key` | KeyCode shift? | `:consumed?`, `:cancel-drag?` (end the drag uncommitted, aborting its press) |
| `:on-drag-over` | mx my DragEvent | `:accept?` |
| `:on-drag-exited` | — | — |
| `:on-drag-dropped` | mx my DragEvent | the drop completes when `:dispatch` isn't nil |

- `:claimed-keys`: the bare keys the canvas keeps (the timeline's). Without
  it, `:on-key`'s `:consumed?` decides for the arrows, Tab and Escape, so
  `:on-key` must be pure.
- The drop callbacks are for drags from other nodes, attached only when
  given. Read the payload with `dd/read-payload` during the call and keep
  only plain data. The canvas accepts COPY only.
- `:readout-key`: while dragged, the shown value is published under it for
  a `live-readout` with the same key.
- `:pump?`: a drag's `:dispatch` goes at most once a pulse. Each result
  replaces the pending one (one without `:dispatch` keeps it), an
  AnimationTimer sends it, and release, an arrow key's edit, blur, detach
  and dispose send it first; Escape drops it. A moving drag renews its
  press (`:history/keep-gesture-open`) every `keep-open-ns`. A live edit
  (`laser-show.events.live-edits/live-event?`) goes to the live store, not
  the pipeline, until the press ends, and only with `:history-transaction?`.
  A press whose entry the render dropped is aborted. An `:on-drag` result's
  `:held-after` becomes drag-info's `:held` once the pump sent it, for
  events that name an item by its value. Without `:pump?` every drag event
  dispatches at once.
- `:draw-key`: everything `render!` reads but the value and the interaction
  state. With it the canvas draws only when the shown value, the
  interaction state or the draw key changed; without it, on every render
  too.
- `:cursor` (required): the CSS cursor over the canvas; an `:on-hover` result's
  `:cursor` replaces it.
- `:initial-drag-state`, `:focus-traversable?`, `:managed` (default true).
- `:history-transaction?` (default true): each drag is one press, one undo
  step. Pass false for a canvas that commits one edit on release itself.

## Sizes

`dims` of `:compact` (also for no `:size`) or `:full`:

- Canvases, px: `:square` (the 2D canvases' side), `[width height]` of
  `:hue-strip`, `:hue-shift-strip` and `:swatch`.
  `:scale-margin` and `:curve-padding` scale with the side, so a drag maps
  a fraction of the canvas to the same value at both sizes;
  `:scale-pick-radius` stays at least the 8 px a hovered handle is drawn.
- Layout, px: `:spacing` and `:padding` of an editor's rows,
  `:readout-gap`, `:settings-gap`,
  `:actions-gap`; `:box-class` and `:translate-box-class`
  (`visual-editor-compact` marks a compact editor and has no rule).
- Flags: `:hints?` (a hint line, else the hint is the canvas's tooltip),
  `:readouts-beside?`, `:short-labels?` (Reset, Uniform, Smart, Keyframes),
  `:wrap-rows?`, `:titles?`, `:one-scroll?` (the keyframe panel scrolls
  with the parameters), `:strip-readouts?`, `:canvas-labels?`.

## The spatial, rotation and hue shift canvases

- The spatial canvas keeps its bounds `edge-inset` px inside its edge, so a
  handle at a bound is drawn whole. A shape dragged by its inside stops at
  the bounds and keeps its size.
- The rotation dial follows the pointer's turns, so a drag past 180° goes on
  to 181°, and stops at ±360°. A press on the handle changes nothing until it
  moves; one elsewhere jumps there, the nearest turn within the range.
- Hue Shift's strip stays under the pointer, and its shift wraps at ±180°.

## The warp canvas

`laser-show.views.components.visual-editors.warp-canvas` draws Warp's 4 × 4
handles and the lines through them, sampled through `warp/handles-xy`, so they
curve as the effect does.

- The view fits the furthest handle, and never less than ±1.1, so the resting
  field fills the canvas and a handle at ±2 is still in it. It holds still
  during a drag: a handle dragged past the edge stays drawn at the edge, its
  value follows the pointer to ±2, and the release fits the view again.
- The selected handle (the last pressed, or Tab's) has the yellow ring, and the
  strip along the bottom reads out its column and row, from the bottom left,
  and its x and y.
- A right-click puts the handle under it at rest; on the empty field it does
  nothing. `#warp-reset` puts them all at rest.

## The keyframe lane

`laser-show.views.components.visual-editors.keyframe-timeline` is the keyframe panel's
canvas: one of the timeline's automation lanes over one period, drawn with the
same functions (`timeline/draw`), snapped and Shift-dragged by the same ones
(`timeline/gesture`).

- A keyframe holds every parameter; the lane draws one (`#keyframe-param`),
  the others that move faint behind it. The curve is what plays
  (`laser-show.timeline.keyframe-curves/shown-curve`), both edges included.
- An effect with `:red`, `:green` and `:blue` (Set Color) shows them as one,
  "Color": the lane is the gradient that plays, bent by each keyframe's shape, a
  keyframe a swatch of its colour, and `#keyframe-color` sets the selected one's.
  Up and down does nothing there. A colour mixes in Oklab
  (`laser-show.animation.interpolation/mixed-channel`), over time and across a shape.
- Beats run 0 to the period, seconds for `:seconds`, 0 to 1 for a spatial
  driver, whose ruler reads percent.
- Click a point or its stem: select. Drag a point: its time and its shown
  value; a stem: its time. Shift keeps one of them, the shortcut key leaves
  the grid.
- Click the line, or double-click elsewhere: add. A new keyframe holds what
  plays there, and takes its segment's shape.
- Alt-drag a segment up or down: Ease Out or Ease In; Alt-double-click: Linear.
- Shift-click adds a keyframe to those selected or takes it out, a drag over empty
  lane selects those it crosses, the shortcut key with A all. Interp, the menu's
  shapes and Delete act on all of them; values and Left and Right on the one
  clicked last (`:selected-keyframes`; the others are `:marked-keyframes`, by position).
  Keyframes at one position are selected together.
- Right-click: the menu.
- The playhead shows only where the position is known: beats, from its cue's
  or clip's start, in a cue or a show.

A value drag is a `:keyframe/move` with `:param-key` and `:value`, one event,
so its preview, the live render and the commit agree. The handler sets the
value before it moves the keyframe, so only that parameter is overridden.

## The timeline canvas's gestures

`laser-show.views.components.visual-editors.timeline.gesture` is pure:
pointer maps `{:x :y :shift? :shortcut? :alt? :click-count}` in canvas
pixels, view maps (a layout viewport plus `:rows`, `:selection`, `:snap`,
`:draw-mode?` and `:auto-selection`, the time selection
`{:lanes :start :end}`), and `layout/hit-test` results in; a gesture, its
preview and its result out. Nothing is sent while dragging.

Presses (`start`, and the canvas's `on-press`):

- Only the primary button starts anything.
- A press on a selected clip, with no modifier, keeps the selection so
  several clips drag together; the click collapses it on release.
- A take row's background starts a range on that lane, and so does Alt on
  a track row's background (its main lane) or on a clip of a track or take
  row; a folder row or an automation lane never does. A press on a take
  row's clip carries `:lane {:track-id :take-id}`, for its click, and a
  press on a take lane or in a main-lane range keeps the selection, so the
  release can comp.
- On an automation lane (a clip envelope row's lit span, or anywhere on a
  track's, folder's or Master's lane), presses follow Ableton's
  breakpoint editing, but for the click on a point; `:click-count` 2 is a double-click:
  - on a point, a click selects it and puts the insert marker on it, a
    double-click removes it, and a drag moves it, or every point of the time
    selection when it is in it;
  - on the line, a click adds a point and selects it, and a drag moves the
    point it adds; a double-click there does nothing more;
  - near the line, or with Shift on it, a click selects its span in time
    and a drag moves it, or the time selection's block when the press is in
    it;
  - elsewhere a double-click adds a point; a press selects time across
    every lane it crosses, a click clears it (Shift extends it).
- While dragging, Shift locks the axis the pointer went further on and
  moves the value a quarter as far; the shortcut key skips snapping; a
  point snaps to a neighbour's beat within `:point-px`; points moved in
  time take the time selection with them. Only an `:editable?` hit starts a
  lane gesture. A press on an envelope row's grey part does nothing, and no
  press on an envelope row selects a track.
- A click in a clip's body puts the marker there and selects the clip; one on
  the ▸ of its title opens its effects.
- The second press of a double-click whose first press added a point, or in
  draw mode removed one, does nothing (drag-info's `:last-press-kind`).
- In draw mode (B) a drag on a lane draws: the pointer's samples, a stroke
  going back over itself overwriting what it crosses, thinned
  (`laser-show.animation.param-curves/thin`) into one `:draw` edit.

A clip's effects (`laser-show.timeline.layout/shown-rows`): the ▸ on
its title, or adding automation on a card, opens them under its row, one clip a
track (`:open-clips`). An effect has a row with what moves it drawn small, over
its lanes while it is in `:open-effects`. A lane is there only because something
moves the effect: poses, a curve with points, or a wave; with none it has no ▸.
"+" on the row and "+ Automation" on the card (`add-automation`) list what could
move it and doesn't (`laser-show.timeline.poses/addable`), and the curves no lane
shows now. A new curve or pose starts with one point at the insert marker, at the
value playing there, so nothing changes until it is edited. An effect group and a
group clip's child are folders (`:folded-groups`). A press on a row's bar selects the clip and shows the
effect's card. All of it is session state of the editor's view.

A pose lane (`laser-show.timeline.poses`) is a clip effect's keyframes on the
timeline, a diamond each, holding every value. It shows for an effect with
keyframes over time in beats (`posed?`). "Add automation" offers one to an effect
whose visual editor sets several values at once
(`laser-show.animation.effects/posable?`). A card's Keyframes tick makes one on any
clip effect: a pose at each end of the clip, both holding the effect's values, played
once (`started`). Tracks' and folders' effects have none: their beats don't wrap
with the show's loop, so there the tick makes keyframes that loop every 4 beats.

- Click: pick the pose and its clip, so the card's editor edits it. Shift-click
  adds or takes out one; a drag over empty lane picks those it crosses. Those
  picked are the keyframe editor's own selection.
- Drag: move those picked; one dropped on another takes its place. With one
  value drawn (the lane header's list), its point
  sets that value too, its stem only the time.
- Double-click: add one, holding what plays there, or remove the one there. The
  card's "+◆" adds one at the insert marker. Keyframes left switched off come
  back with it.
- Delete, the arrows, copy and paste act on those picked; the right-click menu
  shapes them, loops the lane, or splits it into curves (one way).
- An effect of a colour draws the colours it plays, a swatch a pose, and no value's
  curve. Split into Curves gives each channel a curve that follows the Oklab mix.
- A loop repeats as dots; a click on one picks the pose it repeats.
- A pose's beat is its `:position` times the `:period`. An edit in the lane grows
  the period when it must and moves no other pose; the card's Period, below the
  editor, stretches them all.
- A parameter's own curve wins over the poses, for that parameter.

A wave lane (`laser-show.timeline.waves`) is a modulator that is on, unless a curve
plays over it. One timed from the clip's start is drawn as it plays, its first
point's when it spreads along the shape. What the show can't know ahead (a control,
a press, a restart on a press) or that varies along the shape is a band between its
ends, with why. Keyframes a pose lane can't show are a band too. It is for reading:
a press shows the effect's card, its menu turns it off.

A curve or wave of a parameter that sets a colour is drawn in it: the line is, at each
height, the colour its value there stands for, and so are its points. A parameter asks for
it with `:tint` in its spec (`laser-show.animation.param-curves/tint`): `:hue`,
`:saturation`, or `:red`, `:green` or `:blue`. Every other curve is orange, and one that
is off is grey.

A card shows an automated parameter's value at the insert marker
(`laser-show.timeline.marker/values-at`). With its ◆ on and the show not playing,
an edit there sets points at the marker; otherwise it overrides the curve
(`docs/RECORDED_SHOWS.md` C-4.3).

Lanes (`laser-show.timeline.layout/with-track-automation-rows`): Automation
Mode (A) shows a lane under its track or folder for each effect parameter
with points, effects in groups too, and one for each Master fader with
points, last. "+", "+ Automation" and Show Master Lane show one with no points;
"−" hides one, its points kept, until one of those shows it again
(`:shown-lanes` and `:hidden-lanes` of the editor's view, session only).
With Automation Mode off, a Master fader's lane with points still shows,
as tall as a track.
While a pass records, a fader's curve is drawn on its Master lane, or on the
armed track while that lane isn't shown.

Releases (`finish`, and the canvas's `on-release`): a click on a take lane
comps it into the main lane's range on that track, or moves the cursor
with no range; a click on an automation lane's background clears its time
selection and moves the cursor.

Keys (the canvas's `on-key`): Space plays; Escape cancels a drag, else
clears the time selection, else clears the selection, else is BLACKOUT; after a press in a pose lane
the arrows, Delete, C and V are for its poses; else the arrows nudge; Delete deletes the time selection's
automation, else the selected point, else the selected clips; Enter comps a take's range; B alone
switches draw mode. With the shortcut key, C and V copy and paste the time
selection's automation, else the clips, D duplicates, U quantizes (with
Shift, its settings), E splits, Up and Down swap the take, and A selects
what's shown.

## Clock widgets

`laser-show.views.components.clock-view/ext-clock-redraw` wraps a desc whose
node redraws on the FX thread from the show clock's newest tick, through an
AnimationTimer that skips pulses while the node's window isn't showing and
stops when the node goes:

- **By default** it calls `(redraw! node snapshot user-data)` on each pulse
  where the tick, its staleness or the node's user data changed, at most
  every `:every-ms` if given. `snapshot` is nil before the first tick and may
  be stale (`show-time/stale?`).
- **`:sample-every-interval?`** (with `:every-ms`) calls it once every
  `:every-ms` instead, with `snapshot` nil and the node's current user data,
  for a widget that reads its own source (a rig card's thumbnail: 100 ms).
- **`:every-pulse?`** calls it on every pulse as
  `(redraw! node snapshot user-data pulse-ns prev)`, `prev` the snapshot
  before `snapshot`, for a widget that draws a position at the pulse
  (`position-at`, the timeline's playhead), which skips what it already drew.
- `laser-show.views.components.figure-view/figure` samples this way (33 ms): a preset's
  picture beside its params, on its own time at the show's tempo, so it moves while
  the cue doesn't play and in test mode, with no show clock.
- A `redraw!` that throws is logged once per node, and the timer goes on.

Put what the drawing needs from props in the desc's `:user-data`, and pass
`redraw!` as a var, so a code reload takes effect.

## Shared components

**`laser-show.views.dialogs.common/dialog-stage`**, a dialog's window:

- `:dialog-id`, `:title` and `:content` (the scene's root) are required.
- `:modality` is `:none` (the default) or `:application-modal`; `:resizable`,
  `:width`, `:height`, `:min-width` and `:min-height` are the stage's.
- `:on-close-request` is the window's close, `:ui/close-dialog` by default.
- An `:application-modal` window is a question, and opens with the focus on its
  content's default button, if it has one: off macOS, Enter fires the focused
  button, so a focused Cancel would make Enter cancel.
- `:undo-keys?`: Shortcut+Z, Shift+Shortcut+Z and Shortcut+Y undo and redo
  (default true for `:none`, false for a modal question).
- `:on-key-extra`, `(fn [KeyEvent])`, runs for the dialog's own keys after undo
  and redo, and consumes what it uses.
- `:window-keys`, `{key-id (fn [KeyEvent])}`: the keys the window uses wherever the
  focus is, which key triggers leave to it (a non-modal window only).
- Escape is BLACKOUT in a non-modal window when nothing in it takes the key.
  `:own-escape?` leaves the key to the window: set it when the content has a
  Cancel button.
- `:fit-to-content?` sizes the window to its content again after each layout
  change, as big as the platform's fonts and title bar need: set no `:width`
  or `:height` with it.

**`laser-show.views.components.list/list-editor`**, the hierarchical list:

- `:items` and `:list` are required. `:list` is the list's address,
  made by `animation.chain-paths` (`cue-list`, `effects-of`, `cell-list`,
  `laser-list`, `tracks-list`), never by hand: every
  `:list/*` event carries it, and the handler finds the items where they are
  then (`chain.helpers/list-items-path`). The selection lives in
  `[:list-ui address]` (`subs/list-ui`), so build the address once in a view and
  pass it down.
- The label: `:get-item-label` (item → string), or `:item-id-key` with
  `:item-registry-fn` (the registry entry's `:name`) and `:fallback-label`,
  required with them, for an item it doesn't know.
- `:get-item-label`, `:get-group-label`, `:item-registry-fn` and
  `:get-context-menu` (items' and groups') are each a top-level fn, or `[f & args]`, called
  `(f args… item)`: never a closure made in the caller's render, so the
  list's desc stays equal while its inputs do and its rows don't render again.
- `:header-label` and `:empty-text` are required; `:header-action` is a node
  at the header's end.

**`laser-show.views.components.gesture/slider`** takes a `:slider`'s props but
`:on-value-changed`, `:on-mouse-pressed` and `:on-mouse-released`, and
`:gesture {:label :source-id :on-value-changed}`: the undo label; the control,
down to the effect it edits (the same label on another effect is another
control); and the value event's template, the value as `:fx/event`.
