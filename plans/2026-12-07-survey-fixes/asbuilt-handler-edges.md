# As built: lane C, handler namespaces aren't libraries (`survey-fixes/handler-edges`)

**Base:** `4da6a4b5` (`survey-fixes/integration`). **Status:** done; waiting for the integrator.

## Commits

| Commit | Subject |
|---|---|
| `63d2f812` | refactor(playback): start-cue moves from handlers.grid to timeline.playback |
| `f346808f` | refactor(animation): the id-based item tree moves from handlers.list.helpers to animation.item-tree |
| `c9a17f95` | refactor(animation): chain-config and zone-pattern-items-path move to animation.chain-paths |
| `b3d61d1e` | refactor(events): delete the handlers.chain re-export |
| `e1c11028` | refactor(triggers): what an input event plays moves to triggers.bindings |
| `27684841` | refactor(input): the learn attempt's reads move to input.learn-attempt |
| `a39b50d3` | lint: pure dirs, triggers, views, css and subs can't require events.handlers.* |
| `6e1ffd6f`, `8276d92b` | refactor(animation): hint item-tree's indexOf (animation/ allows no reflection) |
| `d041eb30` | refactor: deslop survey-fixes/handler-edges |

## What moved, and the require edges

| Moved | From | To | Edge before → after |
|---|---|---|---|
| `start-cue` | `events.handlers.grid` | `timeline.playback` (beside `chases?`) | `vibes.engine` → `handlers.grid` becomes `vibes.engine` → `timeline.playback` |
| the whole id-based item tree (`move-items` and the rest) | `events.handlers.list.helpers` | NEW `animation.item-tree` (file moved, with its test) | `timeline.model` → `handlers.list.helpers` becomes `timeline.model` → `animation.item-tree`. The model's docstring no longer lists the exception |
| `chain-config`, `zone-pattern-items-path` | `events.handlers.chain.helpers` | NEW `animation.chain-paths` (requires only `timeline.shows`) | `subs` → `handlers.chain.helpers` becomes `subs` → `animation.chain-paths`. `chain.helpers` keeps `missing-owner?`, the instance paths and the pipeline step, and calls `chain-paths` |
| `handlers/chain.clj` | deleted | – | `events.handlers`, two tests and `keyframe.clj` used it. They now require `chain.core` or `chain-paths` |
| `bound?` and the lookup it rests on (`lookup-key`, `configured-action`, `pressed?`, `released?`, `activation`) | `events.handlers.triggers` | NEW `triggers.bindings` (requires `input.events`, `triggers.matcher`) | `views.key-triggers` and `views.components.keyboard-settings` → `handlers.triggers` become → `triggers.bindings` |
| `active-learn`, `binds?`, `learn-target`, `learning-target`, `binding-attempt`, `source-available?`, `identify-id`, `editor-cell`, `cell-behavior` | `events.handlers.input` | NEW `input.learn-attempt` | `subs` → `handlers.input` becomes `subs` → `input.learn-attempt`. The handler keeps the writes and calls these. 12 test namespaces repointed |

- `views/dialogs/unsaved_confirm.clj` only names `handlers.menu` in a docstring: it never required it, so nothing changed there.
- The subscriptions keep their exact shape (the same `fx/sub-val`/`fx/sub-ctx` over the same fns), so none got coarser.

## The kondo rule

- `.clj-kondo/config.edn` has a NEW `handler-free` filename group: animation, timeline, routing, vibes, djlink, triggers, views, css and `subs.clj`.
- It also has a NEW `handler-layer` pattern group, `^laser-show\.events\.handlers($|\.)`, which takes in the router.
- `handler-free` bans `handler-layer` at `:error` through `:discouraged-namespace`, the same way `pure-code` bans `app-state`. A namespace in several groups gets every group's bans (checked below).
- **Red** on scratch files in `/tmp` (deleted afterwards), linted with the repo's config:
  - `vibes/` requiring `handlers.grid` and the router: 2 errors;
  - `views/` requiring `handlers.triggers` and `handlers.input-mapper`: 2 errors;
  - `triggers/` requiring `handlers.input`: 1 error;
  - `subs.clj` requiring `chain.helpers`: 1 error;
  - the existing `app-state`, `device-io` and `ui-layer` bans still fired in the same files.
- **Green:** `clj -M:kondo --lint src test --parallel --fail-level warning` gives 0 errors and 0 warnings.

## `events.helpers`: allowed for now

- `events.helpers` is not in the ban. Pure dirs and one view still use it:
  - `vibes/engine.clj` uses `h/current-time-ms`;
  - `vibes/faders.clj` and `vibes/reactions.clj` use `h/ensure-item-fields`;
  - `timeline/inspector.clj` uses `h/parse-number-text`.
- tech-debt/02 reshapes these same fns: P1 makes `current-time-ms` throw without `:time`, and P2 and P4 give `ensure-item-fields` its ids from a co-effect. Moving them now would collide with 02.
- 02's P6 widens the `handlers` purity group to take in `helpers`. That's why the ban has its own `handler-layer` group: a widened `handlers` group would otherwise ban `events.helpers` here by accident.
- Once 02 lands, moving those three fns would let the pattern take in `helpers` too.

## Tests run (all green)

- **Before and after each move,** with the same counts:
  - `playback-test`, `grid-handlers-test`, `grid-trigger-test`, `vibes.engine-test`, `handlers.vibes-test` (140 tests);
  - `item-tree-test` (it was `list.helpers-test`), `list-handlers-test`, `timeline.model-test`, `timeline-handlers-test` (178 tests, 9393 assertions);
  - `chain-paths-test`, `chain-helpers-test`, `chain-params`, `keyframe`, `cue-chain`, `effects`, `modulator`, `step-grid`, `zone-patterns`, `show-lock`, `subs-test` (242 tests, 3634 assertions);
  - `triggers-test`, `trigger-walk-test` at its default seed, `matcher-test` (39 tests);
  - `handlers.input-test`, `input-mapper-test`, `input.trigger-test`, `subs-test`, `show-clock-test` (198 tests, 2380 assertions; the baseline ran on the commit before the move).
- **NEW** `laser-show.timeline.playback-test/start-cue-test`: `start-cue` had no direct test. It went green against `handlers.grid` first, then got repointed.
- After the moves: `events.core-test`, `contact-sheet-test` and `docs-test`.
- **UI, headless:**
  - `keyboard-trigger-test`, `key-filter-test` and `keys-test` (29 tests);
  - `settings-test` and `trigger-editor-test` (16 tests);
  - the 10 learn tests in the repointed UI namespaces, by name (grid, perform, zones, zone-patterns, app-lifecycle, vibes);
  - `--list` loads every UI namespace.
- `clj -M:mac-arm:reflection` passes. The `list/helpers.clj` baseline entry (2) is deleted, because `item-tree` is in `animation/` and hints its two `indexOf` calls.

## Deviations

- **The whole namespace moved for `move-items`.** It needs six private helpers, and the namespace is all pure tree edits over `animation.chains`' items, so moving one fn would have split it.
- **`chain-config` moved with `zone-pattern-items-path`.** The latter reads the former's table, and keeping both in `chain.helpers` would have left subs requiring a handler namespace.
- **No frame contact sheet.**
  - The moves change no render code: `start-cue` writes intent to state, and `item-tree` and `chain-paths` are edit-time.
  - `contact-sheet-test` itself passed with `playback/start-cue`.
- ~~`input.learn-attempt` requires `input.midi`~~: fixed in round 1, below.

## What's left

- AGENTS.md's dependency-direction line could add "and none of them, nor subs, require `events.handlers.*`". This lane doesn't own AGENTS.md (see the reply).
- `input/learn.clj` requires `handlers.input-mapper`. `input/` is outside this rule.
- The `events.helpers` uses listed above wait for tech-debt/02.

## Fix round 1 (after the merge of `survey-fixes/integration` at `ef1c2b31`, merge commit `c4fde595`)

| Commit | Subject |
|---|---|
| `400699ee` | refactor(input): MIDI and OSC status paths and the MIDI switch move to input.status |
| `6242745b` | lint: input.learn-attempt and input.status can't require a device or a handler |
| `d9047f89` | refactor(animation): item-tree drops its section headers and its :or |

- **NEW `input.status`** (pure, requires nothing) holds `midi-path`, `osc-path` and `midi-enabled?`, which is `(:enabled? m true)`.
  - The input handler drops its private path fns and calls these; `input.devices` reads through the two paths; `learn-attempt` uses all three and no longer requires `input.midi`.
  - `midi/enabled?` is deleted. `input-test` now calls `status/midi-enabled?`.
  - Edges: `subs` → `learn-attempt` → `input.midi` becomes `subs` → `learn-attempt` → `input.status`. `subs` no longer reaches `input.midi` at all.
- **kondo:** NEW `ui-input-reads` filename group (`input/learn_attempt.clj`, `input/status.clj`) bans `device-io` and `handler-layer`.
  - kondo reads only direct requires, so `ui-code`'s `device-io` ban on `subs` can't see this route; the two namespaces subs reaches through carry the ban themselves.
  - Red on scratch copies in `/tmp` (deleted afterwards): `learn_attempt.clj` requiring `input.midi` and `handlers.input`, and `status.clj` requiring `input.osc`, gave 3 errors. Clean on `src test`.
- **`item-tree`:**
  - the six section-header comments are gone, and the file ends with a newline;
  - `calculate-selection`'s `:or {selected-ids #{}}` becomes one read, `(set (:selected-ids current-selection))`, documented in its docstring. A list's state can exist without `:selected-ids` (a drag or a rename writes it first), and without that read a ctrl-click would `conj` onto nil and store a list.
  - NEW `item-tree-test/calculate-selection-without-a-selection-yet-test` pins this. It went green on the old `:or` code first.
  - Every stored `:selected-ids` is already a set (`list.clj:109`, `timeline.clj:83`), so the read changes nothing.
- `chain/helpers.clj` drops the "were removed as dead code" note from its docstring.
- **Tests, all green:**
  - unit: `item-tree`, `list-handlers`, `handlers.input`, `input-mapper`, `input.trigger`, `midi`, `devices`, `osc`, `subs`, `show-clock` (290 tests, 2888 assertions);
  - UI, headless: `settings-test`, `keyboard-trigger-test`, `trigger-editor-test` (38 tests), plus the 10 learn tests by name;
  - kondo on `src test`: 0 errors and 0 warnings; the reflection check passes.
- **Not changed:**
  - `input.midi`'s listeners (`create-midi-handler`, `create-sysex-handler`) still test `(:enabled? midi-state)`, which is off when the key is missing, where `midi-enabled?` is on. App state always has the key (`midi/initial-state`, `domains`), so the two agree in the app. Switching the listeners would change what a map without the key does, so it's left for the owner.
  - The `[:backend :input :midi|:osc …]` literals in `subs.clj` (around :2120-2186) are lane B's file during its fix round; they could use `status/midi-path` and `status/osc-path` later.
  - `animation/chain_paths.clj` stays where it is, as asked.
