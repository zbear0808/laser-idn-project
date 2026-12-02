# 04. Reflection and lint gates

**Status:** Review, no decisions yet   **Last verified against:** d37a9449 (0bb4814d plus 4 commits; `src/` differs only in 4 lines of `inline_edit.clj`)
**Verdict:** ADAPT   **Confidence:** High   **Effort if done:** S (≤ half a day)
**In one line:** A CI load check that allows no reflection in the output path (20 warnings today, 4 on every frame) or boxed math in opt-in files (0), with a per-file baseline elsewhere (104); kondo fails on warnings once its 22 are fixed; no size gate.

## 1. The idea, for this repo

The hot code is the 60 Hz show clock, one streaming thread per projector, and per-point work at about 25,000 points/s per projector. A reflective call there costs microseconds and kilobytes each time (`fc9d310`); a boxed operation costs nanoseconds. Most of the 77k lines run only as fast as someone clicks. So the gate belongs on some directories, and it should fail on the warning itself, not on a missing `set!`. The "anti-slop" part maps onto kondo's dead-code and redundancy linters.

## 2. What already exists

- 21 of 263 namespaces set `*warn-on-reflection*`: 18 in `animation/` (e.g. `animation/effects.clj:38`), `output/lsps.clj:34`, `output/sample_format.clj:23`, `common/util.clj:3`. None in `idn/`, `backend/`, `routing/` or `services/`.
- 19 set `*unchecked-math* :warn-on-boxed` (17 in `animation/`, `common/util.clj:4`, `common/timing.clj:6`), from January's tuning (`0c3f6f26`, `7d5d54e6`, `77537cf7`). Neither warning fails anything.
- CI fails only on kondo errors (`.github/workflows/build-and-test.yml:60-64`). `.clj-kondo/config.edn:2-5` turns off three unused-code linters; `06-testing-build-tooling.md` M7 planned to turn two back on, which never happened.
- One allocation test guards the fixed encoder (`test/laser_show/idn/hello_test.clj:99-114`).
- `.github/copilot-instructions.md` doesn't mention reflection, type hints or the lint command.

## 3. Evidence of need

**Checked by running:** (1) one JVM loading all 263 namespaces with `*warn-on-reflection*` bound true (261 loaded; `css.reload` and `dev.reload` need tools.namespace), then reloading each of the 59 output-path namespaces with `*unchecked-math* :warn-on-boxed`: 12.3 s. (2) kondo on `src test`, `--cache false`, 12 extra linters on: 25.7 s. The rest is from reading.

### 3.1 Reflection warnings in app code (unique)

| Where | Count | When it runs |
|---|---|---|
| `animation/safety.clj:60` | 4 | **Every frame** of a projector with a safety zone: `guard-safety` (`backend/multi_engine.clj:133-148`) → `normalize` → `rect`, `Math/min`/`max` on boxed locals, 4 calls per rectangle |
| `idn/driver.clj:216` | 1 | Every packet, while IDN stream logging is on |
| `idn/hello.clj` | 11 | Scan, ping, socket setup, `send-to-dac!` (no engine calls it) |
| `idn/stream.clj:490`, `backend/streaming_engine.clj:707`, `output/addons.clj:234,486` | 4 | Parsing a received header, engine start, add-on load |
| **Output path** | **20** | 6 files |
| `views/` | 60 | User events: `list_dnd.clj` 30, `list.clj` 10, visual editors 16 |
| `profiling/` 21, `events/` 10, `state/` 7, `input/` 2, `app.clj` 2, `experiments/` 2 | 44 | Clicks, save/load, tooling |
| **Total** | **124** | 29 files (122 reflection, 2 `case` performance) |

Libraries add 91 (osc-clj 76, midi-clj 11, cljfx's known `coerce.clj` 1, others 3), so the check counts only `laser_show/` paths. The safety-zone cost is not measured. Its cause is the one `fc9d310` measured, a method lookup on every call: cheaper per call (`Math` has fewer methods than `RT`), but every frame (*unverified*).

### 3.2 Boxed math in output-path namespaces

| Group | Namespaces | Warnings |
|---|---|---|
| Opt in today | 17 (+2 in `common/`) | **0** |
| Don't opt in | 42, of which 28 warn | **282** |

The most: `routing/step_grid.clj`, `idn/stream.clj` and `animation/fit_guard.clj` 25 each, `animation/safety.clj` 24. Per point or segment: `idn/stream.clj:320-323` (`write-point!`'s padding sum), `idn/output_config.clj:91-122` (the boxed `u/clamp`, already in `04-output-pipeline.md` "Hot-path performance"), `animation/types.clj:101-103` (`blanked?`), the safety clipper (`safety.clj:128-132`), and the fit guard (188–206 µs per 2,000 points, `plans/2026-11-19-zones/05-phase-z3-routing-core.md:679`).

### 3.3 kondo warnings by linter

| Linter | src / test | Note |
|---|---|---|
| **Today, as CI runs it** | 0 errors, **22 warnings**, 8 infos | |
| `:unused-namespace` | 4 / 4 | |
| `:locking-suspicious-lock` | 5 / 0 | `streaming_engine.clj:232-362`; false positives (the lock is an atom from the engine map) |
| `:unknown-map-key` | 0 / 4 | `history_test.clj:49-51`, `rig_test.clj:122` |
| `:redefined-var` 3, `:duplicate-require` 1 (test); `:redundant-let` 1 (src) | | |
| **Off today** | | |
| `:unused-private-var` | 10 / 3 | Dead code: 3 fns at `preview.clj:338-360`, `frame_service.clj:83`, `effects.clj:371` |
| `:unused-import` | 10 / 2 | |
| `:unused-binding` | 70 / 10 | |
| `:unused-alias` | 4 / 6 | |
| `:warn-on-reflection` | 136 / 159 ns | 29 in output-path dirs; checks for the `set!`, not for reflection |
| `:shadowed-var` | 517 / 451 | `ref` 91, `type` 90, `name` 32: domain words |
| `:equals-float` | 2 / 541 | The 2 at `colors.clj:98-99` are correct |
| `:reduce-without-init` | 1 / 0 | `pulses.clj:105`, guarded by `seq` |
| `:redundant-fn-wrapper`, `:redundant-call`, `:redundant-let-binding`, `:used-underscored-binding` | 0 / 0 | Free to turn on |

Plans log the count by hand; in November it ran from 17 to 24 (`plans/2026-11-19-output-drivers/02-phases.md:123,332,471,519`; `plans/2026-11-13-keyboard-focus-window-lifecycle/03-phase3-key-handling.md:253`), each time with "none in the changed files", checked by eye.

### 3.4 History

- `fc9d310` (2026-11-17): a reflective `alength` cost 90 KB per packet (228 → 99 KB per 1,000-point frame). An audit found it, not a gate.
- `fa15044c` (2026-11-19), two days later, added the per-frame reflection at `safety.clj:60`. It is still there.
- `5a9a41c2` (2026-11-20): new driver files copied the opt-in and load clean. The convention spreads only by imitation.
- `70dfa90b` (2026-11-25): a kondo error forced a fix before merge. The error gate works.

### 3.5 Size

37 top-level forms exceed 100 lines (approximate). The longest six are CSS maps (`css/cue_chain_editor.clj`, 359), most others cljfx views; none is in the output path. A size gate would flag data.

## 4. Cost and risks here

- CI time: 12 s here; probably under a minute on a runner (*unverified*).
- A wrong hint fails at run time (`ClassCastException`): hint the 20 output-path warnings, where tests are dense; leave UI ones in the baseline.
- `*unchecked-math*` also drops overflow checks: opt in per namespace, never repo-wide.
- Key the baseline by file, not line, or every edit churns it.
- Once warnings fail CI, `#_:clj-kondo/ignore` is the easy way out (see 03). kondo is pinned (`deps.edn:195`), so new warnings arrive only with a deliberate upgrade.

## 5. Recommendation

**Gates that fail CI:**

1. **Reflection.** Hint the 20 output-path warnings. Add the script below as `test/laser_show/reflection_check.clj` (the runner skips it, kondo lints it). Seed `test-resources/reflection-baseline.edn` with the other 23 files: `{"laser_show/views/components/list_dnd.clj" 30, …}` (104 in all).
2. **Boxed math in an opt-in file.** Same script; 0 today.
3. **kondo warnings.** Fix the 22 (bind each lock in a `let`). Drop `:unused-import` and `:unused-private-var` from the config and fix their 25 findings. Turn on the four zero-finding linters. Then `--fail-level warning`.

```clojure
(ns laser-show.reflection-check
  "Loads every src/ namespace with *warn-on-reflection* on. Fails on any
   reflection warning in the output path, any boxed-math warning (only files
   that opt in print them), and any other file over its baseline count."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def hot #"laser_show/(idn|backend|output|animation|routing|services)/.*|laser_show/views/components/preview\.clj")
(def warning #"(Reflection|Boxed math|Performance) warning, (laser_show/[^:]+):\d+:\d+ - .*")

(defn- src-nses []
  (sort (for [^java.io.File f (file-seq (io/file "src"))
              :when (str/ends-with? (.getName f) ".clj")]
          (-> (subs (.getPath f) 4) (str/replace #"\.clj$" "")
              (str/replace #"[/\\]" ".") (str/replace "_" "-") symbol))))

(defn -main [& _]
  (let [err (java.io.StringWriter.)
        _ (binding [*warn-on-reflection* true
                    *err* (java.io.PrintWriter. err true)]
            (run! require (src-nses)))
        found (keep #(re-matches warning %) (distinct (str/split-lines (str err))))
        counts (frequencies (map #(nth % 2) found))
        base (edn/read-string (slurp "test-resources/reflection-baseline.edn"))
        fails (for [[line kind file] found
                    :when (or (= kind "Boxed math") (re-matches hot file)
                              (> (counts file) (get base file 0)))]
                line)]
    (doseq [[file n] base :when (< (get counts file 0) n)]
      (println "Lower the baseline:" file "now has" (get counts file 0)))
    (run! println fails)
    (shutdown-agents)
    (System/exit (if (seq fails) 1 0))))
```

```clojure
;; deps.edn. Use: clj -M:mac-arm:reflection (or :win, :mac, :linux)
:reflection {:extra-paths ["test"]
             :extra-deps {org.clojure/tools.namespace {:mvn/version "1.5.0"}}
             :jvm-opts ["-Djavafx.enablePreview=true" "-Djavafx.suppressPreviewWarning=true"
                        "--enable-native-access=ALL-UNNAMED" "-Dglass.platform=headless"
                        "-Dprism.order=sw" "-Djava.awt.headless=true"]
             :main-opts ["-m" "laser-show.reflection-check"]}
```

```yaml
# build-and-test.yml: build-and-test job, before "Run unit tests"
    - name: Reflection check
      run: clojure -M:linux:reflection
# lint job
      run: clojure -M:kondo --lint src test --parallel --fail-level warning
```

```clojure
;; .clj-kondo/config.edn, :linters
:unused-binding {:level :off}            ; 80 findings: the next step
:redundant-fn-wrapper {:level :warning}  ; these four: 0 findings today
:redundant-call {:level :warning}
:redundant-let-binding {:level :warning}
:used-underscored-binding {:level :warning}
```

**Ratchet:** counts only go down. The script names files below their count; lower it in the same commit. When the baseline is empty, delete it: zero everywhere.

**Advisory:**
- The other 282 boxed warnings: opt a namespace in when 16's scorecards point at it, the §3.2 per-point ones first. Gate 2 then holds it at zero.
- `:unused-binding` next. `:shadowed-var`, `:equals-float` and kondo's `:warn-on-reflection` stay off; the last only helps if agents should see warnings at REPL reload (it would put the `set!` in 29 files).
- No size or complexity gate.

**Prompt** (`copilot-instructions.md`, Development Commands): the kondo command above, `clj -M:win:reflection` (about 15 s), and: "In idn/, backend/, output/, animation/, routing/, services/ and preview.clj, type-hint all interop. Never raise the reflection baseline: hint the call."

## 6. Overlaps

- 16: scorecards measure the cost; this blocks the known cause (16 says a reflection gate would have flagged the `alength`).
- 03: ignore comments become the escape hatch.
- 02: its rules ride the same kondo step.
- 19: automates the plans' hand-kept "N warnings, none new".
