# Test output agents can read without grep (T5)

**Status:** Proposed (WIP, evidence gathered; prototype next)

## Evidence so far
- 4,111 test runs in history; 3,670 (89 %) piped into grep/tail/head/sed; last 7 days 1,225 of 1,369.
- Full unit log (TMPDIR/opencode/p2-unit.log, 2026-12-04): 12,709 lines; INFO 46 %, DEBUG 28 %, stack frames 19 % (from WARN/ERROR records of fault-injection tests), 2 summary lines.
- Focused runs measured today: grid-handlers 36 lines (9 signal), `history` filter 1,265 lines (1,148 log lines, 84-line Selected list).
