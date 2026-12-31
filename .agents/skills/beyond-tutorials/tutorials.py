#!/usr/bin/env python3
"""Pangolin's own BEYOND tutorials on YouTube, as text with times and as pictures. SKILL.md says how to use it."""
import argparse, json, os, re, shutil, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HOME = Path(os.environ.get("BEYOND_TUTORIALS_HOME", "~/bench/beyond-tutorials")).expanduser()
CHANNEL = "https://www.youtube.com/channel/UC_GAe65SAx-CnPdfoXpvLPQ"      # @PangolinSystems, linked from pangolin.com as /user/PangolinShows
YTDLP = ["yt-dlp"] if shutil.which("yt-dlp") else ["uvx", "yt-dlp"]
PAUSE = float(os.environ.get("BEYOND_TUTORIALS_PAUSE", 2))                 # seconds between videos

# A playlist whose videos are BEYOND tutorials, all of them.
PLAYLISTS = re.compile(r"beyond.*(tutorial|settings|functions|features|timecode|control\b|stacking|5\.0)|stacking in beyond|cues\) in beyond|quick hints", re.I)
# A title that says BEYOND and teaches. Other titles come in through a playlist.
TEACHES = re.compile(r"how to|how-to|tutorial|using |webinar|training|controlling|instructions|overview|feature|introducing|understanding|get started|set ?up|control\b|what .* can do|building|level \d|"
                     r"\b5\.\d|\b4\.0|demonstration|configuration|time-shift|q-shift|bridge|setting|keyboard|password|recolor|apc40|\buses\b|controls\b", re.I)
# BEYOND lessons whose titles don't say so.
ALSO = {"637lW5W3Q9k", "k3mWnC5XdE8", "nzzWUtfD2Nc", "QM3VEFFqUvs", "4I-hWbi7E5E", "u-sSiY-T8Hg", "l9TJ4UmweQ0"}
OTHER_PROGRAM = re.compile(r"\bquick ?show\b|\bLD2000\b|\blivepro\b", re.I)
OTHER_LANGUAGE = re.compile(r"deutsch|german|kapitel|\bkap\b|français|mit realizzer|¿", re.I)
NOT_A_LESSON = re.compile(r"testimonial|powered by|recap|booth|giveaway|holiday|courses|user group|clubmax", re.I)


def ytdlp(*args, check=True):
    done = subprocess.run([*YTDLP, "--no-warnings", *args], capture_output=True, text=True)
    if check and done.returncode:
        raise RuntimeError(done.stderr.strip().splitlines()[-1] if done.stderr.strip() else f"yt-dlp exit {done.returncode}")
    return done.stdout


def flat(url):
    return [json.loads(line) for line in ytdlp("--flat-playlist", "-j", url, check=False).splitlines()]


def why_not(video):
    """None when it is a BEYOND lesson in English, else the reason it isn't."""
    title, listed = video["title"], [p for p in video["playlists"] if PLAYLISTS.search(p) and not OTHER_PROGRAM.search(p)]
    beyond = re.search(r"\bbeyond\b|pangoscript", title, re.I)
    if video["id"] in ALSO:
        return None
    if OTHER_LANGUAGE.search(title):
        return "not in English"
    if NOT_A_LESSON.search(title):
        return "not a lesson"
    if OTHER_PROGRAM.search(title) and not beyond:
        return "another program"
    if listed or (beyond and TEACHES.search(title)):
        return None
    return "BEYOND, but doesn't teach" if beyond else "not about BEYOND"


def index(refresh=False):
    path = HOME / "index.json"
    if path.exists() and not refresh:
        return json.loads(path.read_text())
    print("Listing the channel...", file=sys.stderr)
    videos = {}
    def add(entry, playlist=None):
        v = videos.setdefault(entry["id"], {"id": entry["id"], "title": entry.get("title") or "", "seconds": entry.get("duration"), "playlists": []})
        v["seconds"] = v["seconds"] or entry.get("duration")
        if playlist:
            v["playlists"].append(playlist)
    for tab in ("videos", "shorts", "streams"):
        for entry in flat(f"{CHANNEL}/{tab}"):
            add(entry)
    playlists = flat(f"{CHANNEL}/playlists")
    with ThreadPoolExecutor(4) as pool:
        for p, entries in zip(playlists, pool.map(lambda p: flat(p["url"]), playlists)):
            for entry in entries:
                if entry.get("title") not in ("[Private video]", "[Deleted video]"):
                    add(entry, p["title"])
    if len(videos) < 500 or len(playlists) < 30:
        sys.exit(f"Only {len(videos)} videos and {len(playlists)} playlists: YouTube refused part of the list. Nothing saved; try again later.")
    for v in videos.values():
        v["left_out"] = why_not(v)
    HOME.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(list(videos.values()), indent=1, ensure_ascii=False))
    return list(videos.values())


def clock(seconds):
    s = int(seconds)
    return f"{s // 3600}:{s % 3600 // 60:02}:{s % 60:02}" if s >= 3600 else f"{s // 60}:{s % 60:02}"


def seconds(text):
    total = 0
    for part in text.split(":"):
        total = total * 60 + float(part)
    return total


def track(info):
    """(kind, language) of the one caption track worth having: a person's English, else what YouTube heard, never a translation."""
    written, heard = info.get("subtitles") or {}, info.get("automatic_captions") or {}
    for name in ("en", "en-US", "en-GB"):
        if name in written:
            return "written", name
    for name in ("en-orig", "en"):
        if name in heard and not any("tlang=" in t.get("url", "") for t in heard[name]):
            return "automatic", name
    return None


def lines(captions, every=15):
    """[(start, text)], joined into stretches of about `every` seconds."""
    out = []
    for event in captions["events"]:
        text = " ".join("".join(s.get("utf8", "") for s in event.get("segs", [])).split())
        if not text:
            continue
        start = event.get("tStartMs", 0) / 1000
        if out and start - out[-1][0] < every:
            out[-1][1].append(text)
        else:
            out.append((start, [text]))
    return [(start, " ".join(texts)) for start, texts in out]


def save_text(folder, meta, said):
    """text.md, then meta.json: that one last, since it means this lesson is done."""
    meta = {**meta, "words": sum(len(t.split()) for _, t in said)}
    chapters = [(c["start_time"], c["title"]) for c in meta["chapters"] or [] if "Untitled" not in c["title"]]
    text = [f"# {meta['title']}", "", f"https://youtu.be/{meta['id']} · {meta['upload_date'][:4]} · {clock(meta['duration'])} · captions: {meta['captions'] or 'none'}", "",
            (meta["description"] or "").strip(), ""]
    for start, line in said:
        while chapters and chapters[0][0] <= start:
            text += ["", f"## {clock(chapters[0][0])} {chapters[0][1]}", ""]
            chapters.pop(0)
        text.append(f"[{clock(start)}] {line}")
    text += [f"## {clock(at)} {title}" for at, title in chapters]
    (folder / "text.md").write_text("\n".join(text) + "\n")
    (folder / "meta.json").write_text(json.dumps(meta, indent=1, ensure_ascii=False))
    return meta


def fetch_one(video):
    folder = HOME / "videos" / video["id"]
    folder.mkdir(parents=True, exist_ok=True)
    info_file = folder / "full.json"
    info_file.write_text(ytdlp("-J", "--skip-download", f"https://www.youtube.com/watch?v={video['id']}"))
    info = json.loads(info_file.read_text())
    chosen, said = track(info), []
    if chosen:
        kind, language = chosen
        ytdlp("--load-info-json", str(info_file), "--skip-download", "--write-subs" if kind == "written" else "--write-auto-subs",
              "--sub-langs", language, "--sub-format", "json3", "-o", str(folder / "captions"))
        said = lines(json.loads((folder / f"captions.{language}.json3").read_text()))
    info_file.unlink()                  # its links expire, and it is large
    return save_text(folder, {**{k: info.get(k) for k in ("id", "title", "upload_date", "duration", "view_count", "description", "chapters")},
                              "playlists": video["playlists"], "captions": chosen[0] if chosen else None}, said)


WHISPER = """
import json, subprocess, sys
import numpy as np
from faster_whisper import WhisperModel
model = WhisperModel("small.en", device=sys.argv[1], compute_type="int8")
for path in sys.argv[2:]:
    sound = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-f", "s16le", "-ac", "1", "-ar", "16000", "-"], capture_output=True, check=True).stdout
    parts, _ = model.transcribe(np.frombuffer(sound, np.int16).astype(np.float32) / 32768, vad_filter=True, condition_on_previous_text=False)
    print(json.dumps([path, [[p.start, p.text.strip()] for p in parts]]), flush=True)
"""


def hear(args):
    """Lessons YouTube has no words for: listen to them here. A lesson with only music stays without."""
    videos = [v for v in index() if not v["left_out"] and (m := meta_of(v)) and not m["words"] and m["captions"] is None]
    paths = {}
    for v in videos:
        audio = HOME / "videos" / v["id"] / "audio.m4a"
        try:
            if not audio.exists():
                ytdlp("-f", "ba[ext=m4a]/ba", "-o", str(audio), f"https://www.youtube.com/watch?v={v['id']}")
            paths[str(audio)] = v
        except RuntimeError as e:
            print(f"{v['id']} FAILED {e}", flush=True)
    if not paths:
        return print("Nothing to listen to")
    child = subprocess.Popen(["uv", "run", "--no-project", "--with", "faster-whisper", "python", "-c", WHISPER, args.device, *paths], stdout=subprocess.PIPE, text=True)
    for line in child.stdout:
        path, parts = json.loads(line)
        said = lines({"events": [{"tStartMs": start * 1000, "segs": [{"utf8": text}]} for start, text in parts]})
        meta = save_text(Path(path).parent, {**meta_of(paths[path]), "captions": "listened"}, said)
        print(f"{meta['id']} {meta['words']:>6} words  {meta['title']}", flush=True)
    sys.exit(child.wait())


def meta_of(video):
    path = HOME / "videos" / video["id"] / "meta.json"
    return json.loads(path.read_text()) if path.exists() else None


def fetch(args):
    wanted = [v for v in index(args.refresh) if not v["left_out"]]
    todo = [v for v in wanted if args.again or not meta_of(v)]
    print(f"{len(wanted)} lessons, {len(todo)} to fetch, into {HOME}", flush=True)
    failed, in_a_row = [], 0
    for n, video in enumerate(todo, 1):
        try:
            meta = fetch_one(video)
            in_a_row = 0
            print(f"{n}/{len(todo)} {video['id']} {meta['words']:>6} words  {video['title']}", flush=True)
        except (RuntimeError, OSError, KeyError, ValueError) as e:
            failed.append(video)
            in_a_row += 1
            print(f"{n}/{len(todo)} {video['id']} FAILED {e}", flush=True)
            if in_a_row == 5:
                print("Five in a row: YouTube is probably refusing us. Run fetch again later; it goes on from here.")
                break
            time.sleep(PAUSE * 10)
        time.sleep(PAUSE)
    sys.exit(1 if failed else 0)


def show_list(args):
    videos = index()
    if args.left_out:
        for v in sorted((v for v in videos if v["left_out"]), key=lambda v: (v["left_out"], v["title"])):
            print(f"{v['left_out']:<26} {v['id']}  {v['title']}")
        return
    rows = [(v, meta_of(v)) for v in videos if not v["left_out"]]
    for v, m in sorted(rows, key=lambda r: (r[1] or {}).get("upload_date") or "", reverse=True):
        print(f"{v['id']}  {m['upload_date'][:4] if m else '----'} {clock(m['duration']) if m else '?':>8} {m['words'] if m else '?':>6} {(m['captions'] or 'NONE') if m else 'not fetched':<11} {v['title']}")
    got = [m for _, m in rows if m]
    print(f"\n{len(rows)} lessons, {len(got)} fetched, {sum(m['words'] for m in got)} words, {sum(1 for m in got if not m['words'])} without a word")


def sheet(args):
    """Pictures from a stretch of a video, tiled, with their times printed: narration skips clicks, the picture shows them."""
    start, end = seconds(args.start), seconds(args.end)
    count = int((end - start) / args.every) + 1
    folder = HOME / "videos" / args.id
    if count > args.columns * 12:
        sys.exit(f"{count} pictures is too many for one sheet: a shorter stretch, or a larger --every")
    folder.mkdir(parents=True, exist_ok=True)
    video = folder / "video.mp4"
    if not video.exists():
        ytdlp("-f", "bv[height<=720][vcodec^=avc1]/bv[height<=720]", "-o", str(video), f"https://www.youtube.com/watch?v={args.id}")
    out = folder / f"sheet-{int(start)}-{int(end)}.jpg"
    rows = -(-count // args.columns)
    pick = f"select='isnan(prev_selected_t)+gte(t-prev_selected_t,{args.every})',scale={args.width}:-1,tile={args.columns}x{rows}"
    subprocess.run(["ffmpeg", "-y", "-v", "error", "-ss", str(start), "-t", str(end - start + 0.1), "-i", str(video), "-vf", pick, "-frames:v", "1", "-q:v", "3", str(out)], check=True)
    print(out)
    for row in range(rows):
        print(f"row {row + 1}:", "  ".join(clock(start + n * args.every) for n in range(row * args.columns, min(count, (row + 1) * args.columns))))


def main():
    p = argparse.ArgumentParser(description=__doc__)
    sub = p.add_subparsers(dest="command", required=True)
    f = sub.add_parser("fetch", help="list the channel and save every lesson's text; run again to go on")
    f.add_argument("--refresh", action="store_true", help="list the channel again first, for new videos")
    f.add_argument("--again", action="store_true", help="fetch the ones already here too")
    h = sub.add_parser("hear", help="transcribe on this computer the lessons YouTube has no words for")
    h.add_argument("--device", default="cpu", help="cpu (default) or cuda")
    l = sub.add_parser("list", help="the lessons: id, year, length, words, captions, title")
    l.add_argument("--left-out", action="store_true", help="what was left out instead, and why")
    r = sub.add_parser("read", help="print lessons' text")
    r.add_argument("ids", nargs="+")
    s = sub.add_parser("sheet", help="one picture of a stretch of a video, to see and count the clicks")
    s.add_argument("id")
    s.add_argument("start", help="such as 1:20")
    s.add_argument("end")
    s.add_argument("--every", type=float, default=3, help="seconds between pictures (default 3)")
    s.add_argument("--columns", type=int, default=3)
    s.add_argument("--width", type=int, default=640, help="of each picture (default 640)")
    args = p.parse_args()
    if args.command == "read":
        for i in args.ids:
            print((HOME / "videos" / i / "text.md").read_text())
    else:
        {"fetch": fetch, "hear": hear, "list": show_list, "sheet": sheet}[args.command](args)


if __name__ == "__main__":
    main()
