#!/usr/bin/env python3
"""Summarise scratch/gc/run_matrix.sh's outputs: for each configuration and
stage, the median over runs of each run's median µs, the spread (min-max of
the runs' medians), the median p99, bytes a call, and system time. A run
whose load (at its start, or at any part) is above 8 is noisy: left out of
the medians and counted.
  python3 scratch/gc/summarize.py debug-output/gc [label-regex]"""
import glob, os, re, statistics, sys

d = sys.argv[1] if len(sys.argv) > 1 else "debug-output/gc"
want = re.compile(sys.argv[2]) if len(sys.argv) > 2 else None
NOISY = 8.0
line_re = re.compile(r"^\s{2}(\S.*?)\s+med\s+([\d.]+) p10\s+([\d.]+) p90\s+([\d.]+) p99\s+([\d.]+) max\s+([\d.]+) \| cpu\s+([\d.]+) user\s+([\d.]+) \|\s+([\d,]+) B")
section_re = re.compile(r"^== (realistic|stress|small)")
load_re = re.compile(r"load average ([\d.]+)")
before_re = re.compile(r"before: .*load averages: ([\d.]+)")
order = ["zgc", "zgc-xms", "zgc-pretouch", "zgc-coh", "zgc-ct1", "g1", "g1-coh", "g1-nocoops", "parallel",
         "serial", "serial-coh", "serial-nocoops", "shenandoah"]

data, loads, noisy = {}, {}, {}
for f in sorted(glob.glob(os.path.join(d, "r*-*.txt"))):
    m = re.match(r"r(\d+)([a-z]?\d*)-(.+)\.txt$", os.path.basename(f))
    if not m:
        continue
    run, cfg = f"{m.group(1)}{m.group(2)}", m.group(3)
    section, rows, ls = "", [], []
    for line in open(f, errors="replace"):
        b = before_re.search(line)
        if b:
            ls.append(float(b.group(1)))
        s = section_re.match(line)
        if s:
            section = s.group(1)
            l = load_re.search(line)
            if l:
                ls.append(float(l.group(1)))
            continue
        x = line_re.match(line)
        if x:
            rows.append((f"{section}: {x.group(1)}", float(x.group(2)), float(x.group(5)),
                         float(x.group(9).replace(",", "")), float(x.group(7)) - float(x.group(8))))
    if not rows:
        continue
    loads.setdefault(cfg, []).extend(ls)
    if ls and max(ls) > NOISY:
        noisy.setdefault(cfg, []).append(f"{run} ({max(ls):.1f})")
        continue
    for label, med, p99, b, sysus in rows:
        data.setdefault((cfg, label), []).append((run, med, p99, b, sysus))

cfgs = sorted({c for c, _ in data}, key=lambda c: order.index(c) if c in order else 99)
labels = []
for _, l in data:
    if l not in labels:
        labels.append(l)
for label in labels:
    if want and not want.search(label):
        continue
    print(f"\n{label}")
    for c in cfgs:
        rows = data.get((c, label))
        if not rows:
            continue
        meds = [r[1] for r in rows]
        print(f"  {c:14s} n={len(rows)} med {statistics.median(meds):9.1f} µs [{min(meds):8.1f} – {max(meds):8.1f}]"
              f"  p99 {statistics.median([r[2] for r in rows]):9.1f}  {statistics.median([r[3] for r in rows]):>12,.0f} B"
              f"  sys {statistics.median([r[4] for r in rows]):6.1f}")
print("\nloads (run starts and parts), and noisy runs left out (load > 8):")
for c in sorted(loads, key=lambda c: order.index(c) if c in order else 99):
    ls = loads[c]
    print(f"  {c:14s} {min(ls):.2f} – {max(ls):.2f}  noisy: {', '.join(noisy.get(c, [])) or 'none'}")
