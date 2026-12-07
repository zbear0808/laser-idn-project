# Research for phases 2, 3, 6 and 7 (2026-12-04)

Scripts and prototypes from four research agents, each run in a scratch
worktree detached at master `b3a22dc8`. They are as the agents ran them, so
some name absolute paths under `/Users/zubair/.paseo/worktrees/10kfsslo/` or
a `scratch/` folder: copy them into a worktree's `scratch/` and run them from
its root, as the plan's probes run (`clj -M:mac-arm:dev -i scratch/x.clj`).
Their findings are in `../00-overview.md` §4.3. Nothing here is loaded by the
app or its tests.

- `phase2-effects/`: effects without boxing.
  - `proto-v3.patch`: the prototype (`git apply` on `b3a22dc8`): `ConstantNumber`, `effects/at`, `effects/map-points`, inline `make-point`, the HSV channel fns, on Intensity, Scale and Hue Shift.
  - `p2_probe.clj` (bytes, and the 2,352 digests), `p2_compare.clj` (compares two runs), `p2_time.clj` and `timing.sh` (times, under the lock), `timing-result.txt`.
  - `p2_cond.clj` (`cond`'s `:else` boxes) and `rgb_boxing.clj` (`update-point-rgb`'s 224 B against 152: follow-up 1; runs from the repo root as its header says).
- `phase3-safety/`: the safety stage's clip, a refactor the owner approved (§11 Q1).
  - `safety_new.clj`: the prototype, a scratch namespace, not `animation/safety.clj`.
  - `safety_pin.clj`: the old-against-new pin, with its generator and the 16 deliberate breakages.
  - `safety_bytes.clj`, `safety_new_bytes.clj` (bytes a frame), `safety_profile.clj` and `site_summary.clj` (allocation sites).
  - `run_tests_with_prototype.clj` and `scorecard_with_prototype.clj`: the existing tests and the scorecard with the prototype swapped in by `alter-var-root`.
  - `semantics.clj` and `nil_point.clj`: edge cases.
  - `results/`: the outputs, among them `safety_pin_20000_v2.txt` and `safety_pin_sweep200_v2.txt`.
- `phase6-points/`: point representations.
  - `fc_types.clj`: VP5 (a deftype point of five `^double`s that acts as a vector), a flat frame, a proxy frame, `vector-of`.
  - `fc_behaviour.clj` (what each passes and breaks), `fc_cost.clj` and `fc_rtnth.clj` (bytes and ns), `fc_spike_probe.clj` (the scorecard with VP5 makers), `fc_sites.clj` (the readers and makers counted), `fc_dtype.clj`.
  - `java/fcj/*.java` and `deps.edn`: the Java classes, and the `-Sdeps` maps for ham-fisted, dtype-next and those classes.
  - `results/`: the outputs (`behaviour.txt`, `cost-*.txt`, `spike-*.txt`, `sites.txt`, …).
- `phase7-gc/`: the GC choice.
  - `gc_probe.clj`: realistic and stress ticks on fresh frames, stage by stage.
  - `run_matrix.sh` and `run_all.sh` (the flag matrix, under the lock and the load gate), `run_bytes.sh`, `run_profiles.sh`, `summarize.py`, `gclog.py`, `stacks.py`.
  - `phase7_probe_design.md`: phase 7's probe.
  - `results/`: `summary.txt` (`summarize.py` over every run), the byte counts with and without compact headers, and `holds.txt` (each hold of the lock, with its load).
