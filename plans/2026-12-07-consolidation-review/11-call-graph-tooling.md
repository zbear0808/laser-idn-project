# 11 · Call-graph tooling: a var DAG for reachability, test-only vars and callers

Status: research, read-only (2026-12-08). Scratch, trial outputs and the prototype: `/tmp/callgraph-research/` (`outputs/`, `callgraph.clj`).
Asked: which tools build a var → var call graph for this repo, so "what only tests call", "what the app's entry points reach", "who calls X transitively" and "which namespaces cluster" are cheap from now on.

## 1. Answer in one paragraph

Nothing off the shelf does **reachability from roots**, which is the question that matters here. Every tool that does var-level analysis on Clojure today reads clj-kondo's analysis (`var-definitions` / `var-usages` with `:from-var`), and that data already **is** the call graph. The recommendation is a ~165-line `scripts/callgraph.clj` on clj-kondo's analysis (prototype below, run on this repo): roots = `laser-show.app/-main` + the top-level forms of every namespace the app loads (that's where `register-effect!`, `register-modulator!`, `register!` registrations run) + the defs a `defstate` call makes + the add-on API + quoted symbols (`requiring-resolve`). It reports dead vars split into none / test-only / dev-only and direct / transitive, a `why` path from a root, transitive callers or callees, namespaces with one dependent, and dot or EDN for anything else. clj-xref is the best ready-made browser for who-calls; carve's `:aggressive` report is a cheap second opinion; clojure-lsp's `unused-public-var` stays as the editor-time check. Its config here has a bug: see §4.3.

## 2. Results on this repo (prototype, kondo 2026.10.26, src+dev+test+test-resources/addons)

One kondo run: 9–12 s (13,417 var defs, 237,941 var usages). The whole `dead` command takes 13 s of wall time.

**The 208 rows of `dead-vars.tsv`:** 181 are unreachable from the app's roots in the raw graph. With the prototype's final roots and filters, **167 are reported dead**. The 41 it doesn't report:

| rows | why | right call? |
|---|---|---|
| 24 `state.domains/*-initial` | made by `defstate` (kondo's hook expands it to `def`); the macro registers them at load | yes: false positives in the tsv |
| 3 `css.reload/reload-all-styles!`, `dev.reload/reload-app-code!`, `state.core/save-state-debug!` | reached through `requiring-resolve '…` / `resolve '…` in `events/core.clj:545-546` and `menu.clj:447` | yes: false positives in the tsv |
| 12 `output.api/*` (X Y R G B, blanked?, encode-points!, scale-xy …) | the published add-on API: rooted through `:api-namespaces` | yes: add-on jars call them (test-resources/addons uses blanked? and scan-duration-us) |
| 2 `idn.output-config/OutputConfig`, `map->OutputConfig` | defrecord-generated vars are left out as structural | `map->OutputConfig` really is unused; leave records out anyway |

**Vars that only become dead transitively** (alive by dead-vars.clj's rule, because a dead var, often in the same namespace, uses them): the prototype reports **107 more src vars** (92 transitive, 15 direct ones the tsv skipped as private or self-used). By namespace (`outputs/extra.txt`):

- `animation.effects` (test-only, 1): apply-effects-one-by-one
- `animation.modulation` (test-only, 1): any-param-requires-per-point?
- `animation.modulation-diagnostics` (none, 4): !diagnostic-state, analyze-params, test-modulator-with-points, get-captured-data
- `animation.time` (none, 1): bpm->ms-per-beat
- `app` (dev-only, 2): start-test!, test-mode?
- `backend.output-runtime` (dev-only, 1): registry
- `events.core` (dev-only, 1): write-state!
- `experiments.check-max-chroma` (none, 1): check-max-chroma
- `experiments.dnd-repro` (none, 9): state, log, draggable-item, drop-target, dnd-view, root-view, dialog-view, app-view, renderer
- `idn.driver` (test-only, 1): DEFAULT_CHANNEL_ID
- `idn.fragmentation` (test-only, 1): MAX_FRAGMENTS_PER_FRAME
- `idn.hello` (none, 7): send-ping, send-rt-close, send-rt-abort, service-type-names, ping-device, discover-and-register!, discover-and-register-with-services!
- `idn.hello` (test-only, 15): CMD_PING_REQUEST, CMD_PING_RESPONSE, CMD_RT_ABORT, !dac-registry, get-dac-registry, register-dac!, clear-dac-registry!, get-dac, list-dacs, update-dac!, !dac-sequence-counters, get-dac-sequence, send-to-dac!, send-to-all-dacs!, get-available-dacs
- `idn.stream` (test-only, 4): empty-frame-packet, parse-channel-message-header, parse-channel-config-header, packet-info
- `input.djlink` (dev-only, 3): reset-positions!, active?, set-simulated!
- `input.djlink-sim` (dev-only, 17): default-caps, !sim, lock, now-ms, send!, start!, stop!, change!, restatus, move!, with-track, place!, add-deck!, play!, seek!, set-pitch!, set-master!
- `input.djlink-sim` (none, 2): caps-of, load-track!
- `input.router` (test-only, 1): register-handler!
- `input.store` (test-only, 2): get-continuous-value, clear-continuous-values!
- `profiling.jfr-profiler` (dev-only, 19): output-dir, default-max-age, default-max-size, ensure-output-dir!, !recording, !stream, !spike-callback, parse-size, parse-duration, start-recording!, stop-recording!, recording-active?, dump-recording!, start-spike-detection!, stop-spike-detection!, spike-detection-active?, spike-auto-dump!, status, list-recordings
- `services.show-clock` (dev-only, 1): running?
- `state.extractors` (none, 3): preview-config, link-bpm, project-file
- `state.extractors` (test-only, 2): projectors, projectors-items
- `state.persistent` (dev-only, 2): machine-config-keys, default-show-files
- `subs` (none, 1): zone-group
- `subs` (test-only, 3): projectors-in-zone-group, virtual-projectors-in-zone-group, show-title
- `triggers.tap-tempo` (test-only, 1): beats-per-minute
- `views.components.drag-drop-cell` (test-only, 1): drag-content

How to read them: `dev-only` (48) means only dev/ reaches them: user.clj's JFR and djlink-sim helpers, and the test-mode API that AGENTS.md documents (`start-test!`, `test-mode?`, `write-state!`, `output-runtime/registry`). Those need a keep list, or should move to dev/. `idn.hello` (22) is under the owner's 2026-12-07 keep decision (the kondo config's `:exclude-regex laser-show\.idn\..*`). The rest are real: `input.router/register-handler!` (only `on-note!`/`on-control!`/`on-trigger!` call it, and only tests call those), `subs/show-title` (only the dead `show-list-rows` uses it), `animation.modulation-diagnostics` and `experiments/*` (nothing loads them).

Samples:

```
$ clj -M:callgraph why 'laser-show.animation.colors/oklab->rgb'
laser-show.app/-main
  -> laser-show.app/start!
  -> laser-show.app/create-app
  -> laser-show.views.root/root-view
  -> laser-show.views.root/dialog-registry
  -> laser-show.views.dialogs.zone-pattern-editor/zone-pattern-editor-dialog
  -> laser-show.views.dialogs.zone-pattern-editor/content
  -> laser-show.views.components.effect-parameter-editor/effect-parameter-editor
  -> laser-show.views.components.effect-parameter-editor/custom-param-renderer-internal
  -> laser-show.views.components.effect-param-ui/custom-param-renderer
  -> laser-show.views.components.visual-editors.hue-shift-canvas/oklab-hue->rgb
  -> laser-show.animation.colors/oklab->rgb

$ clj -M:callgraph dead | head -3        (kind, how, file:line, var, test callers)
test-only  direct      src/laser_show/animation/chains.clj:48  laser-show.animation.chains/can-add-group-at-path?  4
test-only  transitive  src/laser_show/animation/effects.clj:370 laser-show.animation.effects/apply-effects-one-by-one 0
none       transitive  src/laser_show/animation/modulation_diagnostics.clj:26 …/!diagnostic-state 0

$ clj -M:callgraph callers 'laser-show.input.router/register-handler!'
src   laser-show.input.router/on-any! … on-trigger!      (4 src, all dead)
test  laser-show.input.router-test/… (14)   test laser-show.ui-test.keyboard-trigger-test/with-input-mapper

$ clj -M:callgraph dot 'laser-show.input.router/on-note!'
digraph callgraph {
  "laser-show.input.router/on-note!" -> "laser-show.input.router/register-handler!";
  "laser-show.input.router-test/on-note-test" -> "laser-show.input.router/on-note!";
  "laser-show.input.router/register-handler!" -> "laser-show.input.router/!router-state"; }

$ clj -M:callgraph ns-single | head -3    (namespace, its only src dependent, var refs)
laser-show.animation.effects.points    laser-show.routing.rig             1
laser-show.animation.generators        laser-show.animation.presets       8
laser-show.animation.modulator-defs    laser-show.events.handlers.modulator 2
```
111 of 294 src namespaces have exactly one src dependent (the 9 css.* modules under css.core are expected). That's a starting list of namespaces to fold. Heavier clustering (weighted ns graph, communities) is one `edn` dump into ubergraph or Gephi away.

**A keyword pass (tried in the REPL, not in the script):** kondo's `:keywords` analysis found **12 event types that only a handler's `case` names**: nothing in src dispatches them. They are candidate dead branches, which no var graph can see: `:grid/select-cell`, `:grid/open-cell-editor`, `:grid/cell-clicked`, `:input/gamepad-enable`/`-disable`, `:input/osc-enable`/`-disable`, `:projectors/toggle-device-expand`, `:timeline/pause`, `:timeline/set-track-muted`, `:timing/link-enabled`, `:timing/set-phase-offset-target` (grep finds each once, in its handler). Check for keywords built at run time before deleting any of them.

## 3. Tools surveyed

Versions are checked against the Clojars or Maven Central metadata, and activity against the GitHub API, on 2026-12-08.

| tool | level | gives | version / last activity | trial on this repo |
|---|---|---|---|---|
| **clj-kondo analysis API** | var + ns + keywords + quoted symbols | `var-usages` with `:from`/`:from-var` = the edge list; `:symbols true` gives quoted `'ns/x`; hooks (our `defstate` hook) and `:lint-as` expand macros | `clj-kondo/clj-kondo 2026.10.26` (the repo's pin; pushed 2026-12-07) | ✅ 9–12 s for src+dev+test. This is what the prototype is built on |
| kondo `:unused-public-var`? | – | kondo has no such linter: unused **private** var only. The public one is clojure-lsp's | – | – |
| **clojure-lsp** (`diagnostics`, `dump`, call hierarchy in the editor) | var | `:clojure-lsp/unused-public-var` (any reference keeps a var, tests included, no transitivity); `clojure-lsp dump` writes kondo analysis plus classpath; incoming/outgoing call hierarchy is LSP-only (one level per request) | `com.github.clojure-lsp/clojure-lsp-standalone 2026.10.15-11.42.38` (pushed 2026-12-07) | ✅ `clj -Sdeps '{:deps {com.github.clojure-lsp/clojure-lsp-standalone {:mvn/version "2026.10.15-11.42.38"}}}' -M -m clojure-lsp.main diagnostics --project-root . --raw`, 30 s: 55 unused public src vars, **23 of them defstate false positives** (§4.3), 106 unresolved-symbol noise from `dev/cljfx/dev/help.clj` |
| **carve** | var | unused vars; `:aggressive` repeats until none are left (transitive); `:ignore-vars`, `:api-namespaces`, `.carve/ignore`; can delete them (`:out-dir` for a copy) | `io.github.borkdude/carve 0.3.5` (jar from 2023-01; repo pushed 2025-03) | ✅ report mode, on a copy: `{:paths ["src" "dev"] :aggressive true :report {:format :text}}`, 10 s: 299 src vars. Of those, 234 match the prototype; the other 39 are false positives (24 defstate, 3 requiring-resolve, and what they reach: `domains/default-bpm`, `tap-tempo/make`, `dev.reload`'s helpers). No roots: everything a `-main` reaches stays alive, so `experiments/dnd-repro` survives |
| **clj-xref** (danlentz) | var + ns | builds an EDN xref database on kondo; `who-calls`, `calls-who`, `graph` (transitive callees), `unused`, `ns-deps`, protocol and multimethod queries; ships a Claude slash command | `com.github.danlentz/clj-xref 0.1.1` (2026-04; 26 stars) | ✅ `clj -Sdeps '{:deps {com.github.danlentz/clj-xref {:mvn/version "0.1.1"}}}' -X clj-xref.tool/generate :paths '["src" "dev" "test"]'`: 22 s, a 16 MB EDN file (`init` alone reads only deps.edn's `:paths`, so src). `unused` = no reference at all (3,742 hits with tests included, mostly deftests); no roots or reachability, misses quoted symbols (lists `reload-all-styles!`) and defstate. Bundles kondo 2026.01.19 |
| **morpheus** | var | a dot/svg/png per var (its dependencies and its usages), on kondo + loom | git only (`benedekfazekas/morpheus`, last push 2022-03; not on Clojars) | ❌ needs the graphviz `dot` binary even for `-f dot` (`Exec failed, error: 2`); graphviz isn't installed and I didn't install it. One file per var: unusable at 5.7k vars |
| **clj-depend** | ns | layer rules (which namespaces may require which), with a CLI and a lein plugin | `com.fabiodomingues/clj-depend 0.11.1` (2025-05) | not tried: the repo already enforces layers with kondo's `:discouraged-namespace` ns-groups |
| **tools.namespace** | ns | `clojure.tools.namespace.find` / `parse` / `dependency` build the require DAG (`transitive-dependents` and so on) | `org.clojure/tools.namespace 1.5.1` (2026-01; `:dev` pins 1.5.0) | not needed: kondo's `namespace-usages` give the same graph |
| vizns | ns | dot or svg of requires | git only (`dkarvik/vizns`, 2024-01) | skipped: needs graphviz, namespace level only |
| lein-ns-dep-graph | ns | png of requires | lein only (0.4.0-SNAPSHOT, 2021) | skipped: no deps.edn support |
| grasp | form patterns | grep code with spec regexes (e.g. every `(register-effect! {…})` shape) | `io.github.borkdude/grasp 0.2.5` (2026-04) | not a graph; useful for auditing root patterns |
| codeq | defs per git commit in Datomic | history of definitions, no call edges | `Datomic/codeq` (pushed 2026-06; old design) | not suitable |
| blast-radius (fulcrologic) | var + keywords | change impact from a commit range, keyword data coupling, on kondo | GitHub-release jar through a bb launcher, not on Clojars (pushed 2026-12-05, 5 stars) | not tried: built for Fulcro/Datomic, and it asks "what does this diff affect", not "what's dead". Worth watching for keyword coupling |
| loom / ubergraph / datascript | graph libs | SCCs, shortest paths, topological sort, datalog over edges | `aysylu/loom 1.2.4` (2026-11), `ubergraph/ubergraph 0.9.0` (2024-05), `datascript/datascript 1.8.1` | loom 1.0.2 pulled ClojureScript 1.7 into the classpath. A plain BFS over a map (10 lines) answers every question above; take one of these only for communities or cycles |

## 4. Recommendation

### 4.1 Setup

1. **`scripts/callgraph.clj` with a `:callgraph` alias** (sketch in §5; `/tmp/callgraph-research/callgraph.clj` ran on this tree, and kondo reports 0 errors and 0 warnings for it under the repo's config):
   ```clojure
   :callgraph {:replace-deps {clj-kondo/clj-kondo {:mvn/version "2026.10.26"}}
               :replace-paths ["scripts"]
               :main-opts ["-m" "callgraph"]}
   ```
   Commands: `dead`, `why <var>`, `callers <var>`, `callees <var>`, `ns-single`, `dot <var>`, `edn`. Quote vars in the shell: `oklab->rgb` without quotes redirects stdout to a file named `rgb`.
2. **Point the `deslop` and `architecture-review` skills at it** (a dead-code pass runs `clj -M:callgraph dead`, and a review runs `callers` before a deletion) instead of growing dead-vars.clj.
3. **Keep clojure-lsp's `unused-public-var`** for editor time, and fix its defstate exclusion (§4.3).
4. **Optional:** carve's `:aggressive` report as a second opinion before a big deletion: `clj -Sdeps '{:deps {io.github.borkdude/carve {:mvn/version "0.3.5"}}}' -M -m carve.main --opts '{:paths ["src" "dev"] :aggressive true :report {:format :text} :ignore-vars [...]}'`. Never run it without `:report` or `:out-dir`, since it rewrites files. A carve config only fits for its deletions, with the same roots copied into `:ignore-vars` and `:api-namespaces`. That makes two root lists to keep in step, so I wouldn't commit one.
5. **Optional:** clj-xref for interactive who-calls / calls-who browsing from a REPL or an agent. It overlaps the script's `callers`, so add it only if people want its query API.

### 4.2 How the false positives are handled

| source of a false "dead" | handling |
|---|---|
| Registries (`register-effect!`, `register-modulator!`, `register-compiler!`, driver `register!`, input-router listeners) | they're top-level forms: a usage with no `:from-var` becomes an edge from the namespace's `<load>` node, and a namespace that a reached namespace requires is loaded. So every registered fn is reached when its namespace loads. No list to maintain |
| `defstate` and other def-making macros | `:root-macros`: each def inside a top-level call of the macro is a root. Kondo's hook already makes the `-initial` defs |
| `requiring-resolve '…`, `resolve '…` | kondo's `:analysis {:symbols true}` records quoted symbols; each becomes an edge from its enclosing def, found by row range, since symbols have no `:from-var` |
| cljfx `{:fx/type my-view}`, `fx/sub-ctx ctx subs/x`, the event map's fns | ordinary var references, so they're already edges. Keyword `:fx/type`s are cljfx built-ins |
| Event handlers routed by `case` on a keyword | `handle-event` → `domain/handle` → `case` → private fns are plain calls. A dead `case` branch needs the keyword pass in §2 (a second report, run by hand) |
| Add-on API (`output.api`) | `:api-namespaces`: their public vars are roots |
| defrecord/deftype vars (`->X`, `map->X`, `X`), `-main` of side programs | left out as structural (interop `X.` isn't a var usage) |
| Test and REPL API (`start-test!`, `write-state!`, `flush!`, the djlink-sim and JFR helpers) | classed `dev-only`, not `none`. Either add a `:keep` set with each var's reason, or move the dev tools from `src/` to `dev/` |
| Computed symbols (`(resolve (symbol a b))`) | none in src today (I grepped `resolve`); the script can't see one, so list it in `:roots` |
| Macros without a hook or `:lint-as` | kondo records a symbol inside a `defmacro`'s syntax-quote as a usage from the macro var, so a macro's caller reaches what it expands to. I checked this: `zone-effects/log-once` → `log-once*`, `routing-debug?`. What kondo can't see is a macro that binds or defines names: the repo's 9 defmacros are covered by the `defstate` hook and the 4 colors `:lint-as`; a new one of that kind needs a hook or a lint-as to keep the graph right |
| Over-approximation | a top-level form always runs once its namespace loads (conservative); a def's value keeps what it names alive only while the def is alive |

### 4.3 Config bug found in passing

`.clj-kondo/config.edn` has `:clojure-lsp/unused-public-var {:exclude-when-defined-by #{laser-show.state.core/defstate}}`, but kondo records the hook's output as defined by `clojure.core/def`. So clojure-lsp still reports 23 `state.domains/*-initial` vars. Only `timing`, which carries `#_{:clojure-lsp/ignore …}`, is quiet. The fix is `:exclude-regex #{"laser-show\\.state\\.domains/.*-initial"}` (added to the idn one), or making the hook keep `defstate` as the definer. It's 23 lines of noise in the editor, not a behaviour bug.

### 4.4 Rules a new script must follow (AGENTS.md)

- **No `;` comments** and no `(comment …)`. Docstrings only on public vars and the ns: the prototype has them on `build`, `reach`, `path`, `dead` and `-main`, and none on its `defn-`s.
- **No `:or` or `(or x default)` defaults.** The one `or` in `build` is a real fallback chain (`:from-var`, then the enclosing def by rows, then the ns `<load>` node); name it in `build`'s docstring. Take the repo root from `user.dir`, with no fallback.
- **Lint:** CI lints `src test` only. Lint the script by hand (`clj -M:kondo --lint scripts/callgraph.clj`), or add `scripts` to the CI lint call. `comments-test`'s roots don't cover `scripts/` either (alias_sweep.clj sits there under the same convention); add `scripts` to `source-comments/roots`, or put the script under a skill (`.agents/skills/<skill>/callgraph.clj`), which those roots do cover.
- `:consistent-alias`: use the table's aliases (`kondo`, `str` match alias_sweep.clj).
- Run with `:cache false`, so it never writes `.clj-kondo/.cache`. In my trial, the CLI lint of the script did write one (removed). It reads files only and never loads app code, so it's safe while lanes run (about 1 CPU-minute).

### 4.5 Effort

The prototype works. Turning it into the committed script is **about half a day**: the alias; the docstring fixes above; a `:keep` set with a reason per var; `dead --class` filters; the keyword pass as a `events` command; and a small unit test on `reach`, `path` and `dead` over a hand-made analysis map (no kondo run). Then about 1 hour to wire the deslop / architecture-review skill text. With carve and clj-xref left out, it adds no new dependency.

## 5. Prototype (`/tmp/callgraph-research/callgraph.clj`, run as `clj -Sdeps '{:deps {clj-kondo/clj-kondo {:mvn/version "2026.10.26"}} :paths ["/tmp/callgraph-research"]}' -J-Duser.dir=<repo> -M -m callgraph dead`)

```clojure
(ns callgraph
  "A var call graph of src, dev and test, built from clj-kondo's analysis,
  with the app's roots: what the app can't reach, what only tests reach, why
  a var is reached, and who calls a var. Run from the repo root:

    clj -M:callgraph dead
    clj -M:callgraph why laser-show.animation.colors/oklab->rgb
    clj -M:callgraph callers laser-show.input.router/register-handler!
    clj -M:callgraph callees laser-show.app/start!
    clj -M:callgraph ns-single
    clj -M:callgraph dot laser-show.input.router/on-note! > on-note.dot
    clj -M:callgraph edn > callgraph.edn

  A var is reached from a root through a call or a reference in its body, a
  top-level form of a namespace that a reached namespace requires, a quoted
  symbol (requiring-resolve), or a def a root macro's call makes."
  (:require [clj-kondo.core :as kondo]
            [clojure.string :as str]))

(def ^:private config
  {:paths ["src" "dev" "test" "test-resources/addons"]
   :roots '[laser-show.app/-main]
   :root-namespaces '[laser-show.app]
   :root-macros '[laser-show.state.core/defstate]
   :api-namespaces '[laser-show.output.api]})

(defn- area [root filename]
  (let [rel (str/replace filename (str root "/") "")]
    (cond (str/starts-with? rel "src/") :src
          (str/starts-with? rel "dev/") :dev
          (str/starts-with? rel "test-resources/addons/") :addon
          :else :test)))

(defn- analyse [root]
  (:analysis
   (kondo/run! {:lint (mapv #(str root "/" %) (:paths config))
                :parallel true
                :cache false
                :config-dir (str root "/.clj-kondo")
                :config {:output {:analysis true}
                         :analysis {:keywords false :symbols true}}})))

(defn- var-node [sym] [(symbol (namespace sym)) (symbol (name sym))])

(defn- load-node [ns-sym] [ns-sym :load])

(defn- enclosing-fn [defs-by-file]
  (fn [filename row]
    (some (fn [d] (when (<= (:row d) row (:end-row d)) [(:ns d) (:name d)]))
          (defs-by-file filename))))

(defn build
  "The graph of the repo at root: :defs by [ns name], :edges as a map of
  node to the nodes it reaches, :rev the reverse, and :roots."
  [root]
  (let [a (analyse root)
        defs (into {} (map (fn [d] [[(:ns d) (:name d)] (assoc d :area (area root (:filename d)) :file (str/replace (:filename d) (str root "/") ""))]))
                   (:var-definitions a))
        enclosing (enclosing-fn (group-by :filename (:var-definitions a)))
        from (fn [u] (if-let [fv (:from-var u)]
                       [(:from u) fv]
                       (or (enclosing (:filename u) (:row u)) (load-node (:from u)))))
        ns-areas (into {} (map (fn [n] [(:name n) (area root (:filename n))])) (:namespace-definitions a))
        pairs (concat
               (for [u (:var-usages a) :let [t [(:to u) (:name u)]] :when (defs t)] [(from u) t])
               (for [s (:symbols a) :let [t (var-node (:symbol s))] :when (defs t)] [(from s) t])
               (for [n (:namespace-usages a)] [(load-node (:from n)) (load-node (:to n))])
               (for [[k d] defs] [k (load-node (:ns d))]))
        edges (reduce (fn [m [f t]] (update m f (fnil conj #{}) t)) {} pairs)
        rev (reduce (fn [m [f t]] (update m t (fnil conj #{}) f)) {} pairs)
        macro-defs (for [u (:var-usages a)
                         :when (some #{(symbol (str (:to u)) (str (:name u)))} (:root-macros config))
                         d (:var-definitions a)
                         :when (and (= (:filename d) (:filename u)) (<= (:row u) (:row d) (:end-row u)))]
                     [(:ns d) (:name d)])
        api-defs (for [[k d] defs :when (and (some #{(:ns d)} (:api-namespaces config)) (not (:private d)))] k)
        area-roots (fn [ar] (concat (for [[k d] defs :when (= ar (:area d))] k)
                                    (for [[n na] ns-areas :when (= ar na)] (load-node n))))]
    {:defs defs
     :edges edges
     :rev rev
     :roots {:app (concat (map var-node (:roots config)) (map load-node (:root-namespaces config)) macro-defs api-defs)
             :dev (area-roots :dev)
             :test (area-roots :test)
             :addon (area-roots :addon)}}))

(defn reach
  "Every node reached from roots along g."
  [g roots]
  (loop [seen (set roots) todo (vec roots)]
    (if-let [n (peek todo)]
      (let [nxt (remove seen (g n))]
        (recur (into seen nxt) (into (pop todo) nxt)))
      seen)))

(defn path
  "The shortest path along g from a root to target, or nil."
  [g roots target]
  (loop [parent (zipmap roots (repeat nil))
         todo (into clojure.lang.PersistentQueue/EMPTY roots)]
    (when-let [n (peek todo)]
      (if (= n target)
        (reverse (take-while some? (iterate parent n)))
        (let [nxt (remove #(contains? parent %) (g n))]
          (recur (into parent (map (fn [x] [x n]) nxt)) (into (pop todo) nxt)))))))

(defn- label [[n v]] (str n "/" (if (= v :load) "<load>" v)))

(defn- structural? [d]
  (or (#{'clojure.core/defrecord 'clojure.core/deftype} (:defined-by d))
      (= '-main (:name d))))

(defn dead
  "Rows for the src vars the app's roots don't reach: kind (none, test-only
  or dev-only), how (direct: nothing in src or dev uses it; transitive: only
  dead src code does), file:line, var and its test callers."
  [{:keys [defs edges rev roots]}]
  (let [app (reach edges (:app roots))
        dev (reach edges (concat (:dev roots) (:addon roots)))
        tst (reach edges (:test roots))]
    (for [[k d] (sort-by (juxt (comp :filename val) (comp :row val)) defs)
          :when (and (= :src (:area d)) (not (app k)) (not (structural? d)))
          :let [callers (disj (rev k) k)
                in-code (filter #(#{:src :dev} (get-in defs [% :area])) callers)]]
      [(cond (dev k) "dev-only" (tst k) "test-only" :else "none")
       (if (seq in-code) "transitive" "direct")
       (str (:file d) ":" (:row d))
       (label k)
       (count (filter #(= :test (get-in defs [% :area])) callers))])))

(defn- ns-single [{:keys [defs edges]}]
  (let [src? #(= :src (get-in defs [% :area]))
        deps (frequencies (for [[f ts] edges :when (src? f) t ts
                                :when (and (src? t) (not= (first f) (first t)))]
                            [(first f) (first t)]))]
    (->> (group-by (comp second key) deps)
         (keep (fn [[t fs]] (when (= 1 (count fs)) [t (ffirst (first fs)) (val (first fs))])))
         sort)))

(defn- dot [{:keys [edges rev]} target]
  (let [nodes (into (reach rev [target]) (reach edges [target]))
        keep? (fn [n] (and (nodes n) (not= :load (second n))))]
    (str "digraph callgraph {\n"
         (str/join (for [f nodes :when (keep? f) t (edges f) :when (keep? t)]
                     (str "  \"" (label f) "\" -> \"" (label t) "\";\n")))
         "}\n")))

(defn -main
  "Prints the report a command names: dead, why, callers, callees,
  ns-single, dot or edn."
  [command & [target]]
  (let [root (System/getProperty "user.dir")
        g (build root)
        t (some-> target symbol var-node)
        print-rows (fn [rows] (doseq [r rows] (println (str/join "\t" r))))]
    (case command
      "dead" (print-rows (dead g))
      "why" (println (str/join "\n  -> " (map label (path (:edges g) (:app (:roots g)) t))))
      "callers" (print-rows (map (juxt (comp name #(get-in g [:defs % :area] :load)) label) (sort-by label (disj (reach (:rev g) [t]) t))))
      "callees" (print-rows (map (juxt (comp name #(get-in g [:defs % :area] :load)) label) (sort-by label (disj (reach (:edges g) [t]) t))))
      "ns-single" (print-rows (ns-single g))
      "dot" (print (dot g t))
      "edn" (prn (select-keys g [:edges :roots])))
    (shutdown-agents)))
```

## 6. Trial outputs kept

`/tmp/callgraph-research/outputs/`: `dead.tsv` (the prototype's 274 rows), `extra.txt`, `ns-single.tsv`, `carve-agg.txt`, `carve-report.txt`, `lsp-diag.txt`, `unused-all.txt` (clj-xref). `/tmp` gets wiped, so rerun the prototype rather than rely on them.
