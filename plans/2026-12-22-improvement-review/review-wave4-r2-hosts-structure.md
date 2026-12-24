# Review: wave 4, part 2 (the hosts lane, then structure across the wave)

Read at `0cb33015`, diff `66bbba55..0cb33015`. The worktree is not at the merge the brief names (`497d90f3`, `improvement-review/wave4`), but `git diff HEAD improvement-review/wave4` is empty, so the tree is the same. The calibration lane isn't in it.

**Verdict: LAND AFTER FIXES** (S1 and S2; both are small and neither sends light anywhere new).

## Findings

### S1 · should-fix · The card calls an honest address a broadcast one after an undo. *Ran*

`idn/host.clj:78` (`reach-shared`), used by `status/words.clj:204` (`shared-line`) and `:212` (`unanswered-note`).

- **What:** the card's warning comes from the last address check alone; nothing compares that check's `:host` with the laser's host now. Undo restores `:projectors`, not `[:rig-ui :reach]`, and starts no check.
- **Ran:** through the real event handler, with the check stubbed: type `10.0.0.255` over `10.0.0.5`, let the check end, undo. The host is `10.0.0.5`, and the card still says "10.0.0.255 is a broadcast address". While it streams it says "Streaming · 60.0 fps · broadcast address".
- **The other way (*Read*):** undo back to a broadcast host and the card says "Answers · Truss", with no warning. A scan that moves a laser to a new address (`scan-complete`'s `:moves`) starts no check either.
- **Why:** it is the false warning the lane must not give, and it stays until someone checks the address again. A stale "No answer from ..." is older than this wave; the broadcast claim is new.
- **The copies disagree:** Check rig's reader (`routing/rig_check.clj:39`, `shared-address-text`) does compare the hosts, so its row is right in the same state.
- **Fix:** one reader in `idn/host.clj` that takes the laser's host, its reach and the interfaces, and ignores a check of another host. The card and Check rig both call it. Or `rig-cards` drops a `:reach` whose `:host` and `:port` aren't the card's, which mends the stale "No answer" too. Test: the undo above.

### S2 · should-fix · The next Scan takes a typed broadcast host back. *Ran*

`routing/rig.clj:700-704` (`match-discovered`).

- **What:** a laser that a scan found keeps its `[:unit ...]` stable id when its host is edited (`follow-host` moves only a `:host` one). The next scan finds that unit at its own address and moves the laser there.
- **Ran:** a scanned laser at `10.0.0.5`, host edited to `10.0.0.255`, then `match-discovered` with the same unit: `:moves {... {:host "10.0.0.5"}}`, notice "Truss moved to 10.0.0.5 (same unit)."
- **Why:** the owner's ruling is that these hosts work. Here a Scan during a show sends the picture back to one unit, the others go dark, and the notice says the laser moved, which it didn't. The rule is older than the wave and right for a unit's own address; it is wrong for a shared one. A laser added by hand has no unit id and is not affected.
- **Fix:** no move for a laser whose host is shared (`idn-host/typed-shared`, with the scan's own `:networks`). It stays claimed, so no second card appears. Test: the case above, and that a stale unicast host still moves.

### S3 · nit · The warning's sentence is written twice

`status/words.clj:44` (`shared-host-text`) and `routing/rig_check.clj:39`: "every unit that takes its packets draws ...'s picture, whatever that unit's own zone says". The wording will drift. Fold it in with S1's one reader. *Read*

### S4 · nit · MIDI Clock's beat-keeping sits in the show clock

`services/show_clock.clj:194-227` (`on-clock-beat`, `followed-beat`, `midi-beat-step`): about 35 lines of one feature's rules (which offset to keep, when to check again) in the shared tick path (quality-review check 6). The decision needs only the decoder's beat, the app's beats and what was kept, so it could be a pure fn in `input/midi_clock.clj` returning `{:midi-beat :correction}`, with `tick!` applying it through `shift-beats`. A plan item; not for this land. *Read*

### S5 · nit · Two texts are behind the code. *Read*

- `views/components/midi_clock_settings.clj:76`: Follow's tooltip says only that it sets the BPM. It now also keeps the beat, and without a Start you should tap first; only the README says so.
- `README.md:55,70` tell a user to type the DAC's IP and never say that a broadcast or multicast host works, or what it does. `docs/OUTPUT_DRIVERS.md` has it. One sentence in the README is enough.

### S6 · nit · The Link glide test has a narrow window on a busy machine. *Read*

`test/laser_show/input/link_test.clj:464`: it waits in real time for a phase of 0.4 to 0.6, then needs the cue's glide to be 0.3 to 0.8. A stall of about 50 ms between the two (0.1 beat at 120 BPM) fails it. I didn't see it fail. Setting the phase, as `shift-keeps-a-glide-to-the-beat-test` does, removes the race.

## Hosts: what was asked

| Question | Result |
|---|---|
| Typed, name, file, paste | Sent to. No handler or `:open` refuses. The driver test sends a frame and both close packets to each kind of host, a name included, with the socket's broadcast option on. *Ran* (`idn.driver-test`: 12 tests, green) |
| Scan | A device that reports a shared address is kept as it came; but S2 |
| `SO_BROADCAST` | On for every stream session. The address check's socket never sets it, and Java has it on by default. *Ran* |
| Anything left of the refusal | No: no hit for `RECHECK_MS`, `:accepted`, `refusal`, "Won't send", `host-error` in `src`, `test` or `docs`. Wave 3's note says it was taken back |
| The warning in three places | Card line, Add Manual, Check rig: all there. Add stays on, and the row's fix is optional |
| False warnings | Arithmetic: none found (/31, /32, wider networks, interfaces that are down and bad data are covered). By stale check: S1 |
| Close pair and Stop | Darken every listener: the pair goes to the last frame's address, after the dark frames, which take the same path. After a "too big" failure the engine sends an empty frame, which fits. *Read* |
| "Message too long" | The JDK's text on macOS matches what `words.clj` looks for. *Ran*, on loopback |
| Two lasers on one broadcast address | Three rows: one `:shared-address` each, and one `:shared-output` naming both. All true, ids unique, and turning one off clears its own row and the shared one. *Ran* |

`Check rig` doesn't say that a laser on a broadcast address and another on a unit's own address meet at that unit; the first one's row covers it in words ("every unit that takes its packets").

## Structure: the rest of the wave

- **Files past 1,000 lines:** no `src` file. Five test files were already past it and grew.
- **`or` defaults:** one fewer (`:shift`'s offset). `rig_check`'s `(or found host)` is a real fallback, but a copy (S1).
- **Copies between lanes:** Link's and MIDI Clock's correction share `show-time/shift-beats`. `followed?` is the one test of following. None other found.
- **Brightness:** `masters-last` moved to `vibes/faders.clj` and works on a flat vector, so the curve's dim is appended last. Its old copy and the `[:dimmer]` look cell are gone. README, tab hint and tests agree.
- **SHOW LOCK:** the learn's decision (`taken-from`, data) is apart from the refusal, and uses `learn-target` for identity.
- **Dependency direction:** `routing/rig_check.clj` now requires `state.extractors`, as `timeline/` and `vibes/` already do. kondo on the diff's files is clean. *Ran*
- **Tests:** no assertion found that can't fail, and no bare "nothing changed" check that passes early. `rig-check-test`: 5 tests, green. *Ran*

## Not checked

No packet went to a real broadcast or multicast address. UI tests, full suites, sweeps and timings weren't run. The inputs and brightness lanes were read for structure, not for correctness.
