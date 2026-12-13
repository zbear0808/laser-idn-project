# Review: halve-review P0 events lane (merge 69cd557f, `git diff daee4a3f 69cd557f^2`)

Reviewer, read-only. Worktree `halve-review-integration`, HEAD a8053fd1.

## Method
- Read each refactor commit (fb2dfff2, 7301b0cf, a330179f, 2eea6581, 3308586d, bb5c418b, 34b5e2a6) line by line.
- Docstring commits (57f050aa..6363196b): I read every src and test form at c9990122 and at 6363196b, stripped the docstrings (normalising gensyms and regexes), and compared them. Every form is equal: **no code changed in the docstring commits**.
- I compared deftest names before and after across all touched tests, and read each merged table against the deftests it replaced.
- Ran: kondo on events/, state/, subs, app and their tests: 0 errors, 0 warnings. The merge has no conflict hunks (`show --cc`).
- The lane touches no safety-stage file or var.

## Findings

### should-fix
1. **src/laser_show/events/core.clj:724-727 (`effects`) and docs/CLJFX_STATE_MANAGEMENT.md:35,46.** "a throw is logged (guard-all)" is false for `:state`, `:dev/swap-state`, `:dispatch` and `:dispatch-n`: these are in `uncaught` (core.clj:705) and propagate. The doc's Failures paragraph makes the same omission. Line 35 also says every non-inline effect "does only its side effect on its own thread", but `:project/save`, `:project/load`, `:recent/remember` (inline) and `:output/write-status` run on the event thread. Each effect's reply contract is lost from both places: `:projectors/scan` replies with `:scan-id` whatever the scan throws; `:rig/flush` dispatches `:then` even when the wait fails; the file chooser gives `:on-result nil` on cancel or with no FX thread; `:ilda/write` and `:ilda/read` have their own payloads. Rule 1 says such a contract moves to the doc. **Fix:** name the `uncaught` four in the docstring and the doc. Add an effect | payload | reply column to the doc's table, covering the inline effects too. (Read)
2. **src/laser_show/state/domains.clj:273-277 (`defstate projectors`).** The docstring is now a bare list of keys. It lost units and ranges (`:scan-rate`: pts/s, 25 000 for new projectors, 1 000-100 000), invariants (`:driver` is fixed when the projector is created, OD-11; `:driver-config` is kept while the driver isn't installed, OD-10; `:status` is runtime and not saved; `:port` defaults to 7255) and the meanings of `:fit` and `:stable-id`. Of these, only `:stable-id` and the 1 000-100 000 range appear in docs/OUTPUT_DRIVERS.md. **Fix:** move the field list to OUTPUT_DRIVERS.md (a "projector config" subsection) and point the docstring at it. (Read)

### nit
3. **events/core.clj:649-652 (`handle-event-pipeline`).**
   - The docstring leaves out `wrap-lost-update-check` and `with-fresh-learn-id`, which are in the chain.
   - It also drops why the order matters: capture sits outside normalizing, which can drop a chase marker, and inside history. events/handlers/recording.clj:13-16 lost that "why" too.
   - **Fix:** add the two names, and one clause on why to recording's docstring. (Read)
4. **events/helpers.clj:189 (`toggle-chase`).**
   - `(update state :playback cue-timing/deactivate-cue k)` is written out twice, and again in grid's `untrigger-cue` and shows' `stop-show`.
   - shows' toggle used to test `(some? intent)`; it now tests `contains?`. That is only different if an intent can be nil, which none can.
   - **Fix:** bind the stop once with a `let`. (Read)
5. **events/handlers/zone_groups.clj:122 (`ref-users`).** It reads only routing.refs, so per rule 6 it belongs in `routing/refs.clj`. The domain lane owns that file, so this is a request to that lane. (Read)

## Checked, no issue
- Every refactor is equivalent:
  - `swap-top`: the stacks always default to `[]`.
  - `toggle-chase` keeps the old branch order for both the grid and shows.
  - `write-text!` deletes tmp and rethrows; the .bak copy still happens before the move.
  - `ser/serialize` now binds the print vars: the same bytes under the app's defaults, and the clipboard and recent.edn now get the same bindings too.
  - The curve-point code inlined from effect_params is the same code, and `release-devices!` is the same as a table.
- Merged and deleted tests: each replacing table keeps the old assertions (curve rules over both domains, select modes, grid move and paste, projector host, dialog data, the filled-show round trip). history-walk's unregistered-effect test is pinned by `pipeline-test/run-event-refuses-an-unregistered-effect-test`. The replaced vibe-starter state (61a41f8b) is the same value.
- The `or` chains I sampled (`now-playing`, `ui-mode-key`, `default-rig-file`, `restore-snapshot`, `group-copy`) still name their fallback chains.

VERDICT: land (the should-fixes are docs only and change no behaviour; fix them in a follow-up docs commit)
