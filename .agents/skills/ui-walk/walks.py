#!/usr/bin/env python3
"""UI walks: start a run in the background, ask how far it is, read what it left. SKILL.md says how to use it."""
import argparse, fcntl, json, os, re, shutil, signal, subprocess, sys, time
from datetime import datetime
from pathlib import Path

sys.dont_write_bytecode = True
import results

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[2]
HOME = Path(os.environ.get("UI_WALK_HOME", "~/bench/ui-walks")).expanduser()
CODE = ["src", "dev", "resources", "deps.edn"]           # what a walk runs: one run, one version of these
QUIET = int(os.environ.get("UI_WALK_QUIET", 60))         # seconds without a benchmark before a walk starts
LIMIT = 3 * 3600                                         # a walk still going after this is stuck
TYPICAL = {"minutes": 14, "dollars": 3.0}
TIMED = os.environ.get("UI_WALK_TIMED", "latency_go.sh run_one.sh pull_probe.clj").split()
LOCK = Path(os.environ.get("UI_WALK_LOCK", "~/bench/machine.lock")).expanduser()
START_ENV = {"start": "UI_WALK_START", "lasers": "UI_WALK_LASERS", "inputs": "UI_WALK_INPUTS"}


# ---- processes: known by pid and start time, never by searching command lines for a name

def born(pid):
    try:
        after = Path(f"/proc/{pid}/stat").read_text().rsplit(")", 1)[1].split()
        return None if after[0] == "Z" else after[19]
    except (OSError, IndexError):
        return None


def alive(process):
    return bool(process) and born(process[0]) == process[1]


def timed_run():
    """The benchmark or timed test run going on now, or None. A shell or a search that only mentions one doesn't count:
    the name must be the program itself, or an argument of its own to an interpreter that isn't given a command string."""
    for entry in Path("/proc").iterdir():
        if not entry.name.isdigit():
            continue
        try:
            args = (entry / "cmdline").read_bytes().decode(errors="replace").rstrip("\0").split("\0")
        except OSError:
            continue
        program = os.path.basename(args[0])
        script = next((a for a in args[1:] if not a.startswith("-")), "") if program in ("bash", "sh", "dash") and "-c" not in args else ""
        names = {program, os.path.basename(script)}
        if program == "java":
            names |= {os.path.basename(a) for a in args[1:]}
            if "laser-show.test-runner" in args and {":timing", ":performance"} & set(args):
                return f"timed tests (pid {entry.name})"
        for name in TIMED:
            if name in names:
                return f"{name} (pid {entry.name})"
    return None


def lock_holder():
    """Who holds the machine's lock file ("name pid time"), or None: no file, or its process is gone."""
    try:
        words = LOCK.read_text().split()
    except OSError:
        return None
    pid = next((w for w in words if w.isdigit()), None)
    return " ".join(words[:2]) or str(LOCK) if pid is None or born(pid) else None


class Quiet:
    """Has the machine been free of timed runs for QUIET seconds? A benchmark's runs have gaps between them."""
    def __init__(self):
        self.last, self.why = time.time(), "making sure no benchmark is running"

    def ok(self):
        now = lock_holder() or timed_run()
        if now:
            self.last, self.why = time.time(), f"waiting for {now}"
        return not now and time.time() - self.last >= QUIET


# ---- a run's folder

def run_dir(name):
    return Path(name).expanduser().resolve() if name.startswith(("/", "~", ".")) else HOME / name


def load(run):
    path = run / "run.json"
    if not path.exists():
        sys.exit(f"No run in {run}")
    return json.loads(path.read_text())


def save(run, state):
    part = run / "run.json.part"
    part.write_text(json.dumps(state, indent=1))
    part.replace(run / "run.json")


def git(*args):
    return subprocess.run(["git", "-C", str(REPO), *args], capture_output=True, text=True)


def same_code(commit):
    return git("diff", "--quiet", commit, "--", *CODE).returncode == 0


def lock(path):
    path.parent.mkdir(parents=True, exist_ok=True)
    file = open(path, "w")
    try:
        fcntl.flock(file, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        return None
    return file


# ---- cards

def cards():
    return sorted((HERE / "jobs").glob("*/*.md"))


def find(job):
    """The cards job names: 'all', a folder of jobs/, a job's id, or a file."""
    if job == "all":
        return cards()
    if (HERE / "jobs" / job).is_dir():
        return [c for c in cards() if c.parent.name == job]
    found = [c for c in cards() if c.stem == job] or [p for p in [Path(job).expanduser()] if p.is_file()]
    if len(found) != 1:
        sys.exit(f"{'No job' if not found else 'Several jobs called'} {job}. Jobs: {', '.join(f'{c.parent.name}/{c.stem}' for c in cards())}")
    return found


def read_card(path):
    """The job's text, and the settings in its --- header: start, lasers, inputs, kind."""
    text, settings = path.read_text(), {}
    header = re.match(r"---\n(.*?)\n---\n", text, re.S)
    if header:
        text = text[header.end():]
        for line in header[1].splitlines():
            key, _, value = line.partition(":")
            settings[key.strip()] = value.strip()
    if settings.keys() - {"start", "lasers", "inputs", "kind"}:
        sys.exit(f"{path}: a card's header has start, lasers, inputs and kind, not {', '.join(settings)}")
    if settings.get("kind", "job") not in ("job", "replay"):
        sys.exit(f"{path}: kind is job or replay")
    if not settings.get("inputs", "1").isdigit():
        sys.exit(f"{path}: inputs is a number")
    begin = settings.get("start", "first-light")
    if begin not in ("first-light", "blank"):
        settings["start"] = str((path.parent / begin).resolve())
        if not Path(settings["start"]).is_file():
            sys.exit(f"{path}: start is first-light, blank, or a project file beside the card, not {begin}")
    if settings.get("lasers") == "none":
        settings["lasers"] = ""
    if settings.get("kind") == "replay":
        settings.setdefault("inputs", "220")
    return text.strip() + "\n", settings


# ---- start

def start(args):
    run = run_dir(args.run)
    old = load(run) if (run / "run.json").exists() else None
    if not old and run.exists() and any(run.iterdir()):
        sys.exit(f"{run} has files in it and isn't a run of this launcher. Use another name.")
    chosen = [c for job in args.jobs for c in find(job)]
    names = [c.stem for c in chosen]
    if len(set(names)) < len(names):
        sys.exit(f"Two cards with one name: {', '.join(sorted({n for n in names if names.count(n) > 1}))}")
    bad = [n for n in names if results.SET_ASIDE.search(n)]
    if bad:
        sys.exit(f"{bad[0]}: a name ending like that marks a walk that was set aside")
    if not chosen and not old:
        sys.exit("Name the jobs: 'all', a folder of jobs/, ids, or card files")
    ready = {c.stem: read_card(c) for c in chosen}
    done = {n for n in {*names, *(old or {"jobs": {}})["jobs"]} if (run / n / "report.json").exists()}
    todo = [n for n in dict.fromkeys([*(old or {"jobs": {}})["jobs"], *names]) if n not in done]
    if done:
        print(f"Already done, kept: {', '.join(sorted(done))}")
    if not todo:
        sys.exit("Nothing left to walk. To do one again, rename its folder to <job>-void.")
    count = len(todo)
    print(f"{count} walk{'s' if count > 1 else ''}, {args.at} at a time: about ${count * TYPICAL['dollars']:.0f} "
          f"and {-(-count // args.at) * (TYPICAL['minutes'] + 1)} minutes, plus any wait for a benchmark. {', '.join(todo)}")
    if args.dry_run:
        return
    missing = [t for t in ("java", "clojure", "pi", "bwrap", "ffmpeg", "git") if not shutil.which(t)]
    if missing or not os.environ.get("JAVA_HOME"):
        sys.exit(f"Put these on PATH first: {', '.join(missing) or 'nothing missing'}; JAVA_HOME is {os.environ.get('JAVA_HOME') or 'not set'}")
    commit = old["commit"] if old else git("rev-parse", "HEAD").stdout.strip()
    if not same_code(commit):
        sys.exit(f"{' '.join(CODE)} differ from {commit[:9]}. " + ("This run began there: check it out, or use a new run name." if old else "Commit first."))
    held = lock(run / "lock")
    if not held:
        sys.exit(f"{run.name} is going already: walks.py status {args.run}")
    left = [n for n, j in (old or {"jobs": {}})["jobs"].items() if alive(j.get("process"))]
    if left:
        sys.exit(f"Its launcher died but {', '.join(left)} still walks: walks.py stop {args.run} first, or let it end.")
    state = old or {"commit": commit, "jobs": {}}
    state.update(at=args.at, waiting=None, ended_because=None)
    for name in todo:
        folder = run / name
        if folder.exists() and (folder / "log.jsonl").exists():
            n = 1
            while (run / f"{name}-failed-{n}").exists():
                n += 1
            folder.rename(run / f"{name}-failed-{n}")
        if name in ready:
            text, settings = ready[name]
        else:
            text, settings = (state["jobs"][name][k] for k in ("text", "settings"))
        state["jobs"][name] = {"state": "queued", "text": text, "settings": settings}
    (run / "finished").unlink(missing_ok=True)
    save(run, state)
    with open(run / "launcher.log", "a") as log:
        child = subprocess.Popen([sys.executable, str(Path(__file__).resolve()), "_launch", str(run)], stdin=subprocess.DEVNULL, stdout=log,
                                 stderr=log, start_new_session=True, pass_fds=[held.fileno()])
    while not alive(load(run).get("launcher")):
        if child.poll() is not None:
            sys.exit(f"The launcher died at once: {run}/launcher.log")
        time.sleep(0.2)
    print(f"Started. walks.py status {args.run} says how far it is; {run}/finished and summary.md come at the end.")


# ---- the launcher itself, in the background

def begin_walk(run, name, job):
    folder = run / name
    folder.mkdir(exist_ok=True)
    (folder / "card.md").write_text(job["text"])
    env = {k: v for k, v in os.environ.items() if k not in START_ENV.values()}
    env |= {START_ENV[k]: v for k, v in job["settings"].items() if k in START_ENV}
    if job["settings"].get("kind") == "replay":
        env["UI_WALK_RULES"] = str(HERE / "replay-rules.md")
    with open(folder / "walk.out", "w") as out:
        child = subprocess.Popen([str(HERE / "walk.sh"), str(folder)], stdin=subprocess.DEVNULL, stdout=out, stderr=out,
                                 env=env, start_new_session=True)
    job.update(state="walking", process=[child.pid, born(child.pid)], began=time.time())
    print(f"{datetime.now():%T} start {name}", flush=True)
    return child


def session(pid):
    """Every process of the walk that pid leads: walk.sh, the agent, the app and the display."""
    found = []
    for entry in Path("/proc").iterdir():
        if entry.name.isdigit() and born(entry.name):
            try:
                if (entry / "stat").read_text().rsplit(")", 1)[1].split()[3] == str(pid):
                    found.append(int(entry.name))
            except OSError:
                pass
    return found


def kill_walk(pid):
    for sig, seconds in ((signal.SIGTERM, 20), (signal.SIGKILL, 5)):
        for p in session(pid):
            try:
                os.kill(p, sig)
            except ProcessLookupError:
                pass
        until = time.time() + seconds
        while session(pid):
            if time.time() > until:
                break
            time.sleep(0.25)
        else:
            return


def launch(run):
    stopping = []
    signal.signal(signal.SIGTERM, lambda *_: stopping.append(1))
    state = load(run)
    state["launcher"] = [os.getpid(), born(os.getpid())]
    save(run, state)
    jobs, going, quiet, machine = state["jobs"], {}, Quiet(), None
    while not stopping:
        for name, child in list(going.items()):
            job = jobs[name]
            stuck = time.time() - job["began"] > LIMIT
            if stuck:
                kill_walk(child.pid)
            if stuck or child.poll() is not None:
                done = (run / name / "report.json").exists()
                job.update(state="done" if done else "failed", ended=time.time(), process=None)
                print(f"{datetime.now():%T} {job['state']} {name}{' (stuck)' if stuck else ''}", flush=True)
                del going[name]
        queue = [n for n, j in jobs.items() if j["state"] == "queued"]
        if not queue and not going:
            break
        state["waiting"] = None
        if queue and len(going) < state["at"]:
            machine = machine or lock(Path("~/.cache/ui-walk/launcher.lock").expanduser())
            if not machine:
                state["waiting"] = "another run is going"
            elif not quiet.ok():
                state["waiting"] = quiet.why
            elif not same_code(state["commit"]):
                state["ended_because"] = f"The code changed from {state['commit'][:9]} while the run was going."
                for name in queue:
                    jobs[name]["state"] = "not run"
            else:
                going[queue[0]] = begin_walk(run, queue[0], jobs[queue[0]])
        elif queue:
            quiet.ok()
        save(run, state)
        time.sleep(5)
    for name, child in going.items():
        kill_walk(child.pid)
        jobs[name].update(state="stopped", process=None)
    state.update(waiting=None, ended_because="Stopped by hand." if stopping else state["ended_because"])
    save(run, state)
    try:
        (run / "summary.md").write_text(results.summary(run))
    finally:
        if not stopping:
            (run / "finished").write_text(f"{datetime.now():%F %T}\n")
        state["launcher"] = None
        save(run, state)


# ---- asking

def status(args):
    run, state = run_dir(args.run), load(run_dir(args.run))
    jobs = state["jobs"]
    count = lambda s: sum(j["state"] == s for j in jobs.values())
    going = alive(state.get("launcher"))
    head = "finished" if (run / "finished").exists() else "going" if going else "NOT RUNNING (stopped, or its launcher died; start it again to go on)"
    print(f"{run.name}: {head}. {count('done')} of {len(jobs)} done, {count('failed')} failed, commit {state['commit'][:9]}")
    if going and state.get("waiting"):
        print(f"  {state['waiting']}")
    if state.get("ended_because"):
        print(f"  {state['ended_because']}")
    took = []
    for name, j in jobs.items():
        if j["state"] == "walking" and not alive(j.get("process")):
            print(f"  {name}: died")
        elif j["state"] == "walking":
            w = results.walk(run / name)
            print(f"  {name}: {(time.time() - j['began']) / 60:.0f} min, try {w['try']}, {w['inputs']} inputs, ${w['cost']:.2f} so far"
                  + ("" if (run / name / "ctl/ready").exists() else ", the app is starting"))
        elif j["state"] in ("done", "failed"):
            took.append((j["ended"] - j["began"]) / 60)
            result = run / name / "result.txt"
            print(f"  {name}: {j['state']}{', ' + result.read_text() if result.exists() else f' (see {name}/walk.out and app.log)'}")
        else:
            print(f"  {name}: {j['state']}")
    if going:
        each = sum(took) / len(took) if took else TYPICAL["minutes"] + 1
        spent = sum((time.time() - j["began"]) / 60 for j in jobs.values() if j["state"] == "walking")
        ahead = max(each if count("queued") else 0, ((count("queued") + count("walking")) * each - spent) / state["at"])
        print(f"  About {max(1, ahead):.0f} minutes left, from {'these walks' if took else 'the first run'}, not counting any wait")
    elif (run / "summary.md").exists():
        print(f"  {run}/summary.md")


def wait(args):
    run, until = run_dir(args.run), time.time() + args.minutes * 60
    load(run)
    while time.time() < until and not (run / "finished").exists() and alive(load(run).get("launcher")):
        time.sleep(3)
    status(args)
    state = load(run)
    sys.exit(2 if alive(state.get("launcher")) else 0 if all(j["state"] == "done" for j in state["jobs"].values()) else 1)


def stop(args):
    run, state = run_dir(args.run), load(run_dir(args.run))
    if alive(state.get("launcher")):
        os.kill(state["launcher"][0], signal.SIGTERM)
        for _ in range(240):
            if not alive(state["launcher"]):
                break
            time.sleep(0.25)
    state = load(run)
    for job in state["jobs"].values():
        if alive(job.get("process")):
            kill_walk(job["process"][0])
            job.update(state="stopped", process=None)
    save(run, state)
    status(args)


def quiet(args):
    until, q = time.time() + args.minutes * 60, Quiet()
    while not q.ok():
        if time.time() > until:
            sys.exit(f"Still {q.why}")
        time.sleep(5)


def main():
    if sys.argv[1:2] == ["_launch"]:
        return launch(Path(sys.argv[2]))
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(required=True, metavar="command")

    def command(name, f, text, *, run=True):
        p = commands.add_parser(name, help=text, description=text)
        if run:
            p.add_argument("run", help=f"a name under {HOME}, or a path")
        p.set_defaults(f=f)
        return p

    p = command("start", start, "Walk the jobs in the background; again on the same run, only what has no report yet")
    p.add_argument("jobs", nargs="*", help="'all', a folder of jobs/, job ids, or card files")
    p.add_argument("--at", type=int, default=2, help="walks at once (2 suits 8 cores)")
    p.add_argument("--dry-run", action="store_true", help="only say what it would walk, cost and take")
    command("status", status, "How far a run is")
    p = command("wait", wait, "Wait for a run's end: exit 0 all done, 1 something has no report, 2 still going")
    p.add_argument("--minutes", type=float, default=60)
    command("stop", stop, "End a run and its walks")
    p = command("summary", lambda a: print(results.reports(run_dir(a.run), a.walks) if a.walks else results.summary(run_dir(a.run)), end=""),
                "Every walk's numbers and the findings grouped; or the full report of the walks named")
    p.add_argument("walks", nargs="*")
    p = command("shows", lambda a: print(results.shows(run_dir(a.run), a.walks), end=""), "What each try left saved: shows, clips, and what else changed")
    p.add_argument("walks", nargs="*", help="only these")
    p = command("quiet", quiet, "Wait until no benchmark or timed test runs, then exit 0", run=False)
    p.add_argument("--minutes", type=float, default=60)
    args = parser.parse_args()
    if getattr(args, "at", 1) < 1:
        parser.error("--at is 1 or more")
    args.f(args)


if __name__ == "__main__":
    main()
