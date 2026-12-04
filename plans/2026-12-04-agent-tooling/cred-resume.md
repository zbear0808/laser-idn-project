# Credential stops and hand resumes (T1, cred-resume)

**Status:** draft (WIP)   **Last verified against:** 6cc63379

## Findings so far
- 405 `provider.auth` failures in the opencode DB (325 "credential chain failed", 80 "security token expired").
- They fall at a fixed minute each hour (e.g. 12-03 15:44, 16:45, 19:44, 21:45, 22:45), so the cause is the hourly
  credential rotation behind `credential_process` in `~/.aws/config` (profile `default-db`, a curl to a Cloud Run endpoint).
- Width of the bad window: median 24 s, 79 % under 2 min, 96 % under 10 min (101 measurable windows).
- opencode 2.3.2 does not retry `provider.auth` (it retries rate limits and transport errors only).
- laser-idn-project: subagents 108 stops in 98/382 sessions, 82 resumed (median 1.1 min, 94 % worked first try), 26 never ($183).
  Top level: 108 stops in 32 sessions, 99 resumed by the owner (median 121 min later), 85 % worked first try.
