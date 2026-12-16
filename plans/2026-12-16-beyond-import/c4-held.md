# C4: a per-cue "While held" trigger (`:trigger-mode :held`)

**Status:** In progress (2026-12-16)   **Last verified against:** a203f1b3   Lane of [00-overview.md](00-overview.md) §10; rules in [brief-lanes.md](brief-lanes.md).

## Current behaviour
- A cue's Trigger picker offers Toggle and Retrigger (`views/dialogs/common.clj:62-65`); `:cue-chain/set-trigger-mode` stores any id at `[:chains :cue-chains [col row] :trigger-mode]` (`events/handlers/cue_chain.clj:187-193`).
- The rule: the toolbar's global mode (`[:config :cue :trigger-mode]`, `views/toolbar.clj:98-102`, `:timing/set-global-trigger-mode` `events/handlers/timing.clj:314-318`) wins unless it is `:default`; then the cue's, `:toggle` when unset (`resolve-trigger-mode`, `events/handlers/grid.clj:18-28`). Kept as is: with the global Toggle or Retrigger a `:held` cue toggles or restarts.
- A pad sends `:grid/trigger-cell` on MOUSE_CLICKED only (`views/components/grid_cell.clj:99-118`, `:293`): no release. "While held" exists only per binding: `:behavior :momentary` makes a press `:grid/activate-cell` and its release `:grid/release-cell` (`events/handlers/triggers.clj:12-30`, `:68-70`; `grid.clj:54-64`); a `:follow` binding sends `:grid/trigger-cell` on the press and nothing on the release (`triggers.clj:72-77`).
- A press keeps what it played as its key's activation (`[:trigger-runtime :activations]`, `state/domains.clj:64-65`); its release ends it (`handle-input`, `triggers.clj:119-142`). A source that can't send releases is retired (`:trigger/retire`, `:158-175`, a release made by `key-release` `:144-149`); the keyboard lets its keys go when the window blurs (`views/key_triggers.clj:26-31`, `:66-67`); New and Open forget them all (`state/persistent.clj:202`). The main window's blur sends `:vibe/window-focus` (`views/root.clj:212`), which lets go of the vibe pads only (`events/handlers/vibes.clj:60-64`).

## Design
- `common.clj` adds `{:id :held :name "While held"}` and a tooltip line; the combo gets `:id "cue-trigger-mode"`. `grid/trigger-mode` (the resolver, made public) gives `:held`.
- **Pad:** cue cells (not effects cells) send **NEW** `:grid/pointer` `{:col :row :fx/event e}` on mouse and touch press and release, decoded by `vibes/pointer-action` (`events/handlers/vibes.clj:20-36`: primary button, real touches, no popup trigger). A press on a cue whose mode is `:held` and has content plays it as `:grid/activate-cell` does and keeps the activation `{:source :pad :id [col row]} → {:type :trigger-cue :target [col row] :behavior :momentary}`; the release ends that activation as a key's does (`:grid/release-cell` on its target). The click that follows (`:grid/trigger-cell`) only selects a `:held` cell. A drag started from the pad ends with DRAG_DONE, not a release: drag-done sends **NEW** `:grid/pad-release {:col :row}`. `:grid/move-cell` moves `:trigger-cue` activations with the cue, so a drop then the release stops it where it went.
- **Bindings:** a `:follow` `:trigger-cue` press whose target resolves to `:held` is stored and played as `(assoc action :behavior :momentary)`, so its release, a repeat, and `:trigger/retire` work as a momentary key's today.
- **No release coming:** a bang (OSC with no argument) is press then release: the cue starts and stops. MIDI or OSC gone: `:trigger/retire` as today. Window blur: `:vibe/window-focus` false also sends `{:event/type :trigger/retire :source :pad}` ★ (as the keyboard and vibe pads let go on blur).
- **Others:** vibes play a cue by their role's own hold (`vibes/engine.clj` never reads `:trigger-mode`); the step grid and step pad press steps, not cues; E-STOP: a held press starts the cue dark (`ex/start-opts`, `state/extractors.clj:40-44`) and E-STOP's stop leaves the release nothing to end; BLACKOUT: a held press is a start (`:resume?`), the release stops only that cue.
- **State:** activations are `:trigger-runtime` (session only, no undo or dirty); `:trigger-mode :held` is saved with the cue chain, as Toggle is. **Converter:** BEYOND click mode I53 3 (Flash) → `:trigger-mode :held` (exact); 4 (Flash-Solo) → `:held`, approximate ("the solo isn't carried"); the cell map `{:items … :name … :trigger-mode :held}`.

| Input | Output |
|---|---|
| A `[2 1]` `:held`, global `:default`: pad press, release, click | plays (new run, `:cue` pulse), stops, selects; no activation left |
| key `:a` → `{:type :trigger-cue :target [2 1]}` (follow): press, press (repeat), release | `:grid/activate-cell` once, then `:grid/release-cell`; activation `:behavior :momentary` |
| global `:toggle` over `:held`: pad press, release, click | press and release play nothing; the click toggles A |
| pad held, window blurs; later MOUSE_RELEASED | A stops; the release ends nothing |
| pad held, A dropped at `[5 3]`, drag-done | `[5 3]` stops |

Invariants: a release ends only what its press started; Toggle and Retrigger cues play as before; a release without its activation does nothing.

## Tests
`laser-show.events.handlers.grid-trigger-test/held-cue-plays-while-its-pad-is-held-test`, `…/held-cue-follows-the-shows-trigger-mode-test`, `…/a-moved-held-cue-stops-at-its-release-test`; `laser-show.events.handlers.triggers-test/a-follow-binding-on-a-held-cue-plays-while-held-test` (keyboard, MIDI, OSC, gamepad, a bang), `…/a-blurred-window-lets-go-of-a-held-pad-test`; `laser-show.ui-test.grid-test/held-cue-plays-while-the-pad-is-held-test` (pick While held, press and release the pad, a drag-done).

## As built
- Commits: `09d13ec3` brief; `88d15597` handlers (`:grid/pointer`, `:grid/pad-release`, `grid/trigger-mode` public, `as-held` in triggers, blur retires `:pad`, holds follow a moved cue); `1ef00121` picker, pad and step glyph; `fa14ec82` deslop.
- Red then green: grid-trigger-test + triggers-test 29 failures, then 0; `grid-test/held-cue-plays-while-the-pad-is-held-test` timed out on `#cue-trigger-mode`, then passed. Also green: `vibes-test`, `grid-handlers-test`, `bindings-test`, `trigger-walk-test`, `transport-walk-test`, `history-handlers-test`, `show-lock-test`, `mapper-test`, `input.trigger-test`, `refs-test`, `dark-contract-test`, `cue-chain-handlers-test`, `comments-test`, `or-defaults-test`; UI `grid-test`, `trigger-editor-test`, `keyboard-trigger-test`, `step-grid-test`, `dark-controls-test`, `perform-test`; kondo clean.
- Outside §10's list: `events/handlers/vibes.clj` (the blur also sends `:trigger/retire :source :pad`; `vibes-test`'s exact-dispatch assertion follows), `state/domains.clj` (the activations doc names the pad), `trigger_bank.clj` (Follow's label names While held; `trigger-editor-test`'s string follows). No other lane owns them.
- A moved cue's `:trigger-cue` holds follow it, and holds on the cell it lands on go (as `refs/move-fx` does for effects): needed for a drag from a held pad, and it mends a momentary key held across a move too.
- Left: no "While held" in the toolbar's global picker (not asked); a real mouse DnD's release is checked with a fired DRAG_DONE only (no robot drag headless).
