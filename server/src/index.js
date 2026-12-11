// UPhone relay: chats, groups and calls between players of the UPhone mod.
// One Durable Object ("Hub") holds every connection and an SQLite database of users, chats and messages.
// Protocol: JSON text frames over a WebSocket at /ws. Every frame has a type field "t".
// Binary frames are the voice and pictures of a connected call: passed to the other end, stored nowhere.
// Those that start with 4 are the music of a phone, passed to the players it said are nearby.
import { DurableObject } from "cloudflare:workers";

const PROTOCOL = 1;
const NICK = /^[A-Za-z0-9_]{1,16}$/;
// The type matters: a number passes the pattern too, and then breaks every list of names it gets into.
const isNick = (x) => typeof x === "string" && NICK.test(x);
const MAX_TEXT = 1000;
const MAX_GROUP = 50;
const MAX_NAME = 32;
const HISTORY_PAGE = 50;
const RATE_PER_10S = 30; // frames a connection may send in ten seconds
const IDEAS_PER_DAY = 5;
const MAX_IDEA = 500;
const MAX_SHARE = 50; // friends one position goes to
const IDEA_STATUSES = ["new", "accepted", "done", "declined"];
const MAX_FRAME = 8_000; // characters of a JSON frame, except an upload
const MAX_UPLOAD_FRAME = 500_000;
const MAX_MEDIA = 330_000; // bytes of one photo or voice message (30 s of voice is 240 KB)
const MEDIA_PER_DAY = 100;
const MEDIA_KEEP_MS = 60 * 86_400_000; // photos and voice messages are deleted after two months
// Past these the oldest go: the free database holds 1 GB, and a full one stops the messages for everyone.
const MEDIA_BYTES_PER_NICK = 30_000_000;
const MEDIA_BYTES_IN_ALL = 500_000_000;
const MAX_CALL_FRAME = 65_536;
const CALL_FRAMES_PER_10S = 600; // voice is 250, pictures 80
const CALL_BYTES_PER_10S = 5_000_000;
// Cases ("c" + number) and charms ("h" + number) sold for the game money of NeftGames; the rest are free.
// The seller's phone reports the money it saw, and only theirs is believed (a nick is held by its phone's key).
const SELLER = "uzik";
// Plain colours are cheap, drawn designs cost more, the hand-made ones more still; c22 is a case with the buyer's own picture.
const PRICES = { h3: 150, h4: 150, h5: 150, h6: 150 };
for (const i of [3, 4, 5]) PRICES["c" + i] = 100; // red, sky, clear
for (const i of [6, 7, 8, 10, 11, 12]) PRICES["c" + i] = 250; // carbon, hearts, camo, leather, wood, marble
for (const i of [9, 13, 14, 15, 16, 17]) PRICES["c" + i] = 350; // galaxy, neon, diamond, nether, sakura, glitter
for (const i of [18, 19, 20, 21]) PRICES["c" + i] = 400; // denim, chhoko, flames
const CUSTOM_CASE = "c22";
PRICES[CUSTOM_CASE] = 500;
for (let i = 7; i <= 14; i++) PRICES["h" + i] = 150;
// Phones ("p" + model): UPhone 18, UPhone Duo, Samsuzh Flip; the first four models are free.
Object.assign(PRICES, { p4: 750, p5: 1500, p6: 1000 });
// Phone numbers: everyone gets a random one of eight digits, and the nine made of one digit are sold ("n" + number),
// one owner each. The seller makes further ones of any length.
const DIGITS = 8;
const COOL = [1, 2, 3, 4, 5, 6, 7, 8, 9].map((d) => String(d).repeat(DIGITS));
const NUMBER = /^\d{1,15}$/;
// A phone from before the numbers grew reads a payment for seven digits only; one that reads more says so at login.
const OLD_DIGITS = 7;
const OLD_COOL = /^n([1-9])\1{6}$/; // a cool number as it was paid for then
const ONE_DIGIT = /^(\d)\1{7}$/; // never handed out at random
for (const num of COOL) PRICES["n" + num] = 750;
const RESERVE_MS = 10 * 60_000; // a number being bought is held for its buyer this long
const RENEW_MS = 30 * 60_000; // after that the same buyer gets a new hold only this long after the last one began
// Players also sell their own numbers: the buyer pays the owner, whose phone reports the money.
const MARKET_PRICE = 500;
const MARKET_ITEM = /^m\d{1,15}$/; // "m" + the number
const MARKET_HOLD_MS = 2 * 60_000; // the money is sent at once, so a short hold is enough
const WANT_MS = 86_400_000; // how long after asking to buy a reported payment still moves the number
// Music a phone plays aloud, for those standing near.
const MAX_LISTENERS = 20;
const MAX_MUSIC_FRAME = 1025; // the 4 and a block of up to 1 KB
const MUSIC_FRAMES_PER_10S = 400; // 25 a second, with room to spare
const MUSIC_PER_10S = 20; // lists of listeners, one every two seconds
// Games for two (sea battle): moves go from one phone to the other, and the relay keeps nothing of them.
const GAME_OPS = ["invite", "accept", "decline", "busy", "leave", "resign", "state", "shot", "result"];
const GAME_ID = /^[A-Za-z0-9-]{1,40}$/;
const GAME_PER_10S = 60; // a shot, its answer and a sign of life every five seconds
// A table for a few: card games and shared lists. The relay hands each frame to the others named and keeps nothing.
const TABLE_APPS = ["durak", "uno", "list"];
const TABLE_SEATS = 3; // the others at a table of four
const TABLE_PER_10S = 150; // moves, signs of life and a whole list sent again
const MAX_TABLE = 6_000; // characters of what one phone tells the others
// The seller changes prices, takes cases out of the shop, makes numbers to sell and approves players' own cases.
const PERSONAL = "c23"; // a case with a picture the seller approved for one player; nobody else is shown it
const SHOP_ITEM = /^[chp]\d{1,2}$/;
const FREE_ITEMS = ["c1", "c2", "h1", "h2"]; // not in PRICES, but the seller may price or remove them too
const listed = (item) => Object.hasOwn(PRICES, item) || FREE_ITEMS.includes(item);
const MAX_PRICE = 1_000_000;
const MAX_EXTRA_NUMBERS = 50;
const MAX_ASKS = 40; // personal cases waiting for the seller
const isPrice = (x) => Number.isInteger(x) && x >= 0 && x <= MAX_PRICE;
const MAX_ORDERS = 300;
const MAX_BLOCKS = 200;
const MAX_ROOM = 8; // players in one group call
const MAX_AVATAR = 40_000; // bytes of a profile picture
const MAX_AVATAR_FRAME = 60_000;
const SIDE_PER_10S = 60; // avatar requests and group calls, so that a long list of faces holds up no message
// The photo feed: everyone sees the latest posts. Its photos are no bigger than those of the chats (MAX_MEDIA).
const FEED_PAGE = 10;
const FEED_KEEP = 300; // newest posts kept; older ones go with their photos and likes
const FEED_PER_HOUR = 5; // posts of one player
const FEED_ALL_PER_HOUR = 30; // posts of all players together, so that many names cannot push the others out
const FEED_TEXT = 140;
const FEED_PER_10S = 60; // its pages, likes and photos, counted apart so that scrolling holds up no message
const FEED_TYPES = ["feed", "feed_post", "feed_like", "feed_delete"];
// The marketplace (frames "market..."): listings and auctions everyone sees, and reviews after a deal. The relay holds no
// money and no items: the two settle in their chat. (Named "bazaar" here: MARKET_* are the numbers sold by owners.)
const BAZAAR_PAGE = 10;
const BAZAAR_TITLE = 40;
const BAZAAR_TEXT = 200;
const BAZAAR_REVIEW = 140;
const BAZAAR_MAX_SUM = 100_000_000;
const BAZAAR_HOURS = [1, 6, 24]; // how long an auction may run
const BAZAAR_OPEN = 5; // open listings of one player
const BAZAAR_ALL_OPEN = 300;
const BAZAAR_PER_HOUR = 5; // new listings of one player
const BAZAAR_ALL_PER_HOUR = 40;
const BAZAAR_BIDS_PER_HOUR = 60; // bids of one player
const BAZAAR_SALE_MS = 7 * 86_400_000; // a sale nobody closed ends by itself
const BAZAAR_OFFERS_PER_HOUR = 10; // buyers one player may name: each of them is told
const BAZAAR_KEEP_MS = 30 * 86_400_000; // finished listings are kept this long
const BAZAAR_DONE_KEEP = 500;
const BAZAAR_REVIEWS_KEEP = 3000;
const BAZAAR_NEWS = 20;
const BAZAAR_ITEM_ID = /^[a-z0-9_.-]{1,32}:[a-z0-9_./-]{1,64}$/; // the item held when posting, for its icon
const BAZAAR_PER_10S = 40; // counted apart, like the feed
const BAZAAR_TYPES = ["market", "market_get", "market_post", "market_bid", "market_sold", "market_delete", "market_review",
  "market_review_delete", "market_seller", "market_news", "market_answer"];
const isSum = (x) => Number.isInteger(x) && x >= 1 && x <= BAZAAR_MAX_SUM;
/** What a stranger wrote, without colour codes or marks that turn the writing around; line breaks stay if asked. */
const written = (x, max, lines = false) => (typeof x === "string" ? x : "")
  .replace(/[\u0000-\u0009\u000b-\u001f\u007f§\u2028-\u202e\u2066-\u2069]/g, " ")
  .replace(/\n\s*/g, lines ? "\n" : " ").trim().slice(0, max);

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/ws") {
      if (request.headers.get("Upgrade") !== "websocket") return new Response("Expected a WebSocket", { status: 426 });
      const hub = env.HUB.get(env.HUB.idFromName("main"));
      return hub.fetch(request);
    }
    if (url.pathname === "/admin" || url.pathname === "/admin/reply" || url.pathname === "/admin/ideas.json") {
      if (!env.ADMIN_KEY) return new Response("Not found", { status: 404 });
      return env.HUB.get(env.HUB.idFromName("main")).fetch(request);
    }
    if (url.pathname === "/") return new Response("UPhone relay is running. Protocol " + PROTOCOL + "\n");
    return new Response("Not found", { status: 404 });
  },
};

async function sha256(text) {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(bytes)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function toBase64(buffer) {
  const bytes = new Uint8Array(buffer);
  let s = "";
  for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(s);
}

function fromBase64(text) {
  const s = atob(text);
  const out = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
  return out;
}

/** A stored message as the phones get it. */
function messageJson(r) {
  const m = { id: r.id, from: r.sender, text: r.text, ts: r.ts };
  if (r.media) m.media = JSON.parse(r.media);
  return m;
}

function dmId(a, b) {
  return "d:" + [a.toLowerCase(), b.toLowerCase()].sort().join("|");
}

export class Hub extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.rate = new Map(); // ws -> {start, count}; lost on hibernation, which is fine
    this.sideRate = new Map();
    this.callRate = new Map(); // ws -> {start, count, bytes}
    this.musicRate = new Map();
    this.musicFrameRate = new Map();
    this.gameRate = new Map();
    this.tableRate = new Map();
    this.feedRate = new Map();
    this.bazaarRate = new Map();
    this.blockCache = new Map(); // owner -> Set of the nicks they blocked
    ctx.blockConcurrencyWhile(async () => {
      this.sql.exec(`
        CREATE TABLE IF NOT EXISTS users (nick TEXT PRIMARY KEY COLLATE NOCASE, token_hash TEXT NOT NULL, created INTEGER, last_seen INTEGER);
        CREATE TABLE IF NOT EXISTS chats (id TEXT PRIMARY KEY, kind TEXT NOT NULL, name TEXT, owner TEXT, created INTEGER, last_ts INTEGER);
        CREATE TABLE IF NOT EXISTS members (chat TEXT NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, read_id INTEGER DEFAULT 0, PRIMARY KEY (chat, nick));
        CREATE INDEX IF NOT EXISTS members_nick ON members (nick);
        CREATE TABLE IF NOT EXISTS messages (id INTEGER PRIMARY KEY AUTOINCREMENT, chat TEXT NOT NULL, sender TEXT NOT NULL, text TEXT NOT NULL, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS messages_chat ON messages (chat, id);
        CREATE TABLE IF NOT EXISTS ideas (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, text TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'new', reply TEXT, ts INTEGER NOT NULL, reply_ts INTEGER);
        CREATE INDEX IF NOT EXISTS ideas_nick ON ideas (nick, id);
        CREATE TABLE IF NOT EXISTS media (id TEXT PRIMARY KEY, chat TEXT NOT NULL, sender TEXT NOT NULL COLLATE NOCASE, data BLOB NOT NULL, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS media_sender ON media (sender, ts);
        CREATE TABLE IF NOT EXISTS blocks (owner TEXT NOT NULL COLLATE NOCASE, nick TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (owner, nick));
        CREATE INDEX IF NOT EXISTS blocks_nick ON blocks (nick);
        CREATE TABLE IF NOT EXISTS unlocks (nick TEXT NOT NULL COLLATE NOCASE, item TEXT NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY (nick, item));
        CREATE TABLE IF NOT EXISTS orders (nick TEXT NOT NULL COLLATE NOCASE, item TEXT NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY (nick, item));
        CREATE TABLE IF NOT EXISTS avatars (nick TEXT PRIMARY KEY COLLATE NOCASE, data BLOB NOT NULL, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS cases (nick TEXT PRIMARY KEY COLLATE NOCASE, data BLOB NOT NULL, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS sales (nick TEXT PRIMARY KEY COLLATE NOCASE, num TEXT NOT NULL, buyer TEXT COLLATE NOCASE, ts INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS wants (buyer TEXT NOT NULL COLLATE NOCASE, num TEXT NOT NULL, owner TEXT NOT NULL COLLATE NOCASE, ts INTEGER NOT NULL, done TEXT, PRIMARY KEY (buyer, num, owner));
        CREATE TABLE IF NOT EXISTS numbers (num TEXT PRIMARY KEY, nick TEXT NOT NULL COLLATE NOCASE UNIQUE, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS refunds (nick TEXT NOT NULL COLLATE NOCASE, item TEXT NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY (nick, item));
        CREATE TABLE IF NOT EXISTS prices (item TEXT PRIMARY KEY, price INTEGER);
        CREATE TABLE IF NOT EXISTS gone (item TEXT PRIMARY KEY);
        CREATE TABLE IF NOT EXISTS extra_numbers (num TEXT PRIMARY KEY, price INTEGER NOT NULL, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS personal (nick TEXT PRIMARY KEY COLLATE NOCASE, ask BLOB, ask_ts INTEGER, declined INTEGER NOT NULL DEFAULT 0, data BLOB, price INTEGER, ts INTEGER);
        CREATE TABLE IF NOT EXISTS feed (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, text TEXT NOT NULL, photo TEXT NOT NULL, data BLOB NOT NULL, w INTEGER, h INTEGER, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS feed_photo ON feed (photo);
        CREATE TABLE IF NOT EXISTS feed_likes (post INTEGER NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (post, nick));
        CREATE TABLE IF NOT EXISTS feed_log (nick TEXT NOT NULL COLLATE NOCASE, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS feed_log_nick ON feed_log (nick);
        CREATE TABLE IF NOT EXISTS market (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, title TEXT NOT NULL, text TEXT NOT NULL, price INTEGER NOT NULL, item TEXT NOT NULL, ends INTEGER NOT NULL DEFAULT 0, bid INTEGER NOT NULL DEFAULT 0, bidder TEXT COLLATE NOCASE, bids INTEGER NOT NULL DEFAULT 0, buyer TEXT COLLATE NOCASE, done INTEGER NOT NULL DEFAULT 0, told INTEGER NOT NULL DEFAULT 0, gone INTEGER NOT NULL DEFAULT 0, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS market_open ON market (done, ends);
        CREATE TABLE IF NOT EXISTS market_reviews (listing INTEGER PRIMARY KEY, seller TEXT NOT NULL COLLATE NOCASE, buyer TEXT NOT NULL COLLATE NOCASE, stars INTEGER NOT NULL, text TEXT NOT NULL, gone INTEGER NOT NULL DEFAULT 0, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS market_reviews_seller ON market_reviews (seller, listing);
        CREATE TABLE IF NOT EXISTS market_log (nick TEXT NOT NULL COLLATE NOCASE, kind TEXT NOT NULL, ts INTEGER NOT NULL);
      `);
      try {
        // Whom the seller of a plain sale named as its buyer, until that player says yes or no.
        this.sql.exec("ALTER TABLE market ADD COLUMN offer TEXT COLLATE NOCASE");
      } catch {
        // already there
      }
      try {
        // What the buyer was asked to pay when they pressed the button.
        this.sql.exec("ALTER TABLE orders ADD COLUMN price INTEGER");
      } catch {
        // already there
      }
      try {
        this.sql.exec("ALTER TABLE messages ADD COLUMN media TEXT");
      } catch {
        // already there
      }
      try {
        // Who owes the money back; empty for the shop's seller.
        this.sql.exec("ALTER TABLE refunds ADD COLUMN payee TEXT COLLATE NOCASE");
      } catch {
        // already there
      }
      try {
        // How long a number the phone of the last login reads; empty for an old one.
        this.sql.exec("ALTER TABLE users ADD COLUMN digits INTEGER");
      } catch {
        // already there
      }
      try {
        // The phone of the last login reads payments for phone models; empty for an old one.
        this.sql.exec("ALTER TABLE users ADD COLUMN phones INTEGER");
      } catch {
        // already there
      }
      // Numbers grew from seven digits to eight. Every number handed out before keeps its look and gets its last digit
      // once more, which keeps them all different; the ones the seller made stay as they were typed.
      this.sql.exec("CREATE TABLE IF NOT EXISTS done (k TEXT PRIMARY KEY)");
      if (!this.sql.exec("SELECT 1 FROM done WHERE k = 'eight-digits'").toArray().length) {
        ctx.storage.transactionSync(() => {
          const made = "SELECT num FROM extra_numbers";
          this.sql.exec(`UPDATE numbers SET num = num || substr(num, -1) WHERE length(num) = 7 AND num NOT IN (${made})`);
          this.sql.exec(`UPDATE orders SET item = item || substr(item, -1)
            WHERE item LIKE 'n%' AND length(item) = 8 AND substr(item, 2) NOT IN (${made})`);
          // An old phone does not see a payment for a long number, so a listing is made again from an updated one.
          this.sql.exec("DELETE FROM sales");
          this.sql.exec("INSERT INTO done (k) VALUES ('eight-digits')");
        });
      }
    });
    // Keep-alive pings are answered without waking the object, so idle phones cost nothing.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  async fetch(request) {
    const url = new URL(request.url);
    if (url.pathname.startsWith("/admin")) return this.admin(request, url);
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({ nick: null });
    return new Response(null, { status: 101, webSocket: client });
  }

  // ---- connections ----

  nickOf(ws) {
    return ws.deserializeAttachment()?.nick ?? null;
  }

  /** Changes some of what is remembered about a connection. */
  keep(ws, patch) {
    ws.serializeAttachment({ ...ws.deserializeAttachment(), ...patch });
  }

  /** Forgets that this connection is ringing or talking with {@code them}. */
  hangUp(ws, them) {
    const a = ws.deserializeAttachment();
    if (a?.ringing === them) this.keep(ws, { ringing: null });
    if (a?.peer === them) this.keep(ws, { peer: null });
  }

  sockets(nick) {
    const key = nick.toLowerCase();
    return this.ctx.getWebSockets().filter((ws) => (this.nickOf(ws) ?? "").toLowerCase() === key);
  }

  /** False when it could not be sent. */
  send(ws, obj) {
    try {
      ws.send(JSON.stringify(obj));
      return true;
    } catch {
      return false; // closed socket; the close handler cleans up
    }
  }

  sendTo(nick, obj) {
    for (const ws of this.sockets(nick)) this.send(ws, obj);
  }

  onlineNicks() {
    const seen = new Map();
    for (const ws of this.ctx.getWebSockets()) {
      const n = this.nickOf(ws);
      if (n) seen.set(n.toLowerCase(), n);
    }
    return [...seen.values()];
  }

  /** Nicks whose phone is out right now; other players draw it in their hand. */
  phoneNicks() {
    return this.phoneList().nicks;
  }

  /** Who has a phone out, and which make and colour (make * 10 + colour) to draw. */
  phoneList() {
    const out = new Map();
    const looks = {};
    const styles = {};
    const ears = [];
    for (const ws of this.ctx.getWebSockets()) {
      const a = ws.deserializeAttachment();
      if (a?.nick && a.phone) {
        out.set(a.nick.toLowerCase(), a.nick);
        looks[a.nick.toLowerCase()] = a.look ?? 0;
        styles[a.nick.toLowerCase()] = a.style ?? 0;
        if (a.ear) ears.push(a.nick.toLowerCase());
      }
    }
    return { nicks: [...out.values()], looks, styles, ears };
  }

  pushPhones() {
    const msg = { t: "phones", ...this.phoneList() };
    for (const s of this.ctx.getWebSockets()) if (this.nickOf(s)) this.send(s, msg);
  }

  setPhone(ws, nick, m) {
    const asked = Number.isInteger(m.m) && m.m >= 0 && m.m < 7 ? m.m : 0;
    const color = Number.isInteger(m.c) && m.c >= 0 && m.c < 6 ? m.c : 0;
    // Case and charm. The limit is generous so that new ones need no new relay.
    const part = (n) => (Number.isInteger(n) && n >= 0 && n < 100 ? n : 0);
    // Others are not shown what was never paid for.
    const have = new Set(this.owned(nick));
    const gone = new Set(this.gone());
    const seller = nick.toLowerCase() === SELLER;
    // A personal case is its owner's alone: others see a bare phone.
    const worn = (kind, n) => {
      const item = kind + n;
      if (item === PERSONAL) return 0;
      if (have.has(item)) return n;
      if (gone.has(item)) return 0;
      return seller || !this.priceOf(item, nick) ? n : 0;
    };
    const make = worn("p", asked); // a model that was not paid for is shown as the first one
    this.keep(ws, { nick, phone: m.on === true, look: make * 10 + color + (m.s === true ? 100 : 0), ear: m.e === true,
      style: worn("c", part(m.k)) * 100 + worn("h", part(m.h)) });
    this.pushPhones();
  }

  /**
   * Call signalling is forwarded; the phones keep the call state themselves. The relay only remembers which two
   * connections have accepted each other, so that nobody else can be sent voice or pictures.
   */
  call(ws, nick, m) {
    const to = typeof m.to === "string" ? m.to : "";
    if (!isNick(to) || to.toLowerCase() === nick.toLowerCase()) return this.send(ws, { t: "error", code: "bad_call" });
    if (!["invite", "accept", "decline", "end"].includes(m.op)) return this.send(ws, { t: "error", code: "bad_call" });
    const there = this.sockets(to);
    // To someone they blocked, a phone looks switched off.
    if (there.length === 0 || (m.op === "invite" && this.hides(to, nick))) {
      if (m.op === "invite") this.send(ws, { t: "call", from: to, op: "unavailable" });
      return;
    }
    const me = nick.toLowerCase(), them = to.toLowerCase();
    if (m.op === "invite" || m.op === "accept") this.leaveRoom(ws);
    if (m.op === "invite") {
      this.keep(ws, { ringing: them, peer: null });
    } else if (m.op === "accept") {
      const caller = there.find((s) => s.deserializeAttachment()?.ringing === me);
      if (caller) {
        this.keep(caller, { ringing: null, peer: me });
        this.keep(ws, { ringing: null, peer: them });
      }
    } else {
      this.hangUp(ws, them);
      for (const s of there) this.hangUp(s, me);
    }
    const msg = { t: "call", from: nick, op: m.op, video: m.video === true };
    for (const s of there) this.send(s, msg);
  }

  // ---- games for two ----

  /** A move of a game, handed to the other player's phone; the phones keep the game themselves. */
  game(ws, nick, m) {
    const to = typeof m.to === "string" ? m.to : "";
    const id = typeof m.id === "string" && GAME_ID.test(m.id) ? m.id : "";
    if (!isNick(to) || to.toLowerCase() === nick.toLowerCase() || !id || !GAME_OPS.includes(m.op)) {
      return this.send(ws, { t: "error", code: "bad_game" });
    }
    const there = this.sockets(to);
    // To someone they blocked, a phone looks switched off.
    if (there.length === 0 || this.hides(to, nick)) return this.send(ws, { t: "game", from: to, id, op: "unavailable" });
    const msg = { t: "game", from: nick, id, op: m.op };
    const whole = (v, max) => Number.isInteger(v) && v >= 0 && v <= max;
    if (whole(m.r, 10_000)) msg.r = m.r; // which game in a row
    if (whole(m.n, 100)) msg.n = m.n; // which shot
    if (whole(m.cell, 99)) msg.cell = m.cell;
    if (whole(m.res, 2)) msg.res = m.res; // miss, hit, sunk
    if (Array.isArray(m.ship) && m.ship.length <= 4 && m.ship.every((c) => whole(c, 99))) msg.ship = m.ship;
    if (m.ready === true) msg.ready = true;
    if (m.again === true) msg.again = true;
    for (const s of there) this.send(s, msg);
  }

  /** What one phone at a table tells the others; the phones make sense of it themselves. */
  table(ws, nick, m) {
    const named = (Array.isArray(m.to) ? m.to : []).filter((x) => isNick(x) && x.toLowerCase() !== nick.toLowerCase());
    const to = [...new Map(named.map((x) => [x.toLowerCase(), x])).values()].slice(0, TABLE_SEATS); // each player once
    const id = typeof m.id === "string" && GAME_ID.test(m.id) ? m.id : "";
    if (!to.length || !id || !TABLE_APPS.includes(m.app) || typeof m.data !== "string" || m.data.length > MAX_TABLE) {
      return this.send(ws, { t: "error", code: "bad_table" });
    }
    for (const name of to) {
      const there = this.sockets(name);
      // To someone they blocked, a phone looks switched off.
      if (there.length === 0 || this.hides(name, nick)) this.send(ws, { t: "table", from: name, app: m.app, id, off: true });
      else for (const s of there) this.send(s, { t: "table", from: nick, app: m.app, id, data: m.data });
    }
  }

  // ---- group calls: a room per group chat, voice only ----

  roomNicks(chat) {
    const seen = new Map();
    for (const ws of this.ctx.getWebSockets()) {
      const a = ws.deserializeAttachment();
      if (a?.nick && a.room === chat) seen.set(a.nick.toLowerCase(), a.nick);
    }
    return [...seen.values()];
  }

  /** Tells the group who is in its call; nobody is shown someone who blocked them. */
  pushRoom(chat) {
    const inside = this.roomNicks(chat);
    for (const r of this.sql.exec("SELECT nick FROM members WHERE chat = ?", chat).toArray()) {
      this.sendTo(r.nick, { t: "group_call", op: "state", chat, nicks: this.onlineFor(r.nick, inside) });
    }
  }

  leaveRoom(ws) {
    const room = ws.deserializeAttachment()?.room;
    if (!room) return;
    this.keep(ws, { room: null });
    this.pushRoom(room);
  }

  groupCall(ws, nick, m) {
    const chat = typeof m.chat === "string" ? m.chat : "";
    if (m.op === "leave") {
      if (ws.deserializeAttachment()?.room === chat) this.leaveRoom(ws);
      return;
    }
    if (m.op !== "join") return this.send(ws, { t: "error", code: "bad_call" });
    const c = this.sql.exec("SELECT kind FROM chats WHERE id = ?", chat).toArray()[0];
    if (!c || c.kind !== "group" || !this.isMember(chat, nick)) return this.send(ws, { t: "error", code: "no_chat" });
    const inside = this.roomNicks(chat);
    const me = nick.toLowerCase();
    if (inside.length >= MAX_ROOM && !inside.some((x) => x.toLowerCase() === me)) {
      return this.send(ws, { t: "group_call", op: "full", chat });
    }
    this.leaveRoom(ws);
    this.keep(ws, { room: chat, ringing: null, peer: null });
    this.pushRoom(chat);
    if (inside.length) return;
    // The first one in rings the others.
    for (const r of this.sql.exec("SELECT nick FROM members WHERE chat = ?", chat).toArray()) {
      if (r.nick.toLowerCase() === me || this.hides(r.nick, nick) || this.hides(nick, r.nick)) continue;
      this.sendTo(r.nick, { t: "group_call", op: "ring", chat, from: nick });
    }
  }

  /** Voice of a group call, passed to the others with the speaker's name in front. */
  roomFrame(ws, a, data) {
    const bytes = new Uint8Array(data);
    if (bytes[0] !== 1) return; // voice only
    const name = new TextEncoder().encode(a.nick);
    const out = new Uint8Array(2 + name.length + bytes.length);
    out.set([3, name.length]);
    out.set(name, 2);
    out.set(bytes, 2 + name.length);
    const me = a.nick.toLowerCase();
    const blocked = this.blockedBy(a.nick);
    for (const s of this.ctx.getWebSockets()) {
      const b = s.deserializeAttachment();
      if (s === ws || !b?.nick || b.room !== a.room) continue;
      const them = b.nick.toLowerCase();
      if (them === me || blocked.has(them)) continue;
      try {
        s.send(out);
      } catch {
        // closed socket
      }
    }
  }

  // ---- the shop ----

  /** What an item costs that player, or undefined when there is no such item (for them). */
  priceOf(item, nick) {
    if (typeof item !== "string") return undefined;
    if (item === PERSONAL) {
      const row = this.sql.exec("SELECT price FROM personal WHERE nick = ? AND data IS NOT NULL", nick).toArray()[0];
      return row?.price ?? undefined;
    }
    if (item[0] === "n") {
      const extra = this.sql.exec("SELECT price FROM extra_numbers WHERE num = ?", item.slice(1)).toArray()[0];
      if (extra) return extra.price;
      return Object.hasOwn(PRICES, item) ? PRICES[item] : undefined;
    }
    const set = this.sql.exec("SELECT price FROM prices WHERE item = ?", item).toArray()[0];
    if (set) return set.price;
    if (Object.hasOwn(PRICES, item)) return PRICES[item];
    return FREE_ITEMS.includes(item) ? 0 : undefined;
  }

  /** What the waiting order of that player was made at; a personal one only while it is for the approved picture. */
  orderPrice(buyer, item) {
    const row = this.sql.exec("SELECT price, ts FROM orders WHERE nick = ? AND item = ?", buyer, item).toArray()[0];
    // An old price holds for a day: long enough for a late report, not for waiting out a price rise.
    if (!row || row.price === null || row.ts < Date.now() - WANT_MS) return undefined;
    if (item === PERSONAL) {
      const mine = this.sql.exec("SELECT ts FROM personal WHERE nick = ?", buyer).toArray()[0];
      if (!mine || row.ts < mine.ts) return undefined;
    }
    return row.price;
  }

  /** Cases and charms the seller took out of the shop; whoever bought one keeps it. */
  gone() {
    return this.sql.exec("SELECT item FROM gone").toArray().map((r) => r.item);
  }

  coolList() {
    return [...COOL, ...this.sql.exec("SELECT num FROM extra_numbers ORDER BY ts").toArray().map((r) => r.num)];
  }

  /** Prices as this player pays them, what is gone, and the state of the personal case. */
  shopFor(nick) {
    const shop = { ...PRICES };
    for (const r of this.sql.exec("SELECT item, price FROM prices")) shop[r.item] = r.price;
    const extra = [];
    for (const r of this.sql.exec("SELECT num, price FROM extra_numbers ORDER BY ts")) {
      shop["n" + r.num] = r.price;
      extra.push(r.num);
    }
    const row = this.sql.exec(
      "SELECT ask_ts, ask IS NOT NULL AS waiting, declined, ts, data IS NOT NULL AS ready, price FROM personal WHERE nick = ?",
      nick).toArray()[0];
    if (row?.ready) shop[PERSONAL] = row.price;
    const personal = { waiting: !!row?.waiting, declined: !!row?.declined, v: row?.ready ? row.ts : 0 };
    const gone = this.gone();
    // Money for a phone is lost on a seller's jar that cannot read it: none is sold until it can.
    if (!this.sql.exec("SELECT 1 FROM users WHERE nick = ? AND phones = 1", SELLER).toArray().length) {
      for (const item of ["p4", "p5", "p6"]) delete shop[item];
    }
    const out = { shop, gone, extra, personal };
    // A phone older than "gone" takes every priced item for sale: what is removed is left out for those without it.
    if (nick.toLowerCase() !== SELLER) {
      const have = new Set(this.owned(nick));
      for (const item of gone) if (!have.has(item)) delete shop[item];
    }
    if (nick.toLowerCase() === SELLER) {
      out.asks = this.sql.exec(
        "SELECT nick, ask_ts AS v, data IS NOT NULL AS had FROM personal WHERE ask IS NOT NULL ORDER BY ask_ts LIMIT ?", MAX_ASKS)
        .toArray().map((r) => ({ nick: r.nick, v: r.v, had: !!r.had }));
    }
    return out;
  }

  pushShop(only) {
    for (const ws of this.ctx.getWebSockets()) {
      const nick = this.nickOf(ws);
      if (nick && (!only || only.includes(nick.toLowerCase()))) this.send(ws, { t: "shop", ...this.shopFor(nick) });
    }
  }

  /** The seller's own changes to the shop: a price, a case taken out or put back, a number made or removed. */
  manage(ws, nick, m) {
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "error", code: "not_seller" });
    const fail = (code) => this.send(ws, { t: "shop_error", code });
    if (m.t === "price" || m.t === "hide") {
      // Only what the shop has built in; a personal case gets its price when it is approved.
      if (typeof m.item !== "string" || !SHOP_ITEM.test(m.item) || !listed(m.item)) return fail("item");
      if (m.t === "price") {
        if (!isPrice(m.price)) return fail("price");
        this.sql.exec("INSERT OR REPLACE INTO prices (item, price) VALUES (?, ?)", m.item, m.price);
      } else if (m.on === true) {
        this.sql.exec("INSERT OR IGNORE INTO gone (item) VALUES (?)", m.item);
      } else {
        this.sql.exec("DELETE FROM gone WHERE item = ?", m.item);
      }
      this.pushShop();
      this.pushOrders(nick);
      return;
    }
    const num = m.num;
    if (typeof num !== "string" || !NUMBER.test(num)) return fail("number");
    if (m.t === "number_add") {
      if (!isPrice(m.price) || m.price < 1) return fail("price");
      const have = this.sql.exec("SELECT 1 FROM extra_numbers WHERE num = ?", num).toArray().length > 0;
      // No new price while somebody's money may be on its way.
      if (have && this.sql.exec("SELECT 1 FROM orders WHERE item = ? AND ts > ? LIMIT 1", "n" + num, Date.now() - RESERVE_MS).toArray().length) {
        return fail("held");
      }
      if (!have) {
        if (COOL.includes(num) || this.ownerOf(num)) return fail("taken");
        if (this.coolList().length >= COOL.length + MAX_EXTRA_NUMBERS) return fail("full");
      }
      this.sql.exec("INSERT OR REPLACE INTO extra_numbers (num, price, ts) VALUES (?, ?, ?)", num, m.price, Date.now());
    } else {
      // Not while there is an order: a payment seen late must still find the number and its price.
      if (this.sql.exec("SELECT 1 FROM orders WHERE item = ? LIMIT 1", "n" + num).toArray().length) return fail("held");
      this.sql.exec("DELETE FROM extra_numbers WHERE num = ?", num);
    }
    this.pushShop();
    this.pushNumbers();
    this.pushOrders(nick);
  }

  /** A player sends a picture for a case of their own, or takes the request back. */
  askPersonal(ws, nick, m) {
    if (typeof m.data !== "string") return this.send(ws, { t: "error", code: "bad_media" });
    if (m.data) {
      let bytes;
      try {
        bytes = fromBase64(m.data);
      } catch {
        return this.send(ws, { t: "error", code: "bad_media" });
      }
      if (bytes.length > MAX_AVATAR || bytes[0] !== 0xff || bytes[1] !== 0xd8) return this.send(ws, { t: "error", code: "bad_media" });
      const waiting = this.sql.exec("SELECT COUNT(*) AS n FROM personal WHERE ask IS NOT NULL AND nick <> ?", nick).one().n;
      if (waiting >= MAX_ASKS) return this.send(ws, { t: "shop_error", code: "full" });
      // The approved picture, if there is one, stays until the new one is approved.
      this.sql.exec(`INSERT INTO personal (nick, ask, ask_ts) VALUES (?, ?, ?)
        ON CONFLICT (nick) DO UPDATE SET ask = excluded.ask, ask_ts = excluded.ask_ts, declined = 0`, nick, bytes.buffer, Date.now());
    } else {
      this.sql.exec("UPDATE personal SET ask = NULL, declined = 0 WHERE nick = ?", nick);
    }
    this.pushShop([nick.toLowerCase(), SELLER]);
  }

  /** The seller approves a waiting picture at a price, or turns it down. */
  answerPersonal(ws, nick, m) {
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "error", code: "not_seller" });
    if (!isNick(m.nick)) return this.send(ws, { t: "error", code: "bad_nick" });
    const row = this.sql.exec("SELECT ask_ts FROM personal WHERE nick = ? AND ask IS NOT NULL", m.nick).toArray()[0];
    // The picture answered must be the one that was seen.
    if (!row || row.ask_ts !== m.v) return this.pushShop([SELLER]);
    if (m.ok === true) {
      if (!isPrice(m.price)) return this.send(ws, { t: "shop_error", code: "price" });
      this.sql.exec("UPDATE personal SET data = ask, ask = NULL, declined = 0, price = ?, ts = ? WHERE nick = ?", m.price, Date.now(), m.nick);
      // A new picture is a new purchase, unless it is free.
      this.sql.exec("DELETE FROM unlocks WHERE nick = ? AND item = ?", m.nick, PERSONAL);
      if (m.price === 0) this.unlock(m.nick, PERSONAL);
      else this.sendTo(m.nick, { t: "owned", items: this.owned(m.nick) });
    } else {
      this.sql.exec("UPDATE personal SET ask = NULL, declined = 1 WHERE nick = ?", m.nick);
    }
    this.pushShop([m.nick.toLowerCase(), SELLER]);
    this.pushOrders(m.nick);
    this.pushOrders(nick);
  }

  /** The approved picture for its owner; the seller also sees any player's, and the waiting one. */
  personalPicture(ws, nick, m) {
    if (!isNick(m.nick)) return this.send(ws, { t: "error", code: "bad_nick" });
    const seller = nick.toLowerCase() === SELLER;
    if (!seller && m.nick.toLowerCase() !== nick.toLowerCase()) return this.send(ws, { t: "error", code: "not_seller" });
    const ask = m.ask === true && seller;
    const row = this.sql.exec(
      ask ? "SELECT ask AS data, ask_ts AS v FROM personal WHERE nick = ?" : "SELECT data, ts AS v FROM personal WHERE nick = ?",
      m.nick).toArray()[0];
    this.send(ws, { t: "personal_data", nick: m.nick, ask, ...(row?.data ? { v: row.v, data: toBase64(row.data) } : { v: 0 }) });
  }

  owned(nick) {
    return this.sql.exec("SELECT item FROM unlocks WHERE nick = ?", nick).toArray().map((r) => r.item);
  }

  /** The seller sees every waiting purchase, a buyer their own. */
  ordersFor(nick) {
    const rows = nick.toLowerCase() === SELLER
      ? this.sql.exec("SELECT nick, item, price FROM orders ORDER BY ts LIMIT ?", MAX_ORDERS)
      // A personal order made for an earlier picture is not the buyer's any more: the new one is not paid for.
      : this.sql.exec(`SELECT nick, item, price FROM orders o WHERE nick = ? AND NOT (item = ? AND EXISTS
          (SELECT 1 FROM personal p WHERE p.nick = o.nick AND p.ts > o.ts)) ORDER BY ts`, nick, PERSONAL);
    return rows.toArray();
  }

  pushOrders(nick) {
    if (this.sockets(nick).length) this.sendTo(nick, { t: "orders", orders: this.ordersFor(nick) });
  }

  buy(ws, nick, m) {
    if (typeof m.item === "string" && MARKET_ITEM.test(m.item)) return this.buyMarket(ws, nick, m);
    const price = this.priceOf(m.item, nick);
    if (price === undefined) return this.send(ws, { t: "error", code: "bad_item" });
    if (m.item.startsWith("n")) return this.buyNumber(ws, nick, m.item);
    if (this.owned(nick).includes(m.item)) return this.send(ws, { t: "owned", items: this.owned(nick) });
    if (price === 0 || this.gone().includes(m.item)) return this.send(ws, { t: "error", code: "bad_item" });
    this.order(nick, m.item);
    this.pushOrders(nick);
    this.pushOrders(SELLER);
  }

  order(nick, item) {
    // One buyer cannot fill the list: there are only so many items.
    const count = this.sql.exec("SELECT COUNT(*) AS n FROM orders").one().n;
    // A number being paid for right now is never the one thrown out.
    if (count >= MAX_ORDERS) {
      this.sql.exec("DELETE FROM orders WHERE rowid = (SELECT rowid FROM orders WHERE NOT (item LIKE 'n%' AND ts > ?) ORDER BY ts LIMIT 1)",
        Date.now() - RESERVE_MS);
    }
    this.sql.exec("INSERT OR REPLACE INTO orders (nick, item, ts, price) VALUES (?, ?, ?, ?)", nick, item, Date.now(),
      this.priceOf(item, nick) ?? null);
  }

  unlock(buyer, item) {
    const fresh = !this.owned(buyer).includes(item);
    this.sql.exec("INSERT OR IGNORE INTO unlocks (nick, item, ts) VALUES (?, ?, ?)", buyer, item, Date.now());
    this.sql.exec("DELETE FROM orders WHERE nick = ? AND item = ?", buyer, item);
    this.sendTo(buyer, { t: "owned", items: this.owned(buyer), ...(fresh ? { fresh: item } : {}) });
    this.pushOrders(buyer);
    this.pushOrders(SELLER);
  }

  /** The seller only: money seen in the game ("paid"), or an order handed over or thrown away by hand. */
  selling(ws, nick, m) {
    if (typeof m.item === "string" && MARKET_ITEM.test(m.item)) {
      if (m.t === "paid") return this.sellMarket(ws, nick, m);
      if (m.t === "dismiss") { // the owner has paid the money back
        this.sql.exec("DELETE FROM refunds WHERE nick = ? AND item = ? AND payee = ?", String(m.nick), m.item, nick);
        return this.pushNumbers();
      }
    }
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "error", code: "not_seller" });
    const buyer = m.t === "paid" ? m.from : m.nick;
    if (!isNick(buyer ?? "") || typeof m.item !== "string" || !(SHOP_ITEM.test(m.item) || /^n\d{1,15}$/.test(m.item))) {
      return this.send(ws, { t: "error", code: "bad_item" });
    }
    // Money sent before the numbers grew still buys the cool one; the phone is answered with the item it reported.
    const item = m.t !== "dismiss" && OLD_COOL.test(m.item) && this.priceOf(m.item, buyer) === undefined
      ? m.item + m.item[1] : m.item;
    // A price raised after the button was pressed does not turn the money already sent into too little.
    const due = [this.priceOf(item, buyer), this.orderPrice(buyer, item)].filter((p) => p !== undefined);
    if (m.t === "dismiss") {
      this.sql.exec("DELETE FROM orders WHERE nick = ? AND item = ?", buyer, m.item);
      this.sql.exec("DELETE FROM refunds WHERE nick = ? AND item = ?", buyer, m.item);
      this.pushOrders(buyer);
      this.pushOrders(nick);
      if (m.item.startsWith("n")) this.pushNumbers();
      return;
    }
    if (due.length && (m.t === "grant" || (Number.isInteger(m.sum) && m.sum >= Math.min(...due)))) {
      if (item.startsWith("n")) this.sellNumber(ws, buyer, item, m.t === "paid");
      else this.unlock(buyer, item);
    }
    if (m.t === "paid") this.send(ws, { t: "paid_ok", from: buyer, item: m.item });
  }

  // ---- phone numbers ----

  numberOf(nick) {
    return this.sql.exec("SELECT num FROM numbers WHERE nick = ?", nick).toArray()[0]?.num ?? null;
  }

  ownerOf(num) {
    return this.sql.exec("SELECT nick FROM numbers WHERE num = ?", num).toArray()[0]?.nick ?? null;
  }

  /** A random number for a player who has none yet; it stays theirs until they buy another. */
  giveNumber(nick) {
    if (this.numberOf(nick)) return;
    for (let i = 0; i < 100; i++) {
      const num = String(crypto.getRandomValues(new Uint32Array(1))[0] % 100_000_000).padStart(DIGITS, "0");
      if (ONE_DIGIT.test(num) || this.ownerOf(num)) continue;
      if (this.sql.exec("SELECT 1 FROM extra_numbers WHERE num = ?", num).toArray().length) continue; // one the seller sells
      this.sql.exec("INSERT INTO numbers (num, nick, ts) VALUES (?, ?, ?)", num, nick, Date.now());
      return;
    }
  }

  /** Whether that player's phone would see the money for such a number. */
  reads(nick, num) {
    return num.length === OLD_DIGITS
      || this.sql.exec("SELECT 1 FROM users WHERE nick = ? AND digits = ?", nick, DIGITS).toArray().length > 0;
  }

  /** Who has which cool number, and which are held for somebody who is buying. */
  coolState() {
    const now = Date.now();
    const list = this.coolList();
    // In pieces: the database takes at most 100 values in one statement.
    const owners = new Map(list.length ? this.sql.exec(`SELECT num, nick FROM numbers WHERE num IN (${list.map(() => "?").join(",")})`, ...list)
      .toArray().map((r) => [r.num, r.nick.toLowerCase()]) : []);
    const holds = this.sql.exec("SELECT nick, item, ts FROM orders WHERE item LIKE 'n%' AND ts > ?", now - RESERVE_MS)
      .toArray().map((r) => ({ num: r.item.slice(1), nick: r.nick.toLowerCase(), ts: r.ts }));
    // A listing stands only while the number is still its lister's.
    const sales = this.sql.exec("SELECT s.num, s.nick, s.buyer, s.ts FROM sales s JOIN numbers n ON n.num = s.num AND n.nick = s.nick ORDER BY s.rowid DESC LIMIT 100").toArray();
    return { now, owners, holds, sales, list };
  }

  /** The player's own number, the cool ones as they see them, and money that has to go back. */
  numbersFor(nick, shared = this.coolState()) {
    const me = nick.toLowerCase();
    const cool = shared.list.map((num) => {
      const owner = shared.owners.get(num);
      if (owner) return { num, state: owner === me ? "mine" : "taken" };
      const ms = Math.max(0, ...shared.holds.filter((h) => h.num === num && h.nick !== me).map((h) => h.ts + RESERVE_MS - shared.now));
      return ms > 0 ? { num, state: "reserved", ms } : { num, state: "free" };
    });
    // Debts to this player and by them; the seller also sees all of the shop's.
    const refunds = this.sql.exec("SELECT nick, item, payee FROM refunds WHERE nick = ? OR payee = ? OR (? = 1 AND payee IS NULL) ORDER BY ts LIMIT 100",
      nick, nick, me === SELLER ? 1 : 0);
    const mine = this.numberOf(nick) ?? "";
    const selling = this.sql.exec("SELECT 1 FROM sales WHERE nick = ? AND num = ?", nick, mine).toArray().length > 0;
    const market = shared.sales.filter((s) => !this.hides(s.nick, nick)).map((s) => {
      const ms = s.buyer && s.buyer.toLowerCase() !== me ? Math.max(0, s.ts + MARKET_HOLD_MS - shared.now) : 0;
      return { num: s.num, nick: s.nick, ...(ms ? { ms } : {}) };
    });
    return { mine, cool, refunds: refunds.toArray(), selling, market };
  }

  pushNumbers() {
    const shared = this.coolState();
    for (const ws of this.ctx.getWebSockets()) {
      const nick = this.nickOf(ws);
      if (nick) this.send(ws, { t: "numbers", ...this.numbersFor(nick, shared) });
    }
  }

  /**
   * The phone sends the money only after "number_ok", so that nobody pays for a number that is gone or that someone
   * else is paying for right now. The order alone never makes a number anyone's: the first money seen does.
   */
  buyNumber(ws, nick, item) {
    const num = item.slice(1);
    const me = nick.toLowerCase();
    const owner = this.ownerOf(num);
    if (owner) {
      if (owner.toLowerCase() !== me) this.send(ws, { t: "number_taken", nick, item, paid: false });
      return this.send(ws, { t: "numbers", ...this.numbersFor(nick) });
    }
    if (me === SELLER) return this.sellNumber(ws, nick, item, false); // the shop is theirs
    // The money would go unseen: an old phone is told the number is busy, a newer one why.
    if (!this.reads(SELLER, num)) {
      this.send(ws, { t: "number_busy", item, old: true });
      return this.send(ws, { t: "numbers", ...this.numbersFor(nick) });
    }
    const now = Date.now();
    const held = this.sql.exec("SELECT 1 FROM orders WHERE item = ? AND ts > ? AND nick <> ? LIMIT 1", item, now - RESERVE_MS, nick).toArray();
    if (held.length) {
      this.send(ws, { t: "number_busy", item });
      return this.send(ws, { t: "numbers", ...this.numbersFor(nick) });
    }
    // "number_ok" only with a live hold. One that ran out is taken again after a while, so nobody sits on a number.
    const mine = this.sql.exec("SELECT ts FROM orders WHERE nick = ? AND item = ?", nick, item).toArray()[0];
    const live = mine !== undefined && mine.ts > now - RESERVE_MS;
    if (mine && !live && now - mine.ts < RENEW_MS) {
      this.send(ws, { t: "number_busy", item, wait: mine.ts + RENEW_MS - now });
      return this.send(ws, { t: "numbers", ...this.numbersFor(nick) });
    }
    // One number held at a time: any other goes back on sale.
    this.sql.exec("UPDATE orders SET ts = ? WHERE nick = ? AND item LIKE 'n%' AND item <> ? AND ts > ?",
      now - RESERVE_MS, nick, item, now - RESERVE_MS);
    if (!live) this.order(nick, item);
    this.send(ws, { t: "number_ok", item });
    this.pushOrders(nick);
    this.pushOrders(SELLER);
    this.pushNumbers();
  }

  /** The money was seen (or the seller handed it over): the number is the buyer's, unless somebody was faster. */
  sellNumber(ws, buyer, item, paid) {
    const num = item.slice(1);
    const owner = this.ownerOf(num);
    this.sql.exec("DELETE FROM orders WHERE nick = ? AND item = ?", buyer, item);
    if (!owner) {
      this.sql.exec("UPDATE wants SET ts = 0 WHERE buyer = ? AND done IS NULL", buyer); // asked for with the old number
      // One statement moves them over: the old number is free only once this one is theirs.
      if (this.numberOf(buyer)) this.sql.exec("UPDATE numbers SET num = ?, ts = ? WHERE nick = ?", num, Date.now(), buyer);
      else this.sql.exec("INSERT INTO numbers (num, nick, ts) VALUES (?, ?, ?)", num, buyer, Date.now());
      this.sendTo(buyer, { t: "number_bought", number: num });
    } else if (owner.toLowerCase() !== buyer.toLowerCase()) {
      if (paid) this.sql.exec("INSERT OR REPLACE INTO refunds (nick, item, ts) VALUES (?, ?, ?)", buyer, item, Date.now());
      const msg = { t: "number_taken", nick: buyer, item, paid };
      this.send(ws, msg);
      if (buyer.toLowerCase() !== this.nickOf(ws).toLowerCase()) this.sendTo(buyer, msg);
    }
    this.pushOrders(buyer);
    this.pushOrders(SELLER);
    this.pushNumbers();
  }

  // ---- numbers sold by their owners ----

  /** Puts the player's own number up for sale or takes it down; not while a buyer's money is on its way. */
  sell(ws, nick, m) {
    const num = this.numberOf(nick);
    if (!num) return;
    if (m.on === true && !this.reads(nick, num)) return this.pushNumbers();
    const row = this.sql.exec("SELECT buyer, ts FROM sales WHERE nick = ? AND num = ?", nick, num).toArray()[0];
    if (row?.buyer && row.ts > Date.now() - MARKET_HOLD_MS) this.send(ws, { t: "number_busy", item: "m" + num });
    else if (m.on === true) this.sql.exec("INSERT OR REPLACE INTO sales (nick, num) VALUES (?, ?)", nick, num);
    else this.sql.exec("DELETE FROM sales WHERE nick = ?", nick);
    this.pushNumbers();
  }

  /** Holds a player's number for a buyer; only after "number_ok" does the money go to the owner. */
  buyMarket(ws, nick, m) {
    const num = m.item.slice(1);
    const me = nick.toLowerCase();
    const owner = this.ownerOf(num);
    const row = owner && this.sql.exec("SELECT buyer, ts FROM sales WHERE nick = ? AND num = ?", owner, num).toArray()[0];
    // The owner must be the one the buyer is about to pay, and there to see the money.
    if (!row || owner.toLowerCase() !== String(m.to).toLowerCase() || owner.toLowerCase() === me
      || this.sockets(owner).length === 0 || !this.reads(owner, num) || this.hides(owner, nick)) {
      this.send(ws, { t: "number_taken", nick, item: m.item, paid: false });
      return this.send(ws, { t: "numbers", ...this.numbersFor(nick) });
    }
    const now = Date.now();
    const mine = row.buyer?.toLowerCase() === me;
    const live = row.ts > now - MARKET_HOLD_MS;
    // A hold that ran out is not taken again at once, so nobody keeps an owner from taking the number down.
    if (row.buyer && (mine ? !live && now - row.ts < RENEW_MS : live)) {
      this.send(ws, { t: "number_busy", item: m.item, ...(mine ? { wait: row.ts + RENEW_MS - now } : {}) });
      return this.send(ws, { t: "numbers", ...this.numbersFor(nick) });
    }
    // Only a buyer who asked can be given the number, whatever an owner's phone reports.
    this.sql.exec("INSERT OR REPLACE INTO wants (buyer, num, owner, ts) VALUES (?, ?, ?, ?)", nick, num, owner, now);
    this.sql.exec("UPDATE sales SET buyer = NULL WHERE buyer = ? AND num <> ?", nick, num); // one hold at a time
    if (!mine || !live) this.sql.exec("UPDATE sales SET buyer = ?, ts = ? WHERE nick = ?", nick, now, owner);
    this.send(ws, { t: "number_ok", item: m.item });
    this.pushNumbers();
  }

  /** The owner saw the money: the number goes to the buyer, and the owner gets a new random one. */
  sellMarket(ws, nick, m) {
    const buyer = m.from;
    const num = m.item.slice(1);
    if (!isNick(buyer ?? "") || buyer.toLowerCase() === nick.toLowerCase()) return this.send(ws, { t: "error", code: "bad_item" });
    if (Number.isInteger(m.sum) && m.sum >= MARKET_PRICE) {
      const listed = this.numberOf(nick) === num
        && this.sql.exec("SELECT 1 FROM sales WHERE nick = ? AND num = ?", nick, num).toArray().length > 0;
      const want = this.sql.exec("SELECT ts, done FROM wants WHERE buyer = ? AND num = ? AND owner = ?", buyer, num, nick).toArray()[0];
      const id = String(m.id ?? ""); // the same payment reported again carries the same id
      if (want && want.done === id) {
        // already seen to
      } else if (want && want.done === null && want.ts > Date.now() - WANT_MS && listed) {
        this.sql.exec("UPDATE wants SET done = ? WHERE buyer = ? AND num = ? AND owner = ?", id, buyer, num, nick);
        this.sql.exec("UPDATE wants SET ts = 0 WHERE buyer = ? AND done IS NULL", buyer);
        // A player has one number: the buyer's old one is let go first.
        this.sql.exec("DELETE FROM numbers WHERE nick = ?", buyer);
        this.sql.exec("UPDATE numbers SET nick = ?, ts = ? WHERE num = ?", buyer, Date.now(), num);
        this.sql.exec("DELETE FROM sales WHERE nick = ? OR nick = ?", nick, buyer);
        this.giveNumber(nick);
        this.sendTo(buyer, { t: "number_bought", number: num });
        this.sendTo(nick, { t: "number_sold", number: num, nick: buyer });
      } else {
        // Gone, taken down, paid twice or never asked for: the owner has money to give back. It is kept on both
        // phones only for a buyer who asked, so nobody can fill another's list with made-up debts.
        if (want) this.sql.exec("INSERT OR REPLACE INTO refunds (nick, item, ts, payee) VALUES (?, ?, ?, ?)", buyer, m.item, Date.now(), nick);
        const msg = { t: "number_taken", nick: buyer, item: m.item, paid: true };
        this.send(ws, msg);
        this.sendTo(buyer, msg);
      }
      this.pushNumbers();
    }
    this.send(ws, { t: "paid_ok", from: buyer, item: m.item });
  }

  /** The number on a contact's card. The same answer for everyone, so it tells nobody that they are blocked. */
  numberLookup(ws, m) {
    if (!isNick(m.nick)) return this.send(ws, { t: "error", code: "bad_nick" });
    this.send(ws, { t: "number_of", nick: m.nick, number: this.numberOf(m.nick) ?? "" });
  }

  /** Whose number was dialled. Blocking shows only in the call that follows, which says "unavailable" as ever. */
  dial(ws, m) {
    if (typeof m.number !== "string" || !NUMBER.test(m.number)) return this.send(ws, { t: "error", code: "bad_number" });
    this.send(ws, { t: "dial", number: m.number, nick: this.ownerOf(m.number) ?? "" });
  }

  // ---- music for those nearby ----

  /** The phone says who stands near while it plays; they are told when it starts, changes and ends. */
  music(ws, nick, m) {
    const a = ws.deserializeAttachment();
    const me = nick.toLowerCase();
    const disc = Number.isInteger(m.disc) && m.disc >= 0 && m.disc < 32 ? m.disc : -1;
    const online = new Set(this.onlineNicks().map((n) => n.toLowerCase()));
    const wanted = new Set((Array.isArray(m.nicks) ? m.nicks : []).filter((x) => isNick(x)).map((x) => x.toLowerCase()));
    const next = [...wanted]
      .filter((n) => n !== me && online.has(n) && !this.hides(nick, n) && !this.hides(n, nick))
      .slice(0, MAX_LISTENERS);
    const was = a.music?.to ?? [];
    const changed = a.music?.disc !== disc;
    for (const n of next) if (changed || !was.includes(n)) this.sendTo(n, { t: "music", from: nick, disc });
    for (const n of was) if (!next.includes(n)) this.sendTo(n, { t: "music", from: nick, stop: true });
    this.keep(ws, { music: next.length ? { to: next, disc } : null });
  }

  /** This connection plays for nobody any more. */
  stopMusic(ws) {
    const a = ws.deserializeAttachment();
    if (!a?.music) return;
    this.keep(ws, { music: null });
    for (const n of a.music.to) this.sendTo(n, { t: "music", from: a.nick, stop: true });
  }

  /** Takes a player who left off every list, so that they are told again when they are back. */
  forgetListener(nick) {
    const key = nick.toLowerCase();
    for (const s of this.ctx.getWebSockets()) {
      const music = s.deserializeAttachment()?.music;
      if (!music?.to.includes(key)) continue;
      const to = music.to.filter((n) => n !== key);
      this.keep(s, { music: to.length ? { ...music, to } : null });
    }
  }

  /** A block of the music, passed to the listeners with the player's name in front. */
  musicFrame(ws, data) {
    const a = ws.deserializeAttachment();
    if (!a?.nick || !a.music || data.byteLength < 2 || data.byteLength > MAX_MUSIC_FRAME) return;
    if (this.limited(ws, this.musicFrameRate, MUSIC_FRAMES_PER_10S)) return;
    const name = new TextEncoder().encode(a.nick);
    const block = new Uint8Array(data, 1);
    const out = new Uint8Array(2 + name.length + block.length);
    out.set([5, name.length]);
    out.set(name, 2);
    out.set(block, 2 + name.length);
    const to = new Set(a.music.to);
    for (const s of this.ctx.getWebSockets()) {
      const them = this.nickOf(s)?.toLowerCase();
      if (!them || !to.has(them) || this.hides(a.nick, them) || this.hides(them, a.nick)) continue;
      try {
        s.send(out);
      } catch {
        // closed socket
      }
    }
  }

  // ---- blocking and profile pictures ----

  blockedBy(owner) {
    const key = owner.toLowerCase();
    let set = this.blockCache.get(key);
    if (!set) {
      set = new Set(this.sql.exec("SELECT nick FROM blocks WHERE owner = ?", owner).toArray().map((r) => r.nick.toLowerCase()));
      this.blockCache.set(key, set);
    }
    return set;
  }

  hides(owner, nick) {
    return this.blockedBy(owner).has(nick.toLowerCase());
  }

  /** Everyone who blocked this player. */
  hiddenFrom(nick) {
    return this.sql.exec("SELECT owner FROM blocks WHERE nick = ?", nick).toArray().map((r) => r.owner);
  }

  /** The phone's whole block list. Those on it see its owner as gone for good. */
  setBlocks(ws, nick, m) {
    const list = new Map();
    for (const x of Array.isArray(m.nicks) ? m.nicks : []) {
      if (typeof x === "string" && isNick(x) && x.toLowerCase() !== nick.toLowerCase()) list.set(x.toLowerCase(), x);
    }
    const next = [...list.entries()].slice(0, MAX_BLOCKS);
    const old = this.blockedBy(nick);
    if (next.length === old.size && next.every(([key]) => old.has(key))) return;
    this.sql.exec("DELETE FROM blocks WHERE owner = ?", nick);
    for (const [, x] of next) this.sql.exec("INSERT INTO blocks (owner, nick) VALUES (?, ?)", nick, x);
    this.blockCache.delete(nick.toLowerCase());
    for (const [key, x] of next) {
      if (old.has(key)) continue;
      this.hangUp(ws, key);
      for (const s of this.sockets(x)) this.hangUp(s, nick.toLowerCase());
      this.sql.exec("UPDATE market SET offer = NULL WHERE done = 0 AND ((nick = ? AND offer = ?) OR (nick = ? AND offer = ?))", nick, x, x, nick);
    }
    this.broadcastOnline();
  }

  /** A player's own picture, in "avatars" or "cases" (the one on their case); everyone is told its new version. */
  setPicture(ws, nick, m, table) {
    const fail = () => this.send(ws, { t: "error", code: "bad_media" });
    if (typeof m.data !== "string") return fail();
    let v = 0;
    if (m.data) {
      let bytes;
      try {
        bytes = fromBase64(m.data);
      } catch {
        return fail();
      }
      if (bytes.length > MAX_AVATAR || bytes[0] !== 0xff || bytes[1] !== 0xd8) return fail();
      v = Date.now();
      this.sql.exec(`INSERT OR REPLACE INTO ${table} (nick, data, ts) VALUES (?, ?, ?)`, nick, bytes.buffer, v);
    } else {
      this.sql.exec(`DELETE FROM ${table} WHERE nick = ?`, nick);
    }
    for (const s of this.ctx.getWebSockets()) {
      const to = this.nickOf(s);
      if (to && !this.hides(nick, to)) this.send(s, { t: table, nick, v });
    }
  }

  picture(ws, nick, m, table) {
    if (!isNick(m.nick ?? "")) return this.send(ws, { t: "error", code: "bad_nick" });
    const row = this.hides(m.nick, nick) ? null : this.sql.exec(`SELECT data, ts FROM ${table} WHERE nick = ?`, m.nick).toArray()[0];
    this.send(ws, { t: table.slice(0, -1) + "_data", nick: m.nick, ...(row ? { v: row.ts, data: toBase64(row.data) } : { v: 0 }) });
  }

  /** Voice or a picture of a connected call, passed to the other end as it is. */
  callFrame(ws, data) {
    const a = ws.deserializeAttachment();
    if (!a?.nick || (!a.peer && !a.room) || data.byteLength > MAX_CALL_FRAME) return;
    const now = Date.now();
    let r = this.callRate.get(ws);
    if (!r || now - r.start > 10_000) {
      r = { start: now, count: 0, bytes: 0 };
      this.callRate.set(ws, r);
    }
    r.bytes += data.byteLength;
    if (++r.count > CALL_FRAMES_PER_10S || r.bytes > CALL_BYTES_PER_10S) return;
    if (a.room) return this.roomFrame(ws, a, data);
    const me = a.nick.toLowerCase();
    for (const s of this.sockets(a.peer)) {
      if (s.deserializeAttachment()?.peer !== me) continue;
      try {
        s.send(data);
      } catch {
        // closed socket
      }
    }
  }

  /** A player's position goes only to the friends they picked, and is stored nowhere. */
  location(ws, nick, m) {
    const to = new Set((Array.isArray(m.to) ? m.to : []).filter((x) => isNick(x)).slice(0, MAX_SHARE).map((x) => x.toLowerCase()));
    to.delete(nick.toLowerCase());
    const msg = { t: "loc", from: nick };
    if (m.off === true) {
      msg.off = true;
    } else {
      if (![m.x, m.y, m.z, m.yaw].every(Number.isInteger)) return this.send(ws, { t: "error", code: "bad_loc" });
      Object.assign(msg, { x: m.x, y: m.y, z: m.z, yaw: m.yaw, dim: String(m.dim ?? "").slice(0, 64), server: String(m.server ?? "").slice(0, 128) });
    }
    for (const name of to) if (!this.hides(nick, name)) this.sendTo(name, msg);
  }

  /** Who is online as this player sees it: those who blocked them are left out. */
  onlineFor(nick, all = this.onlineNicks()) {
    return all.filter((n) => !this.hides(n, nick));
  }

  broadcastOnline() {
    const all = this.onlineNicks();
    for (const ws of this.ctx.getWebSockets()) {
      const nick = this.nickOf(ws);
      if (nick) this.send(ws, { t: "online", nicks: this.onlineFor(nick, all), hidden: this.hiddenFrom(nick) });
    }
  }

  limited(ws, rate, max) {
    const now = Date.now();
    let r = rate.get(ws);
    if (!r || now - r.start > 10_000) {
      r = { start: now, count: 0 };
      rate.set(ws, r);
    }
    return ++r.count > max;
  }

  async webSocketMessage(ws, data) {
    // A 4 in front is the music of a phone; every other binary frame belongs to a call.
    if (typeof data !== "string") return new Uint8Array(data)[0] === 4 ? this.musicFrame(ws, data) : this.callFrame(ws, data);
    if (data.length > MAX_UPLOAD_FRAME) return this.send(ws, { t: "error", code: "bad_frame" });
    // Faces and group calls are counted apart from messages, and so are the lists of music listeners.
    const side = data.startsWith('{"t":"avatar_get"') || data.startsWith('{"t":"case_get"') || data.startsWith('{"t":"group_call"')
      || data.startsWith('{"t":"personal_get"');
    const music = data.startsWith('{"t":"music_to"');
    // Game moves have their own count too; one that is dropped is sent again by the phone.
    const game = data.startsWith('{"t":"game"');
    const table = data.startsWith('{"t":"table"');
    // The photo feed, and its photos by their "f-" ids; a photo that is dropped is asked for again by the phone.
    const feedPhoto = data.startsWith('{"t":"media","id":"f-');
    const feed = feedPhoto || data.startsWith('{"t":"feed');
    const bazaar = data.startsWith('{"t":"market');
    if (feed) {
      if (this.limited(ws, this.feedRate, FEED_PER_10S)) return feedPhoto ? undefined : this.send(ws, { t: "feed_error", code: "slow_down" });
    } else if (bazaar) {
      if (this.limited(ws, this.bazaarRate, BAZAAR_PER_10S)) return this.send(ws, { t: "market_error", code: "slow_down" });
    } else if (music) {
      if (this.limited(ws, this.musicRate, MUSIC_PER_10S)) return;
    } else if (game) {
      if (this.limited(ws, this.gameRate, GAME_PER_10S)) return;
    } else if (table) {
      if (this.limited(ws, this.tableRate, TABLE_PER_10S)) return;
    } else if (side) {
      if (this.limited(ws, this.sideRate, SIDE_PER_10S)) return;
    } else if (this.limited(ws, this.rate, RATE_PER_10S)) {
      return this.send(ws, { t: "error", code: "slow_down" });
    }
    let m;
    try {
      m = JSON.parse(data);
    } catch {
      return this.send(ws, { t: "error", code: "bad_json" });
    }
    const max = m?.t === "upload" || m?.t === "feed_post" ? MAX_UPLOAD_FRAME :m?.t === "avatar" || m?.t === "case" || m?.t === "personal" ? MAX_AVATAR_FRAME : MAX_FRAME;
    if (!m || typeof m !== "object" || data.length > max) {
      return this.send(ws, { t: "error", code: "bad_frame" });
    }
    if (side && !["avatar_get", "case_get", "group_call", "personal_get"].includes(m.t)) return; // a second "t" in the frame
    if (music && m.t !== "music_to") return;
    if (game && m.t !== "game") return;
    if (table && m.t !== "table") return;
    if (bazaar && !BAZAAR_TYPES.includes(m.t)) return;
    // Under the feed's count only the feed's photos are served: a second "id" in the frame must not name a chat's.
    if (feed && !(feedPhoto ? m.t === "media" && typeof m.id === "string" && m.id.startsWith("f-") : FEED_TYPES.includes(m.t))) return;
    const nick = this.nickOf(ws);
    if (m.t === "hello") return this.hello(ws, m);
    if (!nick) return this.send(ws, { t: "error", code: "not_logged_in" });
    try {
      switch (m.t) {
        case "chats": return this.send(ws, { t: "chats", chats: this.listChats(nick) });
        case "open_dm": return this.openDm(ws, nick, m);
        case "create_group": return this.createGroup(ws, nick, m);
        case "add_member": return this.addMember(ws, nick, m);
        case "leave": return this.leave(ws, nick, m);
        case "rename": return this.rename(ws, nick, m);
        case "send": return this.sendMessage(ws, nick, m);
        case "upload": return this.upload(ws, nick, m);
        case "media": return this.media(ws, nick, m);
        case "history": return this.history(ws, nick, m);
        case "read": return this.markRead(nick, m);
        case "ping": return this.send(ws, { t: "pong" });
        case "phone": return this.setPhone(ws, nick, m);
        case "call": return this.call(ws, nick, m);
        case "game": return this.game(ws, nick, m);
        case "table": return this.table(ws, nick, m);
        case "group_call": return this.groupCall(ws, nick, m);
        case "buy": return this.buy(ws, nick, m);
        case "price":
        case "hide":
        case "number_add":
        case "number_del": return this.manage(ws, nick, m);
        case "personal": return this.askPersonal(ws, nick, m);
        case "personal_answer": return this.answerPersonal(ws, nick, m);
        case "personal_get": return this.personalPicture(ws, nick, m);
        case "paid":
        case "grant":
        case "dismiss": return this.selling(ws, nick, m);
        case "blocks": return this.setBlocks(ws, nick, m);
        case "avatar": return this.setPicture(ws, nick, m, "avatars");
        case "avatar_get": return this.picture(ws, nick, m, "avatars");
        case "case": return this.setPicture(ws, nick, m, "cases");
        case "case_get": return this.picture(ws, nick, m, "cases");
        case "sell": return this.sell(ws, nick, m);
        case "loc": return this.location(ws, nick, m);
        case "numbers": return this.send(ws, { t: "numbers", ...this.numbersFor(nick) });
        case "number_of": return this.numberLookup(ws, m);
        case "dial": return this.dial(ws, m);
        case "music_to": return this.music(ws, nick, m);
        case "idea": return this.idea(ws, nick, m);
        case "my_ideas": return this.send(ws, this.ideasFor(nick));
        case "idea_reply": return this.replyIdea(ws, nick, m);
        case "idea_delete": return this.deleteIdea(ws, nick, m);
        case "feed": return this.feed(ws, nick, m);
        case "feed_post": return this.feedPost(ws, nick, m);
        case "feed_like": return this.feedLike(ws, nick, m);
        case "feed_delete": return this.feedDelete(ws, nick, m);
        case "market":
        case "market_get":
        case "market_post":
        case "market_bid":
        case "market_sold":
        case "market_delete":
        case "market_review":
        case "market_review_delete":
        case "market_seller":
        case "market_news":
        case "market_answer": return this.bazaar(ws, nick, m);
        default: return this.send(ws, { t: "error", code: "unknown_type" });
      }
    } catch (e) {
      console.error(e);
      return this.send(ws, { t: "error", code: "server" });
    }
  }

  async webSocketClose(ws) {
    this.rate.delete(ws);
    this.sideRate.delete(ws);
    this.callRate.delete(ws);
    this.musicRate.delete(ws);
    this.musicFrameRate.delete(ws);
    this.gameRate.delete(ws);
    this.tableRate.delete(ws);
    this.feedRate.delete(ws);
    this.bazaarRate.delete(ws);
    const nick = this.nickOf(ws);
    const room = ws.deserializeAttachment()?.room;
    this.stopMusic(ws);
    ws.serializeAttachment({ nick: null });
    if (nick) {
      this.forgetListener(nick);
      if (room) this.pushRoom(room);
      for (const s of this.ctx.getWebSockets()) this.hangUp(s, nick.toLowerCase());
      this.sql.exec("UPDATE users SET last_seen = ? WHERE nick = ?", Date.now(), nick);
      this.broadcastOnline();
      this.pushPhones();
    }
  }

  async webSocketError(ws) {
    return this.webSocketClose(ws);
  }

  // ---- handlers ----

  async hello(ws, m) {
    if (!isNick(m.nick ?? "")) return this.send(ws, { t: "error", code: "bad_nick" });
    if (typeof m.token !== "string" || m.token.length < 16 || m.token.length > 200) return this.send(ws, { t: "error", code: "bad_token" });
    const hash = await sha256(m.token);
    const row = this.sql.exec("SELECT nick, token_hash FROM users WHERE nick = ?", m.nick).toArray()[0];
    let nick = m.nick;
    if (!row) {
      this.sql.exec("INSERT INTO users (nick, token_hash, created, last_seen) VALUES (?, ?, ?, ?)", nick, hash, Date.now(), Date.now());
    } else if (row.token_hash !== hash) {
      this.send(ws, { t: "error", code: "nick_taken" });
      ws.close(4001, "nick_taken");
      return;
    } else {
      nick = row.nick;
    }
    this.sql.exec("UPDATE users SET digits = ?, phones = ? WHERE nick = ?", m.digits === DIGITS ? DIGITS : null,
      m.phones === true ? 1 : null, nick);
    this.stopMusic(ws);
    ws.serializeAttachment({ nick });
    // A dropped connection that has not closed yet must not stay in a call, nor go on playing or listening.
    for (const s of this.sockets(nick)) {
      if (s === ws) continue;
      this.leaveRoom(s);
      this.stopMusic(s);
    }
    this.forgetListener(nick);
    const chats = this.listChats(nick);
    const rooms = {};
    for (const c of chats) {
      const inside = c.kind === "group" ? this.onlineFor(nick, this.roomNicks(c.id)) : [];
      if (inside.length) rooms[c.id] = inside;
    }
    const versions = (table) => Object.fromEntries(this.sql.exec(`SELECT nick, ts FROM ${table} ORDER BY ts DESC LIMIT 2000`).toArray()
      .filter((r) => !this.hides(r.nick, nick)).map((r) => [r.nick, r.ts]));
    let numbers;
    try {
      this.giveNumber(nick);
      numbers = this.numbersFor(nick);
    } catch (e) {
      console.error(e); // a phone without a number still logs in
    }
    this.send(ws, { t: "welcome", protocol: PROTOCOL, games: true, feed: true, table: true, market: true, nick,chats, online: this.onlineFor(nick), hidden: this.hiddenFrom(nick),
      rooms, avatars: versions("avatars"), cases: versions("cases"), ...this.shopFor(nick), owned: this.owned(nick), orders: this.ordersFor(nick), phones: this.phoneList(), numbers });
    if (nick.toLowerCase() === SELLER) { // ideas that came while the author was away
      const waiting = this.sql.exec("SELECT COUNT(*) AS n FROM ideas WHERE status = 'new' AND nick <> ?", nick).one().n;
      if (waiting > 0) this.send(ws, { t: "ideas_waiting", n: waiting });
    }
    this.broadcastOnline();
  }

  chatInfo(id, forNick) {
    const c = this.sql.exec("SELECT id, kind, name, owner, last_ts FROM chats WHERE id = ?", id).toArray()[0];
    if (!c) return null;
    const members = this.sql.exec("SELECT nick, read_id FROM members WHERE chat = ?", id).toArray();
    const me = members.find((x) => x.nick.toLowerCase() === forNick.toLowerCase());
    const last = this.sql.exec("SELECT id, sender, text, ts, media FROM messages WHERE chat = ? ORDER BY id DESC LIMIT 1", id).toArray()[0] ?? null;
    const unread = me
      ? this.sql.exec("SELECT COUNT(*) AS n FROM messages WHERE chat = ? AND id > ? AND sender <> ? COLLATE NOCASE", id, me.read_id ?? 0, forNick).one().n
      : 0;
    return {
      id: c.id,
      kind: c.kind,
      name: c.name,
      owner: c.owner,
      members: members.map((x) => x.nick),
      last: last && messageJson(last),
      unread,
    };
  }

  listChats(nick) {
    const ids = this.sql.exec("SELECT chat FROM members WHERE nick = ?", nick).toArray().map((r) => r.chat);
    return ids.map((id) => this.chatInfo(id, nick)).filter(Boolean).sort((a, b) => (b.last?.ts ?? 0) - (a.last?.ts ?? 0));
  }

  isMember(chat, nick) {
    return this.sql.exec("SELECT 1 FROM members WHERE chat = ? AND nick = ?", chat, nick).toArray().length > 0;
  }

  pushChat(id) {
    for (const r of this.sql.exec("SELECT nick FROM members WHERE chat = ?", id).toArray()) {
      if (this.sockets(r.nick).length) this.sendTo(r.nick, { t: "chat", chat: this.chatInfo(id, r.nick) });
    }
  }

  openDm(ws, nick, m) {
    if (!isNick(m.nick ?? "")) return this.send(ws, { t: "error", code: "bad_nick" });
    if (m.nick.toLowerCase() === nick.toLowerCase()) return this.send(ws, { t: "error", code: "self" });
    const id = dmId(nick, m.nick);
    if (!this.sql.exec("SELECT 1 FROM chats WHERE id = ?", id).toArray().length) {
      this.sql.exec("INSERT INTO chats (id, kind, name, owner, created, last_ts) VALUES (?, 'dm', NULL, NULL, ?, ?)", id, Date.now(), Date.now());
      this.sql.exec("INSERT OR IGNORE INTO members (chat, nick, read_id) VALUES (?, ?, 0)", id, nick);
      this.sql.exec("INSERT OR IGNORE INTO members (chat, nick, read_id) VALUES (?, ?, 0)", id, m.nick);
    }
    this.send(ws, { t: "chat", chat: this.chatInfo(id, nick), open: true });
  }

  createGroup(ws, nick, m) {
    const name = String(m.name ?? "").trim().slice(0, MAX_NAME);
    if (!name) return this.send(ws, { t: "error", code: "bad_name" });
    const list = Array.isArray(m.members) ? m.members.filter((x) => isNick(x)) : [];
    const unique = new Map([[nick.toLowerCase(), nick]]);
    for (const x of list) unique.set(x.toLowerCase(), x);
    if (unique.size > MAX_GROUP) return this.send(ws, { t: "error", code: "too_many" });
    const id = "g:" + crypto.randomUUID();
    const now = Date.now();
    this.sql.exec("INSERT INTO chats (id, kind, name, owner, created, last_ts) VALUES (?, 'group', ?, ?, ?, ?)", id, name, nick, now, now);
    for (const x of unique.values()) this.sql.exec("INSERT OR IGNORE INTO members (chat, nick, read_id) VALUES (?, ?, 0)", id, x);
    this.pushChat(id);
    this.send(ws, { t: "chat", chat: this.chatInfo(id, nick), open: true });
  }

  addMember(ws, nick, m) {
    const c = this.sql.exec("SELECT kind FROM chats WHERE id = ?", m.chat ?? "").toArray()[0];
    if (!c || c.kind !== "group" || !this.isMember(m.chat, nick)) return this.send(ws, { t: "error", code: "no_chat" });
    if (!isNick(m.nick ?? "")) return this.send(ws, { t: "error", code: "bad_nick" });
    const count = this.sql.exec("SELECT COUNT(*) AS n FROM members WHERE chat = ?", m.chat).one().n;
    if (count >= MAX_GROUP) return this.send(ws, { t: "error", code: "too_many" });
    this.sql.exec("INSERT OR IGNORE INTO members (chat, nick, read_id) VALUES (?, ?, 0)", m.chat, m.nick);
    this.pushChat(m.chat);
    this.pushRoom(m.chat);
  }

  leave(ws, nick, m) {
    const c = this.sql.exec("SELECT kind FROM chats WHERE id = ?", m.chat ?? "").toArray()[0];
    if (!c || c.kind !== "group" || !this.isMember(m.chat, nick)) return this.send(ws, { t: "error", code: "no_chat" });
    for (const s of this.sockets(nick)) if (s.deserializeAttachment()?.room === m.chat) this.leaveRoom(s);
    this.sql.exec("DELETE FROM members WHERE chat = ? AND nick = ?", m.chat, nick);
    this.sendTo(nick, { t: "left", chat: m.chat });
    this.pushChat(m.chat);
  }

  rename(ws, nick, m) {
    const name = String(m.name ?? "").trim().slice(0, MAX_NAME);
    const c = this.sql.exec("SELECT kind FROM chats WHERE id = ?", m.chat ?? "").toArray()[0];
    if (!name || !c || c.kind !== "group" || !this.isMember(m.chat, nick)) return this.send(ws, { t: "error", code: "no_chat" });
    this.sql.exec("UPDATE chats SET name = ? WHERE id = ?", name, m.chat);
    this.pushChat(m.chat);
  }

  sendMessage(ws, nick, m) {
    const text = String(m.text ?? "").replace(/[\u0000-\u0008\u000b-\u001f]/g, "").trim().slice(0, MAX_TEXT);
    if (!text) return;
    if (!this.isMember(m.chat ?? "", nick)) return this.send(ws, { t: "error", code: "no_chat" });
    this.post(ws, nick, m.chat, text, null, m.nonce);
  }

  /** Stores a message and hands it to everyone in the chat. */
  post(ws, nick, chat, text, media, nonce) {
    const ts = Date.now();
    const id = this.sql
      .exec("INSERT INTO messages (chat, sender, text, ts, media) VALUES (?, ?, ?, ?, ?) RETURNING id", chat, nick, text, ts, media && JSON.stringify(media))
      .one().id;
    this.sql.exec("UPDATE chats SET last_ts = ? WHERE id = ?", ts, chat);
    this.sql.exec("UPDATE members SET read_id = ? WHERE chat = ? AND nick = ?", id, chat, nick);
    const msg = { t: "msg", chat, id, from: nick, text, ts, ...(media ? { media } : {}) };
    for (const r of this.sql.exec("SELECT nick FROM members WHERE chat = ?", chat).toArray()) {
      for (const s of this.sockets(r.nick)) this.send(s, s === ws ? { ...msg, nonce } : msg);
    }
  }

  /** A photo or a voice message: kept in the database, announced in the chat. */
  upload(ws, nick, m) {
    // The nonce says which of the phone's messages did not make it.
    const fail = (code) => this.send(ws, { t: "error", code, nonce: m.nonce });
    if (!this.isMember(m.chat ?? "", nick)) return fail("no_chat");
    if ((m.kind !== "photo" && m.kind !== "voice") || typeof m.data !== "string") return fail("bad_media");
    let bytes;
    try {
      bytes = fromBase64(m.data);
    } catch {
      return fail("bad_media");
    }
    const jpeg = bytes[0] === 0xff && bytes[1] === 0xd8;
    if (!bytes.length || bytes.length > MAX_MEDIA || (m.kind === "photo" && !jpeg)) return fail("bad_media");
    const now = Date.now();
    const today = this.sql.exec("SELECT COUNT(*) AS n FROM media WHERE sender = ? AND ts > ?", nick, now - 86_400_000).one().n;
    if (today >= MEDIA_PER_DAY) return fail("media_limit");
    this.sql.exec("DELETE FROM media WHERE ts < ?", now - MEDIA_KEEP_MS);
    const id = crypto.randomUUID();
    this.sql.exec("INSERT INTO media (id, chat, sender, data, ts) VALUES (?, ?, ?, ?, ?)", id, m.chat, nick, bytes.buffer, now);
    this.trimMedia("WHERE sender = ?", MEDIA_BYTES_PER_NICK, nick);
    this.trimMedia("", MEDIA_BYTES_IN_ALL);
    const num = (v, max) => (Number.isInteger(v) && v >= 0 && v <= max ? v : 0);
    const media = { kind: m.kind, id, w: num(m.w, 4096), h: num(m.h, 4096), ms: num(m.ms, 60_000) };
    this.post(ws, nick, m.chat, m.kind === "photo" ? "[Фото]" : "[Голосовое сообщение]", media, m.nonce);
  }

  /** Drops the oldest media until what is left fits under the cap. */
  trimMedia(where, cap, ...args) {
    this.sql.exec(
      `DELETE FROM media WHERE id IN (SELECT id FROM
         (SELECT id, SUM(LENGTH(data)) OVER (ORDER BY ts DESC, id) AS run FROM media ${where}) WHERE run > ?)`,
      ...args, cap,
    );
  }

  /** The bytes of a photo or voice message, for members of its chat only. */
  media(ws, nick, m) {
    const id = String(m.id ?? "").slice(0, 64);
    if (id.startsWith("f-")) return this.feedPicture(ws, nick, id);
    const row = this.sql.exec("SELECT chat, data FROM media WHERE id = ?", id).toArray()[0];
    if (!row || !this.isMember(row.chat, nick)) return this.send(ws, { t: "media", id });
    this.send(ws, { t: "media", id, data: toBase64(row.data) });
  }

  history(ws, nick, m) {
    if (!this.isMember(m.chat ?? "", nick)) return this.send(ws, { t: "error", code: "no_chat" });
    const before = Number.isInteger(m.before) ? m.before : Number.MAX_SAFE_INTEGER;
    const rows = this.sql
      .exec("SELECT id, sender, text, ts, media FROM messages WHERE chat = ? AND id < ? ORDER BY id DESC LIMIT ?", m.chat, before, HISTORY_PAGE)
      .toArray()
      .reverse();
    this.send(ws, {
      t: "history",
      chat: m.chat,
      msgs: rows.map(messageJson),
      more: rows.length === HISTORY_PAGE,
    });
  }

  markRead(nick, m) {
    // Read up to message id m.id, or everything. Ids, not times: a Durable Object's clock stands still between events.
    const top = this.sql.exec("SELECT COALESCE(MAX(id), 0) AS id FROM messages WHERE chat = ?", m.chat ?? "").one().id;
    const upTo = Number.isInteger(m.id) ? Math.min(m.id, top) : top;
    this.sql.exec("UPDATE members SET read_id = MAX(read_id, ?) WHERE chat = ? AND nick = ?", upTo, m.chat ?? "", nick);
  }

  // ---- the photo feed: posts everyone sees, with likes ----

  /** Whether one of the two has blocked the other: then neither is shown the other's posts. */
  apart(a, b) {
    return this.hides(a, b) || this.hides(b, a);
  }

  /** Posts older than that one as this player gets them, newest first. The photos are fetched apart, like a chat's. */
  feedRows(nick, before, limit) {
    return this.sql.exec(
      `SELECT id, nick AS "from", text, photo, w, h, ts,
         (SELECT COUNT(*) FROM feed_likes WHERE post = feed.id) AS likes,
         EXISTS (SELECT 1 FROM feed_likes WHERE post = feed.id AND nick = ?) AS liked
       FROM feed WHERE id < ? AND NOT EXISTS (SELECT 1 FROM blocks b
         WHERE (b.owner = ? AND b.nick = feed.nick) OR (b.owner = feed.nick AND b.nick = ?))
       ORDER BY id DESC LIMIT ?`, nick, before, nick, nick, limit)
      .toArray().map((r) => ({ ...r, liked: !!r.liked }));
  }

  feed(ws, nick, m) {
    const before = Number.isInteger(m.before) && m.before > 0 ? m.before : 0;
    const posts = this.feedRows(nick, before || Number.MAX_SAFE_INTEGER, FEED_PAGE);
    this.send(ws, { t: "feed", before, posts, more: posts.length === FEED_PAGE });
  }

  feedPost(ws, nick, m) {
    const nonce = typeof m.nonce === "string" ? m.nonce.slice(0, 40) : "";
    const fail = (code) => this.send(ws, { t: "feed_error", code, nonce });
    if (typeof m.data !== "string" || (m.text !== undefined && typeof m.text !== "string")) return fail("bad_post");
    const now = Date.now();
    // Counted apart from the posts, so that deleting one gives no new try.
    this.sql.exec("DELETE FROM feed_log WHERE ts <= ?", now - 3_600_000);
    if (this.sql.exec("SELECT COUNT(*) AS n FROM feed_log WHERE nick = ?", nick).one().n >= FEED_PER_HOUR) return fail("limit");
    if (this.sql.exec("SELECT COUNT(*) AS n FROM feed_log").one().n >= FEED_ALL_PER_HOUR) return fail("busy");
    let bytes;
    try {
      bytes = fromBase64(m.data);
    } catch {
      return fail("bad_photo");
    }
    if (bytes.length > MAX_MEDIA || bytes[0] !== 0xff || bytes[1] !== 0xd8) return fail("bad_photo");
    // One line, without colour codes or marks that turn the writing around.
    const text = (m.text ?? "").replace(/[\u0000-\u001f\u007f§\u2028-\u202e\u2066-\u2069]/g, " ").trim().slice(0, FEED_TEXT);
    const side = (v) => (Number.isInteger(v) && v > 0 && v <= 4096 ? v : 0);
    const photo = "f-" + crypto.randomUUID();
    const w = side(m.w), h = side(m.h);
    const id = this.sql.exec("INSERT INTO feed (nick, text, photo, data, w, h, ts) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id",
      nick, text, photo, bytes.buffer, w, h, now).one().id;
    this.sql.exec("INSERT INTO feed_log (nick, ts) VALUES (?, ?)", nick, now);
    this.sql.exec("DELETE FROM feed WHERE id <= (SELECT id FROM feed ORDER BY id DESC LIMIT 1 OFFSET ?)", FEED_KEEP);
    this.sql.exec("DELETE FROM feed_likes WHERE post NOT IN (SELECT id FROM feed)");
    this.send(ws, { t: "feed_posted", nonce, post: { id, from: nick, text, photo, w, h, ts: now, likes: 0, liked: false } });
  }

  feedLike(ws, nick, m) {
    if (!Number.isInteger(m.id)) return this.send(ws, { t: "feed_error", code: "bad_post" });
    const post = this.sql.exec("SELECT nick FROM feed WHERE id = ?", m.id).toArray()[0];
    if (!post || this.apart(nick, post.nick)) return this.send(ws, { t: "feed_gone", id: m.id });
    if (m.on === true) this.sql.exec("INSERT OR IGNORE INTO feed_likes (post, nick) VALUES (?, ?)", m.id, nick);
    else this.sql.exec("DELETE FROM feed_likes WHERE post = ? AND nick = ?", m.id, nick);
    const likes = this.sql.exec("SELECT COUNT(*) AS n FROM feed_likes WHERE post = ?", m.id).one().n;
    this.send(ws, { t: "feed_like", id: m.id, likes, liked: m.on === true });
  }

  /** One's own post, or any of them for the seller, who looks after the feed. */
  feedDelete(ws, nick, m) {
    if (!Number.isInteger(m.id)) return this.send(ws, { t: "feed_error", code: "bad_post" });
    const post = this.sql.exec("SELECT nick FROM feed WHERE id = ?", m.id).toArray()[0];
    if (!post) return this.send(ws, { t: "feed_gone", id: m.id });
    const me = nick.toLowerCase();
    if (post.nick.toLowerCase() !== me && me !== SELLER) return this.send(ws, { t: "feed_error", code: "not_yours" });
    this.sql.exec("DELETE FROM feed WHERE id = ?", m.id);
    this.sql.exec("DELETE FROM feed_likes WHERE post = ?", m.id);
    for (const s of this.ctx.getWebSockets()) if (this.nickOf(s)) this.send(s, { t: "feed_gone", id: m.id });
  }

  /** The photo of a post, answered like a chat's. */
  feedPicture(ws, nick, id) {
    const row = this.sql.exec("SELECT nick, data FROM feed WHERE photo = ?", id).toArray()[0];
    if (!row || this.apart(nick, row.nick)) return this.send(ws, { t: "media", id });
    this.send(ws, { t: "media", id, data: toBase64(row.data) });
  }

  // ---- the marketplace: listings, auctions and reviews of deals ----

  bazaar(ws, nick, m) {
    this.bazaarSettle(); // by the relay's clock, before anything is read or bid
    switch (m.t) {
      case "market": return this.bazaarList(ws, nick, m);
      case "market_get": return this.bazaarShow(ws, nick, m.id);
      case "market_post": return this.bazaarPost(ws, nick, m);
      case "market_bid": return this.bazaarBid(ws, nick, m);
      case "market_sold": return this.bazaarSold(ws, nick, m);
      case "market_answer": return this.bazaarAnswer(ws, nick, m);
      case "market_delete": return this.bazaarDelete(ws, nick, m);
      case "market_review": return this.bazaarReview(ws, nick, m);
      case "market_review_delete": return this.bazaarReviewDelete(ws, nick, m);
      case "market_seller": return this.bazaarSeller(ws, nick, m);
      case "market_news":
        this.keep(ws, { market: true });
        this.bazaarTell(nick);
        return this.bazaarAlarm();
    }
  }

  /** Ends the auctions whose time is up and drops what is old. */
  bazaarSettle() {
    const now = Date.now();
    const over = this.sql.exec("SELECT id, nick, bidder FROM market WHERE done = 0 AND ends > 0 AND ends <= ?", now).toArray();
    // The highest bidder wins; "told" is who has nothing left to hear: 1 the seller, 2 the buyer.
    for (const r of over) this.sql.exec("UPDATE market SET done = ends, buyer = bidder, told = ? WHERE id = ?", r.bidder ? 0 : 2, r.id);
    this.sql.exec("UPDATE market SET done = ?, offer = NULL, told = 3 WHERE done = 0 AND ends = 0 AND ts <= ?", now, now - BAZAAR_SALE_MS);
    this.sql.exec("DELETE FROM market WHERE done > 0 AND done <= ?", now - BAZAAR_KEEP_MS);
    for (const r of over) {
      this.bazaarTell(r.nick);
      if (r.bidder) this.bazaarTell(r.bidder);
    }
  }

  /** Has the alarm ring when the next auction ends, so that those online are told at once. */
  bazaarAlarm() {
    const next = this.sql.exec("SELECT MIN(ends) AS t FROM market WHERE done = 0 AND ends > 0").one().t;
    if (next) this.ctx.storage.setAlarm(next);
  }

  async alarm() {
    this.bazaarSettle();
    this.bazaarAlarm();
  }

  /** Tells a player of deals and offers they have not heard of; only phones that asked, as an older one would drop it. */
  bazaarTell(nick) {
    const phones = this.sockets(nick).filter((s) => s.deserializeAttachment()?.market);
    if (!phones.length) return;
    // "told" 4 is the named buyer of an open sale, who has heard of the offer.
    const rows = this.sql.exec(
      `SELECT id, nick, title, price, ends, bid, buyer, done FROM market
       WHERE (done > 0 AND ((nick = ? AND told & 1 = 0) OR (buyer = ? AND told & 2 = 0)))
         OR (done = 0 AND offer = ? AND told & 4 = 0) ORDER BY id LIMIT ?`,
      nick, nick, nick, BAZAAR_NEWS).toArray();
    if (!rows.length) return;
    const me = nick.toLowerCase();
    const items = rows.map((r) => {
      const selling = r.nick.toLowerCase() === me;
      const kind = !r.done ? "offer" : !selling ? "won" : !r.buyer ? "unsold" : r.ends ? "sold" : "confirmed";
      return { id: r.id, kind, title: r.title, sum: r.ends && r.buyer ? r.bid : r.price, nick: (selling ? r.buyer : r.nick) ?? "" };
    });
    let sent = false;
    for (const s of phones) sent = this.send(s, { t: "market_news", items }) || sent;
    // Marked only once it has gone out; else it waits for the next time.
    if (!sent) return;
    for (const r of rows) {
      this.sql.exec("UPDATE market SET told = told | ? WHERE id = ?", !r.done ? 4 : r.nick.toLowerCase() === me ? 1 : 2, r.id);
    }
  }

  /**
   * Listings as this player gets them, newest first. Between two of whom one blocked the other a listing is hidden,
   * unless they made that deal: blocking must not take away the buyer's review. A deleted deal is the buyer's only.
   * Of a third one apart from them neither the nick nor the review is shown.
   */
  bazaarRows(nick, where, args, limit) {
    const now = Date.now();
    const me = nick.toLowerCase();
    const named = (x) => (x && !this.apart(nick, x) ? x : "");
    return this.sql.exec(
      `SELECT m.id, m.nick AS "from", m.title, m.text, m.price, m.item, m.ends, m.bid, m.bidder, m.bids, m.buyer, m.offer, m.done, m.ts,
         (SELECT COUNT(*) FROM market_reviews WHERE seller = m.nick AND gone = 0) AS reviews,
         (SELECT AVG(stars) FROM market_reviews WHERE seller = m.nick AND gone = 0) AS rating,
         r.stars, r.text AS words
       FROM market m LEFT JOIN market_reviews r ON r.listing = m.id AND r.gone = 0
       WHERE (m.gone = 0 OR m.buyer = ?) AND (m.nick = ? OR m.buyer = ? OR NOT EXISTS (SELECT 1 FROM blocks b
         WHERE (b.owner = ? AND b.nick = m.nick) OR (b.owner = m.nick AND b.nick = ?))) AND ${where}
       ORDER BY m.id DESC LIMIT ?`, nick, nick, nick, nick, nick, ...args, limit)
      .toArray().map(({ ends, done, bidder, buyer, offer, rating, stars, words, ...r }) => ({
        ...r,
        auction: ends > 0,
        ...(ends > 0 && !done ? { left: Math.max(0, ends - now) } : {}),
        done: done > 0,
        bidder: named(bidder),
        buyer: named(buyer),
        sold: !!buyer, // also when the buyer's nick is not to be shown
        // Who was named and has not answered is known to the two of them alone.
        offer: offer && (r.from.toLowerCase() === me || offer.toLowerCase() === me) ? offer : "",
        rating: rating ?? 0,
        ...(stars && named(buyer) ? { review: { stars, text: words } } : {}),
      }));
  }

  bazaarOne(nick, id) {
    return Number.isInteger(id) ? this.bazaarRows(nick, "m.id = ?", [id], 1)[0] : undefined;
  }

  bazaarShow(ws, nick, id) {
    if (!Number.isInteger(id)) return this.send(ws, { t: "market_error", code: "bad" });
    const item = this.bazaarOne(nick, id);
    this.send(ws, item ? { t: "market_item", item } : { t: "market_gone", id });
  }

  /** All the open listings, or "mine": those I sell, bought, am named the buyer of, or have the highest bid on. */
  bazaarList(ws, nick, m) {
    const scope = m.scope === "mine" ? "mine" : "all";
    const before = Number.isInteger(m.before) && m.before > 0 ? m.before : 0;
    const top = before || Number.MAX_SAFE_INTEGER;
    const items = scope === "mine"
      ? this.bazaarRows(nick, "m.id < ? AND (m.nick = ? OR m.buyer = ? OR (m.done = 0 AND (m.bidder = ? OR m.offer = ?)))",
        [top, nick, nick, nick, nick], BAZAAR_PAGE)
      : this.bazaarRows(nick, "m.id < ? AND m.done = 0", [top], BAZAAR_PAGE);
    this.send(ws, { t: "market", scope, before, items, more: items.length === BAZAAR_PAGE });
  }

  /** Listings posted or bids made in the last hour, by all and by this player; deleting one gives no new try. */
  bazaarSpent(kind, nick) {
    this.sql.exec("DELETE FROM market_log WHERE ts <= ?", Date.now() - 3_600_000);
    return this.sql.exec("SELECT COUNT(*) AS n, COALESCE(SUM(nick = ?), 0) AS mine FROM market_log WHERE kind = ?", nick, kind).one();
  }

  bazaarPost(ws, nick, m) {
    const nonce = typeof m.nonce === "string" ? m.nonce.slice(0, 40) : "";
    const fail = (code) => this.send(ws, { t: "market_error", code, nonce });
    const title = written(m.title, BAZAAR_TITLE);
    const text = written(m.text, BAZAAR_TEXT, true);
    const hours = m.hours ?? 0; // 0 for a plain sale
    if (!title) return fail("title");
    if (!isSum(m.price)) return fail("price");
    if (hours !== 0 && !BAZAAR_HOURS.includes(hours)) return fail("bad");
    const spent = this.bazaarSpent("post", nick);
    if (spent.mine >= BAZAAR_PER_HOUR) return fail("limit");
    if (spent.n >= BAZAAR_ALL_PER_HOUR) return fail("busy");
    if (this.sql.exec("SELECT COUNT(*) AS n FROM market WHERE done = 0 AND nick = ?", nick).one().n >= BAZAAR_OPEN) return fail("too_many");
    if (this.sql.exec("SELECT COUNT(*) AS n FROM market WHERE done = 0").one().n >= BAZAAR_ALL_OPEN) return fail("full");
    const item = typeof m.item === "string" && BAZAAR_ITEM_ID.test(m.item) ? m.item : "";
    const now = Date.now();
    const id = this.sql.exec("INSERT INTO market (nick, title, text, price, item, ends, ts) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id",
      nick, title, text, m.price, item, hours ? now + hours * 3_600_000 : 0, now).one().id;
    this.sql.exec("INSERT INTO market_log (nick, kind, ts) VALUES (?, 'post', ?)", nick, now);
    // Here and not at every frame: only new listings make the finished ones too many.
    this.sql.exec("DELETE FROM market WHERE id IN (SELECT id FROM market WHERE done > 0 ORDER BY done DESC, id DESC LIMIT -1 OFFSET ?)",
      BAZAAR_DONE_KEEP);
    if (hours) this.bazaarAlarm();
    this.send(ws, { t: "market_posted", nonce, item: this.bazaarOne(nick, id) });
  }

  /** The refusal, and the listing as it stands now. */
  bazaarFail(ws, code, item) {
    this.send(ws, { t: "market_error", code, id: item.id });
    this.send(ws, { t: "market_item", item });
  }

  bazaarBid(ws, nick, m) {
    const item = this.bazaarOne(nick, m.id);
    if (!item) return this.bazaarShow(ws, nick, m.id);
    const fail = (code) => this.bazaarFail(ws, code, item);
    if (!item.auction || item.done) return fail("closed");
    if (item.from.toLowerCase() === nick.toLowerCase()) return fail("own");
    if (!isSum(m.sum)) return fail("price");
    if (m.sum < (item.bids ? item.bid + 1 : item.price)) return fail("low");
    if (this.bazaarSpent("bid", nick).mine >= BAZAAR_BIDS_PER_HOUR) return fail("bid_limit");
    this.sql.exec("UPDATE market SET bid = ?, bidder = ?, bids = bids + 1 WHERE id = ?", m.sum, nick, m.id);
    this.sql.exec("INSERT INTO market_log (nick, kind, ts) VALUES (?, 'bid', ?)", nick, Date.now());
    this.bazaarShow(ws, nick, m.id);
  }

  /** The seller of a plain listing names who bought it. That is only an offer until the one named says yes. */
  bazaarSold(ws, nick, m) {
    const item = this.bazaarOne(nick, m.id);
    if (!item) return this.bazaarShow(ws, nick, m.id);
    const fail = (code) => this.bazaarFail(ws, code, item);
    const me = nick.toLowerCase();
    if (item.from.toLowerCase() !== me) return fail("not_yours");
    if (item.auction || item.done) return fail("closed");
    const buyer = isNick(m.buyer) ? this.sql.exec("SELECT nick FROM users WHERE nick = ?", m.buyer).toArray()[0]?.nick : undefined;
    if (!buyer || buyer.toLowerCase() === me || this.apart(nick, buyer)) return fail("no_buyer");
    // Naming the same one again changes nothing and tells them nothing anew.
    if (buyer !== item.offer) {
      if (this.bazaarSpent("offer", nick).mine >= BAZAAR_OFFERS_PER_HOUR) return fail("offer_limit");
      this.sql.exec("UPDATE market SET offer = ?, told = 0 WHERE id = ?", buyer, m.id);
      this.sql.exec("INSERT INTO market_log (nick, kind, ts) VALUES (?, 'offer', ?)", nick, Date.now());
    }
    this.bazaarShow(ws, nick, m.id);
    this.bazaarTell(buyer);
  }

  /** The named buyer says whether they did buy it: yes makes the deal, from which a review may follow. */
  bazaarAnswer(ws, nick, m) {
    const item = this.bazaarOne(nick, m.id);
    if (!item) return this.bazaarShow(ws, nick, m.id);
    const fail = (code) => this.bazaarFail(ws, code, item);
    if (item.done || item.offer.toLowerCase() !== nick.toLowerCase()) return fail("closed");
    if (typeof m.yes !== "boolean") return fail("bad");
    if (m.yes) this.sql.exec("UPDATE market SET done = ?, buyer = offer, offer = NULL, told = 2 WHERE id = ?", Date.now(), m.id);
    else this.sql.exec("UPDATE market SET offer = NULL WHERE id = ?", m.id);
    this.bazaarShow(ws, nick, m.id);
    // The seller's page, if it is open, changes with it.
    for (const s of this.sockets(item.from)) if (s.deserializeAttachment()?.market) this.bazaarShow(s, item.from, m.id);
    if (m.yes) this.bazaarTell(item.from);
  }

  /** One's own listing, or any of them for the seller of the shop, who looks after the market. */
  bazaarDelete(ws, nick, m) {
    if (!Number.isInteger(m.id)) return this.send(ws, { t: "market_error", code: "bad" });
    const row = this.sql.exec("SELECT nick, buyer, ends, done, bids FROM market WHERE id = ?", m.id).toArray()[0];
    if (!row) return this.send(ws, { t: "market_gone", id: m.id });
    const me = nick.toLowerCase();
    const own = row.nick.toLowerCase() === me;
    if (!own && me !== SELLER) return this.send(ws, { t: "market_error", code: "not_yours", id: m.id });
    // Players have bid on their word: only the moderator takes such an auction down.
    if (me !== SELLER && row.ends && !row.done && row.bids) return this.bazaarFail(ws, "has_bids", this.bazaarOne(nick, m.id));
    // A deal its own seller deletes stays with the buyer: deleting must be no way out of a review.
    const keep = own && !!row.buyer;
    if (keep) this.sql.exec("UPDATE market SET gone = 1, told = told | 1 WHERE id = ?", m.id);
    else this.sql.exec("DELETE FROM market WHERE id = ?", m.id);
    for (const s of this.ctx.getWebSockets()) {
      const to = this.nickOf(s);
      if (to && !(keep && to.toLowerCase() === row.buyer.toLowerCase())) this.send(s, { t: "market_gone", id: m.id });
    }
  }

  bazaarReview(ws, nick, m) {
    const item = this.bazaarOne(nick, m.id);
    if (!item) return this.bazaarShow(ws, nick, m.id);
    const fail = (code) => this.bazaarFail(ws, code, item);
    const me = nick.toLowerCase();
    if (!item.done || item.buyer.toLowerCase() !== me || item.from.toLowerCase() === me) return fail("not_buyer");
    if (!Number.isInteger(m.stars) || m.stars < 1 || m.stars > 5) return fail("bad");
    // A review taken down by the moderator stays as a row, so it is not written again.
    if (this.sql.exec("SELECT 1 FROM market_reviews WHERE listing = ?", m.id).toArray().length) return fail("reviewed");
    this.sql.exec("INSERT INTO market_reviews (listing, seller, buyer, stars, text, ts) VALUES (?, ?, ?, ?, ?, ?)",
      m.id, item.from, nick, m.stars, written(m.text, BAZAAR_REVIEW), Date.now());
    this.sql.exec("DELETE FROM market_reviews WHERE listing IN (SELECT listing FROM market_reviews ORDER BY ts DESC LIMIT -1 OFFSET ?)",
      BAZAAR_REVIEWS_KEEP);
    this.bazaarShow(ws, nick, m.id);
  }

  bazaarReviewDelete(ws, nick, m) {
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "market_error", code: "not_seller" });
    if (!Number.isInteger(m.id)) return this.send(ws, { t: "market_error", code: "bad" });
    this.sql.exec("UPDATE market_reviews SET gone = 1, text = '' WHERE listing = ?", m.id);
    this.send(ws, { t: "market_review_gone", id: m.id });
  }

  /** A seller's average and the reviews of their deals. */
  bazaarSeller(ws, nick, m) {
    if (!isNick(m.nick)) return this.send(ws, { t: "market_error", code: "bad" });
    const before = Number.isInteger(m.before) && m.before > 0 ? m.before : 0;
    const hidden = this.apart(nick, m.nick);
    const total = hidden ? { n: 0, avg: 0 }
      : this.sql.exec("SELECT COUNT(*) AS n, AVG(stars) AS avg FROM market_reviews WHERE seller = ? AND gone = 0", m.nick).one();
    const list = hidden ? [] : this.sql.exec(
      `SELECT listing AS id, buyer AS "from", stars, text, ts FROM market_reviews r
       WHERE seller = ? AND gone = 0 AND listing < ? AND NOT EXISTS (SELECT 1 FROM blocks b
         WHERE (b.owner = ? AND b.nick = r.buyer) OR (b.owner = r.buyer AND b.nick = ?))
       ORDER BY listing DESC LIMIT ?`, m.nick, before || Number.MAX_SAFE_INTEGER, nick, nick, BAZAAR_PAGE).toArray();
    this.send(ws, { t: "market_seller", nick: m.nick, before, reviews: total.n, rating: total.avg ?? 0, list,
      more: list.length === BAZAAR_PAGE });
  }

  // ---- ideas: players suggest features, the author answers from the phone or on /admin ----

  ideaJson(r) {
    return { id: r.id, text: r.text, status: r.status, reply: r.reply ?? "", ts: r.ts };
  }

  ideasOf(nick) {
    return this.sql.exec("SELECT * FROM ideas WHERE nick = ? AND status != 'deleted' ORDER BY id DESC LIMIT 50", nick).toArray().map((r) => this.ideaJson(r));
  }

  allIdeas(limit) {
    return this.sql.exec("SELECT * FROM ideas WHERE status != 'deleted' ORDER BY (status = 'new') DESC, id DESC LIMIT ?", limit).toArray();
  }

  /** The player's own ideas; the author of UPhone gets everyone's, with who wrote each. */
  ideasFor(nick) {
    if (nick.toLowerCase() !== SELLER) return { t: "ideas", ideas: this.ideasOf(nick) };
    return { t: "ideas", all: true, ideas: this.allIdeas(100).map((r) => ({ ...this.ideaJson(r), nick: r.nick })) };
  }

  replyIdea(ws, nick, m) {
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "error", code: "not_seller" });
    if (Number.isInteger(m.id)) this.answerIdea(m.id, m.status, m.reply);
    this.send(ws, this.ideasFor(nick));
  }

  /** The author's answer, to the one who wrote the idea if they are online. */
  answerIdea(id, status, reply) {
    const row = this.sql.exec("SELECT * FROM ideas WHERE id = ? AND status != 'deleted'", id).toArray()[0];
    if (!row) return;
    const to = IDEA_STATUSES.includes(status) ? status : row.status;
    const text = written(reply, MAX_IDEA, true);
    this.sql.exec("UPDATE ideas SET status = ?, reply = ?, reply_ts = ? WHERE id = ?", to, text, Date.now(), id);
    this.sendTo(row.nick, { t: "idea_update", idea: { ...this.ideaJson({ ...row, status: to, reply: text }), nick: row.nick } });
  }

  idea(ws, nick, m) {
    const text = written(m.text, MAX_IDEA + 1, true);
    if (text.length < 5 || text.length > MAX_IDEA) return this.send(ws, { t: "error", code: "idea_text" });
    const since = Date.now() - 86_400_000;
    const today = this.sql.exec("SELECT COUNT(*) AS n FROM ideas WHERE nick = ? AND ts > ?", nick, since).one().n;
    if (today >= IDEAS_PER_DAY) return this.send(ws, { t: "error", code: "idea_limit" });
    const ts = Date.now();
    const id = this.sql.exec("INSERT INTO ideas (nick, text, ts) VALUES (?, ?, ?) RETURNING id", nick, text, ts).one().id;
    this.send(ws, { t: "idea_ok", idea: { id, text, status: "new", reply: "", ts, nick } });
    if (nick.toLowerCase() !== SELLER) this.sendTo(SELLER, { t: "idea_new", idea: { id, text, status: "new", reply: "", ts, nick } });
  }

  // Only marked: the day's limit of new ideas still counts it.
  deleteIdea(ws, nick, m) {
    if (Number.isInteger(m.id)) this.sql.exec("UPDATE ideas SET status = 'deleted' WHERE id = ? AND nick = ?", m.id, nick);
    this.send(ws, this.ideasFor(nick));
  }

  async admin(request, url) {
    let params = url.searchParams;
    if (request.method === "POST") params = new URLSearchParams(await request.text());
    const key = params.get("key") ?? "";
    if (!this.env.ADMIN_KEY || key !== this.env.ADMIN_KEY) return new Response("Forbidden", { status: 403 });
    const rows = () => this.allIdeas(300);

    if (url.pathname === "/admin/ideas.json") {
      return Response.json(rows().map((r) => ({ ...this.ideaJson(r), nick: r.nick })));
    }
    if (url.pathname === "/admin/reply" && request.method === "POST") {
      this.answerIdea(Number(params.get("id")), params.get("status"), params.get("reply"));
      return Response.redirect(url.origin + "/admin?key=" + encodeURIComponent(key), 303);
    }

    const esc = (t) => String(t ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
    const label = { new: "Новая", accepted: "Принята", done: "Сделано", declined: "Отклонена" };
    const items = rows().map((r) => `
      <form class="idea ${esc(r.status)}" method="post" action="/admin/reply">
        <div class="meta"><b>${esc(r.nick)}</b> · ${new Date(r.ts).toLocaleString("ru-RU")} · #${r.id}</div>
        <div class="text">${esc(r.text)}</div>
        <input type="hidden" name="id" value="${r.id}"><input type="hidden" name="key" value="${esc(key)}">
        <textarea name="reply" placeholder="Ответ игроку (по желанию)">${esc(r.reply)}</textarea>
        <select name="status">${IDEA_STATUSES.map((s) => `<option value="${s}"${s === r.status ? " selected" : ""}>${label[s]}</option>`).join("")}</select>
        <button>Сохранить</button>
      </form>`).join("");
    const html = `<!DOCTYPE html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>UPhone — идеи</title><style>
body{font:15px system-ui,sans-serif;background:#f2f2f7;margin:0;padding:16px;color:#111}h1{font-size:24px}
.idea{background:#fff;border-radius:14px;padding:14px;margin:0 0 12px;max-width:640px;border-left:5px solid #8a8a8e}
.idea.accepted{border-color:#0a84ff}.idea.done{border-color:#34c759}.idea.declined{border-color:#ff3b30}
.meta{color:#8a8a8e;font-size:13px}.text{margin:8px 0;white-space:pre-wrap}
textarea{width:100%;box-sizing:border-box;min-height:48px;border-radius:8px;border:1px solid #ddd;padding:8px;font:inherit}
select,button{margin-top:8px;font:inherit;padding:6px 10px;border-radius:8px;border:1px solid #ccc}button{background:#0a84ff;color:#fff;border:0}
</style></head><body><h1>Идеи игроков (${rows().length})</h1>${items || "<p>Пока идей нет.</p>"}</body></html>`;
    return new Response(html, { headers: { "content-type": "text/html; charset=utf-8" } });
  }
}
