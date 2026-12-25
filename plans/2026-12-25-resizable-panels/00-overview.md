# Resizable panels (RP)

**Status:** Proposed (waiting on D1–D4)   **Last verified against:** 44fe6794d
**Depends on:** none for P1 and P2; P3 waits for `ableton-timeline/qa1-qa3` and its two fix lanes to land   **Supersedes:** none
**Related findings:** 2026-12-14-cljfx-review 01 (`:100`, the Projectors divider stops following its default after a reset)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. **NEW** marks what doesn't exist. Everything here comes from reading the code; nothing was run.

## Start here

Next is the owner's answers to D1–D4, then P1. Tier 2, only because panel sizes are saved in `settings.edn`. No safety-stage file changes.

**Goal:** every side panel can be dragged wider or narrower by an edge that is easy to grab, double-click puts it back, and the app remembers it.

### Decisions

- **D1. Which panels?** Blocks P2 and P3.
  - ★ **A:** all of the table in §1. One shared component makes each extra panel cheap, and a panel that doesn't resize would look broken beside ones that do.
  - B: main window tabs only (P1, and P2 without the dialogs). The Cue Chain and Effects Chain editors stay fixed.
- **D2. How long is a size remembered?** Blocks P1.
  - ★ **A:** across restarts, on this computer, like the preview divider today. Never in a show, never an undo step or an unsaved change.
  - B: until the app closes, like the Projectors divider and the timeline's panels today. Then nothing new is saved.
- **D3. Can a panel be dragged shut?** Blocks nothing; it can be added later.
  - ★ **A:** no, each stops at a smallest useful width. Nobody loses a panel by accident in the middle of a show.
  - B: yes, dragging past the smallest width hides it. It needs a way to bring each one back.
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

## 2. Root cause

There is no shared resizable panel. Four places each built their own drag, event, limits and storage, so every other panel got a fixed width instead.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| The timeline browser's handle, `browser.clj:213-229` | The pattern for the shared component: size in px, live in view-local state while dragged, one event on release |
| `layout/detail-drag-height`, `timeline/layout.clj:444` | Its rule (leave the neighbour its minimum) becomes `panels/drag-size` |
| `cue-timing/finite`, as in `state/persistent.clj:401` | Reads a saved size |
| `wrap-settings-autosave`, `events/handlers/settings_autosave.clj:21` | Already writes `settings.edn` when `[:config :window]` changes: no new effect |
| `keys/on-divider?`, `views/keys.clj:16` | Release and double-click on the two SplitPanes |
| `ui/fire-drag!`, `test/laser_show/ui_test/testfx.clj:643` | Drags handles in the UI tests |

## 4. Changes per namespace

**P1: the component, Zone Groups, and the two dividers we have**
- `laser-show.state.panels` (**NEW**, pure): the one table of panels, plus `(clamp-size panel size)` and `(drag-size panel start delta room)`. New because the view, the handler and the settings reader all need the same limits.
- `laser-show.views.components.resizable` (**NEW**): `resizable`, with props `:panel`, `:side` (`:left :right :top :bottom`), `:desc` (the sized panel) and `:rest` (what fills the space). It draws panel, handle, rest. The handle is 8 px to grab with a 1 px line, a resize cursor and a hover colour, and has the id `resize-<panel name>`.
- `subs.clj:100` `grid-split`: replaced by `panel-size`.
- `events/handlers/ui.clj:95`: `:ui/set-panel-size` replaces `:ui/set-grid-split`. `events/handlers/rig.clj:68` `:rig/set-divider` is deleted.
- `state/domains.clj:229` documents `:panels`; `:353` `[:rig-ui :divider]` is deleted.
- `state/persistent.clj:399` `saved-split` becomes `saved-panels`.
- `views/root.clj:75`, `views/tabs/projectors.clj:703-725`: both SplitPanes send the new event, and a double-click on the divider resets it. On Projectors that also clears `::moved`, and the follow listener is always installed, which fixes the cljfx-review finding.
- `css/controls.clj:132`: SplitPane dividers become 8 px to grab. `css/` gets the handle's style.
- `views/tabs/zones.clj:402-417`: groups and details use `resizable`.

**P2: the other fixed panels**
- `views/tabs/vibes.clj:345`, `views/tabs/projectors.clj:634` (two nested), `views/dialogs/cue_chain_editor.clj:233` (left column, and the two lists in it), `views/dialogs/effect_chain_editor.clj:86`.
- `css/cue_chain_editor.clj:51-52`: the widths go. **A stylesheet width beats one set in code**, so a panel with both would not move.

**P3: the timeline, after its branches land**
- The browser, detail panel and inspector use `resizable`. Delete `detail-drag` (`timeline_editor.clj:403`), the browser's handle, `:timeline/set-detail-height` and `:timeline/set-browser-width` (`events/handlers/timeline.clj:1471`, `:1475`), their limits and prefs, and the widths at `css/timeline.clj:189`.
- Track header width (220) stays fixed: the lanes canvas is laid out from it.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :window :panels]` `{panel-id size}` (**NEW**) | this machine's `settings.edn` | `:ui/set-panel-size` | no / no, as `:grid-split` today |
| the size while dragging | view-local, `fx/ext-state` | the handle | no |

Read through `subs/panel-size`. Under D2 B the map moves to `[:ui :panels]` and `saved-panels` isn't written.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:ui/set-panel-size {:panel id :size n}` | **NEW** | the handle and both SplitPanes, on release | yes |
| `:ui/reset-panel-size {:panel id}` | **NEW** | the same, on double-click | yes |
| `:settings/write` | yes | `wrap-settings-autosave` | effect |

## 7. Contract, examples and invariants

```clojure
;; laser-show.state.panels: px, except the two dividers whose sides both grow
{:main/preview       {:unit :fraction :default 0.65 :min 0.0 :max 1.0}
 :projectors/strip   {:unit :fraction :default nil :min 0.0 :max 1.0} ; nil: default-divider decides
 :projectors/left    {:unit :px :default 348.0 :min 280.0 :max 520.0 :leave 560.0}
 :projectors/middle  {:unit :px :default 296.0 :min 240.0 :max 480.0 :leave 290.0}
 :zones/groups       {:unit :px :default 230.0 :min 160.0 :max 420.0 :leave 400.0}
 :zones/details      {:unit :px :default 260.0 :min 200.0 :max 480.0 :leave 200.0}
 :vibes/list         {:unit :px :default 310.0 :min 220.0 :max 480.0 :leave 420.0}
 :cue-chain/left     {:unit :px :default 280.0 :min 220.0 :max 480.0 :leave 560.0}
 :cue-chain/list     {:unit :px :default 300.0 :min 140.0 :max 520.0 :leave 140.0}
 :effect-chain/list  {:unit :px :default 320.0 :min 220.0 :max 520.0 :leave 360.0}}

;; settings.edn: only what was moved
{:window {:width 1440.0 :height 900.0 :panels {:zones/groups 310.0 :main/preview 0.58}}}
```

`:leave` is the least the rest keeps during a drag. The limits are first guesses: P1 and P2 check each at 1200 × 800 and at the dialog's minimum size.

| Given | Result |
|---|---|
| `:zones/groups` at 230, dragged +80, plenty of room | 310 |
| the same, dragged +500 | 420 (`:max`) |
| the same, dragged −200 | 160 (`:min`) |
| at 230, +150, but the rest is 450 wide | 280 (the rest keeps 400) |
| saved as `##NaN`, `"7"`, −1 or an unknown id | dropped: the default |

Invariants:
- A drag stores one size, on release.
- Moving a panel changes neither undo nor the unsaved mark.
- Resizing the window stores nothing, and px panels keep their size. When there isn't room they shrink towards `:min`, and grow back.
- For a `:right` or `:bottom` panel, dragging towards the rest makes it bigger.

**Pin, committed first:** `settings-file-test` round-trips `:panels` and refuses the bad values above, replacing its `:grid-split` rows (`test/laser_show/state/settings_file_test.clj:135-149`).

## 8. Tests

- `laser-show.state.panels-test/drag-size-test`, `clamp-size-test` (**NEW**): the table above, and every default is inside its limits.
- `laser-show.events.ui-handlers-test/panel-size-is-this-machines-setting-test` (**NEW**, replaces the two `grid-split` tests at `:146`, `:162`): set, reset, bad number, unknown id, no undo, not dirty.
- `laser-show.events.settings-autosave-test`: its `:ui/set-grid-split` row (`:40`) becomes `:ui/set-panel-size`.
- `laser-show.ui-test.resizable-panels-test` (**NEW**, `^:os-specific`): for each px panel, drag, release, leave and come back, double-click; plus a window shrunk and grown again.
- Stay green, changed only for the new event and path: `grid-test/split-position-is-remembered-test`, `projectors-layout-test`. A new case there: after a double-click the Projectors divider follows its default again.
- P3: `timeline-editor-test/timeline-detail-height-survives-reopen` and `timeline-cell-switch-keeps-detail-height`.
- Look at headless screenshots of each changed tab and dialog, before and after, at the default, smallest and largest sizes.

## 9. Out of scope / alternatives considered

- **Out of scope:** panels that float, dock or swap places; track header width; the heights of the preset and effect banks; the grid's cells, which already follow their space.
- **SplitPane everywhere:** it stores a fraction, so a sidebar's position must be converted from px once the window has a size, and again as it changes. The Projectors tab already needs about 35 lines of listeners for that. A px handle needs none, so SplitPane stays only where both sides grow.
- **Refactor, not replace** (rule 12): views keep their contents, and only the wrapper around each panel changes.

## 10. Phases and merge order

One agent, one phase at a time: they share the component. P1, then P2, then P3 when the timeline branches have landed. P1 and P2 can land without P3.
