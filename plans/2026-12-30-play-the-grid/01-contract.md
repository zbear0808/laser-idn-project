# Contract: play the grid

**Status:** Proposed (2026-12-30), part of [00-plan.md](00-plan.md)   **Last verified against:** 475e97221
**Depends on:** none   **Supersedes:** none   **Related findings:** none

The rows are for the ★ answers. A different answer changes its rows before the phase is built.

The show: `#a` in A1 and `#b` in B1 (column 1), `#c` in C4, all Toggle; B4 is empty. `[:cue #a]` is written `#a`, and `r1 …` are runs.

## 1. Saved (P1, P3)

In `project-metadata.edn`:

```clojure
{:config {:cue {:trigger-mode :held     ; P1: :default, :toggle, :retrigger or :held
                :one-look? true}}}      ; P3: absent or anything but true is off
```

## 2. The key's event (P2)

```clojure
{:type :trigger :source :keyboard :id :q :state :pressed :timestamp 1000 :slot [0 1]}
```

`:slot` is there only from the main window, with the Grid tab in front and Shift up. The activation is still kept under `{:source :keyboard :id :q}`, so the release needs no `:slot`.

| # | Trigger map | Situation | Key | Plays |
|---|---|---|---|---|
| K1 | `{}` | Grid tab | Q | `#b`, as a click on B1 |
| K2 | `{}` | Trigger is While held | Q down, up | `#b` on, then off |
| K3 | Q → `#c` | Grid tab | Q | `#c`, and not `#b`. B1 shows no letter |
| K4 | M → `#b` | Grid tab | Q, or M | `#b` either way. B1 shows Q and ⚡ |
| K5 | `{}` | Grid tab | R (B4 is empty) | nothing |
| K6 | `{}` | Grid tab | Shift+R | nothing; it retriggers |
| K7 | `{}` | Effects tab, a timeline window, or the BPM box | Q | nothing |
| K8 | `{}` | a learn is waiting | Q | nothing; the learn takes Q |
| K9 | `{}` | keyboard controls are off | Q | nothing, and no cell shows a letter |
| K10 | `{}` | Q is down in While held, then the window loses focus or New is chosen | – | `#b` goes off |
| K11 | `{}` | E-STOP is on | Q | dark: `#b` waits, as after a click |
| K12 | `{}` | BLACKOUT is on, holding `#c` | Q | `#b` and `#c`; BLACKOUT ends (PG3 A) |

## 3. One look (P3)

| # | On before | Press | On after |
|---|---|---|---|
| L1 | `{#a r1}` | C4 | `{#c r2}`, in one event |
| L2 | `{#c r2}` | C4 | `{}`: Toggle stops it |
| L3 | `{#a r1}`, While held | C4 down, up | `{#c r2}`, then `{}` (PG5 A) |
| L4 | BLACKOUT, holding `{#a r1 #b r2}` | C4 | `{#c r3}`: the held cues don't come back |
| L5 | `{[:show #s] r9, [:browser :live] r8, #a r1}` | C4 | `{[:show #s] r9, [:browser :live] r8, #c r2}` |
| L6 | `{#a r1}`, HIT plays `#b` | – | `{#a r1 #b v1}`: a vibe key stops nothing |
| L7 | `{#a r1 #b r2}` | One look switched on | the same two; the next press leaves one |

## 4. Back (P4)

`R` is `[:playback :replaced]`. One look is on, unless the row says otherwise.

| # | On, and R before | Do | On, and R after |
|---|---|---|---|
| B1 | `{#a}`, nil | press C4 | `{#c}`, `{:gone #{#a} :came #{#c}}` |
| B2 | as B1 left it | Back | `{#a}` from its top, `{:gone #{#c} :came #{#a}}` |
| B3 | as B2 left it | Back | `{#c}`, `{:gone #{#a} :came #{#c}}` |
| B4 | as B1 left it, then C4 off | Back | `{#a}`, `{:gone #{#c} :came #{#a}}` |
| B5 | `{#a #b}` (lit before One look), nil | press C4, Back | `{#a #b}` |
| B6 | One look off, `{#a}`, nil | press C4 | `{#a #c}`, nil: nothing was replaced |
| B7 | Q still held on `#b`, nil | press C4 | `{#c}`, nil: a held look isn't kept |
| B8 | as B1 left it, `#a`'s cell cleared | Back | nothing changes, and the button is off |
| B9 | One look off, stopped by Space holding `{#a}` | press C4, Back | `{#c}`, then `{#a}` |
| B10 | as B1 left it, E-STOP then pressed | Back | dark: `#a` waits |
| B11 | any | New or Open | `{}`, nil |
