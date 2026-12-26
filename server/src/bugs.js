// Bug reports: what went wrong in words, one screenshot or a short screen recording, and the tail of the game's log
// (cleaned of names and addresses on the phone). Only the author and the one who wrote a report can read it. The files
// are kept for 60 days at the most, and no more than the newest 200 reports and 200 MB of them.
const PER_DAY = 5;
const ALL_PER_DAY = 60;
const KEEP = 200;
const BYTES = 200_000_000;
const KEEP_MS = 60 * 86_400_000;
const MIN_TEXT = 10, MAX_TEXT = 500, MAX_META = 120, MAX_LOG = 60_000, MAX_PHOTO = 330_000, PARTS = 4;
const STATUSES = ["new", "accepted", "done", "declined"];
const MAGIC = [0x55, 0x50, 0x56, 0x31]; // "UPV1"


export class Bugs {
  /** {@code author} is the nick that sees everything; {@code written} cleans text; {@code decode} reads base64. */
  constructor(hub, { author, written, decode, encode }) {
    Object.assign(this, { hub, sql: hub.sql, author, written, decode, encode });
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS bugs (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, text TEXT NOT NULL,
        meta TEXT NOT NULL DEFAULT '', status TEXT NOT NULL DEFAULT 'new', reply TEXT, ts INTEGER NOT NULL,
        parts INTEGER NOT NULL DEFAULT 0, photo BLOB, log TEXT, size INTEGER NOT NULL DEFAULT 0, gone INTEGER NOT NULL DEFAULT 0);
      CREATE TABLE IF NOT EXISTS bug_parts (bug INTEGER NOT NULL, part INTEGER NOT NULL, data BLOB NOT NULL, PRIMARY KEY (bug, part));
      CREATE INDEX IF NOT EXISTS bugs_nick ON bugs (nick, id);
    `);
  }

  handle(ws, nick, m) {
    switch (m.t) {
      case "bug": return this.report(ws, nick, m);
      case "my_bugs": return this.hub.send(ws, this.list(nick));
      case "bug_get": return this.file(ws, nick, m);
      case "bug_reply": return this.reply(ws, nick, m);
      case "bug_delete": return this.remove(ws, nick, m);
    }
  }

  boss(nick) {
    return nick.toLowerCase() === this.author;
  }

  json(r) {
    return { id: r.id, nick: r.nick, text: r.text, meta: r.meta, status: r.status, reply: r.reply ?? "", ts: r.ts,
      parts: r.parts, photo: !!r.photo_n, log: !!r.log_n };
  }

  /** Without the files: only whether there are any. */
  rows(where, ...args) {
    return this.sql.exec(`SELECT id, nick, text, meta, status, reply, ts, parts, LENGTH(photo) AS photo_n, LENGTH(log) AS log_n
      FROM bugs WHERE gone = 0 ${where}`, ...args).toArray();
  }

  list(nick) {
    this.tidy();
    const all = this.boss(nick);
    const rows = all ? this.rows("ORDER BY (status = 'new') DESC, id DESC LIMIT 60")
      : this.rows("AND nick = ? ORDER BY id DESC LIMIT 20", nick);
    return { t: "bugs", ...(all ? { all: true } : {}), bugs: rows.map((r) => this.json(r)) };
  }

  waiting(nick) {
    return this.sql.exec("SELECT COUNT(*) AS n FROM bugs WHERE gone = 0 AND status = 'new' AND nick <> ?", nick).one().n;
  }

  report(ws, nick, m) {
    const nonce = typeof m.nonce === "string" ? m.nonce.slice(0, 40) : "";
    const fail = (code) => this.hub.send(ws, { t: "bug_error", code, nonce });
    const text = this.written(m.text, MAX_TEXT + 1, true);
    if (text.length < MIN_TEXT || text.length > MAX_TEXT) return fail("text");
    const day = Date.now() - 86_400_000;
    const count = (where, ...args) => this.sql.exec(`SELECT COUNT(*) AS n FROM bugs WHERE ts > ? ${where}`, day, ...args).one().n;
    if (count("AND nick = ?", nick) >= PER_DAY) return fail("limit");
    if (!this.boss(nick) && count("") >= ALL_PER_DAY) return fail("busy");
    let photo = null;
    if (m.photo !== undefined) {
      try {
        photo = this.decode(m.photo);
      } catch {
        return fail("file");
      }
      if (photo.length > MAX_PHOTO || photo[0] !== 0xff || photo[1] !== 0xd8) return fail("file");
    }
    const parts = m.parts === undefined ? 0 : m.parts;
    if (!Number.isInteger(parts) || parts < 0 || parts > PARTS || (parts && photo)) return fail("file");
    let video = [];
    if (parts) {
      video = this.sql.exec("SELECT part, data FROM feed_parts WHERE nick = ? AND nonce = ? AND part < ? ORDER BY part", nick, nonce, parts).toArray();
      if (video.length !== parts) return fail("file");
      const head = new Uint8Array(video[0].data);
      if (!MAGIC.every((b, i) => head[i] === b)) return fail("file");
    }
    if (m.log !== undefined && (typeof m.log !== "string" || m.log.length > MAX_LOG)) return fail("log");
    const log = m.log || null;
    const size = (photo?.length ?? 0) + (log?.length ?? 0) + video.reduce((n, r) => n + r.data.byteLength, 0);
    const id = this.sql.exec("INSERT INTO bugs (nick, text, meta, ts, parts, photo, log, size) VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
      nick, text, this.written(m.meta, MAX_META), Date.now(), parts, photo && photo.buffer, log, size).one().id;
    for (const r of video) this.sql.exec("INSERT INTO bug_parts (bug, part, data) VALUES (?, ?, ?)", id, r.part, r.data);
    if (parts) this.sql.exec("DELETE FROM feed_parts WHERE nick = ?", nick);
    this.tidy();
    const bug = this.json(this.rows("AND id = ?", id)[0]);
    this.hub.send(ws, { t: "bug_ok", nonce, bug });
    if (!this.boss(nick)) this.hub.sendTo(this.author, { t: "bug_new", bug });
  }

  /** The row of a report this player may read, or null. */
  readable(nick, id) {
    if (!Number.isInteger(id)) return null;
    const r = this.sql.exec("SELECT nick FROM bugs WHERE id = ? AND gone = 0 AND ts >= ?", id, Date.now() - KEEP_MS).toArray()[0];
    return r && (this.boss(nick) || r.nick.toLowerCase() === nick.toLowerCase()) ? r : null;
  }

  /** One file of a report: "photo", "log" or part {@code i} of the "video". */
  file(ws, nick, m) {
    const i = Number.isInteger(m.i) ? m.i : 0;
    const what = ["photo", "log", "video"].includes(m.what) ? m.what : "";
    const answer = { t: "bug_file", id: m.id, what, i };
    if (what && this.readable(nick, m.id)) {
      if (what === "video") {
        const part = this.sql.exec("SELECT data FROM bug_parts WHERE bug = ? AND part = ?", m.id, i).toArray()[0];
        if (part) answer.data = this.encode(part.data);
      } else if (what === "photo") {
        const r = this.sql.exec("SELECT photo FROM bugs WHERE id = ?", m.id).one();
        if (r.photo) answer.data = this.encode(r.photo);
      } else {
        const r = this.sql.exec("SELECT log FROM bugs WHERE id = ?", m.id).one();
        if (r.log) answer.text = r.log;
      }
    }
    this.hub.send(ws, answer);
  }

  reply(ws, nick, m) {
    if (!this.boss(nick)) return;
    const row = Number.isInteger(m.id) ? this.rows("AND id = ?", m.id)[0] : null;
    if (row) {
      const status = STATUSES.includes(m.status) ? m.status : row.status;
      const reply = this.written(m.reply, MAX_TEXT, true);
      this.sql.exec("UPDATE bugs SET status = ?, reply = ? WHERE id = ?", status, reply, m.id);
      this.hub.sendTo(row.nick, { t: "bug_update", bug: this.json({ ...row, status, reply }) });
    }
    this.hub.send(ws, this.list(nick));
  }

  /** The files go at once; the row stays without them until it is old, so that the day's limit still counts it. */
  remove(ws, nick, m) {
    if (this.readable(nick, m.id)) {
      this.strip("id = ?", m.id);
    }
    this.hub.send(ws, this.list(nick));
  }

  strip(where, ...args) {
    this.sql.exec(`DELETE FROM bug_parts WHERE bug IN (SELECT id FROM bugs WHERE ${where})`, ...args);
    this.sql.exec(`UPDATE bugs SET gone = 1, text = '', meta = '', reply = NULL, photo = NULL, log = NULL, size = 0 WHERE ${where}`, ...args);
  }

  tidy() {
    this.sql.exec("DELETE FROM bug_parts WHERE bug IN (SELECT id FROM bugs WHERE ts < ?)", Date.now() - KEEP_MS);
    this.sql.exec("DELETE FROM bugs WHERE ts < ?", Date.now() - KEEP_MS);
    this.strip("gone = 0 AND id IN (SELECT id FROM bugs WHERE gone = 0 ORDER BY id DESC LIMIT -1 OFFSET ?)", KEEP);
    this.strip(`id IN (SELECT id FROM (SELECT id, SUM(size) OVER (ORDER BY id DESC) AS run FROM bugs WHERE gone = 0) WHERE run > ?)`, BYTES);
  }
}
