# As built: discovery lane, wave 2 (2.3, and 2.6 step 1)

Both items are in. Findings 04 #9 and #5 still held at the lane's base (`34dec829`).

| Commit | Item |
|---|---|
| `b5be2d10` | 2.3: a scan finds every IDN unit that answers inside its deadline |
| `b78992af` | 2.6 step 1: Check rig warns of a shared IDN output |

Each commit's body records its red run.

## How it works
- **2.3:** `hello/discover-devices-with-services [addresses timeout-ms]` uses one socket and one absolute deadline. It asks each new unit for its map as its scan reply arrives, and matches maps to units by address and port. `discovery/idn-devices` gives it the scan's 3,000 ms less 200, so IDN's result is in before `start-discoverer` drops it.
- **A unit without a map** is kept with `:services []`, which `rig/match-discovered` already reads as one output, service 0.
- **2.6:** `rig-check` compares lasers that are on by `[host port service]`: host trimmed and in lower case, no port is 7255, no service is 0. An exact match is `:shared-output`. A laser on service 0 beside a numbered one on the same unit is `:shared-default-output`, whose text says "may". Both are warnings, and each laser gets a "Turn X off" button. No address is refused.

## Deviations
- **Every scan now takes 2.8 s.** Tech-debt 07 D6 ★ ended a scan after one quiet second, about 1 s for a small rig. That misses a unit that first answers after a second, and the brief asks for every unit that answered inside the deadline. D6's other option is what's built.
- **The map request goes to the port the unit answered from,** not always 7255. Hello § 7.1 has a server answer on the port it was asked on, so for a compliant unit it's the same datagram.
- **Tech-debt 07 P2 (splitting `hello.clj` into codec, sockets and discovery) isn't built.** 04 M4 names it, but the brief's item doesn't, and it re-points the streaming engine's tests while `output-lifecycle-fixes` is being built.
- **Outside the owned files:** the `laser-show.idn.hello` exemption in `.clj-kondo/config.edn` is gone (its comment said this fix removes it), one line in `docs/OUTPUT_DRIVERS.md` § 1.12, and a Scan step in H1 of `plans/2026-11-25-manual-checks.md`.

## Limits
- A unit already in the rig by its numbered outputs, whose map is lost in a later scan, gets a new card for service 0 (off), and its other cards say "Not found in the last scan". It was so before too. The map is asked for once, with no retry. *Read.*
- A unit that first answers in the deadline's last 200 ms isn't found.
- One unit named by its host name on one laser and its IP on another isn't matched: Check rig doesn't look names up.
- On a unit with several outputs, the "may" row also shows when the default is a different output from the numbered ones.

## Checks
- Unit, focused: `idn.hello`, `idn.reference` (unedited), `routing.rig-check`, `output.discovery`, `events.core`, `subs.projectors`: 110 tests, 641 assertions, green. `docs`, `comments` and `or-defaults`: green.
- UI, headless: `discovery-drivers-test` (5 tests) and `check-rig` (2 tests, one new): green. The new UI test was written with the unit tests but first run after the fix.
- kondo on `src test scripts`: 0 errors, 0 warnings. The reflection check passes at its baseline.
- Not run, as the brief says: the full suites and timing tests.

## Left
- 2.6's refusal of broadcast hosts (D10), in the safety wave.
- idn-mock-receiver's interop test (its own repo), as tech-debt 07 quotes it, calls `discover-devices-with-services "127.0.0.1" 1000 1000`: it now takes a vector of addresses and one timeout. The pin here doesn't move.
