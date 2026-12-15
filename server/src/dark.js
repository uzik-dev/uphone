// The darknet: Sulana, contracts, coordinate lots, the stash sniffer, the anonymous chat, the mask for calls and texts,
// and the trace all of it leaves. The relay sees no Minecraft world: what it cannot check (a kill, a blast, a theft,
// what lies at a place) moves money only on the word of the one who loses it, or of the author of UPhone as referee.
// Every handler is synchronous and runs in one transaction, so two requests cannot spend the same coin.

export const TOPUP = "u1"; // "/pay uzik <sum> uphone u1" buys that many Sulana
export const DARK_SCHEMA = `
  CREATE TABLE IF NOT EXISTS dark_wallets (nick TEXT PRIMARY KEY COLLATE NOCASE, sul INTEGER NOT NULL DEFAULT 0, agreed INTEGER NOT NULL DEFAULT 0,
    trace INTEGER NOT NULL DEFAULT 0, vpn INTEGER NOT NULL DEFAULT 0, burners INTEGER NOT NULL DEFAULT 0, armed INTEGER NOT NULL DEFAULT 0, scanned INTEGER NOT NULL DEFAULT 0);
  CREATE TABLE IF NOT EXISTS dark_ledger (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, delta INTEGER NOT NULL, why TEXT NOT NULL, ref TEXT UNIQUE, ts INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS dark_jobs (id INTEGER PRIMARY KEY AUTOINCREMENT, client TEXT NOT NULL COLLATE NOCASE, worker TEXT COLLATE NOCASE, server TEXT NOT NULL,
    kind TEXT NOT NULL, target TEXT NOT NULL, note TEXT NOT NULL, reward INTEGER NOT NULL, state INTEGER NOT NULL, due INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS dark_lots (id INTEGER PRIMARY KEY AUTOINCREMENT, seller TEXT NOT NULL COLLATE NOCASE, buyer TEXT COLLATE NOCASE, server TEXT NOT NULL,
    dim TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, kind TEXT NOT NULL, note TEXT NOT NULL, price INTEGER NOT NULL,
    deposit INTEGER NOT NULL, state INTEGER NOT NULL, due INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS dark_cashouts (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, amount INTEGER NOT NULL, ts INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS dark_onion (id INTEGER PRIMARY KEY AUTOINCREMENT, alias TEXT NOT NULL, text TEXT NOT NULL, ts INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS dark_masks (chat TEXT PRIMARY KEY, sender TEXT NOT NULL COLLATE NOCASE, target TEXT NOT NULL COLLATE NOCASE, alias TEXT NOT NULL COLLATE NOCASE);
`;

const DAY = 86_400_000;
const MAX_AMOUNT = 1_000_000; // Sulana in one operation
const MIN_CASHOUT = 100;
const JOB_DAYS = 3;
const DISPUTE_DAYS = 7;
const LOT_DAYS = 14;
const HOLD_DAYS = 2; // a sold place nobody complained about is paid to its seller after this
const SHOWN_DAYS = 7; // a closed deal stays in the buyer's list
const OPEN_PER_PLAYER = 5;
const LIST = 60;
const SCAN_PRICE = 5;
const SCAN_WAIT_MS = 60_000;
const SCAN_RADIUS = 100;
const SCAN_CHANCE = 0.35; // for each hidden stash in range
const VPN_PRICE = 50; // for a day
const BURNER_PRICE = 30;
const BURNERS_MAX = 5;
const MASK_PRICE = 5;
const TRACE = { job: 15, scan: 25, mask: 10 }; // percent; a quarter of it behind a VPN
const ONION_KEEP = 60;
const ONION_TEXT = 200;
const ONION_PER_10S = 6;
const RESERVED = new Set(["uzik", "uphone", "server", "system", "admin"]);
const JOB_KINDS = ["kill", "sabotage", "steal"];
const LOT_KINDS = ["base", "dungeon", "resource"];
const OPEN = 0, TAKEN = 1, CLAIMED = 2, DISPUTED = 3; // of a job
const SELLING = 0, HELD = 1, CONTESTED = 2, CLOSED = 3; // of a lot

const amount = (v, min = 1) => Number.isInteger(v) && v >= min && v <= MAX_AMOUNT;
// Only a string is taken: turning {"toString":1} into one would throw.
const str = (v, max) => (typeof v === "string" ? v.slice(0, max) : "");
const id = (v) => (Number.isInteger(v) && v > 0 ? v : 0);

export class Dark {
  /** @param hub the relay object; @param h its helpers: SELLER, isNick, written, inWorld, stashDays */
  constructor(hub, h) {
    this.hub = hub;
    this.h = h;
    this.onionRate = new Map();
  }

  get sql() {
    return this.hub.sql;
  }

  all(query, ...args) {
    return this.sql.exec(query, ...args).toArray();
  }

  one(query, ...args) {
    return this.all(query, ...args)[0];
  }

  referee(nick) {
    return nick.toLowerCase() === this.h.SELLER;
  }

  wallet(nick) {
    this.sql.exec("INSERT OR IGNORE INTO dark_wallets (nick) VALUES (?)", nick);
    return this.one("SELECT * FROM dark_wallets WHERE nick = ?", nick);
  }

  set(nick, column, value) {
    this.sql.exec(`UPDATE dark_wallets SET ${column} = ? WHERE nick = ?`, value, nick);
  }

  /** The only place a balance changes. False, and nothing done, when there is not enough. */
  move(nick, delta, why, ref = null) {
    const next = this.wallet(nick).sul + delta;
    if (!Number.isSafeInteger(next) || next < 0) return false;
    this.set(nick, "sul", next);
    this.sql.exec("INSERT INTO dark_ledger (nick, delta, why, ref, ts) VALUES (?, ?, ?, ?, ?)", nick, delta, why, ref, Date.now());
    return true;
  }

  news(nick, kind) {
    this.hub.sendTo(nick, { t: "dark_news", kind });
  }

  fail(ws, code) {
    this.hub.send(ws, { t: "dark_error", code });
  }

  /** Money the seller's phone saw: "paid" from a player for Sulana. The id tells a resent report from a second payment. */
  topup(ws, nick, m) {
    if (!this.referee(nick)) return this.hub.send(ws, { t: "error", code: "not_seller" });
    if (!this.h.isNick(m.from) || !amount(m.sum) || typeof m.id !== "string" || !/^\d{1,16}$/.test(m.id)) {
      return this.hub.send(ws, { t: "error", code: "bad_item" });
    }
    const ref = "pay:" + m.from.toLowerCase() + ":" + m.id;
    if (!this.one("SELECT 1 FROM dark_ledger WHERE ref = ?", ref)) {
      this.move(m.from, m.sum, "topup", ref);
      this.news(m.from, "money");
    }
    this.hub.send(ws, { t: "paid_ok", from: m.from, item: TOPUP, id: m.id });
  }

  handle(ws, nick, m) {
    this.hub.ctx.storage.transactionSync(() => {
      this.expire();
      if (m.op === "agree") {
        this.wallet(nick);
        this.set(nick, "agreed", 1);
      } else if (m.op !== "state") {
        // Nothing happens before the player has read what a full trace gives away.
        if (!this.wallet(nick).agreed) return this.fail(ws, "agree");
        const op = Object.hasOwn(OPS, m.op) ? OPS[m.op] : null;
        if (!op) return this.fail(ws, "bad");
        const code = this[op](ws, nick, m);
        if (code) return this.fail(ws, code);
        if (op.startsWith("onion")) return;
      }
      this.state(ws, nick, m);
    });
  }

  state(ws, nick, m) {
    const w = this.wallet(nick);
    const server = str(m.server, 128);
    const me = nick.toLowerCase();
    const is = (who) => who?.toLowerCase() === me;
    const apart = (who) => !is(who) && (this.hub.hides(who, nick) || this.hub.hides(nick, who));
    // The player's own deals come on their own, from any server: no crowd of other people's may push one out of sight,
    // for money is waiting on each. What is open to take is this server's alone, newest first.
    const jobs = [
      ...this.all("SELECT * FROM dark_jobs WHERE client = ? OR worker = ? ORDER BY id DESC", nick, nick),
      // A block must not hide a deal already made, so only open ones are filtered by it.
      ...this.all("SELECT * FROM dark_jobs WHERE server = ? AND state = ? AND client <> ? ORDER BY id DESC LIMIT ?", server, OPEN, nick, LIST)
        .filter((j) => !apart(j.client)),
    ].map((j) => ({ id: j.id, kind: j.kind, target: j.target, note: j.note, reward: j.reward, state: j.state,
      mine: is(j.client), working: is(j.worker), due: j.due,
      ...(is(j.client) || is(j.worker) ? { server: j.server } : {}) }));
    const lots = [
      ...this.all("SELECT * FROM dark_lots WHERE (seller = ? OR buyer = ?) AND state < ? ORDER BY id DESC", nick, nick, CLOSED),
      // Closed ones are only there to be looked at.
      ...this.all("SELECT * FROM dark_lots WHERE (seller = ? OR buyer = ?) AND state = ? ORDER BY id DESC LIMIT ?", nick, nick, CLOSED, LIST),
      ...this.all("SELECT * FROM dark_lots WHERE server = ? AND state = ? AND seller <> ? ORDER BY id DESC LIMIT ?", server, SELLING, nick, LIST)
        .filter((l) => !apart(l.seller)),
    ].map((l) => ({ id: l.id, kind: l.kind, note: l.note, price: l.price, deposit: l.deposit, state: l.state,
      mine: is(l.seller), bought: is(l.buyer), due: l.due,
      ...(is(l.seller) || is(l.buyer) ? { server: l.server, dim: l.dim, x: l.x, y: l.y, z: l.z } : {}) }));
    const referee = this.referee(nick);
    const cashouts = this.all(`SELECT id, nick, amount, ts FROM dark_cashouts ${referee ? "" : "WHERE nick = ?"} ORDER BY id LIMIT ?`,
      ...(referee ? [] : [nick]), LIST);
    const disputes = referee ? [
      ...this.all("SELECT id, client, worker, kind, target, note, reward, server FROM dark_jobs WHERE state = ? LIMIT ?", DISPUTED, LIST)
        .map((j) => ({ of: "job", ...j })),
      ...this.all("SELECT id, seller, buyer, kind, note, price, deposit, server, dim, x, y, z FROM dark_lots WHERE state = ? LIMIT ?", CONTESTED, LIST)
        .map((l) => ({ of: "lot", ...l })),
    ] : undefined;
    const now = Date.now();
    this.hub.send(ws, { t: "dark", sul: w.sul, agreed: !!w.agreed, trace: w.trace, vpn: Math.max(0, w.vpn - now), burners: w.burners,
      armed: !!w.armed, scanIn: Math.max(0, w.scanned + SCAN_WAIT_MS - now), jobs, lots, cashouts, disputes, ...(this.mayGrant(ws, nick) ? { grant: true } : {}),
      // Money for Sulana is lost on a seller's phone that cannot read it: the phone offers none until it can.
      topup: !!this.one("SELECT 1 FROM users WHERE nick = ? AND dark = 1", this.h.SELLER) });
  }

  // ---- what a deed leaves behind ----

  /** Where the player says they are, or null. */
  place(at) {
    if (!at || ![at.x, at.y, at.z].every(Number.isInteger) || !this.h.inWorld(at.x, at.y, at.z)) return null;
    return { server: str(at.server, 128), dim: str(at.dim, 64), x: at.x, y: at.y, z: at.z };
  }

  /** A burner in the phone takes the whole trace with it and is gone; otherwise it grows, and at 100 it leaks. */
  leave(nick, gain, at) {
    const w = this.wallet(nick);
    if (w.armed && w.burners > 0) {
      this.set(nick, "burners", w.burners - 1);
      this.set(nick, "armed", 0);
      this.set(nick, "trace", 0);
      return;
    }
    let trace = w.trace + (w.vpn > Date.now() ? Math.ceil(gain / 4) : gain);
    if (trace >= 100) {
      trace = 0;
      const rough = (v) => Math.round(v / 100) * 100;
      this.shout("!", JSON.stringify({ nick, x: rough(at.x), z: rough(at.z), dim: at.dim, server: at.server }));
      this.news(nick, "leak");
    }
    this.set(nick, "trace", trace);
  }

  // ---- money ----

  cashout(ws, nick, m) {
    if (!amount(m.amount, MIN_CASHOUT)) return "amount";
    if (this.one("SELECT COUNT(*) AS n FROM dark_cashouts WHERE nick = ?", nick).n >= OPEN_PER_PLAYER) return "too_many";
    if (!this.move(nick, -m.amount, "cashout")) return "money";
    this.sql.exec("INSERT INTO dark_cashouts (nick, amount, ts) VALUES (?, ?, ?)", nick, m.amount, Date.now());
    this.news(this.h.SELLER, "cashout");
  }

  vpn(ws, nick) {
    if (!this.move(nick, -VPN_PRICE, "vpn")) return "money";
    this.set(nick, "vpn", Math.max(this.wallet(nick).vpn, Date.now()) + DAY);
  }

  burner(ws, nick) {
    const w = this.wallet(nick);
    if (w.burners >= BURNERS_MAX) return "too_many";
    if (!this.move(nick, -BURNER_PRICE, "burner")) return "money";
    this.set(nick, "burners", w.burners + 1);
  }

  /** Puts a burner into the phone, or takes it out again. */
  arm(ws, nick, m) {
    if (m.on === true && this.wallet(nick).burners < 1) return "none";
    this.set(nick, "armed", m.on === true ? 1 : 0);
  }

  // ---- contracts ----

  jobPost(ws, nick, m) {
    const at = this.place(m.at);
    if (!at) return "where";
    const note = this.h.written(m.note, 120);
    if (!JOB_KINDS.includes(m.kind) || !amount(m.reward)) return "bad";
    let target;
    if (m.kind === "sabotage") {
      const spot = this.place(m.spot);
      if (!spot) return "where";
      target = `${spot.x} ${spot.y} ${spot.z} ${spot.dim}`;
    } else {
      if (!this.h.isNick(m.target) || m.target.toLowerCase() === nick.toLowerCase()) return "target";
      if (m.kind === "steal" && !note) return "bad";
      target = m.target;
    }
    if (this.one("SELECT COUNT(*) AS n FROM dark_jobs WHERE client = ?", nick).n >= OPEN_PER_PLAYER) return "too_many";
    if (!this.move(nick, -m.reward, "job")) return "money";
    this.sql.exec("INSERT INTO dark_jobs (client, server, kind, target, note, reward, state, due) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
      nick, at.server, m.kind, target, note, m.reward, OPEN, Date.now() + JOB_DAYS * DAY);
    this.leave(nick, TRACE.job, at);
  }

  job(n) {
    return this.one("SELECT * FROM dark_jobs WHERE id = ?", id(n));
  }

  jobTake(ws, nick, m) {
    const at = this.place(m.at);
    const j = this.job(m.id);
    if (!at) return "where";
    if (!j || j.state !== OPEN || j.client.toLowerCase() === nick.toLowerCase()
        || this.hub.hides(j.client, nick) || this.hub.hides(nick, j.client)) return "gone";
    if (this.one("SELECT COUNT(*) AS n FROM dark_jobs WHERE worker = ?", nick).n >= OPEN_PER_PLAYER) return "too_many";
    this.sql.exec("UPDATE dark_jobs SET worker = ?, state = ?, due = ? WHERE id = ?", nick, TAKEN, Date.now() + JOB_DAYS * DAY, j.id);
    this.leave(nick, TRACE.job, at);
    this.news(j.client, "job");
  }

  /** The worker says it is done, or gives the job up. */
  jobReport(ws, nick, m) {
    const j = this.job(m.id);
    if (!j || j.state !== TAKEN || j.worker.toLowerCase() !== nick.toLowerCase()) return "gone";
    if (m.done === true) this.sql.exec("UPDATE dark_jobs SET state = ? WHERE id = ?", CLAIMED, j.id);
    else this.sql.exec("UPDATE dark_jobs SET worker = NULL, state = ? WHERE id = ?", OPEN, j.id);
    this.news(j.client, "job");
  }

  /** The one who pays: "pay" hands the reward over, "dispute" calls the referee, "cancel" takes back an open one. */
  jobClose(ws, nick, m) {
    const j = this.job(m.id);
    if (!j || j.client.toLowerCase() !== nick.toLowerCase()) return "gone";
    if (m.how === "pay" && (j.state === TAKEN || j.state === CLAIMED)) return this.settleJob(j, true);
    if (m.how === "cancel" && j.state === OPEN) return this.settleJob(j, false);
    if (m.how === "dispute" && j.state === CLAIMED) {
      this.sql.exec("UPDATE dark_jobs SET state = ?, due = ? WHERE id = ?", DISPUTED, Date.now() + DISPUTE_DAYS * DAY, j.id);
      this.news(this.h.SELLER, "dispute");
      return;
    }
    return "gone";
  }

  settleJob(j, pay) {
    this.sql.exec("DELETE FROM dark_jobs WHERE id = ?", j.id);
    const to = pay ? j.worker : j.client;
    this.move(to, j.reward, pay ? "job_pay" : "job_back");
    this.news(to, "money");
  }

  // ---- coordinate lots ----

  /** The place sold is where the seller stands when they make the lot. */
  lotPost(ws, nick, m) {
    const at = this.place(m.at);
    if (!at) return "where";
    const note = this.h.written(m.note, 120);
    if (!LOT_KINDS.includes(m.kind) || !amount(m.price) || !note) return "bad";
    if (this.one("SELECT COUNT(*) AS n FROM dark_lots WHERE seller = ? AND state < ?", nick, CLOSED).n >= OPEN_PER_PLAYER) return "too_many";
    const deposit = Math.ceil(m.price / 5);
    if (!this.move(nick, -deposit, "deposit")) return "money";
    this.sql.exec(`INSERT INTO dark_lots (seller, server, dim, x, y, z, kind, note, price, deposit, state, due)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`, nick, at.server, at.dim, at.x, at.y, at.z, m.kind, note, m.price, deposit, SELLING, Date.now() + LOT_DAYS * DAY);
  }

  lot(n) {
    return this.one("SELECT * FROM dark_lots WHERE id = ?", id(n));
  }

  lotBuy(ws, nick, m) {
    const l = this.lot(m.id);
    // The price the buyer saw: nothing else is ever taken.
    if (!l || l.state !== SELLING || l.price !== m.price || l.seller.toLowerCase() === nick.toLowerCase()
        || this.hub.hides(l.seller, nick) || this.hub.hides(nick, l.seller)) return "gone";
    if (!this.move(nick, -l.price, "lot")) return "money";
    this.sql.exec("UPDATE dark_lots SET buyer = ?, state = ?, due = ? WHERE id = ?", nick, HELD, Date.now() + HOLD_DAYS * DAY, l.id);
    this.news(l.seller, "lot");
  }

  lotClose(ws, nick, m) {
    const l = this.lot(m.id);
    if (!l) return "gone";
    const me = nick.toLowerCase();
    const buyer = l.buyer?.toLowerCase() === me;
    if (m.how === "cancel" && l.state === SELLING && l.seller.toLowerCase() === me) {
      this.sql.exec("DELETE FROM dark_lots WHERE id = ?", l.id);
      this.move(nick, l.deposit, "deposit_back");
      return;
    }
    if (m.how === "pay" && buyer && l.state === HELD) return this.settleLot(l, true);
    if (m.how === "dispute" && buyer && l.state === HELD) {
      this.sql.exec("UPDATE dark_lots SET state = ?, due = ? WHERE id = ?", CONTESTED, Date.now() + DISPUTE_DAYS * DAY, l.id);
      this.news(this.h.SELLER, "dispute");
      return;
    }
    return "gone";
  }

  /** Paid: price and deposit to the seller. Not paid: the price back to the buyer, and the deposit to whom it is given. */
  settleLot(l, pay, depositTo = l.buyer) {
    this.sql.exec("UPDATE dark_lots SET state = ?, due = ? WHERE id = ?", CLOSED, Date.now() + SHOWN_DAYS * DAY, l.id);
    if (pay) {
      this.move(l.seller, l.price + l.deposit, "lot_pay");
    } else {
      this.move(l.buyer, l.price, "lot_back");
      this.move(depositTo, l.deposit, "deposit_to");
    }
    this.news(l.seller, "money");
    this.news(l.buyer, "money");
  }

  // ---- the referee ----

  /** The author, and the cashier for ore while their key is taken on this connection. */
  mayGrant(ws, nick) {
    return this.referee(nick) || this.hub.isCashier(ws, nick);
  }

  /** The author gives Sulana to a player (a prize, a mistake put right): only the referee, and the ledger keeps it. */
  grant(ws, nick, m) {
    if (!this.mayGrant(ws, nick)) return "bad";
    if (!this.h.isNick(m.to) || !amount(m.sum)) return "bad";
    this.move(m.to, m.sum, "grant", "grant:" + nick.toLowerCase() + ":" + Date.now());
    this.news(m.to, "money");
  }

  verdict(ws, nick, m) {
    if (!this.referee(nick)) return "bad";
    const pay = m.pay === true;
    if (m.of === "job") {
      const j = this.job(m.id);
      if (!j || j.state !== DISPUTED) return "gone";
      this.settleJob(j, pay);
    } else if (m.of === "lot") {
      const l = this.lot(m.id);
      if (!l || l.state !== CONTESTED) return "gone";
      this.settleLot(l, pay);
    } else if (m.of === "cashout") {
      const c = this.one("SELECT * FROM dark_cashouts WHERE id = ?", id(m.id));
      if (!c) return "gone";
      this.sql.exec("DELETE FROM dark_cashouts WHERE id = ?", c.id);
      if (!pay) this.move(c.nick, c.amount, "cashout_back"); // paid: the referee sent the money in the game
      this.news(c.nick, "money");
    } else {
      return "bad";
    }
  }

  /** Deadlines, applied when anyone next looks. Silence never pays someone who has to be believed. */
  expire() {
    const now = Date.now();
    for (const j of this.all("SELECT * FROM dark_jobs WHERE due < ?", now)) {
      if (j.state === CLAIMED) this.sql.exec("UPDATE dark_jobs SET state = ?, due = ? WHERE id = ?", DISPUTED, now + DISPUTE_DAYS * DAY, j.id);
      else this.settleJob(j, false);
    }
    for (const l of this.all("SELECT * FROM dark_lots WHERE due < ?", now)) {
      if (l.state === HELD) this.settleLot(l, true); // the buyer had two days to complain
      else if (l.state === CONTESTED) this.settleLot(l, false, l.seller); // no verdict: everyone gets their own back
      else {
        if (l.state === SELLING) this.move(l.seller, l.deposit, "deposit_back");
        this.sql.exec("DELETE FROM dark_lots WHERE id = ?", l.id);
      }
    }
  }

  // ---- the sniffer ----

  /**
   * Hidden stashes within 100 blocks. A VPN on either end of one keeps it dark and warns its owner. Only what was found
   * is told: counts of the others, for a place of the asker's choosing, would be enough to work out where they lie.
   */
  scan(ws, nick, m) {
    const at = this.place(m.at);
    if (!at) return "where";
    const now = Date.now();
    if (this.wallet(nick).scanned + SCAN_WAIT_MS > now) return "wait";
    if (!this.move(nick, -SCAN_PRICE, "scan")) return "money";
    this.set(nick, "scanned", now);
    const near = this.all(
      `SELECT author, dest, x, y, z FROM stashes WHERE server = ? AND dim = ? AND dest <> '' AND author <> ? AND dest <> ?
       AND ts > ? AND x BETWEEN ? AND ? AND z BETWEEN ? AND ?`,
      at.server, at.dim, nick, nick, now - this.h.stashDays * DAY,
      at.x - SCAN_RADIUS, at.x + SCAN_RADIUS, at.z - SCAN_RADIUS, at.z + SCAN_RADIUS)
      .filter((s) => (s.x - at.x) ** 2 + (s.z - at.z) ** 2 <= SCAN_RADIUS ** 2);
    const found = [];
    const warned = new Set();
    for (const s of near) {
      const guards = [s.author, s.dest].filter((who) => this.wallet(who).vpn > now);
      if (guards.length) {
        for (const who of guards) warned.add(who.toLowerCase());
      } else if (crypto.getRandomValues(new Uint32Array(1))[0] / 2 ** 32 < SCAN_CHANCE) {
        found.push({ x: s.x, y: s.y, z: s.z });
      }
    }
    for (const who of warned) this.hub.sendTo(who, { t: "dark_alert", kind: "scan" });
    this.leave(nick, TRACE.scan, at);
    this.hub.send(ws, { t: "dark_scan", found });
  }

  // ---- the mask ----

  /** Whether the player may go by that name towards {@code to}; charges for it. Returns an error code, or nothing. */
  wear(nick, alias, to, at) {
    const spot = this.place(at);
    if (!spot) return "where";
    const low = str(alias, 17).toLowerCase();
    if (!this.h.isNick(alias) || RESERVED.has(low) || low === nick.toLowerCase() || low === to.toLowerCase()) return "name";
    if (!this.wallet(nick).agreed) return "agree";
    if (!this.move(nick, -MASK_PRICE, "mask")) return "money";
    this.leave(nick, TRACE.mask, spot);
  }

  /** A text that arrives under another name, in a chat of its own that only the reader is in. */
  maskedText(ws, nick, m, text) {
    const chat = this.one("SELECT kind FROM chats WHERE id = ?", str(m.chat, 64));
    const other = chat?.kind === "dm" && this.hub.isMember(m.chat, nick)
      ? this.all("SELECT nick FROM members WHERE chat = ?", m.chat).map((r) => r.nick).find((n) => n.toLowerCase() !== nick.toLowerCase())
      : null;
    const fail = (code) => this.hub.send(ws, { t: "dark_error", code, nonce: m.nonce });
    if (!other) return fail("bad");
    // A phone too old to show such a chat, or one that blocked the sender, looks switched off.
    if (this.hub.hides(other, nick) || !this.one("SELECT 1 FROM users WHERE nick = ? AND dark = 1", other)) return fail("unavailable");
    this.hub.ctx.storage.transactionSync(() => {
      const code = this.wear(nick, m.as, other, m.at);
      if (code) return fail(code);
      let mask = this.one("SELECT chat FROM dark_masks WHERE sender = ? AND target = ? AND alias = ?", nick, other, m.as)?.chat;
      // The reader may have deleted the chat since.
      if (!mask || !this.hub.isMember(mask, other)) {
        mask = "a:" + crypto.randomUUID();
        const now = Date.now();
        this.sql.exec("INSERT INTO chats (id, kind, name, owner, created, last_ts) VALUES (?, 'anon', ?, NULL, ?, ?)", mask, m.as, now, now);
        this.sql.exec("INSERT INTO members (chat, nick, read_id) VALUES (?, ?, 0)", mask, other);
        this.sql.exec("DELETE FROM dark_masks WHERE sender = ? AND target = ? AND alias = ?", nick, other, m.as);
        this.sql.exec("INSERT INTO dark_masks (chat, sender, target, alias) VALUES (?, ?, ?, ?)", mask, nick, other, m.as);
        this.hub.pushChat(mask);
      }
      this.hub.post(null, m.as, mask, text, null, undefined);
      this.hub.send(ws, { t: "dark_masked", nonce: m.nonce, chat: m.chat, as: m.as });
    });
  }

  // ---- the anonymous chat ----

  onionJson(r) {
    return r.alias === "!" ? { id: r.id, ts: r.ts, leak: JSON.parse(r.text) } : { id: r.id, ts: r.ts, from: r.alias, text: r.text };
  }

  shout(alias, text) {
    const ts = Date.now();
    const n = this.one("INSERT INTO dark_onion (alias, text, ts) VALUES (?, ?, ?) RETURNING id", alias, text, ts).id;
    this.sql.exec("DELETE FROM dark_onion WHERE id <= ?", n - ONION_KEEP);
    const msg = { t: "onion", msg: this.onionJson({ id: n, alias, text, ts }) };
    for (const s of this.hub.ctx.getWebSockets()) if (s.deserializeAttachment()?.onion) this.hub.send(s, msg);
  }

  /** A new name every time the chat is opened; the relay keeps no tie between it and the player. */
  onionJoin(ws) {
    const alias = "User_" + [...crypto.getRandomValues(new Uint8Array(2))].map((b) => b.toString(16).padStart(2, "0")).join("");
    this.hub.keep(ws, { onion: alias });
    this.hub.send(ws, { t: "onion_room", you: alias, msgs: this.all("SELECT * FROM dark_onion ORDER BY id").map((r) => this.onionJson(r)) });
  }

  onionLeave(ws) {
    this.hub.keep(ws, { onion: null });
  }

  onionSay(ws, nick, m) {
    const alias = ws.deserializeAttachment()?.onion;
    if (!alias) return "gone";
    if (this.hub.over(this.onionRate, nick.toLowerCase(), ONION_PER_10S)) return "wait";
    const text = this.h.written(m.text, ONION_TEXT);
    if (text) this.shout(alias, text);
  }
}

/** The "op" of a "dark" frame, and the method that serves it. */
const OPS = {
  cashout: "cashout", vpn: "vpn", burner: "burner", arm: "arm",
  job_post: "jobPost", job_take: "jobTake", job_report: "jobReport", job_close: "jobClose",
  lot_post: "lotPost", lot_buy: "lotBuy", lot_close: "lotClose",
  verdict: "verdict", scan: "scan", grant: "grant",
  onion_join: "onionJoin", onion_leave: "onionLeave", onion_say: "onionSay",
};
