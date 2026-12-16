# Brief: buffered-output plans (three repos)

Shared context for the three plan writers. Each writes one plan; none writes code.

## Goal
Make buffered-FIFO devices (Pangolin FB4/FB3, ILDAWaveX16 over ILW, later Helios/Ether Dream) reach
the latency and smoothness of the built-in IDN driver. Today the add-ons cost almost nothing as
add-ons (one `driver/with-loader` per call); the gap is that the host's send loop is IDN-shaped:
a fixed 60 Hz push of one frame, with only a boolean `:ready?` back. FIFO devices then guess their
fill open-loop, keep 60–80 ms leads, repeat whole frames and swap only at frame boundaries.

## Findings this rests on (reviewer reports, 2026-12-15, unverified numbers)
- Host: boolean `:ready?` polled every 500 µs (`backend/streaming_engine.clj` `await-ready!`);
  frame length not fitted to scan-rate/fps; drivers get no timestamps; capabilities fixed at load;
  scan-rate change restarts the stream (`backend/output_runtime.clj` fingerprint); LSPS one-way.
- FB4: lead 80 ms (`fb4/driver.clj:53`), whole-frame copies (`fb4/tcp.clj` ~149-157), open-loop
  `pacing.clj`; 8A0D free-FIFO reading logged only, units unknown; FB3 pads 383-point transfers.
- ILW: lead 60 ms (`ilw/driver.clj:66`), swaps at frame boundary, open-loop pacing, web API
  `accepted-pts` counter unused; caps 100 kpps vs firmware 200 kpps; board blanks after 100 ms idle.

## The shared contract (sketch; the host plan owns the final shape and the add-on plans follow it)
All NEW, all optional for a driver; a driver without them keeps today's push behaviour.
- Driver map key `:buffer-state (fn [session now-ns] ...)` -> data, never blocking, C-9 style:
  `{:queued-points 1200 :capacity-points 4096 :scan-rate 30000 :measured? false}`
  (`:measured? true` when corrected from the device, false when only estimated).
- Engine mode for such drivers ("pull"): the engine wakes when the queue will fall below a
  target fill, asks the frame service for a frame whose point budget covers the gap, rendered at
  the show time those points will play, and sends it. Target fill = a host setting per projector
  (`:lead-ms`, moved from each add-on into the host).
- `ctx`/frame meta passed to `:send-frame!`: `{:tick n :rendered-at-ns t :present-at-ns t
  :point-budget n}`.
- `:open` may return session info the host reads: `{:scan-rate actual :max-points-per-frame n
  :points-multiple 383}`; the host renders for those, never for the requested values.
- Swap-at-blank: a driver may cut its current frame at a blanked point to start a newer one.
- The host keeps sanitize + safety zone last on every frame, budget-sized or not. Padding/resampling
  to a budget runs before the safety zone. Resending a frame during a host stall is out of scope
  unless the owner says yes (a question in the host plan).
- No compatibility: output API 1 changes in place (host AGENTS.md § No Users Yet).

## Rules for every writer
- Follow `.agents/rules/planning-guide.md` in the host repo (tier 2: contract doc + pins first,
  file:line for everything that exists, NEW marked, owner questions with ★). Add-on plans also
  follow their repo's AGENTS.md.
- Commit the plan on your branch `buffered-output/plan` in your worktree; do not push, merge or
  write code. Report the plan path and commit hash.
