import type { ExtensionAPI } from "@earendil-works/pi-coding-agent";
import { StringEnum } from "@earendil-works/pi-ai";
import { Type } from "typebox";
import { execFile } from "node:child_process";
import { appendFileSync, existsSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { promisify } from "node:util";

const run = promisify(execFile);
const OUT = process.env.UI_WALK_OUT!, ROOT = process.env.UI_WALK_ROOT!;
const W = 1536, H = 960, MAX_INPUTS = Number(process.env.UI_WALK_INPUTS ?? 120), IMAGES_HIGH = 60, IMAGES_LOW = 30;
const xenv = { ...process.env, LD_LIBRARY_PATH: `${ROOT}/usr/lib/x86_64-linux-gnu` };
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));
const xdo = (...args: (string | number)[]) => run(`${ROOT}/usr/bin/xdotool`, args.map(String), { env: xenv });

let pass = 1, inputs = 0, shot = 0, over = false;
const totals: any[] = [];
const STATE = `${OUT}/state.json`;
if (existsSync(STATE)) { const s = JSON.parse(readFileSync(STATE, "utf8")); pass = s.pass; inputs = s.inputs; shot = s.shot; over = s.over; totals.push(...s.totals); }
const save = () => writeFileSync(STATE, JSON.stringify({ pass, inputs, shot, over, totals }));
const log = (entry: object) => appendFileSync(`${OUT}/log.jsonl`, JSON.stringify({ t: Date.now(), pass, inputs, ...entry }) + "\n");
const text = (t: string) => ({ type: "text" as const, text: t });

async function grab(filter: string | undefined, frames = 1, fps = 1) {
  const file = `${OUT}/shots/${String(++shot).padStart(3, "0")}.png`;
  await run("ffmpeg", ["-loglevel", "error", "-y", "-f", "x11grab", "-draw_mouse", "1", "-framerate", String(frames > 1 ? fps : 30),
    "-video_size", `${W}x${H}`, "-i", process.env.DISPLAY!, ...(filter ? ["-vf", filter] : []), "-frames:v", "1", file]);
  return { file, image: { type: "image" as const, data: readFileSync(file).toString("base64"), mimeType: "image/png" } };
}
async function see(message: string, filter?: string) {
  const { file, image } = await grab(filter);
  return { content: [text(`${message} [picture ${file.slice(-7, -4)}]`), image], details: {} };
}
function spend(n: number) {
  if (over) throw new Error("The walk is over. Call report.");
  if (inputs + n > MAX_INPUTS) throw new Error(`You have used ${inputs} of ${MAX_INPUTS} inputs. Call finish and say how far you got.`);
  inputs += n;
}
const inside = (x: number, y: number) => {
  if (!(x >= 0 && x < W && y >= 0 && y < H)) throw new Error(`(${x}, ${y}) is off the ${W}x${H} screen`);
};
const KEYS: Record<string, string> = { ctrl: "ctrl", control: "ctrl", shift: "shift", alt: "alt", enter: "Return", return: "Return", esc: "Escape",
  escape: "Escape", space: "space", tab: "Tab", delete: "Delete", del: "Delete", backspace: "BackSpace", up: "Up", down: "Down", left: "Left",
  right: "Right", home: "Home", end: "End", pageup: "Prior", pagedown: "Next", "+": "plus", "-": "minus", "=": "equal", ",": "comma", ".": "period",
  "/": "slash", "[": "bracketleft", "]": "bracketright" };
const chord = (s: string) => s.trim().split(/(?<=.)\+/).map((k) => KEYS[k.trim().toLowerCase()] ?? (/^f\d+$/i.test(k) ? k.toUpperCase() : k.trim())).join("+");
const heldKeys = (mods?: string[]) => (mods ?? []).map((m) => KEYS[m] ?? m);
const settle = () => sleep(1300);
async function ask(request: string, arg = "") {
  const done = `${OUT}/ctl/${request}-done`;
  rmSync(done, { force: true });
  writeFileSync(`${OUT}/ctl/${request}`, arg);
  for (let i = 0; i < 300 && !existsSync(done); i++) await sleep(200);
  if (!existsSync(done)) throw new Error(`the program did not answer ${request}`);
  await sleep(200);
  const answer = readFileSync(done, "utf8");
  if (answer !== "ok") throw new Error(`the program could not ${request}: ${answer}`);
}

export default function (pi: ExtensionAPI) {
  const tool = (name: string, description: string, params: any, execute: (p: any) => Promise<any>) =>
    pi.registerTool({ name, label: name, description, parameters: Type.Object(params), executionMode: "sequential",
      async execute(_id: string, p: any) {
        try { const r = await execute(p); save(); log({ tool: name, p, shot }); return r; }
        catch (e: any) { save(); log({ tool: name, p, error: String(e.message ?? e) }); throw e; }
      } } as any);
  const area = Type.Optional(Type.Object({ x: Type.Number(), y: Type.Number(), w: Type.Number(), h: Type.Number() },
    { description: "Only this part of the screen, enlarged" }));
  const crop = (a: any, width: number) => a ? `crop=${Math.round(a.w)}:${Math.round(a.h)}:${Math.round(a.x)}:${Math.round(a.y)},scale=${width}:-2:flags=lanczos` : undefined;

  tool("look", `See the screen (${W}x${H} pixels), or one part of it enlarged. Free. Positions for mouse are always whole-screen pixels.`, { area },
    async (p) => see("The screen", crop(p.area, Math.min(1400, Math.round((p.area?.w ?? 0) * 3)))));

  tool("mouse", "Use the mouse, then see the screen. click, double, right (right-click), drag (from x,y to x2,y2), scroll (steps: positive is down), hover (free; waits for a tooltip).", {
    action: StringEnum(["click", "double", "right", "drag", "scroll", "hover"] as const),
    x: Type.Number(), y: Type.Number(), x2: Type.Optional(Type.Number()), y2: Type.Optional(Type.Number()),
    steps: Type.Optional(Type.Number()), hold: Type.Optional(Type.Array(StringEnum(["ctrl", "shift", "alt"] as const), { description: "Keys held meanwhile" })),
  }, async (p) => {
    inside(p.x, p.y);
    if (p.action === "drag") inside(p.x2, p.y2);
    if (p.action !== "hover") spend(1);
    const mods = heldKeys(p.hold);
    for (const m of mods) await xdo("keydown", m);
    try {
      await xdo("mousemove", p.x, p.y); await sleep(120);
      if (p.action === "click") await xdo("click", 1);
      if (p.action === "double") await xdo("click", "--repeat", 2, "--delay", 90, 1);
      if (p.action === "right") await xdo("click", 3);
      if (p.action === "scroll") await xdo("click", "--repeat", Math.max(1, Math.abs(Math.round(p.steps ?? 3))), "--delay", 40, (p.steps ?? 3) > 0 ? 5 : 4);
      if (p.action === "hover") { await xdo("mousemove_relative", 1, 0); await sleep(1100); }
      if (p.action === "drag") {
        await xdo("mousedown", 1); await sleep(150);
        for (let i = 1; i <= 30; i++) { await xdo("mousemove", Math.round(p.x + (p.x2 - p.x) * i / 30), Math.round(p.y + (p.y2 - p.y) * i / 30)); await sleep(40); }
        await sleep(600); await xdo("mouseup", 1);
      }
    } finally { for (const m of mods) await xdo("keyup", m); }
    await settle();
    return see(`${p.action} done. Inputs used: ${inputs} of ${MAX_INPUTS}.`);
  });

  tool("keys", "Press a key or shortcut (press: \"space\", \"ctrl+c\", \"delete\"), or type text into the focused field (type). Then see the screen. hold_ms keeps the key down.", {
    press: Type.Optional(Type.String()), type: Type.Optional(Type.String()), times: Type.Optional(Type.Number()), hold_ms: Type.Optional(Type.Number()),
  }, async (p) => {
    if (!p.press === !p.type) throw new Error("Give press or type, one of them");
    const times = Math.min(30, Math.max(1, Math.round(p.times ?? 1)));
    spend(p.press ? times : 1);
    if (p.type) await xdo("type", "--delay", 40, "--", p.type);
    else for (let i = 0; i < times; i++) {
      if (p.hold_ms) { await xdo("keydown", chord(p.press)); await sleep(Math.min(8000, p.hold_ms)); await xdo("keyup", chord(p.press)); }
      else await xdo("key", chord(p.press));
      await sleep(60);
    }
    await settle();
    return see(`Done. Inputs used: ${inputs} of ${MAX_INPUTS}.`);
  });

  tool("play", "Several timed inputs in one go, for playing along to music. Each has at_ms from the start, and a key or a click at x,y; hold_ms keeps it down. At 120 BPM a beat is 500 ms and a bar 2000 ms. The picture comes picture_at_ms after the start, or at the end.", {
    events: Type.Array(Type.Object({ at_ms: Type.Number(), key: Type.Optional(Type.String()), x: Type.Optional(Type.Number()), y: Type.Optional(Type.Number()), hold_ms: Type.Optional(Type.Number()) }), { minItems: 1, maxItems: 64 }),
    picture_at_ms: Type.Optional(Type.Number()),
  }, async (p) => {
    spend(p.events.length);
    const start = Date.now(), jobs: Promise<any>[] = [];
    if (p.picture_at_ms) jobs.push(sleep(Math.min(60000, p.picture_at_ms)).then(() => see("")));
    for (const e of [...p.events].sort((a, b) => a.at_ms - b.at_ms)) {
      await sleep(Math.max(0, start + Math.min(60000, e.at_ms) - Date.now()));
      if (e.key) { const k = chord(e.key); if (e.hold_ms) { await xdo("keydown", k); jobs.push(sleep(e.hold_ms).then(() => xdo("keyup", k))); } else await xdo("key", k); }
      else { inside(e.x!, e.y!); await xdo("mousemove", e.x!, e.y!, "mousedown", 1); jobs.push(sleep(e.hold_ms ?? 40).then(() => xdo("mouseup", 1))); await sleep(45); }
    }
    const done = await Promise.all(jobs);
    const message = `Played. Inputs used: ${inputs} of ${MAX_INPUTS}.`;
    if (p.picture_at_ms) { done[0].content[0] = text(message); return done[0]; }
    await settle();
    return see(message);
  });

  tool("watch", "See movement: 8 pictures over some seconds (1 to 16), in reading order. Free. Give an area to see it larger, such as the preview.", {
    seconds: Type.Number(), area,
  }, async (p) => {
    const seconds = Math.min(16, Math.max(1, p.seconds)), fps = 8 / seconds;
    const { file, image } = await grab(`${crop(p.area, 380) ?? "scale=380:-2"},tile=4x2:padding=4`, 8, fps);
    return { content: [text(`8 pictures over ${seconds} s [picture ${file.slice(-7, -4)}]`), image], details: {} };
  });

  tool("note", "Write in your diary, as soon as something surprises, stalls or annoys you. Free.", {
    wanted: Type.String(), expected: Type.String(), happened: Type.String(), my_own_slip: Type.Boolean({ description: "true if it was your aim or eyesight, not the program" }),
  }, async () => ({ content: [text("Noted.")], details: {} }));

  tool("finish", "End this try.", {
    outcome: StringEnum(["done", "partly", "gave-up"] as const), what_you_see: Type.String({ description: "What on the screen shows the result" }),
  }, async (p) => {
    if (over) throw new Error("Both tries are over. Call report.");
    await grab(undefined);
    await ask("dump", `pass-${pass}.edn`);
    totals.push({ pass, inputs, outcome: p.outcome });
    if (pass === 1 && p.outcome !== "gave-up") {
      await ask("reset"); await sleep(1500);
      pass = 2; inputs = 0;
      return see("The program is back to how it was. Now do the same job again, by the shortest way you know. This is the second try.");
    }
    over = true;
    return { content: [text("Now call report.")], details: {} };
  });

  tool("report", "The last thing you do.", {
    went_well: Type.String(), summary: Type.String({ description: "Two or three sentences: how did the job go?" }),
    should_take: Type.Number({ description: "Inputs this job should take in a good program" }),
    elsewhere: Type.String({ description: "How BEYOND, Ableton or another program you know does this, or 'not sure'" }),
    findings: Type.Array(Type.Object({
      kind: StringEnum(["hard-to-find", "tedious", "unclear", "no-feedback", "surprising", "missing", "bug"] as const),
      title: Type.String(), wanted: Type.String(), happened: Type.String(),
      steps: Type.String({ description: "Exact steps from a fresh start that show it" }),
      pictures: Type.Array(Type.Number()), wasted_inputs: Type.Number(),
      how_bad: StringEnum(["high", "medium", "low"] as const), idea: Type.String(),
    })),
  }, async (p) => {
    if (!over) throw new Error("Finish your tries first.");
    writeFileSync(`${OUT}/report.json`, JSON.stringify({ totals, ...p }, null, 1));
    writeFileSync(`${OUT}/result.txt`, totals.map((t) => `try ${t.pass}: ${t.outcome}, ${t.inputs} inputs`).join("; ") + `; should take ${p.should_take}; ${p.findings.length} findings`);
    return { content: [text("Thank you. That's all.")], details: {}, terminate: true };
  });

  pi.on("session_start", () => log({ tools: pi.getActiveTools() }));
  let dropBelow = 0;
  pi.on("context", (event: any) => {
    const places: any[] = [];
    for (const m of event.messages) if (Array.isArray(m.content)) m.content.forEach((c: any, i: number) => c.type === "image" && places.push([m, i]));
    if (places.length - dropBelow > IMAGES_HIGH) dropBelow = places.length - IMAGES_LOW;
    for (const [m, i] of places.slice(0, dropBelow)) m.content[i] = text("(an older picture, put away)");
    return { messages: event.messages };
  });
}
