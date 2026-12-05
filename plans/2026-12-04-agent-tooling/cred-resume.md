# Credential stops and hand resumes (T1, cred-resume)

**Status:** proposed, prototyped (verdict: no repo change; a small machine-side fix the owner applies)   **Last verified against:** 6cc63379
**Depends on:** none   **Supersedes:** none   **Related findings:** ~/oc-history-analysis/FINDINGS.md T1

Tier: none of this is app code. The fix belongs to the credential source and the machine's AWS config, so the plan is a short brief.
Scratch and data: `~/oc-history-analysis/proto/cred-resume/` (all scripts open the opencode DB with `mode=ro`).

## 1. Problem and evidence

All numbers come from `~/.local/share/opencode/opencode.db` (2026-11-11 to 2026-12-04, every project, since they all share one set of AWS credentials) and were re-measured for this plan.

- **405 `provider.auth` failures:** 325 "AWS default credential chain failed: Could not load credentials from any providers" and 80 "The security token included in the request is expired". Still happening on the last day: 12-04 at 04:39, 05:40, 06:40, 07:40, 09:40 and 14:14 (`outages.py`, `phase.py`).
- **They come at the same minute every hour.** On 12-03 they fall at 15:44:56 to 15:45:11, 16:45:05, 19:44:45, 21:45:10, 22:45:07 and 23:45:17. The gaps between windows are whole hours (1.0, 2.0, 3.0 h …). The "expired token" errors come first, then "chain failed" a few seconds later (for example 15:44:56e … 15:45:01e, then chain failures from 15:45:03).
- **The bad window is short.** For the 101 hourly windows where some session tried again within 30 min, the time from the first failure to the next successful request was: median 24 s, 56 % ≤ 30 s, 79 % ≤ 2 min, 90 % ≤ 5 min, 96 % ≤ 10 min (`window.py`). In 27 more windows nobody tried again for 30+ min, because every agent was dead, so those can't be measured.
- **laser-idn-project, subagents:** 108 stops in 98 of 382 subagent sessions. Parents resumed 82 of them, at a median of 1.1 min, and 94 % of those resumes worked first time (77 ok, 5 failed again). 26 were never resumed ($183). 18 of the 26 came from one burst: on 11-23 at 17:33 (`ses_df53eba97ffe3tAo8cUd3jSx0B`) 47 failures in 7 min killed the orchestrator and its 23 planners together, and the owner came back 2.5 h later (`stops.py`).
- **laser-idn-project, top level:** 108 stops in 32 sessions. Of the 99 resumes, 13 came from a paseo orchestrator (median 0.6 min) and 86 from the owner: 44 distinct hand resumes in 22 sessions, a median of **108 min** after the stop, 178 h of stalled sessions in all. 85 % of the resumes worked first time.
- **Resuming too soon fails:** a resume within 0.5 min worked 25 of 25 times, 0.5-2 min 29 of 32, and 2-10 min 13 of 20. Failures again at 2-10 min and at > 10 min (10 of 104) are resumes that landed in a later hourly window.
- **Context is not lost by the stop.** A stopped session keeps its whole history, and a resume carries on with it (the 94 % above). Findings are lost only when nobody resumes: the 26 dead subagents' transcripts are still in the DB.
- **"Finished while a background run is pending" is no longer a loss.** In opencode 2.3, a background shell's completion wakes the session: 189 turn ends say a run is still going (18 subagents), and in every subagent case checked the shell's synthetic message started a new turn within 0.1-26 min. The parent first gets a `state="running"` interim report, then the `completed` one (e.g. `ses_dbea77efaffepaMxzeNQmovIiQ` 07:17 → 07:20, `ses_dbed9e9bbffeFM7AskHOBqVUpx` 05:25 → 05:37). That costs something only when the woken turn lands in a credential window (`ses_dcc2e8ae4ffe…` and `ses_dcc2e2ee3ffe…` on 12-01 woke at 15:41 and died). So the FINDINGS idea of an AGENTS.md rule, "never end a turn with a pending background run", isn't needed.

## 2. Current behaviour and root cause

- `~/.aws/config` (profile `default-db`; `AWS_PROFILE=default-db`, `AWS_REGION=us-west-2` in the environment) has `credential_process = curl -s "https://get-by-db-profile-…run.app?profile=default&key=…"`. There is no SSO and no session duration to tune locally. The endpoint returns `Version 1` STS credentials with an `Expiration`. On 12-04 at 15:30:55 they had 43.6 min left (expiry 16:14:32, the phase of that day's 14:14 failure).
- In opencode's bundled AWS SDK, the default chain memoizes credentials and refreshes them when fewer than 5 min are left (`expiration.getTime()-Date.now()<300000`). The process provider throws `credential_process returned expired credentials` when `Expiration` is in the past, and the chain reports that as "Could not load credentials from any providers".
- **Observed live at the 16:14:32 expiry on 12-04** (`poll_expiry.py`, raw endpoint every 5 s): the endpoint returned the old set at 16:14:31 and again at **16:14:36, 4 s after it had expired**. The next poll, at 16:14:41, got a new set expiring at 17:14:36, so it was minted at 16:14:36, exactly one hour before. The endpoint rotates **lazily**: the first request after expiry gets the stale set and triggers the refresh. That explains the hourly phase creeping a few seconds later each hour (15:44:56 → 16:45:05 → … 23:45:17), and jumping after idle hours (09:40 → 14:14 on 12-04).
- So: in the last 5 min the SDK asks on every call and gets the dying set. Requests signed just before expiry get "token expired"; loads after expiry get the stale set, which the SDK rejects ("chain failed"), until a request has triggered the refresh. With many agents, a burst of calls lands in that gap (47 failures in 7 min on 11-23 at 17:33).
- opencode 2.3.2 does not retry `provider.auth`. Its retry (`session.retry.scheduled`) covers rate limits and transport errors, and nothing in its config schema makes auth retryable. The turn ends `failed` and waits for a human or a parent.
- Claude Code on this machine uses the same profile (`CLAUDE_CODE_USE_BEDROCK=1`, `AWS_PROFILE=default-db`), so these windows hit it too.

## 3. Prototype and results

**P1. A waiting `credential_process` wrapper** (`proto/cred-resume/wrapper/aws-cred-wait`, 29 lines of Python, standard library only). It caches the endpoint's reply (mode 0600, one fetcher at a time through `flock`). It never returns a set with less than 60 s left: near expiry it polls the endpoint every 5 s for up to 10 min, so a model call waits for the fresh set instead of failing. It prints nothing but the JSON the SDK expects.
- On history (`sim.py`): of the 129 laser stops whose window could be measured, 121 (94 %) would have been a pause of up to 10 min instead of a stop, and 125 (97 %) with a 15 min limit. 87 more stops fell in windows nobody retried, so they can't be measured; they have the same hourly phase.
- Live check across the 16:14:32 expiry on 12-04 (`wrapper/drive.py` called the wrapper 3 at a time every 5 s, 16:12-16:22, like a few agents' SDKs): **315 calls, 0 failures, no expired set ever returned.** The 3 calls at 16:13:32 (60 s before expiry) waited 68 s and got the new set; every other call took ≤ 0.3 s. A 20 s margin would cut that wait to about 25 s, which is *unverified*: the "token expired" errors start up to about 5 s before `Expiration`, so the margin must stay above that.

**P2. A stalled-session lister** (`proto/cred-resume/stalled.py`, 75 lines, read-only). It lists the sessions whose last turn failed on a provider error with no user message since, and for each one prints the checkout, branch, head, uncommitted files and last tool call, plus a ready-to-send resume message (a top-level session gets `opencode run -s <id>`; a subagent is resumed through its parent, flagged when the parent is stalled too).
- Replayed at stop + 60 s over all 216 laser stops (`replay2.py`), it listed 132 of 132. The other 84 had already been resumed (44) or woken by a synthetic message (40) within 60 s. The replay found one bug: opencode sometimes logs a `succeeded` idle a few ms after the `failed` one. After the fix it misses none.
- Run on today's DB, it found a real stalled session: `ses_dbdedb36cffex6f2BSwmtq8UWk` ("Counting lines in the reboot code"), stopped at 09:50 and not resumed six hours later.
- Limits: it still needs someone to run it and send the message, and the DB schema and paths change with opencode releases (the 2.2.6 → 2.3.2 move added columns).

## 4. Critique and bloat check

- **Where the fix belongs.** The fault is an endpoint that rotates credentials after they expire. Nothing in the repo causes it, and nothing in the repo can stop it. A repo script or AGENTS.md rule would only teach agents to recover from a fault that can be removed.
- **Would agents use a resume tool?** They already resume well: parents take a median 1.1 min, and 94 % of resumes work. What costs is the owner's absence (108 min median) and the bursts where the orchestrator dies with its lanes. A tool an agent has to run can't help when every agent is dead. Only something outside the agents (the credential path) or a timer outside them can.
- **An auto-resume hook** (paseo `agent.turn.after`, or an opencode plugin) adds a moving part that types "continue" into conversations. It needs a wait-and-retry loop that itself lives through the window, and it covers only paseo-managed agents (paseo) or depends on opencode's undocumented v2 plugin API (opencode). The wrapper sits under every client (opencode, its subagents, paseo agents, Claude Code, every project) and changes nothing they see except a pause of up to about 70 s at each rotation.
- **Wrapper risks.** (a) A model call can block for up to MAX_WAIT; when the credentials are truly gone it fails after 10 min, which is no worse than today. (b) The cache holds secrets: it lives under `~/.cache` with mode 0600, the same exposure as the SDK's own memory, but on disk. (c) It is a script on `credential_process`: one more thing to keep working. 29 lines, standard-library Python 3.

## 5. Verdict

**Don't build anything in the repo. Apply a small machine-side fix instead,** in this order:
1. **Root fix (owner, outside this machine):** have whoever runs the `get-by-db-profile` endpoint refresh ahead: mint the next set when 10 min or less are left, instead of after expiry on the next request (today it hands that request the expired set). STS sets can overlap, so a refresh at 45-50 min of a 60 min lifetime leaves no gap. Then the SDK's 5-minute early refresh finds a fresh set every time, and the 405 failures go away with no client change.
2. **Until then (owner applies; it's machine config, so this plan only proposes it):** install the P1 wrapper and point the profile at it.
3. Keep P2 as a personal tool outside the repo, if at all, for the few windows longer than 10 min (8 of 129 measurable stops). Don't add it to the repo, AGENTS.md or a skill.

## 6. Final plan

| Step | Where | What |
|---|---|---|
| 1 | credential endpoint (owner) | Rotate early, as in §5.1. Check: `poll_expiry.py` across an expiry shows the new `Expiration` at least 10 min before the old one. |
| 2 | `~/bin/aws-cred-wait` (NEW, copy of `proto/cred-resume/wrapper/aws-cred-wait`) | The waiting wrapper. |
| 3 | `~/.aws/config` (existing) | `credential_process = /Users/zubair/bin/aws-cred-wait 'curl -s "https://get-by-db-profile-…?profile=default&key=…"'` (the current command moves into the argument). Then, while no agent is running, restart the opencode service (`opencode service restart`) and Claude Code sessions, so their SDKs pick up the new command. A restart kills running turns, so it waits for a quiet moment. |
| 4 | check | A day after step 3: `python3 -I proto/cred-resume/phase.py` shows no new `provider.auth` failures (55 on 12-03, 14 on 12-04 before the fix). |
| 5 | if step 4 fails | Remove the line from step 3 (one-line revert). |

Repo changes: **none.** No AGENTS.md or skill lines are added or deleted. The FINDINGS ideas "never end a turn with a pending background run" and "lanes write findings to a file as they go" are not needed for this topic: the first is handled by opencode 2.3's wake-up (§1), and the second guards against an unresumed stop, which steps 1-3 remove. If T4 wants the second line in its brief templates for other reasons, that's its call.

## 7. Alternatives considered

- **paseo `agent.turn.after` plugin** that sends "continue" when `outcome.kind == "failed"` with a credentials message (the docs' "Send a follow-up when a turn ends" example). It covers only paseo-managed agents, not opencode subagents (98 of the 130 sessions with stops). It needs `pluginsEnabled` and a TypeScript plugin project, and the follow-up must itself wait out the window (18 of 181 resumes failed again, most of them sent too soon). Rejected for the wrapper. It would be the next step only if the owner can't change the credential path.
- **opencode v2 plugin** watching `session.idle` / `session.status` and calling `session.prompt`: it covers subagents too, but the v2 plugin API (`context.session.hook`, `context.event.on`) has no public docs, only the bundled paseo bridge as an example, and re-prompting a child doesn't return its report to the parent's finished `task` call. Rejected.
- **opencode automation** (`/api/experimental/automation`, `every` trigger, code action) running the P2 check: the code action has no fetch and steers only its creating session, and it would spend model calls every few minutes. Rejected.
- **paseo heartbeat or schedule** running P2: it's an agent, so it dies in the same window it is meant to cover. Rejected.
- **Repo `scripts/stalled` plus an AGENTS.md line:** it ties the laser-show repo to one harness's private DB schema, and agents already resume their own lanes well. Rejected (see P2's limits).
- **Shorter credential lifetime or SSO:** not available; the profile isn't SSO, and the lifetime is set by the endpoint.

## 8. Interfaces with other topics

- **T2 lanes-status:** its lane status view could show "stopped on a provider error" from the same DB query as P2 (`session_message` `type='idle'`, `outcome='failed'`, no later `user`). That's T2's call; this plan doesn't provide it.
- **T4 agent-defs:** brief templates don't need a resume or credentials paragraph once the wrapper is in. Today 50+ hand-worded resume messages exist; none are needed after the fix.
- **T6 machine-load:** the wrapper adds one Python process per credential load in the last minutes of each hour. Negligible.
- **T9 quick-wins / T11 skills:** no "continue" or "resume the failed agents" AGENTS.md line comes from this topic. Some of the owner's bare "Continue" prompts (FINDINGS T9: ×35) follow auth stops; those go away with the fix, not with a rule.
