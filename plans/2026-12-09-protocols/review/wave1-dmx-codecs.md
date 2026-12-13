# Review: wave 1, DMX codecs (p3a-codecs)

Reviewer, read-only. Worktree `protocols-integration`, branch `protocols/integration` at `fddb4f94`, base `89d2dd63`.
Scope: `src/laser_show/dmx/` (artnet, sacn, merge, edges), their tests, the kondo groups, the `source_comments` citation pattern.
Specs read: `specs/art-net.txt` (Art-Net 4, rev 1.4dp), `specs/E1-31-2018.txt` (ANSI E1.31-2018).
Ran: `clj -M:kondo --lint src/laser_show/dmx test/laser_show/dmx` (0/0); one REPL probe `/tmp/wave1-review/probe.clj` (`clj -M -i`), results quoted below.

## What checks out (Read)

- Art-Net: ID, OpCodes (Table 1), port 0x1936, ProtVer at 10–11 (≥14), ArtDmx offsets 12 Sequence, 13 Physical, 14 SubUni, 15 Net (7 bits), 16–17 Length hi-first, 18.. data; full universe 530. ArtPoll: 14-byte minimum with missing fields zero, Flags bit 5 Targeted, DiagPriority 13, TargetTop 14–15, Bottom 16–17, EstaMan 18–19, Oem 20–21. ArtTimeCode 13 StreamId … 18 Type, 19 bytes. ArtTrigger 14–15 Oem, 16 Key, 17 SubKey, 512 payload, 530. ArtSync 14. Extra bytes ignored (General Notes). Port-Address 1..32767.
- E1.31: Table 4-1/4-2/4-3 offsets, Appendix A vectors and parameters (5568, 64214, 2.5 s), §5.1–5.5, §6.5, §7.2–7.5, §8.2 discards each tested; Flags 0x7 and lengths per layer; §6.2.6 bits 7/6/5, bits 0–4 ignored; §6.2.4.1 sync address ignored; §6.7.2 window (−20 < B−A ≤ 0, signed 8-bit) correct incl. wrap; §9.3.1 multicast mapping; goldens are Appendix B Tables B-13/B-14 (B-14's seq "367" is a spec typo; 111 = 367 mod 256 is fine).
- kondo: `dmx` added to core-code, pure-code, handler-free. Citation regex only gains `Art-Net 4|ANSI E1\.31-\d{4}`; loosens nothing else.
- edges: hysteresis 128/64 inclusive, changed-only, `release-all`; seeded walk with shrink and env seeds.

## Findings

### 1. should-fix (SHALL broken): a higher-priority sACN source is refused once 16 lower ones are present
`src/laser_show/dmx/merge.clj:141,144`. `full?` counts every source in the universe, whatever its priority. Probe: 16 sources at priority 50, then a 17th at 200 → no bytes, `:exceeded? true`; the priority-200 data is dropped. §6.2.3: a receiver "shall treat data from packets with the highest priority as the definitive data". The cap is also first-come (§6.2.3.3 "very strongly discouraged… accepts the first source detected"). Fix: count only sources at or above the packet's priority (or evict the lowest-priority source), and add a `sources-exceeded-test` case with a higher-priority 17th. Owner's §7.7 conservative alternative: on sources exceeded, go dark for the universe ("stop accepting data from any source", §6.2.3.3), which is deterministic. Ran (probe).

### 2. should-fix (SHALL broken): an out-of-sequence Stream_Terminated packet is acted on
`merge.clj:159-160` before the sequence check at `:143`. Probe: source at seq 10, then a terminated packet at seq 9 → universe `:lost`. §6.7.2: a packet with −20 < B−A ≤ 0 "shall be deemed out of sequence and discarded"; nothing exempts Stream_Terminated. Fix: run the `in-sequence?` check for a known source before `terminate`; test it in `stream-terminated-is-loss-test`. Ran (probe).

### 3. should-fix: one `step` can return the same universe in both `:lost` and `:universe-bytes`
`merge.clj:153-161`. Probe: only source at t=0, next packet at t=3000 → `:lost [[:sacn 1]]` and `:universe-bytes {[:sacn 1] …}`. The result's contract (ns doc `:34-36`) doesn't say which applies first; a node that zeroes after writing bytes leaves a live universe dark until a channel changes. Fix: say in the `step` docstring that `:lost` precedes `:universe-bytes`, or drop the key from `:lost` when the same step re-creates it; add a test. Ran (probe).

### 4. should-fix (owner): Art-Net loss at 2.5 s contradicts Art-Net 4's ~4 s keep-alive
`merge.clj:77,88` use sACN's 2.5 s for Art-Net. Art-Net 4 ArtDmx: "an input that is active but not changing, will re-transmit… at approximately 4-second intervals" (800–1000 ms only *recommended*). A compliant node flaps lost→live every 4 s, each time releasing presses and zeroing (Q-PR-3-g). The spec defines no receiver loss timeout, so this is invented behaviour (§7.7: write it in the contract doc). As-built Question 3 asks it; it must be answered before p3a-node ships. Suggest > 4 s (e.g. 4.5 s) for Art-Net only, and a test of a 4 s re-send staying live. Read.

### 5. should-fix: E1.31-2025 not checked
P3a-1 says "First check E1.31-2025 against §7.1" and §7.7 makes an unobtainable spec "a stop and report". The lane reported (as-built Q1), and the codecs follow the superseded 2018 edition. Fine for landing pure code nothing calls yet; it blocks the node going live. Owner action. Read.

### 6. should-fix: no contract doc for the readings; SHALLs left untracked in the plan
§7.7 wants each ambiguity and each SHOULD not followed "in the contract doc". P3 has none (only `docs/DMX_PERSONALITY.md`, P3b). The readings (Port-Address 0 refused, odd Length read, Art-Net hold-then-dark instead of "the output holds the last merge result", ArtSync not acted on, Art-Net Sequence not used to re-order, AcCancelMerge not read, the 16-source cap) live only in `as-built/p3a-codecs.md`, which goes with the plan. E1.31 §6.2.3.4–5 (declare merge algorithm, max sources and exceeded resolution in user documentation: SHALL) is only an as-built Request, not a step in `03-phase` (p3a-ui). Fix: a `docs/DMX_INPUT.md` (or the P3a-ui step) carrying these; add §6.2.3.4–5 to a p3a-ui step. Read.

### 7. should-fix (integrator): P3a-1's AGENTS rows and the reflection `hot` pattern aren't applied
`AGENTS.md` has no `dmx/` row nor `dmx/` in the type-hint list; `test/laser_show/reflection_check.clj` `hot` lacks `dmx` (grep: no match). P3a-1 lists "AGENTS rows". As-built Requests give the exact text. Read.

### 8. nit: constants without citations
`artnet.clj:40,44,48,50` (header 12, ArtDmx header 18, ArtSync 14, ArtTimeCode 19), `sacn.clj:224` option-bits (§6.2.6), `merge.clj:51` 512. §7.7: "each constant cites its section". Read.

### 9. nit: a Stream_Terminated packet with Preview set is ignored
`merge.clj:154` drops preview first; §6.2.6 says any packet with bit 6 set enters data loss. The spec doesn't say what a preview-and-terminated packet means; write the reading down (finding 6) or terminate first. Ran (probe).

### 10. nit: no test that sequence numbers are kept per universe for one source
§6.7.2 "separately for each Universe". The code keys by universe (`merge.clj:114-120`), but `sacn-sequence-test` only checks per source. Add: same CID, universe 2 at a lower seq, accepted. Read.

### 11. nit: `in-sequence?` throws NPE on nil
`sacn.clj` `in-sequence?`; only called with a known source's seq, so not reachable today. Read/Ran.

## Bad values
Every field is read as an unsigned byte or word from a byte array, so no NaN, Inf or text can come in; `decode` throws only when `len` is past the buffer (the caller's bug). No `number?`/`pos?` guards. Edges' value is byte/255. OK.

## Verdict
VERDICT: dmx-codecs fix-first. Findings 1–3 are small pure fixes, each with a test. 4–5 are owner gates for p3a-node, not for this land. 6–7 the integrator can do on the branch.
