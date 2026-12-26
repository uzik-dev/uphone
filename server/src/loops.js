// Loops ("Tik-Tak" on the phone): short videos one swipes through, one after the other. A clip is made like the feed's
// videos (up to four parts, each no bigger than a photo), so one is at most about 1.3 MB; the newest 200 are kept, and no
// more than LOOP_BYTES whatever they weigh, so that the free database is not filled.
// Of the people nothing is kept but nicks and what they made or marked: likes, comments, who they follow, what they
// reported. Views are only a number on the clip, with no names.
// Every type starts with "loop_", so the hub counts them with the feed's frames. A phone from before profiles and
// comments asks only loop_list, loop_post, loop_like and loop_delete, and reads past the new fields of a row.

export const LOOP_TYPES = ["loop_list", "loop_post", "loop_like", "loop_delete", "loop_seen", "loop_comments",
  "loop_comment", "loop_comment_delete", "loop_report", "loop_reports", "loop_dismiss", "loop_follow", "loop_profile", "loop_get"];

export const LOOP_SCHEMA = `
  CREATE TABLE IF NOT EXISTS loops (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, text TEXT NOT NULL, parts INTEGER NOT NULL, size INTEGER NOT NULL, ts INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS loop_parts (clip INTEGER NOT NULL, part INTEGER NOT NULL, data BLOB NOT NULL, PRIMARY KEY (clip, part));
  CREATE TABLE IF NOT EXISTS loop_likes (clip INTEGER NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (clip, nick));
  CREATE INDEX IF NOT EXISTS loops_nick ON loops (nick, ts);
  CREATE TABLE IF NOT EXISTS loop_comments (id INTEGER PRIMARY KEY AUTOINCREMENT, clip INTEGER NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, text TEXT NOT NULL, ts INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS loop_comments_clip ON loop_comments (clip, id);
  CREATE TABLE IF NOT EXISTS loop_follows (nick TEXT NOT NULL COLLATE NOCASE, whom TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (nick, whom));
  CREATE INDEX IF NOT EXISTS loop_follows_whom ON loop_follows (whom);
  CREATE TABLE IF NOT EXISTS loop_news (nick TEXT PRIMARY KEY COLLATE NOCASE, likes INTEGER NOT NULL DEFAULT 0, comments INTEGER NOT NULL DEFAULT 0, follows INTEGER NOT NULL DEFAULT 0);
  CREATE TABLE IF NOT EXISTS loop_reports (kind INTEGER NOT NULL, ref INTEGER NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (kind, ref, nick));
`;

const PAGE = 6;
const PROFILE_PAGE = 12;
const KEEP = 200;
const BYTES = 250_000_000;
const PER_HOUR = 3; // loops of one player
const ALL_PER_HOUR = 40; // loops of all players together
const PER_DAY = 10;
const TEXT = 100;
const PARTS = 4;
const MAGIC = [0x55, 0x50, 0x56, 0x31]; // "UPV1": what the phone's clips start with
const COMMENT_TEXT = 140;
const COMMENTS_PER_HOUR = 30; // of one player, counted together with the feed's
const COMMENTS_PER_CLIP = 100; // newest kept and shown
const REPORTS_PER_HOUR = 20;
const FOLLOWS_PER_HOUR = 60;
const MAX_FOLLOWS = 500;
const SEEN_PER_FRAME = 20;
const SEEN_PER_HOUR = 300; // views one player adds, one a video; kept in memory, so that it costs no rows
const CLIP = 0, COMMENT = 1; // kinds of a report
const TAGS = 5; // of one video
const TAG = /^[\p{L}\p{N}_]{1,30}$/u;
const TRACK_ID = /^[A-Za-z0-9]{1,24}$/; // of an Audius track

/** The words with "#" before them, in small letters, ready to be looked for as " #word ". SQLite's lower() knows only Latin letters. */
function tagsOf(text) {
  const found = [...new Set([...text.toLowerCase().matchAll(/#([\p{L}\p{N}_]{1,30})/gu)].map((t) => t[1]))].slice(0, TAGS);
  return found.length ? ` ${found.map((t) => "#" + t).join(" ")} ` : "";
}

export class Loops {
  /** {@code seller} looks after the videos; {@code oneLine} cleans text; {@code isNick} checks a name. */
  constructor(hub, { seller, oneLine, isNick }) {
    this.hub = hub;
    this.sql = hub.sql;
    this.seller = seller;
    this.oneLine = oneLine;
    this.isNick = isNick;
    this.seenHour = 0;
    this.seenIds = new Map(); // nick -> the loops they added a view to this hour
  }

  /** The columns that came after the table. */
  migrate() {
    for (const column of ["views INTEGER NOT NULL DEFAULT 0", "tags TEXT NOT NULL DEFAULT ''", "track TEXT NOT NULL DEFAULT ''",
      "reply INTEGER NOT NULL DEFAULT 0", "reply_from TEXT NOT NULL DEFAULT ''"]) {
      try {
        this.sql.exec(`ALTER TABLE loops ADD COLUMN ${column}`);
      } catch {
        // already there
      }
    }
  }

  /** Counts what happened to this player's things since they were last told; {@code by} is 1 or -1. */
  note(owner, nick, column, by = 1) {
    if (owner.toLowerCase() === nick.toLowerCase()) return;
    this.sql.exec("INSERT OR IGNORE INTO loop_news (nick) VALUES (?)", owner);
    this.sql.exec(`UPDATE loop_news SET ${column} = MAX(0, ${column} + ?) WHERE nick = ?`, by, owner);
  }

  /** For the welcome, so that it costs no frame of its own: the likes, comments and followers that came while away. */
  news(nick) {
    const row = this.sql.exec("SELECT likes, comments, follows FROM loop_news WHERE nick = ?", nick).toArray()[0];
    if (!row) return {};
    this.sql.exec("DELETE FROM loop_news WHERE nick = ?", nick);
    return row.likes || row.comments || row.follows ? { loopNews: row } : {};
  }

  handle(ws, nick, m) {
    switch (m.t) {
      case "loop_list": return this.list(ws, nick, m);
      case "loop_post": return this.post(ws, nick, m);
      case "loop_like": return this.like(ws, nick, m);
      case "loop_delete": return this.delete(ws, nick, m);
      case "loop_seen": return this.viewed(nick, m);
      case "loop_comments": return this.sendComments(ws, nick, m.id);
      case "loop_comment": return this.comment(ws, nick, m);
      case "loop_comment_delete": return this.commentDelete(ws, nick, m);
      case "loop_report": return this.report(ws, nick, m);
      case "loop_reports": return this.reports(ws, nick);
      case "loop_dismiss": return this.dismiss(ws, nick, m);
      case "loop_follow": return this.follow(ws, nick, m);
      case "loop_profile": return this.profile(ws, nick, m);
      case "loop_get": return this.one(ws, nick, m);
    }
  }

  error(ws, code, extra) {
    this.hub.send(ws, { t: "loop_error", code, ...extra });
  }

  isSeller(nick) {
    return nick.toLowerCase() === this.seller;
  }

  /** A loop this player may see, or null. */
  seen(nick, id) {
    if (!Number.isInteger(id)) return null;
    const row = this.sql.exec("SELECT nick FROM loops WHERE id = ?", id).toArray()[0];
    return row && !this.hub.apart(nick, row.nick) ? row : null;
  }

  /** One part of a clip, or undefined when there is none for this player. */
  part(nick, id, part) {
    return this.seen(nick, id) ? this.sql.exec("SELECT data FROM loop_parts WHERE clip = ? AND part = ?", id, part).toArray()[0] : undefined;
  }

  /**
   * Loops older than {@code before} as this player gets them, newest first: all of them, those of one {@code author}, or
   * those of the players followed. A blocked player's and the ones this player reported are left out.
   */
  rows(nick, before, limit, { author = null, following = false, tag = null, id = null } = {}) {
    const where = ["id < ?",
      "NOT EXISTS (SELECT 1 FROM blocks b WHERE (b.owner = ? AND b.nick = loops.nick) OR (b.owner = loops.nick AND b.nick = ?))",
      `NOT EXISTS (SELECT 1 FROM loop_reports r WHERE r.kind = ${CLIP} AND r.ref = loops.id AND r.nick = ?)`];
    const args = [nick, before, nick, nick, nick];
    if (author !== null) {
      where.push("loops.nick = ?");
      args.push(author);
    }
    if (following) {
      where.push("EXISTS (SELECT 1 FROM loop_follows f WHERE f.nick = ? AND f.whom = loops.nick)");
      args.push(nick);
    }
    if (tag !== null) {
      where.push("instr(loops.tags, ?) > 0");
      args.push(` #${tag} `);
    }
    if (id !== null) {
      where.push("loops.id = ?");
      args.push(id);
    }
    return this.sql.exec(
      `SELECT id, nick AS "from", text, parts, ts, views, track, reply, reply_from AS replyFrom,
         (SELECT COUNT(*) FROM loop_likes WHERE clip = loops.id) AS likes,
         EXISTS (SELECT 1 FROM loop_likes WHERE clip = loops.id AND nick = ?) AS liked,
         (SELECT COUNT(*) FROM loop_comments WHERE clip = loops.id) AS comments
       FROM loops WHERE ${where.join(" AND ")} ORDER BY id DESC LIMIT ?`, ...args, limit)
      .toArray().map(({ track, reply, replyFrom, ...r }) => ({
        ...r, liked: !!r.liked, ...(track ? { track: JSON.parse(track) } : {}), ...(reply ? { reply, replyFrom } : {}),
      }));
  }

  list(ws, nick, m) {
    const before = Number.isInteger(m.before) && m.before > 0 ? m.before : 0;
    const following = m.following === true;
    const tag = typeof m.tag === "string" && TAG.test(m.tag) ? m.tag.toLowerCase() : null;
    const list = this.rows(nick, before || Number.MAX_SAFE_INTEGER, PAGE, { following, tag });
    this.hub.send(ws, { t: "loops", before, list, more: list.length === PAGE, ...(following ? { following } : {}), ...(tag ? { tag } : {}) });
  }

  /** One video by its number: the one a chat message points to. */
  one(ws, nick, m) {
    const loop = Number.isInteger(m.id) ? this.rows(nick, Number.MAX_SAFE_INTEGER, 1, { id: m.id })[0] : null;
    this.hub.send(ws, loop ? { t: "loop_one", loop } : { t: "loop_gone", id: m.id });
  }

  /** The video came ahead in parts ("feed_part"); this names how many and what is said under it. */
  post(ws, nick, m) {
    const nonce = typeof m.nonce === "string" ? m.nonce.slice(0, 40) : "";
    const fail = (code) => this.error(ws, code, { nonce });
    const parts = Number.isInteger(m.parts) ? m.parts : 0;
    if (!nonce || parts < 1 || parts > PARTS || (m.text !== undefined && typeof m.text !== "string")) return fail("bad_video");
    const now = Date.now();
    this.hub.tidyParts();
    const made = (since) => this.sql.exec("SELECT COUNT(*) AS n FROM loops WHERE nick = ? AND ts > ?", nick, since).one().n;
    if (made(now - 3_600_000) >= PER_HOUR || made(now - 86_400_000) >= PER_DAY) return fail("limit");
    if (this.sql.exec("SELECT COUNT(*) AS n FROM loops WHERE ts > ?", now - 3_600_000).one().n >= ALL_PER_HOUR) return fail("busy");
    const rows = this.sql.exec("SELECT part, data FROM feed_parts WHERE nick = ? AND nonce = ? AND part < ? ORDER BY part", nick, nonce, parts).toArray();
    if (rows.length !== parts) return fail("failed");
    const head = new Uint8Array(rows[0].data);
    if (!MAGIC.every((b, i) => head[i] === b)) return fail("bad_video");
    const size = rows.reduce((n, r) => n + r.data.byteLength, 0);
    const text = this.oneLine(m.text, TEXT);
    // Music is only named: each phone plays it from the catalog itself, none of it comes here.
    const t = m.track;
    const track = t && typeof t.id === "string" && TRACK_ID.test(t.id)
      ? { id: t.id, title: this.oneLine(t.title, 80), artist: this.oneLine(t.artist, 40) } : null;
    // A duet names the video it answers; the two are side by side in its own picture already.
    const answered = Number.isInteger(m.reply) ? this.seen(nick, m.reply) : null;
    const more = { ...(track ? { track } : {}), ...(answered ? { reply: m.reply, replyFrom: answered.nick } : {}) };
    const id = this.sql.exec("INSERT INTO loops (nick, text, parts, size, ts, tags, track, reply, reply_from) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
      nick, text, parts, size, now, tagsOf(text), track ? JSON.stringify(track) : "", answered ? m.reply : 0, answered ? answered.nick : "").one().id;
    for (const r of rows) this.sql.exec("INSERT INTO loop_parts (clip, part, data) VALUES (?, ?, ?)", id, r.part, r.data);
    this.sql.exec("DELETE FROM feed_parts WHERE nick = ?", nick);
    this.sql.exec("DELETE FROM loops WHERE id IN (SELECT id FROM loops ORDER BY id DESC LIMIT -1 OFFSET ?)", KEEP);
    while (this.sql.exec("SELECT COALESCE(SUM(size), 0) AS n FROM loops").one().n > BYTES) {
      this.sql.exec("DELETE FROM loops WHERE id = (SELECT MIN(id) FROM loops WHERE id <> ?)", id);
    }
    this.tidy();
    this.hub.send(ws, { t: "loop_posted", nonce, loop: { id, from: nick, text, parts, ts: now, views: 0, likes: 0, liked: false, comments: 0, ...more } });
  }

  /** What belonged to loops and comments that are gone. */
  tidy() {
    for (const table of ["loop_parts", "loop_likes", "loop_comments"]) this.sql.exec(`DELETE FROM ${table} WHERE clip NOT IN (SELECT id FROM loops)`);
    this.sql.exec(`DELETE FROM loop_reports WHERE kind = ${CLIP} AND ref NOT IN (SELECT id FROM loops)`);
    this.sql.exec(`DELETE FROM loop_reports WHERE kind = ${COMMENT} AND ref NOT IN (SELECT id FROM loop_comments)`);
  }

  like(ws, nick, m) {
    if (!Number.isInteger(m.id)) return this.error(ws, "bad_video");
    if (this.hub.tooManyLikes(nick)) return this.error(ws, "slow_down");
    const clip = this.seen(nick, m.id);
    if (!clip) return this.hub.send(ws, { t: "loop_gone", id: m.id });
    const was = this.sql.exec("SELECT 1 AS x FROM loop_likes WHERE clip = ? AND nick = ?", m.id, nick).toArray().length > 0;
    if (m.on === true) this.sql.exec("INSERT OR IGNORE INTO loop_likes (clip, nick) VALUES (?, ?)", m.id, nick);
    else this.sql.exec("DELETE FROM loop_likes WHERE clip = ? AND nick = ?", m.id, nick);
    if (was !== (m.on === true)) this.note(clip.nick, nick, "likes", was ? -1 : 1);
    const likes = this.sql.exec("SELECT COUNT(*) AS n FROM loop_likes WHERE clip = ?", m.id).one().n;
    this.hub.send(ws, { t: "loop_like", id: m.id, likes, liked: m.on === true });
  }

  /** One's own loop, or any of them for the seller, who looks after the feeds. */
  delete(ws, nick, m) {
    if (!Number.isInteger(m.id)) return this.error(ws, "bad_video");
    const row = this.sql.exec("SELECT nick FROM loops WHERE id = ?", m.id).toArray()[0];
    if (!row) return this.hub.send(ws, { t: "loop_gone", id: m.id });
    if (row.nick.toLowerCase() !== nick.toLowerCase() && !this.isSeller(nick)) return this.error(ws, "not_yours");
    this.sql.exec("DELETE FROM loops WHERE id = ?", m.id);
    this.tidy();
    for (const s of this.hub.ctx.getWebSockets()) if (this.hub.nickOf(s)) this.hub.send(s, { t: "loop_gone", id: m.id });
  }

  /** Clips a phone has played, told in one go so that watching costs few frames. No name is kept with a view. */
  viewed(nick, m) {
    if (!Array.isArray(m.ids)) return;
    const hour = Math.floor(Date.now() / 3_600_000), key = nick.toLowerCase();
    if (hour !== this.seenHour) {
      this.seenHour = hour;
      this.seenIds.clear();
    }
    let done = this.seenIds.get(key);
    if (!done) this.seenIds.set(key, done = new Set());
    const ids = [...new Set(m.ids.filter((id) => Number.isInteger(id) && id > 0 && !done.has(id)))]
      .slice(0, Math.min(SEEN_PER_FRAME, SEEN_PER_HOUR - done.size));
    if (!ids.length) return;
    for (const id of ids) done.add(id);
    this.sql.exec(`UPDATE loops SET views = views + 1 WHERE nick <> ? AND id IN (${ids.map(() => "?").join(",")})`, nick, ...ids);
  }

  // ---- comments ----

  sendComments(ws, nick, id) {
    if (!this.seen(nick, id)) return this.hub.send(ws, { t: "loop_gone", id });
    const list = this.sql.exec(
      `SELECT id, nick AS "from", text, ts FROM loop_comments c WHERE clip = ?
         AND NOT EXISTS (SELECT 1 FROM loop_reports r WHERE r.kind = ${COMMENT} AND r.ref = c.id AND r.nick = ?)
       ORDER BY id DESC LIMIT ?`, id, nick, COMMENTS_PER_CLIP)
      .toArray().filter((c) => !this.hub.apart(nick, c.from)).reverse();
    this.hub.send(ws, { t: "loop_comments", id, list });
  }

  comment(ws, nick, m) {
    const clip = this.seen(nick, m.id);
    if (!clip) return this.hub.send(ws, { t: "loop_gone", id: m.id });
    const text = this.oneLine(m.text, COMMENT_TEXT);
    if (!text) return this.error(ws, "other");
    const now = Date.now();
    // Counted apart from the comments, so that deleting one gives no new try.
    this.sql.exec("DELETE FROM comment_log WHERE ts <= ?", now - 3_600_000);
    if (this.sql.exec("SELECT COUNT(*) AS n FROM comment_log WHERE nick = ?", nick).one().n >= COMMENTS_PER_HOUR) return this.error(ws, "comment_limit");
    this.sql.exec("INSERT INTO loop_comments (clip, nick, text, ts) VALUES (?, ?, ?, ?)", m.id, nick, text, now);
    this.sql.exec("INSERT INTO comment_log (nick, ts) VALUES (?, ?)", nick, now);
    this.note(clip.nick, nick, "comments");
    this.sql.exec("DELETE FROM loop_comments WHERE clip = ? AND id <= (SELECT id FROM loop_comments WHERE clip = ? ORDER BY id DESC LIMIT 1 OFFSET ?)",
      m.id, m.id, COMMENTS_PER_CLIP);
    this.sendComments(ws, nick, m.id);
  }

  /** One's own comment, any under one's own loop, or any at all for the seller. */
  commentDelete(ws, nick, m) {
    const row = Number.isInteger(m.id) ? this.sql.exec(
      "SELECT c.clip, c.nick AS author, loops.nick AS owner FROM loop_comments c JOIN loops ON loops.id = c.clip WHERE c.id = ?", m.id).toArray()[0] : null;
    if (!row) return;
    const me = nick.toLowerCase();
    if (row.author.toLowerCase() !== me && row.owner.toLowerCase() !== me && !this.isSeller(nick)) return this.error(ws, "not_yours");
    this.sql.exec("DELETE FROM loop_comments WHERE id = ?", m.id);
    this.sql.exec(`DELETE FROM loop_reports WHERE kind = ${COMMENT} AND ref = ?`, m.id);
    this.sendComments(ws, nick, row.clip);
  }

  // ---- complaints: the reporter no longer sees the thing, the seller is shown it and decides ----

  report(ws, nick, m) {
    const kind = Number.isInteger(m.comment) ? COMMENT : CLIP;
    const ref = kind === COMMENT ? m.comment : m.id;
    if (!Number.isInteger(ref)) return this.error(ws, "bad_video");
    // Only what this player could have been shown.
    const clip = kind === COMMENT ? this.sql.exec("SELECT clip FROM loop_comments WHERE id = ?", ref).toArray()[0]?.clip : ref;
    const found = clip !== undefined && this.seen(nick, clip);
    if (!found) return this.error(ws, "other");
    if (this.hub.hourlyOver("report", nick.toLowerCase(), REPORTS_PER_HOUR)) return this.error(ws, "slow_down");
    const again = this.sql.exec("SELECT 1 AS x FROM loop_reports WHERE kind = ? AND ref = ? AND nick = ?", kind, ref, nick).toArray().length > 0;
    if (!again) this.sql.exec("INSERT INTO loop_reports (kind, ref, nick) VALUES (?, ?, ?)", kind, ref, nick);
    this.hub.send(ws, kind === COMMENT ? { t: "loop_reported", comment: ref } : { t: "loop_reported", id: ref });
    if (!again) this.hub.sendTo(this.seller, { t: "loop_complaint" });
  }

  /** What was complained about, for the seller alone, the most complained about first. */
  reports(ws, nick) {
    if (!this.isSeller(nick)) return this.error(ws, "not_yours");
    const clips = this.sql.exec(
      `SELECT loops.id AS id, loops.nick AS "from", loops.text AS text, COUNT(*) AS reports FROM loop_reports r
         JOIN loops ON loops.id = r.ref WHERE r.kind = ${CLIP} GROUP BY loops.id ORDER BY reports DESC, loops.id DESC LIMIT 30`).toArray();
    const comments = this.sql.exec(
      `SELECT c.id AS id, c.clip AS clip, c.nick AS "from", c.text AS text, COUNT(*) AS reports FROM loop_reports r
         JOIN loop_comments c ON c.id = r.ref WHERE r.kind = ${COMMENT} GROUP BY c.id ORDER BY reports DESC, c.id DESC LIMIT 30`).toArray();
    this.hub.send(ws, { t: "loop_reports", clips, comments });
  }

  /** The seller looked and keeps it: the complaints are forgotten. */
  dismiss(ws, nick, m) {
    if (!this.isSeller(nick)) return this.error(ws, "not_yours");
    const kind = Number.isInteger(m.comment) ? COMMENT : CLIP;
    const ref = kind === COMMENT ? m.comment : m.id;
    if (Number.isInteger(ref)) this.sql.exec("DELETE FROM loop_reports WHERE kind = ? AND ref = ?", kind, ref);
    this.reports(ws, nick);
  }

  // ---- profiles and following ----

  followers(nick) {
    return this.sql.exec("SELECT COUNT(*) AS n FROM loop_follows WHERE whom = ?", nick).one().n;
  }

  follows(nick, whom) {
    return this.sql.exec("SELECT 1 AS x FROM loop_follows WHERE nick = ? AND whom = ?", nick, whom).toArray().length > 0;
  }

  follow(ws, nick, m) {
    const whom = m.nick;
    if (!this.isNick(whom) || whom.toLowerCase() === nick.toLowerCase()) return this.error(ws, "other");
    const on = m.on === true;
    if (on) {
      if (this.hub.hourlyOver("follow", nick.toLowerCase(), FOLLOWS_PER_HOUR)) return this.error(ws, "slow_down");
      if (this.hub.apart(nick, whom) || !this.sql.exec("SELECT 1 AS x FROM users WHERE nick = ?", whom).toArray().length) return this.error(ws, "other");
      if (this.sql.exec("SELECT COUNT(*) AS n FROM loop_follows WHERE nick = ?", nick).one().n >= MAX_FOLLOWS) return this.error(ws, "limit_follow");
      if (!this.follows(nick, whom)) this.note(whom, nick, "follows");
      this.sql.exec("INSERT OR IGNORE INTO loop_follows (nick, whom) VALUES (?, ?)", nick, whom);
    } else {
      if (this.follows(nick, whom)) this.note(whom, nick, "follows", -1);
      this.sql.exec("DELETE FROM loop_follows WHERE nick = ? AND whom = ?", nick, whom);
    }
    // A blocked player is not told how many follow.
    this.hub.send(ws, { t: "loop_follow", nick: whom, on, followers: this.hub.apart(nick, whom) ? 0 : this.followers(whom) });
  }

  /** A player's videos and what they add up to. The numbers come with the first page only. */
  profile(ws, nick, m) {
    const who = this.isNick(m.nick) ? m.nick : nick;
    const before = Number.isInteger(m.before) && m.before > 0 ? m.before : 0;
    const hidden = this.hub.apart(nick, who);
    const list = hidden ? [] : this.rows(nick, before || Number.MAX_SAFE_INTEGER, PROFILE_PAGE, { author: who });
    const reply = { t: "loop_profile", nick: who, before, list, more: list.length === PROFILE_PAGE };
    if (!before && !hidden) {
      const sum = this.sql.exec(
        `SELECT COUNT(*) AS clips, COALESCE(SUM(views), 0) AS views,
           (SELECT COUNT(*) FROM loop_likes k JOIN loops l ON l.id = k.clip WHERE l.nick = ?) AS likes,
           (SELECT COUNT(*) FROM loop_comments c JOIN loops l ON l.id = c.clip WHERE l.nick = ?) AS comments
         FROM loops WHERE nick = ?`, who, who, who).one();
      reply.stats = { ...sum, followers: this.followers(who) };
      reply.following = this.follows(nick, who);
    }
    this.hub.send(ws, reply);
  }
}
