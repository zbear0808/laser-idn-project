# Verify 6: UI, drivers, tooling

Checks `07-ui.md` F1, F3 to F8, F10; `02-output-input.md` F2, F6 to F12; `08-tooling.md` 2 to 7. Code at `5ee1aba6`. Mutations ran in a copy under `/tmp`, one focused namespace at a time. UI suites weren't run, so every UI verdict is *Read*.

## 1. Verdicts

Lines are the area reports' own, helpers included where they go too. "S-R" means it touches light, saved files or a `Safety-reviewed` commit.

| Finding | Tests | Area says | Mine | Test lines | src lines | S-R |
|---|---|---|---|---|---|---|
| 07 F1 | `done-detach-and-failed-start-…`, `hidden-bank-preview-…`, `drop-a-card-before-another-test` | shrink, with src | **confirmed**, *Read* | 71 | ~30 | no |
| 07 F3 | the 8 tests it lists | cut test | **confirmed**, all 8, *Read* | 147 | 0 | no |
| 07 F4 | `old-learn-callback-…`, `new-show-learn-survives-…` | cut test | **confirmed**, *Ran*; its reason is corrected below | 122 | 0 | no |
| 07 F5 | `primary-click-resolves-current-cue-test` | cut test | **confirmed**, *Read* | 48 | 0 | no |
| 07 F6 | `slider-re-rendered-for-another-effect-…` | cut test | **confirmed**, *Read*; one check is lost | 48 | 0 | no |
| 07 F7 | `behavior-changed-while-waiting-…` | shrink | **confirmed**, *Read* | 29 net | 0 | no |
| 07 F8 = 08 F2 | `a-later-fixture-that-throws-…` | fold | **confirmed**, *Read*; count once | 22 net | 0 | no |
| 07 F10 | `interrupted-press-finishes-once-test`; the `list-dnd` pair | shrink; cut, shrink | **confirmed**, *Read* | 17 | 0 | no |
| 02 F2 | `a-host-is-looked-at-again-after-an-error-test` | shrink, with src | **confirmed, but already gone on wave 4**, *Ran* | 41 | ~17 | yes |
| 02 F6 | `c-13-dark-tail-before-close-test` | shrink | **confirmed**, *Ran* | 8 | 0 | no |
| 02 F7 | `a-port-that-outlives-its-disconnect-…` | cut test | **confirmed**, *Ran*; leaves its guard untested | 23 | 0 | no |
| 02 F8 | `a-close-heard-after-a-reconnect-…` | cut test | **confirmed**, *Ran*; leaves its guard untested | 18 | 0 | no |
| 02 F9 | `a-note-off-after-all-notes-off-…` | cut test | **confirmed**, *Read* | 13 | 0 | no |
| 02 F10 | `an-unreadable-list-is-logged-once-…` | cut both | **confirmed**, *Ran* | 10 (16-line file) | ~5 | yes |
| 02 F11 | `broken-namespace-fails-the-same-after-a-restart-test` | cut both | **refuted**, *Ran*: keep both | 8 stay | 6 stay | no |
| 02 F12 | `a-socket-that-can-not-be-set-up-is-closed-test` | cut test | **confirmed, but already gone on wave 4**, *Read* | 8 | 0 | yes |
| 08 F3 | `a-truncated-trace-…`, `a-malformed-state-header-…` | cut both | **confirmed**, *Ran* | 12 | ~16 tooling | no |
| 08 F4 | `recent-stats-reads-past-a-stale-head-test` | cut both | **confirmed**, *Ran* | 9 | 1 | no |
| 08 F5 | `optional-tools-load-only-in-dev-test` | shrink | **confirmed**, *Ran* | 10 | 4 | no |
| 08 F6 | `no-metadata-never-drives-test` | shrink | **confirmed**, *Ran* and *Read* | 5 | 1 | no |
| 08 F7 | three in `tlc_test.clj` | shrink | **confirmed**, *Ran* for the interrupt, *Read* for the rest | 17 | 4 tooling | no |

## 2. Refuted

### 02 F11: the guard is what lets a fixed add-on load beside a broken one
The finding says a second start in one JVM is the only real way in, and that the harm is a less useful reason. Both are wrong.

- **A likelier way in, at one start:** the folder holds `addon-1.0.jar`, which doesn't compile, and the fixed `addon-1.1.jar`. Both have the same namespaces. `docs/OUTPUT_DRIVERS.md` § 4.1's own example jar has its version in its name (`acme-nova-0.3.0.jar`), and Install replaces a jar only when the file name is the same (`install!`). So the ordinary way to ship a fix leaves both. That is one uncommon condition (an add-on that doesn't compile) and an ordinary one.
- **The harm:** the good add-on doesn't load, at every start, until someone deletes the old jar. Its projectors say "driver is not installed" and stay dark.
- **Why:** the failed `ns` form leaves its name in `*loaded-libs*`, though Clojure removes the namespace. The next `require` then does nothing, and `find-var` throws. `contains? loaded id` doesn't stop this, because the failed 1.0 never counts as loaded.
- **Ran:** I put both jars in one folder and called `load-all!`.

| | `addon-1.0.jar` | `addon-1.1.jar` |
|---|---|---|
| with `forget-failed-load!` | failed, "broken on purpose" | **loaded** |
| without it | failed, "broken on purpose" | **failed**, "No such namespace: …sample.driver" |

- `broken-namespace-does-not-stop-others-test` doesn't cover it: `jar/build!` gives each jar its own namespace root.
- **Better test:** replace the restart test with the 1.0 and 1.1 case. It names the real reason for the guard. The cut's own test does go red without the guard, so keep it until then.

## 3. Confirmed, with something to add

### 02 F2 and F12: drop them from the owner's list
**The owner reversed the rule these protect** (`plans/2026-12-22-improvement-review/00-overview.md:20`, 2026-12-23: a broadcast or multicast host is allowed, with a warning). `41cdf3c2` on `origin/improvement-review/wave4` does it and isn't on master yet. There the socket has `SO_BROADCAST` **on**. `RECHECK_MS`, `os-refused?`, `recheck-due?`, `check-address!`, F12's test and `a-session-never-asks-the-os-to-broadcast-test` are gone. Cutting them here as well only makes a merge conflict.

On the question asked, for the code at `5ee1aba6`:

| OS | A send to a directed broadcast with `SO_BROADCAST` off | Source |
|---|---|---|
| Linux | `EACCES`, for a route marked broadcast | `net/ipv4/udp.c` v5.10, `udp_sendmsg` |
| macOS | `EACCES`, when the address is the outgoing interface's broadcast | xnu `bsd/netinet/ip_output.c`, `IP_ALLOWBROADCAST` |
| Windows | documented as `WSAEACCES` | Microsoft Learn, `sendto` |
| Windows, in practice | **may be delivered**: two nmap developers sent to broadcast addresses without the option in 2010 | seclists.org nmap-dev 2010/q2/477; old, *unverified* here |

**Removing the re-check lets no light reach anywhere new, even if Windows delivers.** The re-check runs only after a send error that reads as the OS's refusal. Where the OS delivers the packet there is no such error, so the re-check never runs. It only changes the message. *Ran:* with the `on-error` clause gone, only the first two blocks go red (lines 230 to 253); the third, a name that moves to a broadcast address, stays green.

### 07 F3: how long the window is

| What | Time | Source |
|---|---|---|
| A render pass, two editors open | median 6 to 7 ms | `editor-fps-plan.md` § 8 (at `21f122b7`), headless |
| Gap between pulses during a drag | median 16 ms; 0 or 1 of 123 over 20 ms | same |
| A render pass with `:dev-validate` | about 38 ms | same |
| FX thread, 1,746 pings | median 0.1 ms, one of 195 ms | `2026-12-09-protocols/as-built/p5a-raster.md:36` |
| ⌘S, on the event thread | 131 to 137 ms, first save 180 to 210 ms; 459 to 508 ms for 145 cues | `2026-12-22-improvement-review/00-overview.md:16` |

- So the window is normally a frame or two. The refuter the finding names, an event thread "often busy for 200 ms or more", happens only at ⌘S. That needs a third act: save, reorder, then reach another control, all within the save.
- **The coverage holds even if the window were wider.** I looked for a likelier way in through a text field that commits as it loses focus when its effect is deleted. It exists, but it ends in the same handlers:
  - The Modulate toggle, modulator fields, colour, preset and Target events do nothing when they name no id. A template that lost its id would turn the ordinary UI tests of those controls red.
  - `:chain/*` parameter events do fall back to the place. Each editor builds them from one address (`base-event-params`, `projector-effect-address`), and the siblings that stay check it: `item-effect-inputs-behind-a-reorder-…` and `a-curve-point-behind-a-reorder-…`. **Those two must stay**, with `preset-edits-behind-a-reorder-…`.
- `min-and-max-from-one-render-…` is covered by `field-patches-use-stored-config-test`, "Min and Max from one render both stay".

### 07 F4: right verdict, wrong refuter
The report would be refuted by `replace-learn-listener!` no longer comparing ids. I removed the comparison: `input-test` (33 tests) and `trigger-walk-test` stay green, so **no unit test I ran checks it**. By reading, the two cut tests wouldn't catch it either. The exchange runs on the event thread, in order, so the slot always holds the id it expects. They guard an older design, in which the callback cleared the slot as it returned, and no code path does that now. The cut stands. The comparison may itself be a guard nobody needs, but that is a new finding, not part of this one.

### 07 F6
The effect's id inside `slider-source-id` goes unchecked. It is a pure function, so a two-line unit test (two effects give two ids) keeps the check if the owner wants it.

### 07 F1
I searched again: one `startDragAndDrop`, every drag goes through `dd/start-drag!`, and `::active-drag` is read only by `active-drag`. `end-drag!` finds no scene for a node that has left, so its entry stays until the next drag starts. That is one held node, and no drop can read it. The src cut wasn't compiled.

### 02 F6
The dropped block proves less than the report thinks. With `(empty? in)` removed from `no-dark-tail?`, `recording-driver-test` stays green, this block included: `sender-alive?` already excuses a send in flight. So that clause can go too.

### 02 F7 and F8: "covered by" is not coverage
- F7: with `registered?` always true, only the cut test goes red. `stale-handler-ignored-after-disconnect-test` checks the handler, not `registered?`.
- F8: without `(not (bc/active?))`, only the cut test goes red.
- Both are still a rare condition with a minor harm, so the table says cut. The owner should know that each guard stays with no test.

### 02 F10
With the flag gone, `driver-test` and `discovery-test` stay green. An unreadable list would log once for each Scan and once for each laser's address check. On wave 4 the driver no longer reads the list.

### 08 F3
I ran the pinned TLC 2.19 on two new specs: an action with two parameters, and a step with no name. Both headers are in the form the reader expects (`State 2: <Send line 5, …>`), with no arguments printed. So a new model can't reach the guard either. With the lines cut, only these two tests go red. A move to a newer TLC would still need another look.

### 08 F6
`:track` and `:metadata?` come from one expression in `deck-from-status`, and both writers of `:show-id` give nil without a track. Simulated decks go through the same function. The harm, if it could happen, is the wrong show and not light outside the zone.

### Clean src cuts, *Ran*
With each guard gone, only the tests or blocks being cut go red: 08 F3, F4, F5, F6 and F7's interrupt.

## 4. What survives

| | Tests cut or folded | Tests shrunk | Test lines | src lines | Tooling lines |
|---|---|---|---|---|---|
| 07 (F8 counted here) | 14 | 6 | 504 | ~30 | 0 |
| 02, without F2 and F12 | 4 | 1 | 72 | ~5 | 0 |
| 08 | 3 | 5 | 53 | 6 | ~20 |
| **Survives** | **21** | **12** | **about 629** | **about 41** | **about 20** |
| Already gone on wave 4 (02 F2, F12) | 1 | 1 | 49 | ~17 | 0 |
| Refuted (02 F11) | 1 stays | | 8 stay | 6 stay | |

One surviving finding touches a `Safety-reviewed` commit: 02 F10, logging only.
