# Consolidation, wave 2: the D1 deletion lanes

**Base:** `consolidation-review/review` at the commit that adds this file. Each lane's worktree is `../laser-idn-worktrees/consolidation-<lane>` on `consolidation/<lane>`.

**Lane rules:** `brief-wave1.md` § Lane rules, word for word. They include: the first shell call checks toplevel and branch; edit only what you own; the failing test first for any behaviour change; focused tests only; kondo at warning; `deslop` before the last report; the as-built note goes in `plans/2026-12-07-consolidation-review/as-built-<lane>.md`.

## What to delete

The owner answered **all ★** on `12-dead-code-plan.md` (D-1 … D-9) and `00-overview.md` Q5 (the router's extras go). Your list is your area's rows in:
- `10-dead-<area>.md` and `10-dead-events.md` (the recommendation column);
- `12-dead-code-plan.md` § 4, D1's table.

Delete **only** those rows. Before you edit:
- Read § 10's **hold list** in `12-dead-code-plan.md`; nothing on it is deleted.
- Skip anything a D2 row gives to a tech-debt plan.

Before each deletion:
- Re-check its callers at HEAD. `rg` the name, and its keyword if it is an event.
- The call-graph prototype helps: `clj -Sdeps '{:deps {clj-kondo/clj-kondo {:mvn/version "2026.10.26"}} :paths ["plans/2026-12-07-consolidation-review/callgraph@0a8f7d78"]}' -M -m callgraph callers '<ns/var>'`. Its `why` command shows a path from a root.
- A row whose callers changed since `998732ea` goes in your reply, not into the code.

Each deletion takes its own tests. A test that still pins behaviour moves to the replacement's namespace; the area file names where. Don't delete a test that pins anything else. Commit one group per commit, with subjects like `refactor(input): delete the router's event log and switches (consolidation D1, 04 #1)`.

Deleting code changes no behaviour, so no red run is needed. The focused tests of the files you touched must stay green; record which ones in each commit body.

## Lanes

| Lane | Owns (src and their tests) | Its rows |
|---|---|---|
| `del-input` | `src/laser_show/input/**`, `src/laser_show/triggers/**` | `10-dead-input.md`, and 04 #16's input rows. The router keeps `dispatch!`, the global handlers, the learn slot and `clear-handlers!`; everything else in it goes (owner ★ Q5 / D-6, which supersedes tech-debt/03 P3's keep list). Not the `initial-state` maps or the one-line setters (D2: tech-debt/08 § 1.5) |
| `del-output` | `src/laser_show/idn/**`, `src/laser_show/output/**` (not `api.clj`), `src/laser_show/backend/**`, `src/laser_show/profiling/**` | `10-dead-output.md` D1 rows: the 28 unused spec values (D-1 ★), `point->output-values`, `default-graphic-tags`, `max-points-for-size`, stream's `DEFAULT_CHANNEL_ID`, `empty-frame-packet`, and `validate-packet` with its 3 parsers. Their tests move to idn-mock-receiver's `wire/check` and `decode-all`. That is an outside oracle: use it, never change it or its pin. `laser-show.idn.reference-test` and `test-resources/idn-reference/` stay untouched. Not Hello's registry, ping, close or the fragmentation counters (D2: tech-debt/07 P1). Keep `:max-points-per-frame` and `:transport` |
| `del-state-events` | `src/laser_show/state/**`, `src/laser_show/subs.clj`, `src/laser_show/events/**` (handlers, `show_lock.clj`, `core.clj`), `src/laser_show/app.clj`, `test/laser_show/events/routing_contract_test.clj` | See the breakdown below |
| `del-pure-views` | `src/laser_show/animation/**`, `routing/**`, `vibes/**`, `timeline/**`, `views/**`, `css/**`, `experiments/**`, `README.md`, `QUICKSTART.md`, `AGENTS.md`'s directory table | See the breakdown below |

**`del-state-events` rows:**
- `10-dead-state-subs.md`, except `save-state-debug!`, which is live.
- `end-learn`; `get-registered-domains` and the registry's unread `:fields`.
- `zones-z2` and `owned-paths`, moved into their tests.
- The 14 dead subs and the extractors they free (02 F6, verify-b), including `ex/link-connected?`.
- 02 F3:
  - the lenient branch of `load-from-zip`;
  - `deserialize`'s `:on-error` and `:default`;
  - `ensure-parent-dirs!`.
  - The clipboard's `try` needs a `catch Exception` (verify-b). Keep `load-strict`, `entry-bytes`, `read-edn-member` and `save-to-zip!`.
- The state keys no one reads and no file saves (02 F10 and 13-events-subs): the timing beat/bar fields, `:ui :selected-preset`, `:backend :logging`, `:input :router`, the MIDI note/CC maps, `[:triggers :definitions]`, `:expanded-devices`, `:last-input-time`. Leave every `[:config …]` key and `[:debug …]`.
- `10-dead-events.md`'s deletions:
  - **Except:** the gamepad pair, `:projectors/add-manual`, the trigger action branches at `events/handlers/triggers.clj:107-118` and `:shows/toggle-run`.
  - The show lock's blocked-list entries go in their own commit with the trailer `Safety-reviewed: owner D-9 ★ 2026-12-08: entries for events nothing sends; no event reaches the lock differently`.
  - Add the **NEW** test that fails when a handled event type is never sent, with an allow-list (10-dead-events).
- Remove `#_{:clojure-lsp/ignore …}` at `state/domains.clj:32`, which the kondo-defstate lane made redundant.
- **Last commit, D-4 ★:** rewrite the test uses of `reset-state!`/`assoc-in-state!` to `swap-state!` and delete both.

**`del-pure-views` rows:**
- `10-dead-animation-routing.md`, except the colour wrappers, which wait for overview Q1.
- `10-dead-timeline-views.md`, except `pass-spans` and `invariant-violations`. Fix the param-automation plan's `quantize-items` text.
- 03 F9 (`time.clj`).
- `apply-effects-one-by-one`.
- `experiments/`, with its AGENTS.md row and reflection-baseline line.
- The doc fixes in `13-features-registries.md` (README:81, :124, QUICKSTART:45, the `preset_bank.clj` docstring).
- Not `modulation_diagnostics` (D2: tech-debt/05 P3).

**Shared files.**
- `test-resources/reflection-baseline.edn`: each lane lowers only its own files' lines.
- `.clj-kondo/config.edn`: a lane that leaves an exemption with nothing left to exempt writes it under "Requests for other lanes"; it doesn't edit the file.
- UI changes (views): run the `targeted-ui-testing` skill's smallest namespaces.
