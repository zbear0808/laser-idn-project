"""Reads what walks leave in their folders: the summary, and the saved-show check. Used by walks.py."""
import itertools, json, math, re
from pathlib import Path

VERDICT = re.compile(r"^#?\d+[.:)]?\s*(TRUE|FALSE|PARTLY|UNSURE)\b")
SET_ASIDE = re.compile(r"-(void|failed)[\w-]*$")
WORST = {"high": 0, "medium": 1, "low": 2}


# ---- one walk's folder

def lines(path):
    if path.exists():
        with open(path, errors="replace") as f:
            for line in f:
                try:
                    yield json.loads(line)
                except ValueError:
                    pass  # the last line of a walk that is still going


def usage(folder):
    """Dollars at list price, pi's last error, and the model."""
    cost, error, model, path = 0.0, None, None, folder / "agent.jsonl"
    if path.exists():
        with open(path, errors="replace") as f:
            for line in f:
                if line.startswith('{"type":"message_end"') and '"role":"assistant"' in line[:200]:
                    try:
                        m = json.loads(line)["message"]
                    except ValueError:
                        continue
                    cost += m.get("usage", {}).get("cost", {}).get("total", 0)
                    error, model = m.get("errorMessage"), m.get("model")
    return cost, error, model


def walk(folder):
    """What the log says happened. Counts come from here, never from the agent."""
    tries, notes, last, first_t, last_t = [], [], {"pass": 1, "inputs": 0}, None, None
    for e in lines(folder / "log.jsonl"):
        first_t, last_t = first_t or e["t"], e["t"]
        if e.get("error"):
            pass
        elif e.get("tool") == "finish":
            tries.append({"outcome": e["p"]["outcome"], "inputs": last["inputs"], "saw": e["p"]["what_you_see"]})
        elif e.get("tool") == "note":
            notes.append({"try": e["pass"], "inputs": e["inputs"], **e["p"]})
        last = e
    report = folder / "report.json"
    cost, error, model = usage(folder)
    return {"name": folder.name, "folder": folder, "tries": tries, "notes": notes,
            "try": last["pass"], "inputs": last["inputs"], "minutes": ((last_t or 0) - (first_t or 0)) / 6e4,
            "cost": cost, "error": error, "model": model, "report": json.loads(report.read_text()) if report.exists() else None}


def walks(run):
    return [walk(d) for d in sorted(run.iterdir()) if d.is_dir() and (d / "log.jsonl").exists()]


# ---- the same finding from several walks

COMMON = set("a an and are as at be by but for from had has have i in into is it its me my no not of on or so that the then "
             "there they this to was were when which with would you your one two only again after before did do does nothing "
             "could see saw show".split())


def words(text):
    out = []
    for w in re.findall(r"[a-z][a-z0-9-]+", text.lower()):
        if w in COMMON:
            continue
        for end in ("ing", "ed", "es", "s"):
            if w.endswith(end) and len(w) - len(end) >= 3:
                w = w[:-len(end)]
                break
        if len(w) > 3 and w[-1] == w[-2]:
            w = w[:-1]
        out.append(w[:-1] if len(w) > 4 and w.endswith("e") else w)
    return out


def alike(findings):
    """Cosine of rare-word weights, the title counting four times: 0 unrelated, 1 the same words."""
    counts = []
    for f in findings:
        c = {}
        for key, weight in (("title", 4), ("wanted", 1), ("happened", 1)):
            for w in words(f[key]):
                c[w] = c.get(w, 0) + weight
        counts.append(c)
    seen = {}
    for c in counts:
        for w in c:
            seen[w] = seen.get(w, 0) + 1
    vectors = []
    for c in counts:
        v = {w: (1 + math.log(k)) * math.log(len(counts) / seen[w]) for w, k in c.items()}
        size = math.sqrt(sum(x * x for x in v.values())) or 1
        vectors.append({w: x / size for w, x in v.items()})
    return [[sum(x * b.get(w, 0) for w, x in a.items()) for b in vectors] for a in vectors]


def group(findings, enough=0.2):
    """Average-link clusters. Two findings of one walk never join: its agent told them apart."""
    score, groups = alike(findings), [[i] for i in range(len(findings))]
    while True:
        best, pair = enough, None
        for a, b in itertools.combinations(range(len(groups)), 2):
            if {findings[i]["walk"] for i in groups[a]} & {findings[i]["walk"] for i in groups[b]}:
                continue
            s = sum(score[i][j] for i in groups[a] for j in groups[b]) / (len(groups[a]) * len(groups[b]))
            if s > best:
                best, pair = s, (a, b)
        if not pair:
            return [[findings[i] for i in g] for g in groups]
        groups[pair[0]] += groups.pop(pair[1])


# ---- the summary

def pictures(w, f):
    return ", ".join(f"{w['name']}/shots/{int(n):03}.png" for n in f["pictures"])


def summary(run):
    everything = walks(run)
    state = json.loads((run / "run.json").read_text()) if (run / "run.json").exists() else {}
    kept = [w for w in everything if not SET_ASIDE.search(w["name"])]
    reported = [w for w in kept if w["report"]]
    replays = [w for w in reported if w["report"]["findings"] and all(VERDICT.match(f["title"]) for f in w["report"]["findings"])]
    jobs = [w for w in reported if w not in replays]
    commits = {c.read_text().strip()[:9] for c in run.glob("*/commit")}
    out = [f"# UI walks: {run.name}", "",
           f"Commit {', '.join(sorted(commits)) or 'unknown'}{' (NOT ALL THE SAME)' if len(commits) > 1 else ''}, "
           f"{', '.join(sorted({w['model'] for w in everything if w['model']})) or 'model unknown'}. "
           f"{len(everything)} walks, ${sum(w['cost'] for w in everything):.0f} at list price, "
           f"{sum(w['minutes'] for w in everything):.0f} minutes of walking. Nothing here has been checked yet.", "",
           "| Walk | Try 1 | Try 2 | Should take | Minutes | Cost | Findings | Notes |", "|---|---|---|---|---|---|---|---|"]
    for w in everything:
        t = [f"{x['outcome']}, {x['inputs']}" for x in w["tries"]] + ["", ""]
        r = w["report"]
        state_word = "" if r else " **no report**"
        out.append(f"| {w['name']}{state_word} | {t[0]} | {t[1]} | {r['should_take'] if r else ''} | {w['minutes']:.0f} | ${w['cost']:.2f} | "
                   f"{len(r['findings']) if r else ''} | {len(w['notes'])} |")
    twice = [w for w in jobs if len(w["tries"]) == 2]
    if twice:
        first, second = (sum(w["tries"][i]["inputs"] for w in twice) for i in (0, 1))
        should = sum(w["report"]["should_take"] for w in twice)
        out += ["", f"Over the {len(twice)} jobs tried twice: {first} inputs, then {second}, against {should:g} by the agents' own estimate."]
    left = [f"{i} ({j['state']})" for i, j in state.get("jobs", {}).items() if j["state"] != "done"]
    if left:
        out += ["", f"Without a result: {', '.join(left)}. {state.get('ended_because') or ''}".rstrip()]
    failed = [w for w in everything if not w["report"] and w["error"]]
    out += [f"- {w['name']} ended on: {w['error'][:200]}" for w in failed]

    if replays:
        out += ["", "## Claims replayed", ""]
        for w in replays:
            for f in w["report"]["findings"]:
                out += [f"- **{w['name']} {f['title']}** ({pictures(w, f)})", f"  {f['happened']}"]
    findings = [{**f, "walk": w["name"]} for w in jobs for f in w["report"]["findings"]]
    if findings:
        groups = group(findings)
        for g in groups:
            g.sort(key=lambda f: (WORST[f["how_bad"]], -f["wasted_inputs"]))
        groups.sort(key=lambda g: (-len(g), WORST[g[0]["how_bad"]], -sum(f["wasted_inputs"] for f in g)))
        out += ["", "## Findings", "",
                f"{len(findings)} findings in {len(groups)} groups. Grouped by shared words only, so read them: a group can hold two problems, "
                "and one problem in other words can stand alone. Wasted inputs are the agents' guess. For one walk's full report, with steps and pictures: walks.py summary <run> <walk>.", ""]
        for n, g in enumerate(groups, 1):
            label = lambda f: f"{f['walk']}, {f['how_bad']}, {f['kind']}, {f['wasted_inputs']:g} wasted"
            if len(g) == 1:
                out.append(f"{n}. {g[0]['title']} ({label(g[0])})")
            else:
                out.append(f"{n}. **{g[0]['title']}** ({len(g)} walks, {g[0]['how_bad']} at worst, {sum(f['wasted_inputs'] for f in g):g} wasted)")
                out += [f"   - {f['title']} ({label(f)})" for f in g]
    return "\n".join(out) + "\n"


def reports(run, names):
    """What each named walk's agent reported, in full."""
    out = []
    for w in walks(run):
        r = w["report"]
        if w["name"] not in names or not r:
            continue
        out += ["", f"# {w['name']}: {'; '.join(t['outcome'] + ', ' + str(t['inputs']) + ' inputs' for t in w['tries'])}", "", r["summary"], "", f"Went well: {r['went_well']}", "", f"Elsewhere (from memory): {r['elsewhere']}", ""]
        out += [f"- Try {i}, {t['outcome']}: {t['saw']}" for i, t in enumerate(w["tries"], 1)]
        for f in r["findings"]:
            out += ["", f"**{f['title']}** ({f['how_bad']}, {f['kind']})", f"- Wanted: {f['wanted']}", f"- Happened: {f['happened']}",
                    f"- Steps: {f['steps']}", f"- Idea: {f['idea']}", f"- Pictures: {pictures(w, f)}"]
    return "\n".join(out).lstrip() + "\n"


# ---- the saved-show check

TOKEN = re.compile(r'[\s,]*(?:(#[A-Za-z][\w./-]*)|(#?[{(\[])|([})\]])|"((?:\\.|[^"\\])*)"|([^\s,(){}\[\]"]+))')


def edn(text):
    """EDN as Python data: keywords and symbols stay strings, a map's or set's collections turn hashable, tags are dropped."""
    text = text.rstrip()
    stack, at = [("[", [])], 0
    while at < len(text):
        m = TOKEN.match(text, at)
        if not m:
            raise ValueError(f"unreadable EDN at {at}: {text[at:at + 40]!r}")
        at = m.end()
        tag, opened, closed, string, atom = m.groups()
        if tag:
            continue
        if opened:
            stack.append((opened, []))
            continue
        if closed:
            kind, items = stack.pop()
            if kind == "{":
                value = {frozen(k): v for k, v in zip(items[::2], items[1::2])}
            else:
                value = {frozen(i) for i in items} if kind == "#{" else items
        elif string is not None:
            value = re.sub(r"\\(.)", lambda e: {"n": "\n", "t": "\t"}.get(e[1], e[1]), string)
        else:
            value = {"nil": None, "true": True, "false": False}.get(atom, atom)
            if isinstance(value, str) and re.match(r"[-+]?\d", value):
                try:
                    value = float(value)
                except ValueError:
                    pass
        stack[-1][1].append(value)
    return stack[0][1][0]


def frozen(x):
    if isinstance(x, dict):
        return frozenset((k, frozen(v)) for k, v in x.items())
    if isinstance(x, set):
        return frozenset(x)
    return tuple(frozen(i) for i in x) if isinstance(x, list) else x


def dump(path):
    """A saved state. A laser's id has the time in it, new on every reset, so lasers go by address."""
    text = path.read_text()
    for key, laser in (edn(text).get(":projectors") or {}).items():
        text = text.replace(key[1:], f"laser-{laser.get(':host')}-{laser.get(':port'):g}-{laser.get(':unit-id')}")
    return edn(text)


def num(x):
    return f"{round(x, 2):g}" if isinstance(x, float) else str(x)


def bar(beat):
    """17.1 is bar 17, beat 1, in 4/4."""
    return f"{int(beat // 4) + 1}.{num(beat % 4 + 1)}"


def leaf_tracks(tracks, under=""):
    for t in tracks or []:
        inner = (t.get(":tracks") or []) + (t.get(":items") or [])
        yield from leaf_tracks(inner, f"{under}{t.get(':name')} / ") if inner else [(t[":id"], f"{under}{t.get(':name')}", t)]


def clip_label(clip):
    p = clip.get(":params") or {}
    rgb = [p.get(c) for c in (":red", ":green", ":blue")]
    colour = " #" + "".join(f"{round(255 * min(1, max(0, c))):02x}" for c in rgb) if all(isinstance(c, float) for c in rgb) else ""
    effects = [e.get(":effect-id", "?")[1:] for e in clip.get(":effects") or []]
    return (f"{clip.get(':name') or clip.get(':preset-id')}{colour}{' [' + ', '.join(effects) + ']' if effects else ''}"
            f"{' MUTED' if clip.get(':muted?') else ''}")


def clip_rows(clips):
    """One row for each run of the same clip at an even step, so a clip on every beat is one row."""
    left = sorted((c.get(":timeline/start") or 0.0, c.get(":timeline/duration") or 0.0, clip_label(c)) for c in clips)
    while left:
        start, length, label = left.pop(0)
        same = [c for c in left if c[1:] == (length, label)]
        run, step = [start], same[0][0] - start if same else 0
        for c in same:
            if step and abs(c[0] - run[-1] - step) < 0.01:
                run.append(c[0])
                left.remove(c)
        if len(run) == 2:  # two are no rhythm
            left.append((run.pop(), length, label))
            left.sort()
        yield f"      {bar(start):>7} +{num(length)}  {label}" + (f"  x{len(run)}, every {num(step)} beats to {bar(run[-1])}" if len(run) > 1 else "")


def track_rows(track, clips):
    """What the track plays, clip by clip; its takes and the key presses recorded with them only as counts."""
    looks = [c for c in clips if c.get(":type") != ":press"]
    playing = [c for c in looks if not c.get(":take-id")]
    yield from clip_rows(playing)
    for take in track.get(":takes") or []:
        kept = [c for c in looks if c.get(":take-id") == take[":id"]]
        if kept:
            starts = [c[":timeline/start"] for c in kept]
            yield f"      kept as {take.get(':name')}: {len(kept)} clips from {bar(min(starts))} to {bar(max(starts))}"
    if len(looks) < len(clips):
        yield f"      and {len(clips) - len(looks)} recorded key presses"


def show_lines(show, before, started):
    head = f'"{show.get(":name")}"'
    if before == show:
        return [f"  {head}: as at the start"]
    loop, chase, tc = show.get(":loop") or {}, show.get(":timeline/chase"), show.get(":timeline/tc-start")
    clips = show.get(":items") or []
    length = show.get(":timeline/length")
    end = max((c.get(":timeline/start", 0) + c.get(":timeline/duration", 0) for c in clips), default=0)
    clock = "from " + ":".join(f"{int(tc // s) % 60:02}" for s in (3600, 60, 1)) + f" (+{num(tc % 1)} s)" if isinstance(tc, float) else "with no start time"
    out = [f"  {head}: {'changed' if before else 'new' if started else 'no start to compare with'}; tempo {num(show[':timeline/tempo-bpm']) + ' BPM' if ':timeline/tempo-bpm' in show else 'not its own'}; "
           f"length {num(length) + ' beats, ' + num(length / 4) + ' bars' if length else 'not set'}, last clip ends {bar(end)}",
           f"    loop {'ON' if loop.get(':enabled?') else 'off'}"
           + (f" {bar(loop.get(':start', 0))} +{num(loop.get(':duration', 0))}" if loop else "")
           + f"; timecode {chase[1:] + ' ' + clock if chase else 'off'}"]
    for param, points in ((show.get(":master") or {}).get(":automation") or {}).items():
        out.append(f"    master {param}: " + ", ".join(f"{bar(p[0])}={num(p[1])}" for p in points))
    old = {c[":id"]: c for c in (before or {}).get(":items") or []}
    if before is not None:
        now = {c[":id"] for c in clips}
        moved, quiet = {}, set()
        for c in clips:
            o = old.get(c[":id"])
            if o and o != c and {**o, ":timeline/start": 0} == {**c, ":timeline/start": 0}:
                by = c[":timeline/start"] - o[":timeline/start"]
                moved.setdefault(by, []).append(c[":id"])
        same, n_moved = sum(old.get(c[":id"]) == c for c in clips), sum(map(len, moved.values()))
        quiet.update(i for ids in moved.values() if len(ids) > 8 for i in ids)
        out.append(f"    clips: {same} as at the start, {n_moved} only moved{' (' + ', '.join(f'{len(ids)} by {num(by)}' for by, ids in sorted(moved.items())) + ')' if moved else ''}, "
                   f"{len(clips) - same - n_moved - len(now - old.keys())} changed, {len(now - old.keys())} new, {len(old.keys() - now)} gone")
        clips = [c for c in clips if old.get(c[":id"]) != c and c[":id"] not in quiet]
    placed = set()
    for track_id, name, track in leaf_tracks(show.get(":tracks")):
        mine = [c for c in clips if c.get(":track-id") == track_id]
        placed.update(id(c) for c in mine)
        if mine:
            out.append(f"    {name} (to {(track.get(':target') or 'nothing set').lstrip(':')}): {len(mine)} clip{'s' if len(mine) > 1 else ''}")
            out += track_rows(track, mine)
    lost = [c for c in clips if id(c) not in placed]
    if lost:
        out += ["    On no track:"] + clip_rows(lost)
    return out


def differences(a, b, path=""):
    """Every leaf that differs, as path: before -> after. A thing's own id is new on every reset."""
    if path.endswith(" :id"):
        return
    if isinstance(a, dict) and isinstance(b, dict):
        for k in sorted(a.keys() | b.keys(), key=str):
            yield from differences(a.get(k), b.get(k), f"{path} {k if isinstance(k, str) else list(k) if isinstance(k, tuple) else k}")
    elif isinstance(a, list) and isinstance(b, list) and len(a) == len(b):
        for i, (x, y) in enumerate(zip(a, b)):
            yield from differences(x, y, f"{path} {i}")
    elif a != b:
        short = lambda v: (str(v)[:70] + "…") if len(str(v)) > 70 else str(v)
        yield f"{path.strip()}: {short(a)} -> {short(b)}"


def shows(run, names, limit=25):
    out = ["Starts are bar.beat in 4/4; lengths are beats. Clips as at the start, and more than 8 moved by the same amount, are only counted."]
    for w in walks(run):
        if names and w["name"] not in names:
            continue
        begin = w["folder"] / "ctl/start.edn"
        start = dump(begin) if begin.exists() else None
        for n in (1, 2):
            path = w["folder"] / f"ctl/pass-{n}.edn"
            if not path.exists():
                continue
            now, did = dump(path), w["tries"][n - 1] if len(w["tries"]) >= n else {"outcome": "?", "inputs": 0}
            out += ["", f"== {w['name']} try {n}: {did['outcome']}, {did['inputs']} inputs"]
            was = (start or {}).get(":shows") or {}
            for key, show in now[":shows"].items():
                out += show_lines(show, was.get(key), start is not None)
            out += [f'  "{s.get(":name")}": DELETED' for k, s in was.items() if k not in now[":shows"]]
            if start is None:
                out.append("  (no start.edn here, so nothing is compared)")
                continue
            rest = [d for key in sorted(start.keys() - {":shows", ":playback"}) for d in differences(start[key], now.get(key), key)]
            out += ["  Outside the shows:" if rest else "  Nothing else saved has changed."] + [f"    {d}" for d in rest[:limit]]
            if len(rest) > limit:
                out.append(f"    and {len(rest) - limit} more")
    return "\n".join(out) + "\n"
