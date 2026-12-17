# cljfx practice review: shared brief

**Status:** Review (2026-12-14)   **Base:** origin/master 4e9fd7bd   **Branch:** cljfx-review/review
**Worktree:** /Users/zubair/Documents/github/laser-idn-worktrees/cljfx-review (read all code here)

## The ask (the owner)
"A code quality check to ensure that our UI code lines up with cljfx expectations, we are using subscriptions properly and we aren't having unnecessary state in there either."

Read first: `docs/CLJFX_STATE_MANAGEMENT.md` (whole), `docs/STALE_CLOSURES.md`, AGENTS.md § State. The cljfx source and docs are in its jar (`clj -Spath -M:mac-arm` to find it; the `app-repl` skill says how to read a library's source from its jar): use them as the authority on what cljfx expects (`fx/sub-val`, `fx/sub-ctx`, `fx/ext-state`, `fx/ext-on-instance-lifecycle`, `fx/ext-let-refs`, `fx/ext-get-ref`, `fx/make-ext-with-props`, lifecycles, `:fx/key`, context propagation, `fx/create-component`, renderer `:middleware`/`:opts`).

Not this review: line-count consolidation and the bugs already found in `plans/2026-12-14-ui-consolidation-review/` (on branch `ui-consolidation-review/review`; `git show ui-consolidation-review/review:plans/2026-12-14-ui-consolidation-review/00-overview.md`). Don't re-report its T-4, T-5, P-6, S-2, Y-2, C-1 Esc or C-14; those are being fixed now. Earlier related reviews: `plans/2026-12-07-consolidation-review/01-views.md`, `plans/2026-12-12-halve-review/02-views-css.md`.

## Lenses (one per reviewer)
- **A cljfx idioms.** Components are fns of props returning descs; no JavaFX node built or mutated by hand where a desc/prop/ext would do; `:on-created`/`:on-advanced`/native listeners only where cljfx has no prop, and installed once, reading targets from `:user-data`; `:fx/key` on dynamic lists; `ext-` usage correct (refs, lifecycles, `ext-state` used for transient view-only state, not app data); no work that allocates a new fn/map/vector prop each render where it forces a re-mount or re-diff of a large subtree (e.g. `(fn ...)` props on nodes, fresh `:style` maps); no `fx/create-component`/`fx/instance` or `Platform/runLater` outside where AGENTS.md allows.
- **B subscriptions.** Each view reads through its supplied `:fx/context`; `fx/sub-val` only for cheap key lookups, `fx/sub-ctx` for derived values; sub fns are pure fns of context with no side effects or time reads; subs that read a whole top-level map for one key (re-run on every edit) or a sub that returns a fresh collection each time it recomputes when its inputs didn't change for consumers (defeats memoisation); parameterised subs with unstable args (fresh maps/fns as args = cache miss every render); views computing derived domain values themselves instead of a sub; subs/extractors duplicated; `state/get-raw-state` or extractors called from views; props passed down many levels when the child could subscribe; child components that lose context.
- **C state in the UI.** Every `atom`, `volatile!`, `defonce`, `ext-state`, `:user-data`, mutable Java field and cache in `views/`, `subs/`, `css/`; app/session state in `[:ui …]` of the context. For each: does it need to exist, is it in the right place (context vs ext-state vs nowhere), does New/Open/undo/close-dialog clear it, can two windows or a re-mount leave it stale, is it derivable from state already there (duplicate source of truth). Also handlers under `events/handlers/ui*.clj` that store view-only state the view could hold in ext-state, or vice versa.

## Scope split
Each lens is split into halves so no reviewer reads 25k lines:
- **half 1:** `views/root.clj`, `toolbar.clj`, `status_bar.clj`, `keys.clj`, `key_triggers.clj`, `views/tabs/**`, `views/dialogs/**`, and `views/components/*.clj` (not `visual_editors/**`, not `preview.clj`).
- **half 2:** `views/components/visual_editors/**`, `views/components/preview.clj`, `src/laser_show/subs.clj`, `subs/**`, `css/**`, `app.clj`'s renderer setup, `events/handlers/ui*.clj`.
Lens B is one reviewer over both halves' *views* and all subs (subs are its subject).

## Report shape
Your file only, in `plans/2026-12-14-cljfx-review/`. Markdown:
1. Summary (3–5 sentences).
2. Findings: numbered `<prefix>-N`, each with file:line at 4e9fd7bd, what's wrong, what cljfx / the docs expect (cite the doc section or cljfx source file), why it matters (render cost, stale value, leak, wrong data on screen), the fix, severity High/Med/Low, and *Read* or *Ran*.
3. Things checked and fine (short list, so the owner sees what was covered).
4. Proposed work: Quick wins / Medium / Larger, with files and effort S/M/L.
5. Owner questions (only real decisions).
Finish by replying with your top 5 and the report path (under 3,500 characters).

## Reviewer rules (from .opencode/agent/reviewer.md)
- Change no repo file but your report; scratch probes go outside the repo. Git: read-only commands only.
- Read and grep first. Run only what a claim needs: kondo on your paths, `clj -M:callgraph callers|why <var>`, or one focused test namespace (a non-UI one, or one small UI namespace headless). Never the full suites, the whole UI suite, ^:timing tests, seed sweeps, the scorecard, a benchmark or the app. No REPL.
- Write the report file early and add to it as you go.
