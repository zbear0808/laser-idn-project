# Review: lane `errors` (03)

Read at `ee4da8581` on `tech-debt-phase2/integration`; diff `tech-debt-phase2/plan...tech-debt-phase2/errors`.

VERDICT: land after fixes

One should-fix, one nit. No way to lose a show, the rig or settings was found.

## Findings

### 1. Service `0` on an IDN laser's card: the next scan adds the laser again (should-fix, *Ran*)

- **Where:** `follow-service` in `src/laser_show/events/handlers/projector.clj`; `hand-added` in `match-discovered`, `src/laser_show/routing/rig.clj`.
- **What:** on a unit that lists one output, number 1, a laser `[:unit U 1]` whose Service is set to `0` becomes `[:unit U 0]`. The scan then finds `[:unit U 1]`, matches nothing, and adds `:projector-10-0-0-5-1` as a new card. `hand-added` takes over only a laser with a nil `:service-id`.
- **Why it matters:** `0` and blank send the same bytes (`driver/idn-config` gives service 0 for both), and blank is matched. So the user gets two cards for one output. The new one is off, but has neither the calibration nor the safety zone of the first; turned on, both stream to the same unit. The card doesn't warn, because `missing-output` skips 0.
- **The code follows § 7's table**, so the row `0` → `[:unit U 0]` has to change too. `a-lasers-service-can-be-changed-test` scans after `2` and blank, not after `0`.
- **Fix:** give `0` the stable id blank gets, `[:host H 0]`, and let `hand-added` take a laser whose `rig/output-number` is 0. A unit that does list output 0, or lists none, still matches through `[:host address 0]`. Add `["0" 1]` to the test's scan rows.

### 2. Two tests were deleted and no note says so (nit, *Ran*)

- **Where:** `test/laser_show/common/util_test.clj`: `error-text-test` and `maps-or-nil?-test` went along with `file-error-text-test`, the only one § 8 moves.
- **Why it's only a nit:** other tests hold both. With `maps-or-nil?` made to accept any collection, `persistent-test` and `clipboard-test` gave 4 failures and 1 error. `files-test/reason-test` covers `error-text`'s message and class rows (*Read*).
- **Fix:** name them in `as-built-errors.md`, or put them back if it was a slip.

## Checked, no finding

**Files, *Ran*** (one probe through `write-project!`, `rig-store/write!` and `replace!`, on APFS and a 3 MB FAT image):

| Case | Result |
|---|---|
| Missing folder | Made, saved |
| Read-only target file | Replaced (a rename needs only the folder's permission) |
| Read-only folder | "no permission to write A.zip"; the old show still reads, no temp left |
| Target is a folder; parent is a file | "Is a directory"; "A.zip is in the way" |
| Eight writers of one path at once | All saved, the show reads, no temp left |
| Full disk, rig and an export | "No space left on device", no temp left after the rig's |

The show save on that full disk still fitted, so a full disk wasn't seen through `write-project!` itself; it uses the same `replace!`, and `write-project-says-why-test` stubs that error.

**Files, *Read*:**
- A throw in the write, the read-back or the move deletes the temp file and leaves the target. The read-back runs after the stream is closed.
- A kill leaves the old file and a hidden temp file (in the as-built note).
- Only `write-project!` refuses without an atomic move.
- `createDirectories` on a Windows drive's root is safe for the exports that now call it: the JDK turns "access denied" on an existing folder into "already exists" (OpenJDK's `WindowsFileSystemProvider`).
- The add-on loader ignores the new temp names.

**The moved effects, *Read*:** same bodies, tasks, pool and reply events. Save, load, example and settings-write stay on the event thread and go on through `event-handler`, as before. All registry keys are there.

**Engine errors, *Read*:** every `java.net` sentence has its `:cause`; `:ended` and `:not-installed` replace the text comparisons; nothing in `src/` made "No host". A wrapped error now shows the app's advice, with the driver's own sentence in the tooltip.

**A changed Service:** the projector's id stays, so its calibration, zone and groups do (*Read*). `fingerprint` has `:service-id`, so the engine restarts, and the config sent to the driver has the new number (*Ran* for the config). A scan after blank adds no card (*Ran*). After `2` on a unit that lists only output 1, output 1 is added as a new card, which is right.

**Not run:** the UI, Windows, Linux, the output walk, a real device.
