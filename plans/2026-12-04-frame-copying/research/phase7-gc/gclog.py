#!/usr/bin/env python3
"""GC events per part of each gc_probe run: from debug-output/gc/r*-<cfg>.gc.log
(-Xlog:gc with uptime) and the part start times the probe prints (at N s).
Stop-the-world collectors: pauses and their p50/max ms; ZGC: cycles (they
run concurrently, so their seconds are not pauses; ZGC's pauses are in the
probe's MXBean counts).
  python3 scratch/gc/gclog.py debug-output/gc"""
import glob, os, re, statistics, sys

d = sys.argv[1] if len(sys.argv) > 1 else "debug-output/gc"
part_re = re.compile(r"^== (realistic|stress|small).* at ([\d.]+) s")
end_re = re.compile(r"^gc over the run: .* at ([\d.]+) s")
ev_re = re.compile(r"^\[([\d.]+)s\]\[info\]\[gc\s*\] GC\(\d+\) (.*?)(?: ([\d.]+)(ms|s))?$")
rows = {}
for txt in sorted(glob.glob(os.path.join(d, "r*-*.txt"))):
    m = re.match(r"r(\d+)([a-z]?\d*)-(.+)\.txt$", os.path.basename(txt))
    if not m:
        continue
    cfg = m.group(3)
    log = txt[:-4] + ".gc.log"
    if not os.path.exists(log):
        continue
    bounds = []
    for line in open(txt, errors="replace"):
        p = part_re.match(line)
        if p:
            bounds.append((p.group(1), float(p.group(2))))
        e = end_re.match(line)
        if e:
            bounds.append(("end", float(e.group(1))))
    if len(bounds) < 2:
        continue
    events = []
    for line in open(log, errors="replace"):
        e = ev_re.match(line.strip())
        if e and e.group(3):
            t, what, v, unit = float(e.group(1)), e.group(2), float(e.group(3)), e.group(4)
            events.append((t, what, v * (1000.0 if unit == "s" else 1.0)))
    for (name, t0), (_, t1) in zip(bounds, bounds[1:]):
        inpart = [ev for ev in events if t0 <= ev[0] < t1]
        pauses = [ms for _, what, ms in inpart if what.startswith("Pause")]
        cycles = [ms for _, what, ms in inpart if "Collection" in what]
        r = rows.setdefault((cfg, name), [])
        r.append((t1 - t0, pauses, cycles))
for (cfg, name), runs in sorted(rows.items(), key=lambda kv: (kv[0][1], kv[0][0])):
    secs = sum(r[0] for r in runs)
    pauses = [p for r in runs for p in r[1]]
    cycles = [c for r in runs for c in r[2]]
    s = f"  {name:9s} {cfg:15s} {len(runs)} runs, {secs:6.1f} s:"
    if pauses:
        s += f" {len(pauses)} pauses, {len(pauses)/secs:5.2f}/s, p50 {statistics.median(pauses):6.2f} ms, max {max(pauses):7.2f} ms"
    if cycles:
        s += f" {len(cycles)} concurrent cycles, {len(cycles)/secs:5.2f}/s, p50 {statistics.median(cycles):7.1f} ms long"
    print(s)
