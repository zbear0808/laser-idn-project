#!/usr/bin/env python3
"""Summarise a collapsed-stacks file from clj-async-profiler: total samples,
the top frames by self samples, and the share of samples under GC-runtime
frames (ZGC/G1 barrier slow paths, relocation, allocation, safepoints).
  python3 scratch/gc/stacks.py <collapsed.txt> [n]"""
import re, sys
from collections import Counter

path = sys.argv[1]
n = int(sys.argv[2]) if len(sys.argv) > 2 else 25
self_c, incl = Counter(), Counter()
total = 0
groups = {
    "ZGC barrier slow paths": re.compile(r"ZBarrier|zBarrier|ZStoreBarrier|ZLoadBarrier|ZBarrierSetRuntime"),
    "ZGC relocation/remap by the mutator": re.compile(r"ZRelocate|ZForwarding|ZRemap"),
    "allocation slow paths (TLAB refill, pages)": re.compile(r"MemAllocator|alloc_tlab|ZObjectAllocator|ZPageAllocator|G1Allocator|allocate_new_tlab|OptoRuntime::new_|ZHeap::alloc"),
    "G1 barrier runtime": re.compile(r"G1BarrierSetRuntime|G1DirtyCardQueue|write_ref_field_post|G1BarrierSet"),
    "safepoint / handshake": re.compile(r"SafepointSynchronize|Handshake|SafepointMechanism"),
    "JIT compiler": re.compile(r"C2Compiler|Compile::|PhaseIdealLoop|CompileBroker"),
}
gcount = Counter()
for line in open(path, errors="replace"):
    i = line.rfind(" ")
    if i <= 0:
        continue
    try:
        c = int(line[i + 1:])
    except ValueError:
        continue
    frames = line[:i].split(";")
    total += c
    self_c[frames[-1]] += c
    joined = ";".join(frames)
    for g, rx in groups.items():
        if rx.search(joined):
            gcount[g] += c
print(f"{total} samples in {path}")
print("-- groups (inclusive):")
for g in groups:
    print(f"  {100.0 * gcount[g] / max(1, total):5.1f}%  {g}")
print("-- self:")
for f, c in self_c.most_common(n):
    print(f"  {100.0 * c / max(1, total):5.1f}%  {f[:150]}")
