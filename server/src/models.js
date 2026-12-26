// The 3D models of the skins app: the artist uploads them from her phone, everyone looks at them. A model is one JSON
// text ("UModel 1": PNG textures and cubes) that the phone makes from the artist's file; the mod checks it by the same
// rules (apps/ModelData.java) before it shows it.

export const MODELS_SCHEMA = `
  CREATE TABLE IF NOT EXISTS models (id TEXT PRIMARY KEY, name TEXT NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, ts INTEGER NOT NULL, data TEXT NOT NULL);
`;

export const MODEL_TYPES = ["models_list", "model_put", "model_get", "model_delete"];
export const MAX_MODEL = 200_000; // bytes of one model
export const MAX_MODELS = 24; // in all
export const MODELS_PER_HOUR = 10; // uploads of one player
const MAX_NAME = 40, MAX_TEXTURES = 4, MAX_SIDE = 256, MAX_CUBES = 256, MAX_ROTATIONS = 8, MAX_COORD = 512;
const SIDES = ["n", "s", "e", "w", "u", "d"];
const BASE64 = /^[A-Za-z0-9+/]*={0,2}$/;
const PNG_HEAD = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52];

/** The bytes of a base64 text, or null when it is not one. */
function decode(text) {
  if (typeof text !== "string" || text.length % 4 !== 0 || !BASE64.test(text)) return null;
  const s = atob(text);
  const out = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
  return out;
}

const object = (x, keys) => x !== null && typeof x === "object" && !Array.isArray(x) && Object.keys(x).every((k) => keys.includes(k));
const list = (x, min, max) => Array.isArray(x) && x.length >= min && x.length <= max;
const number = (x) => typeof x === "number" && Number.isFinite(x);
const whole = (x, min, max) => Number.isInteger(x) && x >= min && x <= max;
const coord = (x) => number(x) && Math.abs(x) <= MAX_COORD;
const point = (x) => list(x, 3, 3) && x.every(coord);

function texture(t) {
  if (!object(t, ["w", "h", "png"]) || !whole(t.w, 1, MAX_SIDE) || !whole(t.h, 1, MAX_SIDE)) return false;
  const d = decode(t.png);
  if (!d || d.length < 24 || !PNG_HEAD.every((b, i) => d[i] === b)) return false;
  const size = new DataView(d.buffer);
  return size.getUint32(16) === t.w && size.getUint32(20) === t.h;
}

function face(a, textures) {
  if (!list(a, 6, 6) || !whole(a[0], 0, textures.length - 1)) return false;
  const { w, h } = textures[a[0]];
  return a.slice(1, 5).every((v, i) => number(v) && v >= 0 && v <= (i % 2 === 0 ? w : h)) && [0, 90, 180, 270].includes(a[5]);
}

function cube(c, textures) {
  if (!object(c, ["from", "to", "rot", "faces"]) || !point(c.from) || !point(c.to)) return false;
  if (c.rot !== undefined && !(list(c.rot, 0, MAX_ROTATIONS) && c.rot.every((r) => list(r, 5, 5)
    && r.slice(0, 3).every(coord) && whole(r[3], 0, 2) && number(r[4])))) return false;
  if (!object(c.faces, SIDES)) return false;
  const faces = Object.values(c.faces);
  return faces.length > 0 && faces.every((a) => face(a, textures));
}

/** The model as it is kept (written anew, nothing but the known keys), or null when anything in it is wrong. */
export function cleanModel(bytes) {
  if (bytes.length > MAX_MODEL) return null;
  let m;
  try {
    m = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes));
  } catch {
    return null;
  }
  if (!object(m, ["v", "textures", "cubes"]) || m.v !== 1) return null;
  if (!list(m.textures, 1, MAX_TEXTURES) || !m.textures.every(texture)) return null;
  if (!list(m.cubes, 1, MAX_CUBES) || !m.cubes.every((c) => cube(c, m.textures))) return null;
  const text = JSON.stringify(m);
  // Every value in it is a number, a known key or base64, so it is plain ASCII.
  return text.length <= MAX_MODEL ? text : null;
}

export class Models {
  /** tools: canManage(nick), written(text, max). */
  constructor(hub, tools) {
    this.hub = hub;
    this.tools = tools;
  }

  get sql() {
    return this.hub.sql;
  }

  state(nick) {
    const items = this.sql.exec("SELECT id, name, nick AS by, ts, length(data) AS size FROM models ORDER BY ts DESC, rowid DESC").toArray();
    return { t: "models", items, can: this.tools.canManage(nick) };
  }

  handle(ws, nick, m) {
    const op = { models_list: "list", model_put: "put", model_get: "get", model_delete: "delete" }[m.t];
    const fail = (code) => this.hub.send(ws, { t: "model_error", code, op });
    if (m.t === "models_list") return this.hub.send(ws, this.state(nick));
    const id = typeof m.id === "string" ? m.id.slice(0, 64) : "";
    if (m.t === "model_get") {
      const row = this.sql.exec("SELECT data FROM models WHERE id = ?", id).toArray()[0];
      if (!row) return fail("gone");
      return this.hub.send(ws, { t: "model", id, data: btoa(row.data) });
    }
    if (!this.tools.canManage(nick)) return fail("not_artist");
    if (m.t === "model_delete") {
      if (!this.sql.exec("DELETE FROM models WHERE id = ? RETURNING id", id).toArray().length) return fail("gone");
      return this.hub.send(ws, this.state(nick));
    }
    if (typeof m.data !== "string") return fail("bad_model");
    if (m.data.length > Math.ceil(MAX_MODEL / 3) * 4) return fail("too_big");
    const bytes = decode(m.data);
    if (bytes && bytes.length > MAX_MODEL) return fail("too_big");
    const name = this.tools.written(m.name, MAX_NAME).trim();
    const data = bytes && cleanModel(bytes);
    if (!name || !data) return fail("bad_model");
    if (this.sql.exec("SELECT COUNT(*) AS n FROM models").toArray()[0].n >= MAX_MODELS) return fail("full");
    // Counted in the database: a sleeping object gives no new start, and deleting gives no new try.
    if (this.hub.hourlyOver("modelput", nick.toLowerCase(), MODELS_PER_HOUR)) return fail("slow_down");
    const added = Array.from(crypto.getRandomValues(new Uint8Array(8)), (b) => b.toString(16).padStart(2, "0")).join("");
    this.sql.exec("INSERT INTO models (id, name, nick, ts, data) VALUES (?, ?, ?, ?, ?)", added, name, nick, Date.now(), data);
    return this.hub.send(ws, { ...this.state(nick), added });
  }
}
