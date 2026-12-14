# Show recovery: contract

**Status:** Proposed (2026-12-13)   **Last verified against:** `2779e7f0`

What each phase must keep and produce, as data. `00-plan.md` § 4 names the functions. Pins are committed before the change they guard.

## 1. The read-back (P1)

`write-project!` publishes when `(= (comparable files) (comparable (read-project staged)))`. `comparable` replaces each NaN with `:laser-show.state.persistent/nan`, wherever it sits: a value, a map key, a set member, or inside a vector.

| `files` holds | Read back | Today | After |
|---|---|---|---|
| The default show | Same | true | true |
| `[:chains :cue-chains [0 0] :items 0 :params :x :values] [##NaN 1.0]` | `[##NaN 1.0]` | **false** (every time) | true |
| `... :values [##Inf]` | `[##Inf]` | true (`(= ##Inf ##Inf)`) | true |
| The default show, read back with one cue missing (redefined `read-project`) | Differs | false | false (pin) |
| `{:a ##NaN}` vs a read back of `{:a 0.0}` | Differs | false | false |

The bytes written don't change: `ser/save-to-zip!` already prints `##NaN` and `##Inf`.

**Pin, committed first and green on the old code:** `persistent-test/a-read-back-that-differs-refuses-test` (row 4), next to the existing `a-filled-show-round-trips-test`.

## 2. The recovery files (P2, P3)

**Where:** `(recovery-store/recovery-dir rig-path)`, the rig file's folder plus `recovery/`. With the default rig that is `~/LaserShowProjects/recovery/`. The test runner's `laser-show.rig-file` property moves it into a temp dir.

```
~/LaserShowProjects/
  rig.edn
  recovery/
    show.edn                         ; written first, atomically (rig-store/write-text!)
    show.zip                         ; then this, with persistent/write-project! (a normal show zip)
    declined-2026-12-14-210455.zip   ; P3, Q2 A: at most 5 kept, oldest deleted first
```

`show.edn` is one EDN map, with no header and no other key:

```clojure
{:source "/Users/z/LaserShowProjects/friday.zip"}   ; the show's [:project :current-file]
{:source nil}                                        ; an untitled show (New, never saved)
```

`show.zip`'s last-modified time is the copy's time. Nothing else records it.

**`offer [rig-path now]`**

The source time is the source file's `lastModified`.

| `show.zip` | `show.edn` | Source on disk | Returns | Side effect |
|---|---|---|---|---|
| absent | any | any | nil | none |
| present | absent or unreadable | any | nil | none (logged); P2's next write replaces both |
| t=1000 | `{:source "/s/a.zip"}` | a.zip t=900 | `{:zip ".../show.zip" :source "/s/a.zip" :written-at 1000}` | none |
| t=1000 | `{:source "/s/a.zip"}` | a.zip t=1200 | nil | both deleted (logged: the show was saved after the copy) |
| t=1000 | `{:source "/s/a.zip"}` | a.zip missing | `{… :source "/s/a.zip" …}` | none |
| t=1000 | `{:source nil}` | n/a | `{… :source nil …}` | none |

`app/startup-offer` puts a non-nil offer at `[:ui :dialogs :recovery-offer]` with `:open? true`. It does that only when the rig was locked (`[:rig-file :read-only?]` false), so a second instance is never offered the first one's copy.

**Writer timing (Q1 A):** `quiet-ms` 5000 and `max-wait-ms` 30000. Submit times in seconds; a write uses the newest files:

| Submits at | Writes at |
|---|---|
| 0 | 5 |
| 0, 2, 4 | 9 |
| every 1 s from 0 to 40 | 30 (max wait), then 45 (quiet after 40) |
| 0, then a clear at 3 | none; both files deleted |
| 0, a write running from 5 to 7, a clear at 6 | the delete runs at 7, after that write; nothing is left |

`discard! [timeout-ms]` is clear plus a bounded wait. With nothing ever submitted it returns true and touches no file.

## 3. The middleware (P2)

`wrap-recovery` reads the event's state `old` and its final state `new`. `:rig-path` is `[:rig-file :path]` and `:source` is `[:project :current-file]`. "Offer open" means `[:ui :dialogs :recovery-offer :open?]` is true in `new`.

| `rig-autosave/writable?` new | Offer open | old dirty | new dirty | `document-roots-identical?` | Adds |
|---|---|---|---|---|---|
| false | any | any | any | any | nothing |
| true | true | any | any | any | nothing |
| true | false | false | true | any | `:recovery/write {:rig-path p :files (persistent/project-files new) :source s}` |
| true | false | true | true | false | `:recovery/write {…}` |
| true | false | true | true | true | nothing |
| true | false | true | false | any | `:recovery/clear {:rig-path p}` |
| true | false | false | false | any | nothing |

Example: a Save of a dirty show.
- `:file/save` returns `:project/save`, with no recovery key (still dirty).
- The effect `run-inline`s `:project/mark-clean`, whose turn has old dirty true and new dirty false, so that turn adds `:recovery/clear {:rig-path "/r/rig.edn"}`.

New and Open of a dirty show reach the same row, because they discard with consent.

## 4. Restore and decline (P3)

```clojure
;; offer open, the user presses Restore
{:event/type :recovery/restore}
;; => {:project/load {:file-path "/r/recovery/show.zip"
;;                    :on-loaded {:event/type :recovery/loaded :source "/s/a.zip"}
;;                    :on-failed {:event/type :recovery/load-failed}}}

;; effect-load-project run-inlines
{:event/type :recovery/loaded :source "/s/a.zip" :file-path "/r/recovery/show.zip" :contents {...}}
;; => :state is (menu/prepare-open state contents "/s/a.zip"), then:
;;    [:project :current-file] "/s/a.zip"
;;    [:project :saved-document] the state's baseline from before the restore
;;    [:project :dirty?] true when the recovered show differs from it (derived by wrap-dirty)
;;    [:ui :dialogs :recovery-offer] closed (reset-session)
;;    [:ui :notice] "Restored your unsaved work from 21:04. Save to keep it." (:info)
;;    remember-recent with "/s/a.zip", never the recovery zip
;; With :source nil: [:project :current-file] nil, and Save opens Save As.

{:event/type :recovery/decline}
;; => {:state (offer closed) :recovery/set-aside {:rig-path "/r/rig.edn"}}

{:event/type :recovery/load-failed :file-path "/r/recovery/show.zip"}
;; => notice "The recovered copy couldn't be opened. It was kept as declined-….zip in the recovery folder."
;;    and :recovery/set-aside
```

Invariants:
- A restore goes through `prepare-open`, as Open does. The rig, safety and calibration are this machine's (`persistent-test/open-never-changes-safety-or-calibration-test` covers the path). It starts no output.
- Once the offer closes, `wrap-recovery` writes again on the next edit, and that write replaces the restored copy.

## 5. Exit

`app/exit!` calls `recovery-store/discard!` with `flush-ms` (2000, as the rig's) before `stop!`. `exit!` is reached only through `:system/exit`, which only `handle-file-exit` returns (`events/handlers/menu.clj:305`) once the unsaved check has passed. A crash, a kill, a power cut or an OS shutdown never runs it, so the copy survives those.
