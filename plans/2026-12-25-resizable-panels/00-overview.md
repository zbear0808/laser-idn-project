# Resizable panels that hide and show (RP)

**Status:** In progress (D1–D4: all ★, the owner)   **Last verified against:** 44fe6794d
**Depends on:** none for P1 and P2; P3 waits for `ableton-timeline/qa1-qa3` and its two fix lanes to land   **Supersedes:** none
**Related findings:** 2026-12-14-cljfx-review 01 (`:100`, the Projectors divider stops following its default after a reset)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist. Everything here comes from reading the code; nothing was run.

## Start here

Next is P1, then P2 and P3 on the same branch (the timeline branches have landed). Tier 2, only because panel sizes are saved in `settings.edn`. No safety-stage file changes.

**Goal:** every side panel can be dragged wider or narrower by an edge that is easy to grab, double-click puts it back, and the app remembers it. Every side panel also hides and shows, with VS Code's shortcuts, small buttons and a short slide (the owner, 2026-12-25).

### Decisions

- **D1. Which panels?** Blocks P2 and P3.
  - ★ **A:** all of the table in §1. One shared component makes each extra panel cheap, and a panel that doesn't resize would look broken beside ones that do.
  - B: main window tabs only (P1, and P2 without the dialogs). The Cue Chain and Effects Chain editors stay fixed.
- **D2. How long are sizes and hidden panels remembered?** Blocks P1.
  - ★ **A:** across restarts, on this computer, like the preview divider today. Never in a show, never an undo step or an unsaved change.
  - B: until the app closes, like the Projectors divider and the timeline's panels today. Then nothing new is saved.
- **D3. Does dragging a panel very small hide it?** Blocks P1.
  - ★ **A:** yes, as in VS Code: it stops at its smallest useful width, and dragging past half of that hides it. Its button and shortcut bring it back at its old size.
  - B: no, only the button and the shortcut hide it. Nothing can be hidden by a careless drag.
- **D4. Should the editor dialogs remember their window size too?** (Cue Chain, Effects Chain, Timeline: they open at a fixed size every time.) Blocks nothing.
  - ★ **A:** not in this plan. It is separate code (`views/dialogs/common.clj:155`), and small enough to follow.
  - B: add it as a P4.

Reply "all ★", or name the ids you'd change.

## 1. Current behaviour (file:line)

| Panel | Today | Kept |
|---|---|---|
| Tab beside the preview | SplitPane, `views/root.clj:88` | `[:config :window :grid-split]`, across restarts |
| Projectors: rig strip over inspector | SplitPane, `views/tabs/projectors.clj:765` | `[:rig-ui :divider]`, session |
| Projectors: left and middle columns | fixed 348 and 296, `views/tabs/projectors.clj:638`, `:652` | – |
| Zone Groups: groups, details | preferred 230 and 260, `views/tabs/zones.clj:61`, `:360` | – |
| Vibes: the list | 300 to 340, `views/tabs/vibes.clj:351-353` | – |
| Cue Chain editor: left column | fixed 280, in CSS, `css/cue_chain_editor.clj:50-52` | – |
| Cue Chain editor: chain over item effects | preferred 300 high, `views/dialogs/cue_chain_editor.clj:239` | – |
| Effects Chain editor: chain beside bank | both grow, `views/dialogs/effect_chain_editor.clj:90`, `:104` | – |
| Timeline: detail panel height | own handle, `views/components/visual_editors/timeline_editor.clj:417-430` | `[:ui :timeline-prefs :detail-height]`, session |
| Timeline: browser width | own handle, `views/components/visual_editors/timeline/browser.clj:213-229` | `[:ui :timeline-prefs :add-panel :width]`, session |
| Timeline: inspector width | fixed 300, twice: `views/components/visual_editors/timeline/inspector.clj:427` and `css/timeline.clj:189` | – |

The panels that do resize are hard to grab: the edges are 4 px (`css/controls.clj:134`, `css/timeline.clj:225`) and 5 px (`css/timeline.clj:185`). None goes back to its default on a double-click.

**Hiding today:** only three panels hide, each its own way, and none is animated.

| Panel | How | Kept |
|---|---|---|
| Preview | View > Show Preview, ⌘P (`views/components/title_bar.clj:173-176`, `events/handlers/menu.clj:393`) | `[:ui :preview-visible?]`, session |
| Timeline browser | a toolbar toggle and ⌘⌥B (`views/components/visual_editors/timeline/toolbar.clj:445`, `timeline_editor.clj:472`) | `[:ui :timeline-prefs :add-panel :open?]`, session |
| Timeline detail panel | a toolbar toggle, no shortcut (`toolbar.clj:448`) | `[:ui :timeline-prefs :inspector-open?]`, session |

Hiding the preview also swaps the SplitPane for a plain pane (`views/root.clj:87-101`), so the whole tab is built again.

## 2. Root cause

There is no shared side panel. Four places each built their own drag, limits and storage, and three their own show and hide, so every other panel got a fixed width and can't be hidden.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| The timeline browser's handle, `browser.clj:213-229` | The pattern for the shared component: size in px, live in view-local state while dragged, one event on release |
| `layout/detail-drag-height`, `timeline/layout.clj:444` | Its rule (leave the neighbour its minimum) becomes `panels/drag-size` |
| `cue-timing/finite`, as in `state/persistent.clj:401` | Reads a saved size |
| `wrap-settings-autosave`, `events/handlers/settings_autosave.clj:21` | Already writes `settings.edn` when `[:config :window]` changes: no new effect |
| `proxy [HBox]` with its own `layoutChildren`, `views/components/tuck_bar.clj:178` | The same way to write the panel's layout: a pure fn decides, the node applies |
| `shortcuts/shortcut-text`, `views/components/shortcuts.clj:12` | Tooltips; it gains `:alt?` |
| `keyboard/decide`, `input/keyboard.clj:50` | Already ignores keys held with Ctrl, Alt or Cmd, so a cue bound to B never takes ⌘B |
| `ui/fire-drag!`, `test/laser_show/ui_test/testfx.clj:643` | Drags handles in the UI tests |

## 4. Changes per namespace

**P1: the component, the two dividers we have, Zone Groups, buttons and shortcuts**
- `laser-show.state.panels` (**NEW**, pure): the one table of panels, and `(panel-layout spec total size shown)`, `(drag-size spec start delta total)`, `(clamp-size spec size)`, `(panel-at place slot)`. New because the views, the handler and the settings reader need the same table.
- `laser-show.views.components.side-panel` (**NEW**): `side-panel`, with props `:panel`, `:side` (`:left :right :top :bottom`), `:desc` (the panel) and `:rest` (what fills the space). One node whose `layoutChildren` places panel, handle and rest by `panel-layout`. The handle is 8 px to grab with a 1 px line, a resize cursor and a hover colour, and has the id `resize-<panel name>`.
- `laser-show.views.components.panel-buttons` (**NEW**): the buttons of §7.
- `views/root.clj:75-101`, `views/tabs/projectors.clj:683-725`, `:765`: `side-panel` replaces both SplitPanes. `follow-default-divider!`, `moved?`, `remember-divider` and `keys/on-divider?` are deleted: `panel-layout` works the Projectors default out on each layout. The tab is no longer built again when the preview hides.
- `views/tabs/zones.clj:402-417`: groups and details.
- `events/handlers/ui.clj:95`: the events of §6 replace `:ui/set-grid-split`. Deleted: `:rig/set-divider` (`events/handlers/rig.clj:68`), `:view/toggle-preview` (`events/handlers/menu.clj:393`), `subs/grid-split` and `subs/preview-visible?` (`subs.clj:100-110`), `[:rig-ui :divider]` (`state/domains.clj:353`), `[:ui :preview-visible?]` (`:184`).
- `state/persistent.clj:399`: `saved-split` becomes `saved-panels`.
- `views/components/title_bar.clj:170`: the View menu gets the three panel items.
- `events/handlers/projector.clj:366`: selecting a laser shows the inspector if it was hidden, since "Click a card to set it up" would otherwise do nothing.
- `css/`: the handle and the buttons.

**P2: the other fixed panels**
- `views/tabs/vibes.clj:345`, `views/tabs/projectors.clj:634` (two nested), `views/dialogs/cue_chain_editor.clj:233` (left column, and the two lists in it), `views/dialogs/effect_chain_editor.clj:86`, with buttons and shortcuts in both dialogs.
- `css/cue_chain_editor.clj:51-52`: the widths go. **A stylesheet width beats one set in code**, so a panel with both would not move.

**P3: the timeline, after its branches land**
- The browser, detail panel and inspector use `side-panel`. Delete `detail-drag` (`timeline_editor.clj:403`), the browser's handle, `:timeline/set-detail-height`, `:timeline/toggle-inspector`, `:timeline/set-browser-width` and `:timeline/toggle-add-panel` (`events/handlers/timeline.clj:1470-1475`), their limits and prefs, and the widths at `css/timeline.clj:189`.
- The two toolbar toggles become `panel-buttons`. ⌘F still opens the browser and its search (`:timeline/open-browser-search`), and a new empty show still opens it.
- The keys are handled for the whole window (`views/dialogs/timeline_cue_editor.clj:107`), not only with the lanes focused. `timeline/canvas_input.clj:370` must also check that Alt is up, or ⌘⌥3 switches the triplet grid.
- Track header width (220) stays fixed: the lanes canvas is laid out from it.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :window :panels]` `{panel-id {:size n :hidden? bool}}` (**NEW**) | this machine's `settings.edn` | the events of §6 | no / no, as `:grid-split` today |
| size while dragging; how far a slide has got | the panel's own node | the handle; the slide | no |

Read through `subs/panel` (**NEW**). Under D2 B the map moves to `[:ui :panels]` and `saved-panels` isn't written.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:ui/set-panel-size {:panel id :size n}` | **NEW** | the handle, on release | yes |
| `:ui/reset-panel-size {:panel id}` | **NEW** | the handle, on double-click | yes |
| `:ui/set-panel-hidden {:panel id :hidden? bool}` | **NEW** | the handle, dragged past half its smallest size | yes |
| `:ui/toggle-panel {:place p :slot s}` | **NEW** | buttons, View menu, shortcuts. The handler finds the panel from the current state; `:place` is `:main` (the active tab decides) or a dialog id | yes |
| `:settings/write` | yes | `wrap-settings-autosave` | effect |

## 7. Behaviour, contract and invariants

### Shortcuts

VS Code has three: ⌘B (left side bar), ⌘J (bottom panel), ⌥⌘B (right side bar). All three are free in the main window and in the Cue Chain and Effects Chain editors. Ctrl replaces ⌘ on Windows and Linux.

| Where | ⌘B left | ⌘J bottom | ⌥⌘B right |
|---|---|---|---|
| Grid, Perform, Shows, Effects | – | – | preview |
| Vibes | vibe list | – | – |
| Projectors | settings column | inspector | – |
| Zone Groups | groups | – | details |
| Settings | – | – | – |
| Cue Chain, Effects Chain editors | chain column | – | – |
| Timeline editor | browser | **⌘⌥3** detail panel | – (⌘⌥B also toggles the browser) |

- **Timeline:** ⌘J is already Ableton's Consolidate (`timeline/canvas_input.clj:430`), so the detail panel takes ⌘⌥3, Live's Clip View key. ⌘⌥B stays as well, since it is Live's browser key and works today.
- **⌘P goes away.** It showed the preview until now; ⌥⌘B replaces it.
- The shortcut acts on the window in front, and works while a text field has the focus.
- The calibration column and the Cue Chain editor's upper list resize but don't hide: neither is a side of its window.

### Buttons

Three small icons as at the top right of VS Code: an outlined window with its left, bottom or right part filled in while that panel shows, and only outlined while it is hidden. They are drawn in CSS from the theme's colours, with no border or background until hovered. The tooltip names the panel and its shortcut ("Hide preview (⌥⌘B)").

- Main window: right end of the tab bar. A tab shows only the buttons it has, and they stay lined up on the right.
- Dialogs: right end of the header row; in the timeline, where its two toggles are now.
- Ids: `panel-toggle-left`, `-bottom`, `-right`; in a dialog, prefixed with its name.

### Animation

- The panel slides in or out over 150 ms, easing out, and the rest grows with it. No fade, no bounce.
- The panel keeps its full width while it slides and is clipped, so nothing inside it re-wraps.
- Pressing again halfway turns around from where it is.
- When the slide ends, a hidden panel's content is removed, so a hidden preview draws nothing, as today.
- Changing tabs, opening a dialog and starting the app don't animate. Neither does anything when the OS asks for reduced motion (`Platform.Preferences/isReducedMotion`).
- It runs on the JavaFX thread only; the projector threads aren't involved. Smoothness is *unverified*: the Grid lays its cells out on every step. P1 measures it with a full grid and the preview showing. If steps go over 16 ms, the rest takes its final size at once and only the panel slides.

### Contract

```clojure
;; laser-show.state.panels: px, or a fraction where both sides grow with the window
{:main/preview       {:unit :fraction :default 0.65 :min 0.0 :max 1.0}
 :projectors/strip   {:unit :fraction :default nil :min 0.0 :max 1.0} ; nil: the strip gets its full height once the inspector has its room
 :projectors/left    {:unit :px :default 348.0 :min 280.0 :max 520.0 :leave 560.0}
 :projectors/middle  {:unit :px :default 296.0 :min 240.0 :max 480.0 :leave 290.0}
 :zones/groups       {:unit :px :default 230.0 :min 160.0 :max 420.0 :leave 400.0}
 :zones/details      {:unit :px :default 260.0 :min 200.0 :max 480.0 :leave 200.0}
 :vibes/list         {:unit :px :default 310.0 :min 220.0 :max 480.0 :leave 420.0}
 :cue-chain/left     {:unit :px :default 280.0 :min 220.0 :max 480.0 :leave 560.0}
 :cue-chain/list     {:unit :px :default 300.0 :min 140.0 :max 520.0 :leave 140.0}
 :effect-chain/list  {:unit :px :default 320.0 :min 220.0 :max 520.0 :leave 360.0}}

;; settings.edn: only what was moved or hidden
{:window {:width 1440.0 :height 900.0 :panels {:zones/groups {:size 310.0} :main/preview {:hidden? true}}}}
```

`:leave` is the least the rest keeps during a drag. The limits are first guesses: P1 and P2 check each at 1200 × 800 and at the dialog's minimum size.

| Given | Result |
|---|---|
| `:zones/groups` at 230, dragged +80, plenty of room | 310 |
| the same, dragged +500 | 420 (`:max`) |
| the same, dragged −100 | 160 (`:min`) |
| the same, dragged −160 (70, under half of 160) | hidden; its size stays 230 |
| hidden, then ⌘B | shown at 230 |
| at 230, +150, but the rest is 450 wide | 280 (the rest keeps 400) |
| saved as `##NaN`, `"7"`, −1 or an unknown id | dropped: the default |
| `:hidden?` saved as anything but `true` | shown |
| ⌘J on Grid | nothing |

Invariants:
- A drag stores once, on release. Hiding never changes the stored size.
- Moving or hiding a panel changes neither undo nor the unsaved mark.
- Resizing the window stores nothing, and px panels keep their size. When there isn't room they shrink towards `:min`, and grow back.
- Panel, handle and rest always add up to the whole width, at every step of a slide.
- For a `:right` or `:bottom` panel, dragging towards the rest makes it bigger.

**Pin, committed first:** `settings-file-test` round-trips `:panels` and refuses the bad values above, replacing its `:grid-split` rows (`test/laser_show/state/settings_file_test.clj:135-149`).

## 8. Tests

- `laser-show.state.panels-test/drag-size-test`, `clamp-size-test`, `panel-layout-test`, `panel-at-test` (**NEW**): the tables above, a slide at 0, half and full, and every default is inside its limits.
- `laser-show.events.ui-handlers-test/panel-size-is-this-machines-setting-test` (**NEW**, replaces the two `grid-split` tests at `:146`, `:162`): set, reset, hide, toggle on each tab and dialog, bad number, unknown id, no undo, not dirty.
- `laser-show.events.settings-autosave-test`: its `:ui/set-grid-split` row (`:40`) becomes `:ui/set-panel-size`.
- `laser-show.ui-test.resizable-panels-test` (**NEW**, `^:os-specific`): for each px panel, drag, release, leave and come back, double-click; hide and show by button, by shortcut and by dragging; a second press halfway through a slide; a hidden preview has no canvas left; plus a window shrunk and grown again.
- `laser-show.ui-test.resizable-panels-test/shortcuts-test` (**NEW**, `^:os-specific`): each shortcut in its window, with a text field focused, and with a cue bound to the plain B key.
- Changed for the new events and names: `grid-test/split-position-is-remembered-test`, `projectors-layout-test`, `menu-bar-test` (`:169`, `:188`), `menu-handlers-test/toggle-preview-hides-and-restores-test`, `rig-handlers-test/divider-is-kept-for-the-session-test`. A new case in `projectors-layout-test`: after a double-click the strip follows its default again.
- P3: `timeline-editor-test/timeline-detail-height-survives-reopen` and `timeline-cell-switch-keeps-detail-height`, and ⌘⌥3 leaves the triplet grid alone.
- Look at headless screenshots of each changed tab and dialog, before and after, at the default, smallest and largest sizes.

## 9. Out of scope / alternatives considered

- **Out of scope:** panels that float, dock or swap places; track header width; the heights of the preset and effect banks; the grid's cells, which already follow their space.
- **Keeping SplitPane:** it stores a fraction, so a sidebar would need converting from px each time the window changes, and it has no way to slide a pane shut. The Projectors tab already needs about 35 lines of listeners around it.
- **VS Code's own behaviour:** it doesn't animate its side bars. The slide is the owner's request.
- **Refactor, not replace** (rule 12): views keep their contents, and only the wrapper around each panel changes. The two SplitPanes are replaced in the phase that adds `side-panel`.

## 10. Phases and merge order

One agent, one phase at a time: they share the component. P1, then P2, then P3 when the timeline branches have landed. P1 and P2 can land without P3.
