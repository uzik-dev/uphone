// Checks the 3D models of the skins app: the rules a model must meet, the limits, and the rights on a running relay.
// Run: npx wrangler dev --port 8787 --var SKIN_ARTIST:JuliaLiver   then   node test/models.test.mjs [ws://127.0.0.1:8787/ws]
// Needs a relay whose "UZIK" and "JuliaLiver" are not taken by other keys and that has no models, such as a fresh local one.
import { DatabaseSync } from "node:sqlite";
import { Models, MODELS_SCHEMA, cleanModel, MAX_MODELS, MODELS_PER_HOUR, MAX_MODEL } from "../src/models.js";
const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 7);

let failures = 0;
const check = (cond, what) => { console.log((cond ? "ok   " : "FAIL ") + what); if (!cond) failures++; };

/** The start of a PNG that says it is w by h: the relay reads no further. */
function png(w, h) {
  const d = Buffer.alloc(33);
  d.set([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52]);
  d.writeUInt32BE(w, 16);
  d.writeUInt32BE(h, 20);
  return d.toString("base64");
}

const good = () => ({
  v: 1,
  textures: [{ w: 16, h: 16, png: png(16, 16) }],
  cubes: [{ from: [0, 0, 0], to: [8, 8, 8], rot: [[4, 4, 4, 1, 45]], faces: { n: [0, 0, 0, 8, 8, 0], u: [0, 8, 8, 0, 0, 90] } }],
});
const bytes = (model) => new TextEncoder().encode(typeof model === "string" ? model : JSON.stringify(model));
const changed = (change) => { const m = good(); change(m); return m; };

// ---- the rules ----

check(cleanModel(bytes(good())) === JSON.stringify(good()), "a good model is kept, written anew");
const bad = [
  ["text that is not JSON", "{"],
  ["another version", changed((m) => { m.v = 2; })],
  ["an unknown key", changed((m) => { m.extra = 1; })],
  ["an unknown key of a cube", changed((m) => { m.cubes[0].name = "x"; })],
  ["no textures", changed((m) => { m.textures = []; })],
  ["five textures", changed((m) => { m.textures = Array(5).fill(m.textures[0]); })],
  ["a texture wider than 256", changed((m) => { m.textures[0] = { w: 512, h: 16, png: png(512, 16) }; })],
  ["a PNG of another size than said", changed((m) => { m.textures[0].png = png(4096, 4096); })],
  ["a picture that is not a PNG", changed((m) => { m.textures[0].png = Buffer.alloc(40).toString("base64"); })],
  ["a PNG that is not base64", changed((m) => { m.textures[0].png = "!!!!"; })],
  ["no cubes", changed((m) => { m.cubes = []; })],
  ["257 cubes", changed((m) => { m.cubes = Array(257).fill(m.cubes[0]); })],
  ["a coordinate past 512", changed((m) => { m.cubes[0].to = [513, 1, 1]; })],
  ["a coordinate that is a text", changed((m) => { m.cubes[0].from = ["0", 0, 0]; })],
  ["a number past all numbers", JSON.stringify(good()).replace("45", "1e999")],
  ["nine rotations", changed((m) => { m.cubes[0].rot = Array(9).fill([0, 0, 0, 0, 1]); })],
  ["an axis that is none", changed((m) => { m.cubes[0].rot = [[0, 0, 0, 3, 1]]; })],
  ["a cube with no faces", changed((m) => { m.cubes[0].faces = {}; })],
  ["a face of a side that is none", changed((m) => { m.cubes[0].faces.x = [0, 0, 0, 1, 1, 0]; })],
  ["a texture that is not there", changed((m) => { m.cubes[0].faces.n[0] = 1; })],
  ["a piece outside the texture", changed((m) => { m.cubes[0].faces.n[3] = 17; })],
  ["a turn of 45", changed((m) => { m.cubes[0].faces.n[5] = 45; })],
  ["deeply nested brackets", "[".repeat(100_000)],
];
for (const [what, model] of bad) check(cleanModel(bytes(model)) === null, "refused: " + what);
check(cleanModel(new Uint8Array([0xff, 0xfe, 0x7b])) === null, "refused: bytes that are not UTF-8");
check(cleanModel(bytes(JSON.stringify(good()) + " ".repeat(MAX_MODEL))) === null, "refused: more than " + MAX_MODEL + " bytes");

// ---- the limit of models in all, on a database of its own ----

{
  const db = new DatabaseSync(":memory:");
  db.exec(MODELS_SCHEMA);
  const sent = [];
  const hub = {
    sql: { exec: (q, ...args) => { const rows = db.prepare(q).all(...args).map((r) => ({ ...r })); return { toArray: () => rows }; } },
    send: (_, m) => sent.push(m),
    hourlyOver: () => false,
  };
  const models = new Models(hub, { canManage: () => true, written: (x, max) => String(x ?? "").slice(0, max) });
  const put = () => models.handle(null, "UZIK", { t: "model_put", name: "m", data: Buffer.from(bytes(good())).toString("base64") });
  for (let i = 0; i < MAX_MODELS; i++) put();
  check(sent.at(-1).items.length === MAX_MODELS && !!sent.at(-1).added, MAX_MODELS + " models fit");
  put();
  check(sent.at(-1).code === "full" && sent.at(-1).op === "put", "one more is refused as full");
  models.handle(null, "UZIK", { t: "model_delete", id: sent.at(-2).items[0].id });
  put();
  check(sent.at(-1).items?.length === MAX_MODELS, "deleting one makes room");
}

// ---- a running relay ----

async function client(nick, token) {
  const ws = new WebSocket(URL_);
  const waiting = [];
  ws.onmessage = (e) => {
    if (typeof e.data !== "string") return;
    const m = JSON.parse(e.data);
    const i = waiting.findIndex((w) => w.pred(m));
    if (i >= 0) waiting.splice(i, 1)[0].resolve(m);
  };
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const ask = (obj, types = ["models", "model", "model_error"]) => {
    ws.send(JSON.stringify(obj));
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error(nick + " timed out on " + obj.t)), 4000);
      waiting.push({ pred: (m) => types.includes(m.t), resolve: (m) => { clearTimeout(timer); resolve(m); } });
    });
  };
  const hi = await ask({ t: "hello", nick, token, v: 1 }, ["welcome", "error"]);
  if (hi.t !== "welcome") throw new Error("login of " + nick + ": " + JSON.stringify(hi));
  return { ask, close: () => ws.close() };
}

const owner = await client("UZIK", "uzik-test-token-0123456789abcdef");
const julia = await client("JuliaLiver", "julia-test-token-0123456789abcdef");
const other = await client("other_" + run, "other-token-0123456789abcdef" + run);
const data = Buffer.from(bytes(good())).toString("base64");
const put = (who, name = "Hat", d = data) => who.ask({ t: "model_put", name, data: d });

let s = await other.ask({ t: "models_list" });
check(s.t === "models" && s.can === false, "anyone gets the list, and may not manage it");
check((await owner.ask({ t: "models_list" })).can === true, "the owner may");
check((await julia.ask({ t: "models_list" })).can === true, "the artist may (needs --var SKIN_ARTIST:JuliaLiver)");
check((await put(other)).code === "not_artist", "another player cannot upload");

s = await put(julia, "  Hat§c of \u202Ejuly  ");
const id = s.added;
const item = s.items?.find((i) => i.id === id);
check(item && item.by === "JuliaLiver" && !/[§\u202e]/.test(item.name) && item.name.startsWith("Hat"), "the artist uploads, the name is cleaned");
check(item && item.size === JSON.stringify(good()).length && typeof item.ts === "number", "the list gives size and time");
const got = await other.ask({ t: "model_get", id });
check(got.t === "model" && got.id === id && Buffer.from(got.data, "base64").toString() === JSON.stringify(good()), "anyone gets the model");
check((await other.ask({ t: "model_get", id: "nothing" })).code === "gone", "a model that is not there is said to be gone");
check((await put(julia, "   ")).code === "bad_model", "an empty name is refused");
check((await put(julia, "Hat", "@@@@")).code === "bad_model", "data that is not base64 is refused");
check((await put(julia, "Hat", Buffer.from("{}").toString("base64"))).code === "bad_model", "a model of no shape is refused");
check((await put(julia, "Hat", Buffer.alloc(MAX_MODEL + 1, 32).toString("base64"))).code === "too_big", "a model too big is refused");
const large = changed((m) => { m.textures[0].png = Buffer.concat([Buffer.from(png(16, 16), "base64"), Buffer.alloc(140_000)]).toString("base64"); });
s = await put(julia, "Large", Buffer.from(bytes(large)).toString("base64"));
check(!!s.added, "a model near the limit fits in one frame");

check((await other.ask({ t: "model_delete", id })).code === "not_artist", "another player cannot delete");
s = await owner.ask({ t: "model_delete", id });
check(s.t === "models" && !s.items.some((i) => i.id === id), "the owner deletes");
check((await owner.ask({ t: "model_delete", id })).code === "gone", "and not twice");

let last;
for (let i = 2; i < MODELS_PER_HOUR; i++) last = await put(julia, "n" + i);
check(!!last.added, MODELS_PER_HOUR + " uploads an hour are taken");
check((await put(julia)).code === "slow_down", "the next one is slowed");
check(!!(await put(owner)).added, "each player has their own count");

for (const i of (await owner.ask({ t: "models_list" })).items) await owner.ask({ t: "model_delete", id: i.id });
for (const c of [owner, julia, other]) c.close();
console.log(failures ? failures + " failed" : "all passed");
process.exit(failures ? 1 : 0);
