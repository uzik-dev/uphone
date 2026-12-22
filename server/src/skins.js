// The skins app: hearts on the works, reviews from those the artist gave a code to, and the artist's own notice of
// whether orders are taken and how many wait. The works themselves ship inside the mod.

export const SKINS_SCHEMA = `
  CREATE TABLE IF NOT EXISTS skin_likes (work TEXT NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (work, nick));
  CREATE INDEX IF NOT EXISTS skin_likes_nick ON skin_likes (nick);
  CREATE TABLE IF NOT EXISTS skin_codes (code TEXT PRIMARY KEY, work TEXT NOT NULL, ts INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS skin_reviews (id INTEGER PRIMARY KEY AUTOINCREMENT, work TEXT NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, text TEXT NOT NULL, ts INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS skin_state (k TEXT PRIMARY KEY, v TEXT NOT NULL);
`;

// The works that may get hearts and reviews: the same ids as in the mod's skins.json (a test compares the two).
// Without a list anyone could invent ids by the thousand and fill the database.
export const WORKS = new Set(["demo_sakura", "demo_cosmo", "demo_elf", "demo_mage", "demo_bow", "demo_santa"]);
const MAX_REVIEW = 200, REVIEWS_PER_WORK = 8, MAX_REVIEWS = 120, MAX_OPEN_CODES = 100, CODE_TRIES_PER_HOUR = 10;
const HEARTS_PER_HOUR = 60;
// No 0/O, 1/I/L: the code is read from a chat and typed.
const LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

function newCode() {
  return Array.from(crypto.getRandomValues(new Uint8Array(8)), (b) => LETTERS[b % LETTERS.length]).join("");
}

export class Skins {
  /** tools: isArtist(nick), written(text, max, lines). */
  constructor(hub, tools) {
    this.hub = hub;
    this.tools = tools;
    this.counts = null; // hearts by work, kept until one changes: counting reads every row
  }

  get sql() {
    return this.hub.sql;
  }

  state(nick) {
    if (!this.counts) {
      this.counts = {};
      for (const r of this.sql.exec("SELECT work, COUNT(*) AS n FROM skin_likes GROUP BY work").toArray()) this.counts[r.work] = r.n;
    }
    const likes = this.counts;
    const mine = this.sql.exec("SELECT work FROM skin_likes WHERE nick = ?", nick).toArray().map((r) => r.work);
    const reviews = this.sql.exec(`SELECT id, work, nick, text, ts FROM
      (SELECT *, ROW_NUMBER() OVER (PARTITION BY work ORDER BY id DESC) AS place FROM skin_reviews)
      WHERE place <= ? ORDER BY id DESC LIMIT ?`, REVIEWS_PER_WORK, MAX_REVIEWS).toArray();
    const set = {};
    for (const r of this.sql.exec("SELECT k, v FROM skin_state").toArray()) set[r.k] = r.v;
    return {
      t: "skins", likes, mine, reviews, artist: this.tools.isArtist(nick),
      orders: set.orders ?? "", queue: set.queue === undefined ? -1 : Number(set.queue),
    };
  }

  handle(ws, nick, m) {
    const fail = (code) => this.hub.send(ws, { t: "skins_error", code });
    const answer = () => this.hub.send(ws, this.state(nick));
    if (m.t === "skins_get") return answer();
    if (m.t === "skin_state") {
      if (!this.tools.isArtist(nick)) return fail("not_artist");
      const put = (k, v) => this.sql.exec("INSERT OR REPLACE INTO skin_state (k, v) VALUES (?, ?)", k, v);
      if (m.orders === "open" || m.orders === "paused") put("orders", m.orders);
      if (Number.isInteger(m.queue) && m.queue >= 0 && m.queue <= 99) put("queue", String(m.queue));
      return answer();
    }
    if (m.t === "skin_review_delete") {
      if (!this.tools.isArtist(nick)) return fail("not_artist");
      if (Number.isInteger(m.id)) this.sql.exec("DELETE FROM skin_reviews WHERE id = ?", m.id);
      return answer();
    }
    const work = typeof m.work === "string" && WORKS.has(m.work) ? m.work : null;
    if (!work) return fail("bad_work");
    if (m.t === "skin_like") {
      if (this.hub.hourlyOver("skinlike", nick.toLowerCase(), HEARTS_PER_HOUR)) return fail("slow_down");
      this.counts = null;
      const had = this.sql.exec("SELECT 1 FROM skin_likes WHERE work = ? AND nick = ?", work, nick).toArray().length > 0;
      if (had) this.sql.exec("DELETE FROM skin_likes WHERE work = ? AND nick = ?", work, nick);
      else this.sql.exec("INSERT INTO skin_likes (work, nick) VALUES (?, ?)", work, nick);
      return answer();
    }
    if (m.t === "skin_code") {
      if (!this.tools.isArtist(nick)) return fail("not_artist");
      this.sql.exec("DELETE FROM skin_codes WHERE code NOT IN (SELECT code FROM skin_codes ORDER BY ts DESC LIMIT ?)", MAX_OPEN_CODES - 1);
      const code = newCode();
      this.sql.exec("INSERT INTO skin_codes (code, work, ts) VALUES (?, ?, ?)", code, work, Date.now());
      return this.hub.send(ws, { t: "skin_code", work, code });
    }
    if (m.t === "skin_review") {
      const text = this.tools.written(m.text, MAX_REVIEW + 1, true);
      if (text.length < 3 || text.length > MAX_REVIEW) return fail("text");
      // Guessing codes is counted in the database: a sleeping object gives no new start.
      if (this.hub.hourlyOver("skincode", nick.toLowerCase(), CODE_TRIES_PER_HOUR)) return fail("slow_down");
      const code = (typeof m.code === "string" ? m.code : "").toUpperCase().replace(/[^A-Z0-9]/g, "");
      const row = this.sql.exec("DELETE FROM skin_codes WHERE code = ? AND work = ? RETURNING work", code, work).toArray();
      if (!row.length) return fail("bad_code");
      this.sql.exec("INSERT INTO skin_reviews (work, nick, text, ts) VALUES (?, ?, ?, ?)", work, nick, text, Date.now());
      // Said apart, so that the phone does not take the answer to something else for this one.
      return this.hub.send(ws, { ...this.state(nick), reviewed: work });
    }
    return fail("bad_work");
  }
}
