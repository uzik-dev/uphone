// UPhone relay: chats, groups and calls between players of the UPhone mod.
// One Durable Object ("Hub") holds every connection and an SQLite database of users, chats and messages.
// Protocol: JSON text frames over a WebSocket at /ws. Every frame has a type field "t".
// Binary frames are the voice and pictures of a connected call: passed to the other end, stored nowhere.
// Those that start with 4 are the music of a phone, passed to the players it said are nearby.
import { DurableObject } from "cloudflare:workers";
import { Dark, DARK_SCHEMA, TOPUP } from "./dark.js";
import { Skins, SKINS_SCHEMA } from "./skins.js";
import { Models, MODELS_SCHEMA, MODEL_TYPES } from "./models.js";
import { Bugs } from "./bugs.js";
import { Loops, LOOP_SCHEMA, LOOP_TYPES } from "./loops.js";

const PROTOCOL = 1;
const NICK = /^[A-Za-z0-9_]{1,16}$/;
// The type matters: a number passes the pattern too, and then breaks every list of names it gets into.
const isNick = (x) => typeof x === "string" && NICK.test(x);
const MAX_TEXT = 1000;
const MAX_GROUP = 50;
const MAX_NAME = 32;
const GROUPS_PER_HOUR = 10; // groups one player may make
const SCORE_GAMES = ["runner"]; // games with a table of results
const MAX_SCORE = 1_000_000;
const WORLD_EDGE = 30_000_000; // a Minecraft world ends here
const WORLD_HEIGHT = 4096;
const HISTORY_PAGE = 50;
const RATE_PER_10S = 30; // frames a connection may send in ten seconds
const PLAYER_ROOM = 3; // all connections of one player together: this many times as much
const IDEAS_PER_DAY = 5;
// Cases only the seller wears.
const OWNER_ITEMS = new Set(["c24", "c25"]);
// The darknet's stashes: how many one player may have out, how long they stay, how long a note is.
const STASHES_PER_NICK = 10;
const STASH_DAYS = 7;
const MAX_STASH_NOTE = 80;
const MAX_IDEA = 500;
const MAX_SHARE = 50; // friends one position goes to
const IDEA_STATUSES = ["new", "accepted", "done", "declined"];
const MAX_FRAME = 8_000; // characters of a JSON frame, except an upload
const MAX_FOLLOW = 300; // names one phone asks to see online; 300 of 16 characters fit in one frame
const MAX_UPLOAD_FRAME = 500_000;
const MODEL_PER_10S = 30; // 3D models listed, fetched and uploaded, counted apart from messages
const MAX_MEDIA = 330_000; // bytes of one photo or voice message (30 s of voice is 240 KB)
const MEDIA_PER_DAY = 100;
const MEDIA_KEEP_MS = 60 * 86_400_000; // photos and voice messages are deleted after two months
// Past these the oldest go: the free database holds 1 GB, and a full one stops the messages for everyone.
const MEDIA_BYTES_PER_NICK = 30_000_000;
const MEDIA_BYTES_IN_ALL = 500_000_000;
const MAX_CALL_FRAME = 65_536;
const BATCH = 8, MAX_BATCH = 16; // the first byte of a message that carries several blocks of sound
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
// Headphones ("e" + number; the wired pair, e1, is free), stickers for the back ("s" + number) and the later charms:
// New Year's, rare ones and the two halves of a heart.
Object.assign(PRICES, { e2: 250, e3: 500, e4: 250, e5: 200, e6: 150 });
for (let i = 1; i <= 10; i++) PRICES["s" + i] = 50;
for (const i of [15, 16, 17, 20, 21, 27, 28]) PRICES["h" + i] = 200; // h27, h28: the cat halves
for (const i of [18, 19]) PRICES["h" + i] = 300;
// The later paired halves (h22 is the charm with a picture of one's own): stars, a sun and a moon; priced like the hearts.
for (const i of [23, 24, 25, 26]) PRICES["h" + i] = 200;
const SEASONAL = ["h15", "h16", "h17"]; // New Year's: on sale until the middle of January
const SEASON_END = Date.UTC(2027, 0, 15);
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
const CUSTOM_CHARM = "h22"; // a charm with a picture the seller approved; unlike the case, everyone is shown it
// The things a player can ask for with a picture of their own, each with a table of the same shape.
const CUSTOM_STICKER = "s99"; // the same for a sticker on the back
const CASE_ASKS = { kind: "case", table: "personal", item: PERSONAL, state: "personal", list: "asks" };
const CHARM_ASKS = { kind: "charm", table: "personal_charm", item: CUSTOM_CHARM, state: "personalCharm", list: "charmAsks" };
const STICKER_ASKS = { kind: "sticker", table: "personal_sticker", item: CUSTOM_STICKER, state: "personalSticker", list: "stickerAsks" };
const ASKS = [CASE_ASKS, CHARM_ASKS, STICKER_ASKS];
// Leaves out of a list of orders "o" a personal one made for an earlier picture: the new one is not paid for.
const CURRENT = ASKS.map((a) => `AND NOT (item = '${a.item}' AND EXISTS (SELECT 1 FROM ${a.table} p WHERE p.nick = o.nick AND p.ts > o.ts))`).join(" ");
const asksOf = (item) => ASKS.find((a) => a.item === item) ?? null;
const asksByKind = (kind) => ASKS.find((a) => a.kind === kind) ?? CASE_ASKS; // older phones name no kind
// A sticker is its size (0: the usual one, else 1-15) * 100000000, its turn (in 5 degrees) * 1000000, its number *
// 10000 and where it is on the back.
const STICKER_SIZE = 100_000_000;
const sticker = (v) => Number.isInteger(v) && v >= 10000 && v < 16 * STICKER_SIZE && v % STICKER_SIZE < 72 * 1_000_000;
const SHOP_ITEM = /^[chpes]\d{1,2}$/;
const FREE_ITEMS = ["c1", "c2", "h1", "h2", "e1"]; // not in PRICES, but the seller may price or remove them too
const listed = (item) => Object.hasOwn(PRICES, item) || FREE_ITEMS.includes(item);
const MAX_PRICE = 1_000_000;
const MAX_EXTRA_NUMBERS = 50;
const MAX_ASKS = 40; // personal cases waiting for the seller
const isPrice = (x) => Number.isInteger(x) && x >= 0 && x <= MAX_PRICE;
/** 256 random bits as text: what a cashier is given. */
const randomKey = () => btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(32))))
  .replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
const MAX_ORDERS = 300;
const MAX_REQUESTS = 10; // orders without money one player may have waiting
const MAX_OPEN_REQUESTS = 150; // and all players together: made-up nicks do not push real orders out
const MAX_BLOCKS = 200;
// A server with no /pay: there an order is paid with diamond ore handed to one player, the cashier the seller named,
// who may approve those orders and nothing else.
const ORE_PLACE = "spm";
// Spinning a number: a balance per server (oil on neft.games, AR on spm), topped up by the seller by hand.
const SPIN_PLACES = ["neft", ORE_PLACE];
const SPIN_RARE = 0.05; // the chance that a spin gives one of the free special numbers, when there is one
const SPIN_GAP_MS = 1500; // between two spins of one player
const MAX_BALANCE = 1_000_000_000;
// A player asks for money on their balance after paying it in the game; the seller (any server) or the cashier (ore server
// only) says yes once they have seen the payment. One request per player and server, so that a double tap cannot ask twice.
const TOPUP_MAX = 100_000, TOPUP_GAP_MS = 3000, MAX_OPEN_TOPUPS = 100;
// The casino plays on the same balances. Every draw happens here, never on the phone, and the seller switches a server
// on by giving it a top bet (0 = off). Winnings are taken out by a request that the seller or the cashier pays by hand.
const CASINO_MIN_BET = 1, CASINO_TOP_BET = 100_000, CASINO_GAP_MS = 500;
// The casino has a currency of its own, the "uzhi" (ужи), kept as a balance of the place "uzhi". Players swap AR (the "spm"
// balance) for uzhi and back at the seller's rate (uzhi for one AR; 0 = swapping is off), and take AR out by request.
const UZHI = "uzhi", CASINO_PLACES = [UZHI], WITHDRAW_PLACES = [ORE_PLACE], MAX_RATE = 100_000, SWAP_GAP_MS = 500;
// Roulette: one zero (37 pockets), up to 12 bets on a spin, the sum of them is the stake that the top bet limits.
// A number pays 36 for 1 (35 to 1), red/black, odd/even and low/high pay 2, a dozen pays 3; the zero beats all but a bet on 0.
const ROULETTE_MAX_BETS = 12;
const REDS = new Set([1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36]);
// Video poker (jacks or better, 8/5): five cards, hold some, draw again once. What a hand pays for a bet of 1, by POKER_RANKS.
const POKER_RANKS = ["none", "jacks", "twopair", "trips", "straight", "flush", "full", "quads", "sflush", "royal"];
const POKER_PAYS = [0, 1, 2, 3, 4, 5, 8, 25, 50, 250];
const WITHDRAW_MAX = 100_000, WITHDRAW_GAP_MS = 3000, MAX_OPEN_WITHDRAWALS = 100;
// A slot reel: six symbols (cherry, lemon, plum, bell, star, seven), the weight of each, and what three alike pay.
// Two cherries pay 2, one pays nothing. About 94 of every 100 staked come back over a long run.
const SLOT_WEIGHTS = [8, 7, 6, 4, 2, 1];
const SLOT_PAYS = [6, 10, 16, 30, 100, 250];
const MAX_ANNOUNCE = 300, ANNOUNCE_GAP = 10_000; // a word to every phone: its length, and the pause between two
const SELLER_NAME = "UZIK";
const ORE_RATE = 10; // money for one piece of ore, until the seller says otherwise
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
const FEED_TYPES = ["feed", "feed_post", "feed_like", "feed_delete", "feed_comments", "feed_comment", "feed_comment_delete", "feed_part"];
const LIKES_PER_HOUR = 200; // likes and takings back of one player, in the feed and among the loops together
// Gifts: a thing bought for another player. The order stays the payer's; it names who gets the thing once it is paid for.
const GIFTS_WAITING = 5; // gifts one player may have waiting for money
// Connections and new names, counted by the address Cloudflare saw (a hash of it is kept, never the address itself). The
// limits are for a house, a school or a server's whole crowd behind one address, not for one script.
const IP_SOCKETS = 40; // open connections from one address
const IP_CONNECTS_PER_MINUTE = 30;
const IP_CONNECTS_PER_HOUR = 200;
const IP_NEW_NICKS_PER_HOUR = 5;
const IP_NEW_NICKS_PER_DAY = 12;
const COMMENT_TEXT = 140;
const COMMENTS_PER_HOUR = 30; // of one player
const COMMENTS_PER_POST = 100; // newest kept and shown
// A video is a few seconds of pictures, sent in parts no bigger than a photo; only the newest ones are kept.
const VIDEO_PARTS = 4;
const VIDEOS_KEEP = 30;
const VIDEOS_PER_HOUR = 2;
const PARTS_PENDING = 40; // parts of videos waiting for their posts, of all players together; the oldest go first
// Stories: a photo for a day, seen only by those its author chose.
const STORY_TYPES = ["story_list", "story_post", "story_del", "story_see"];
const STORY_MS = 86_400_000;
const STORIES_PER_NICK = 10;
const STORIES_ALL = 300; // of all players together, so that many names cannot fill the store; the oldest go first
const AUDIENCE = 100; // friends a story or one's health numbers are shown to
// A radio: its host's music and voice go to whoever tuned in, wherever they are.
const RADIO_LISTENERS = 30;
const RADIO_FRAMES_PER_10S = 800; // music and voice, 25 and about 25 a second
// Debts: only written down, the relay holds no money.
const DEBTS_PER_NICK = 30; // written by one player
const DEBTS_PER_PAIR = 5; // of those, with one and the same other player
const DEBT_NOTE = 60;
const REMIND_EVERY_MS = 3_600_000;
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
/** A Minecraft account id as 32 lowercase hex digits, or "" when it is not one. */
const normUuid = (x) => {
  const t = typeof x === "string" ? x.trim().toLowerCase().replace(/-/g, "") : "";
  return /^[0-9a-f]{32}$/.test(t) ? t : "";
};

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
    if (url.pathname === "/admin" || url.pathname === "/admin/reply" || url.pathname === "/admin/ideas.json"
      || url.pathname === "/admin/ban" || url.pathname === "/admin/unban" || url.pathname === "/admin/bans") {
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

/** Coordinates a Minecraft world can hold. */
const inWorld = (x, y, z) => Math.abs(x) <= WORLD_EDGE && Math.abs(z) <= WORLD_EDGE && Math.abs(y) <= WORLD_HEIGHT;

/** One line, without colour codes or marks that turn the writing around. */
function oneLine(value, max) {
  return String(value ?? "").replace(/[\u0000-\u001f\u007f§\u2028-\u202e\u2066-\u2069]/g, " ").trim().slice(0, max);
}

/** A uniform whole number from 0 to n - 1, from the system's random source (no modulo bias). */
function rnd(n) {
  const limit = Math.floor(4294967296 / n) * n;
  let v;
  do v = crypto.getRandomValues(new Uint32Array(1))[0]; while (v >= limit);
  return v % n;
}

/** One reel stop, weighted. */
function slotStop() {
  let r = rnd(SLOT_WEIGHTS.reduce((a, b) => a + b));
  for (let i = 0; i < SLOT_WEIGHTS.length; i++) {
    if (r < SLOT_WEIGHTS[i]) return i;
    r -= SLOT_WEIGHTS[i];
  }
  return 0;
}

/** What a bet of one gets back for three reels. */
function slotMultiplier(r) {
  if (r[0] === r[1] && r[1] === r[2]) return SLOT_PAYS[r[0]];
  return r.filter((x) => x === 0).length === 2 ? 2 : 0;
}

/** A shuffled deck of 52 cards, 0..51: suit = card / 13, rank = card % 13 + 1 (1 is the ace). */
function shuffledDeck() {
  const deck = Array.from({ length: 52 }, (_, i) => i);
  for (let i = deck.length - 1; i > 0; i--) {
    const j = rnd(i + 1);
    [deck[i], deck[j]] = [deck[j], deck[i]];
  }
  return deck;
}

/** The best total of a hand: aces count 11 while that does not break 21. */
function bjTotal(hand) {
  let sum = 0, aces = 0;
  for (const c of hand) {
    const rank = c % 13 + 1;
    sum += rank === 1 ? 11 : Math.min(rank, 10);
    if (rank === 1) aces++;
  }
  while (sum > 21 && aces > 0) {
    sum -= 10;
    aces--;
  }
  return sum;
}

const bjNatural = (hand) => hand.length === 2 && bjTotal(hand) === 21;

/** What a roulette bet gets back for a number: its stake times the multiplier, or 0. Null for a bet that makes no sense. */
function rouletteWin(bet, n) {
  const { k, v, a } = bet;
  switch (k) {
    case "n": return v === n ? a * 36 : 0;
    case "red": return n > 0 && REDS.has(n) ? a * 2 : 0;
    case "black": return n > 0 && !REDS.has(n) ? a * 2 : 0;
    case "odd": return n > 0 && n % 2 === 1 ? a * 2 : 0;
    case "even": return n > 0 && n % 2 === 0 ? a * 2 : 0;
    case "low": return n >= 1 && n <= 18 ? a * 2 : 0;
    case "high": return n >= 19 ? a * 2 : 0;
    case "dozen": return n > 0 && Math.floor((n - 1) / 12) === v ? a * 3 : 0;
    default: return null;
  }
}

/** The bets of a roulette message, cleaned, or null when anything in them is wrong. */
function rouletteBets(list) {
  if (!Array.isArray(list) || list.length < 1 || list.length > ROULETTE_MAX_BETS) return null;
  const bets = [];
  for (const b of list) {
    if (!b || typeof b !== "object" || typeof b.k !== "string" || !Number.isInteger(b.a) || b.a < 1) return null;
    if (b.v !== undefined && !Number.isInteger(b.v)) return null;
    const bet = { k: b.k, v: b.v ?? 0, a: b.a };
    if (bet.k === "n" && !(bet.v >= 0 && bet.v <= 36)) return null;
    if (bet.k === "dozen" && !(bet.v >= 0 && bet.v <= 2)) return null;
    if (rouletteWin(bet, 1) === null) return null;
    bets.push(bet);
  }
  return bets;
}

/** The rank of five cards as an index into POKER_RANKS. */
function pokerRank(hand) {
  const ranks = hand.map((c) => c % 13 + 1).sort((a, b) => a - b);
  const flush = hand.every((c) => Math.floor(c / 13) === Math.floor(hand[0] / 13));
  const counts = new Map();
  for (const r of ranks) counts.set(r, (counts.get(r) ?? 0) + 1);
  const groups = [...counts.values()].sort((a, b) => b - a);
  const distinct = counts.size === 5;
  const wheelless = distinct && ranks[4] - ranks[0] === 4;
  const broadway = distinct && ranks.join() === "1,10,11,12,13";
  const straight = wheelless || broadway || (distinct && ranks.join() === "1,2,3,4,5");
  if (straight && flush) return broadway ? 9 : 8;
  if (groups[0] === 4) return 7;
  if (groups[0] === 3 && groups[1] === 2) return 6;
  if (flush) return 5;
  if (straight) return 4;
  if (groups[0] === 3) return 3;
  if (groups[0] === 2 && groups[1] === 2) return 2;
  if (groups[0] === 2) {
    for (const [r, n] of counts) if (n === 2 && (r === 1 || r >= 11)) return 1;
  }
  return 0;
}

/** A server address as the phone says it, cut to something that can be kept with a connection. */
function placeName(v) {
  return typeof v === "string" ? v.replace(/[^\x21-\x7e]/g, "").slice(0, 64) : "";
}

export class Hub extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    // Counts are kept by connection and by player (see limited); they are lost on hibernation, which is fine.
    this.rate = new Map(); // ws or nick -> {start, count}
    this.sideRate = new Map();
    this.callRate = new Map(); // nick -> {start, count, bytes}
    this.musicRate = new Map();
    this.musicFrameRate = new Map();
    this.gameRate = new Map();
    this.tableRate = new Map();
    this.feedRate = new Map();
    this.ipRate = new Map(); // address hash -> {minute, perMinute}: only to answer a burst quickly; the hour's count is in "hits"
    this.radioRate = new Map();
    this.bazaarRate = new Map();
    this.modelRate = new Map();
    this.blockCache = new Map(); // owner -> Set of the nicks they blocked
    this.followCache = new Map(); // nick -> Set of the nicks that phone asks to see online
    this.quietCache = new Map(); // nick -> null, or the Set of those who may still see a hidden status
    this.sentOnline = new WeakMap(); // ws -> the last "online" frame it got, so that nothing is told twice
    this.sentPhones = new WeakMap(); // the same for "phones"
    this.skins = new Skins(this, {
      isArtist: (nick) => nick.toLowerCase() === SELLER || (!!env.SKIN_ARTIST && nick.toLowerCase() === env.SKIN_ARTIST.toLowerCase()),
      written,
    });
    // Who may upload and delete 3D models: the artist and the seller.
    this.models = new Models(this, {
      canManage: (nick) => nick.toLowerCase() === SELLER || (!!env.SKIN_ARTIST && nick.toLowerCase() === env.SKIN_ARTIST.toLowerCase()),
      written,
    });
    this.loops = new Loops(this, { seller: SELLER, oneLine, isNick });
    this.bugs = new Bugs(this, { author: SELLER, written, decode: fromBase64, encode: toBase64 });
    this.dark = new Dark(this, { SELLER, isNick, written, inWorld, stashDays: STASH_DAYS });
    ctx.blockConcurrencyWhile(async () => {
      this.sql.exec(DARK_SCHEMA);
      this.sql.exec(SKINS_SCHEMA);
      this.sql.exec(MODELS_SCHEMA);
      this.sql.exec(`
        CREATE TABLE IF NOT EXISTS users (nick TEXT PRIMARY KEY COLLATE NOCASE, token_hash TEXT NOT NULL, created INTEGER, last_seen INTEGER);
        CREATE TABLE IF NOT EXISTS chats (id TEXT PRIMARY KEY, kind TEXT NOT NULL, name TEXT, owner TEXT, created INTEGER, last_ts INTEGER);
        CREATE TABLE IF NOT EXISTS members (chat TEXT NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, read_id INTEGER DEFAULT 0, PRIMARY KEY (chat, nick));
        CREATE TABLE IF NOT EXISTS presence (nick TEXT PRIMARY KEY COLLATE NOCASE, allow TEXT NOT NULL);
        CREATE INDEX IF NOT EXISTS members_nick ON members (nick);
        CREATE TABLE IF NOT EXISTS messages (id INTEGER PRIMARY KEY AUTOINCREMENT, chat TEXT NOT NULL, sender TEXT NOT NULL, text TEXT NOT NULL, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS messages_chat ON messages (chat, id);
        CREATE TABLE IF NOT EXISTS ideas (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, text TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'new', reply TEXT, ts INTEGER NOT NULL, reply_ts INTEGER);
        CREATE INDEX IF NOT EXISTS ideas_nick ON ideas (nick, id);
        CREATE TABLE IF NOT EXISTS stashes (id INTEGER PRIMARY KEY AUTOINCREMENT, author TEXT NOT NULL COLLATE NOCASE, dest TEXT NOT NULL COLLATE NOCASE, server TEXT NOT NULL, dim TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, note TEXT NOT NULL, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS stashes_server ON stashes (server, id);
        CREATE TABLE IF NOT EXISTS media (id TEXT PRIMARY KEY, chat TEXT NOT NULL, sender TEXT NOT NULL COLLATE NOCASE, data BLOB NOT NULL, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS media_sender ON media (sender, ts);
        CREATE TABLE IF NOT EXISTS bans (kind TEXT NOT NULL, value TEXT NOT NULL COLLATE NOCASE, reason TEXT, ts INTEGER NOT NULL, PRIMARY KEY (kind, value));
        CREATE TABLE IF NOT EXISTS seen_uuids (nick TEXT NOT NULL COLLATE NOCASE, uuid TEXT NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY (nick, uuid));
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
        CREATE TABLE IF NOT EXISTS personal_charm (nick TEXT PRIMARY KEY COLLATE NOCASE, ask BLOB, ask_ts INTEGER, declined INTEGER NOT NULL DEFAULT 0, data BLOB, price INTEGER, ts INTEGER);
        CREATE TABLE IF NOT EXISTS personal_sticker (nick TEXT PRIMARY KEY COLLATE NOCASE, ask BLOB, ask_ts INTEGER, declined INTEGER NOT NULL DEFAULT 0, data BLOB, price INTEGER, ts INTEGER);
        CREATE TABLE IF NOT EXISTS feed (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, text TEXT NOT NULL, photo TEXT NOT NULL, data BLOB NOT NULL, w INTEGER, h INTEGER, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS feed_photo ON feed (photo);
        CREATE TABLE IF NOT EXISTS feed_likes (post INTEGER NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (post, nick));
        CREATE TABLE IF NOT EXISTS feed_log (nick TEXT NOT NULL COLLATE NOCASE, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS feed_log_nick ON feed_log (nick);
        CREATE TABLE IF NOT EXISTS market (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, title TEXT NOT NULL, text TEXT NOT NULL, price INTEGER NOT NULL, item TEXT NOT NULL, ends INTEGER NOT NULL DEFAULT 0, bid INTEGER NOT NULL DEFAULT 0, bidder TEXT COLLATE NOCASE, bids INTEGER NOT NULL DEFAULT 0, buyer TEXT COLLATE NOCASE, done INTEGER NOT NULL DEFAULT 0, told INTEGER NOT NULL DEFAULT 0, gone INTEGER NOT NULL DEFAULT 0, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS market_open ON market (done, ends);
        CREATE TABLE IF NOT EXISTS follows (nick TEXT PRIMARY KEY, list TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS market_reviews (listing INTEGER PRIMARY KEY, seller TEXT NOT NULL COLLATE NOCASE, buyer TEXT NOT NULL COLLATE NOCASE, stars INTEGER NOT NULL, text TEXT NOT NULL, gone INTEGER NOT NULL DEFAULT 0, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS market_reviews_seller ON market_reviews (seller, listing);
        CREATE TABLE IF NOT EXISTS market_log (nick TEXT NOT NULL COLLATE NOCASE, kind TEXT NOT NULL, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS group_avatars (chat TEXT PRIMARY KEY, data BLOB NOT NULL, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS scores (game TEXT NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, score INTEGER NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY (game, nick));
        CREATE TABLE IF NOT EXISTS place_prices (place TEXT NOT NULL, item TEXT NOT NULL, price INTEGER NOT NULL, who TEXT NOT NULL DEFAULT '', ts INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (place, item));
        CREATE TABLE IF NOT EXISTS balances (nick TEXT NOT NULL COLLATE NOCASE, place TEXT NOT NULL, amount INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (nick, place));
        CREATE TABLE IF NOT EXISTS spin_prices (place TEXT PRIMARY KEY, price INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS topups (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, place TEXT NOT NULL, amount INTEGER NOT NULL, ts INTEGER NOT NULL, UNIQUE (nick, place));
        CREATE TABLE IF NOT EXISTS casino_cfg (place TEXT PRIMARY KEY, max_bet INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS casino_rate (k INTEGER PRIMARY KEY CHECK (k = 1), rate INTEGER NOT NULL, base INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS withdrawals (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, place TEXT NOT NULL, amount INTEGER NOT NULL, ts INTEGER NOT NULL, UNIQUE (nick, place));
        CREATE TABLE IF NOT EXISTS bj (nick TEXT PRIMARY KEY COLLATE NOCASE, place TEXT NOT NULL, bet INTEGER NOT NULL, deck TEXT NOT NULL, player TEXT NOT NULL, dealer TEXT NOT NULL, doubled INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS vp (nick TEXT PRIMARY KEY COLLATE NOCASE, place TEXT NOT NULL, bet INTEGER NOT NULL, deck TEXT NOT NULL, hand TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS balance_log (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, place TEXT NOT NULL, delta INTEGER NOT NULL, by_nick TEXT NOT NULL, why TEXT NOT NULL, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS announces (id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT NOT NULL, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS cashiers (place TEXT PRIMARY KEY, nick TEXT COLLATE NOCASE, key_hash TEXT, active INTEGER NOT NULL DEFAULT 0, rate INTEGER NOT NULL, sold INTEGER NOT NULL DEFAULT 0, ores INTEGER NOT NULL DEFAULT 0);
      `);
      this.sql.exec("INSERT OR IGNORE INTO cashiers (place, rate) VALUES (?, ?)", ORE_PLACE, ORE_RATE);
      try {
        // Whom the seller of a plain sale named as its buyer, until that player says yes or no.
        this.sql.exec("ALTER TABLE market ADD COLUMN offer TEXT COLLATE NOCASE");
      } catch {
        // already there
      }
      try {
        // A service is not used up by a sale: each order of it becomes a deal of its own.
        this.sql.exec("ALTER TABLE market ADD COLUMN service INTEGER NOT NULL DEFAULT 0");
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
      try {
        // The phone of the last login reads payments for headphones, stickers and the later charms.
        this.sql.exec("ALTER TABLE users ADD COLUMN wear INTEGER");
      } catch {
        // already there
      }
      try {
        // The phone of the last login shows the seller requests made without money, and reads payments for own stickers.
        this.sql.exec("ALTER TABLE users ADD COLUMN requests INTEGER");
      } catch {
        // already there
      }
      this.sql.exec(`
        CREATE TABLE IF NOT EXISTS feed_comments (id INTEGER PRIMARY KEY AUTOINCREMENT, post INTEGER NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, text TEXT NOT NULL, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS feed_comments_post ON feed_comments (post, id);
        CREATE TABLE IF NOT EXISTS comment_log (nick TEXT NOT NULL COLLATE NOCASE, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS comment_log_nick ON comment_log (nick);
        CREATE TABLE IF NOT EXISTS feed_video (post INTEGER NOT NULL, part INTEGER NOT NULL, data BLOB NOT NULL, PRIMARY KEY (post, part));
        CREATE TABLE IF NOT EXISTS feed_parts (nick TEXT NOT NULL COLLATE NOCASE, nonce TEXT NOT NULL, part INTEGER NOT NULL, data BLOB NOT NULL, ts INTEGER NOT NULL, PRIMARY KEY (nick, part));
        CREATE TABLE IF NOT EXISTS stories (id INTEGER PRIMARY KEY AUTOINCREMENT, nick TEXT NOT NULL COLLATE NOCASE, data BLOB NOT NULL, w INTEGER, h INTEGER, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS story_to (story INTEGER NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, seen INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (story, nick));
        CREATE TABLE IF NOT EXISTS debts (id INTEGER PRIMARY KEY AUTOINCREMENT, creditor TEXT NOT NULL COLLATE NOCASE, debtor TEXT NOT NULL COLLATE NOCASE, amount INTEGER NOT NULL, note TEXT NOT NULL, state INTEGER NOT NULL, ts INTEGER NOT NULL, reminded INTEGER NOT NULL DEFAULT 0, author TEXT NOT NULL COLLATE NOCASE);
        CREATE TABLE IF NOT EXISTS health (nick TEXT PRIMARY KEY COLLATE NOCASE, steps INTEGER NOT NULL, mined INTEGER NOT NULL, deaths INTEGER NOT NULL, ts INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS health_to (nick TEXT NOT NULL COLLATE NOCASE, friend TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY (nick, friend));
      `);
      this.sql.exec(LOOP_SCHEMA);
      this.loops.migrate();
      this.sql.exec(`
        CREATE TABLE IF NOT EXISTS hits (kind TEXT NOT NULL, k TEXT NOT NULL, hour INTEGER NOT NULL, n INTEGER NOT NULL, PRIMARY KEY (kind, k));
        CREATE TABLE IF NOT EXISTS ip_nicks (ip TEXT NOT NULL, nick TEXT NOT NULL COLLATE NOCASE, ts INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS ip_nicks_ip ON ip_nicks (ip, ts);
      `);
      try {
        // Who a thing bought with this order is for; empty when it is for the buyer.
        this.sql.exec("ALTER TABLE orders ADD COLUMN gift TEXT COLLATE NOCASE");
      } catch {
        // already there
      }
      try {
        // How many parts the video of a post has; empty for a photo.
        this.sql.exec("ALTER TABLE feed ADD COLUMN video INTEGER");
      } catch {
        // already there
      }
      try {
        // Asked for from another server: nothing is paid, the seller hands it over or not.
        this.sql.exec("ALTER TABLE orders ADD COLUMN away INTEGER");
      } catch {
        // already there
      }
      try {
        // The phone of the last login shows a chat whose other side goes by another name.
        this.sql.exec("ALTER TABLE users ADD COLUMN dark INTEGER");
      } catch {
        // already there
      }
      try {
        // Where an order is paid with ore, and how much of it was asked for; empty for every other order.
        this.sql.exec("ALTER TABLE orders ADD COLUMN place TEXT");
      } catch {
        // already there
      }
      try {
        this.sql.exec("ALTER TABLE orders ADD COLUMN ores INTEGER");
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
    // Cloudflare puts the address of the phone in this header. A local run has none, or the machine's own address (every
    // test and every player of a local relay is that one), and counting those would shut them out.
    const address = request.headers.get("CF-Connecting-IP");
    const local = !address || address === "127.0.0.1" || address === "::1" || address === "::ffff:127.0.0.1";
    const ip = local ? null : (await sha256("uphone-ip:" + address)).slice(0, 16);
    if (ip && this.tooManyConnections(ip)) return new Response("Too many connections", { status: 429, headers: { "Retry-After": "60" } });
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({ nick: null, ip });
    return new Response(null, { status: 101, webSocket: client });
  }

  /** Counts a new connection from this address; true when it is one too many. */
  tooManyConnections(ip) {
    const now = Date.now();
    let r = this.ipRate.get(ip);
    if (!r || now - r.minute > 60_000) {
      if (this.ipRate.size > 5000) this.ipRate.clear();
      r = { minute: now, perMinute: 0 };
      this.ipRate.set(ip, r);
    }
    // A refused connection costs nothing but this answer: the count is written only for those let in.
    if (++r.perMinute > IP_CONNECTS_PER_MINUTE) return true;
    let open = 0;
    for (const ws of this.ctx.getWebSockets()) if (ws.deserializeAttachment()?.ip === ip) open++;
    return open >= IP_SOCKETS || this.hourlyOver("ip", ip, IP_CONNECTS_PER_HOUR);
  }

  /**
   * Counts one more of this kind for this key in the hour of the clock, in the database, so that a pause (the object
   * sleeps after a few idle seconds and forgets what it holds in memory) gives no new start. True, and nothing written,
   * when the hour already holds the most.
   */
  hourlyOver(kind, key, max) {
    const hour = Math.floor(Date.now() / 3_600_000);
    const row = this.sql.exec("SELECT hour, n FROM hits WHERE kind = ? AND k = ?", kind, key).toArray()[0];
    const n = row?.hour === hour ? row.n : 0;
    if (n >= max) return true;
    if (!row || row.hour !== hour) this.sql.exec("DELETE FROM hits WHERE hour < ?", hour);
    this.sql.exec("INSERT OR REPLACE INTO hits (kind, k, hour, n) VALUES (?, ?, ?, ?)", kind, key, hour, n + 1);
    return false;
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
    const shuts = []; // folding phones that are shut
    const kits = {}; // headphones, charm and stickers; headphones are worn with the phone put away too
    const pairs = new Map(); // who each player's heart is paired with
    for (const ws of this.ctx.getWebSockets()) {
      const a = ws.deserializeAttachment();
      if (a?.nick && a.pair) pairs.set(a.nick.toLowerCase(), a.pair);
    }
    for (const ws of this.ctx.getWebSockets()) {
      const a = ws.deserializeAttachment();
      if (a?.nick && (a.buds || a.charm || a.stickers?.length || a.cracked)) {
        const me = a.nick.toLowerCase();
        kits[me] = { b: a.buds ?? 0, h: a.charm ?? 0, s: a.stickers ?? [], a: a.spot ?? 0, x: a.cracked ?? 0 };
        // A partner is told only when both named each other: a one-sided choice stays private.
        if (a.pair && pairs.get(a.pair) === me) kits[me].p = a.pair;
      }
      if (a?.nick && a.phone) {
        out.set(a.nick.toLowerCase(), a.nick);
        looks[a.nick.toLowerCase()] = a.look ?? 0;
        styles[a.nick.toLowerCase()] = a.style ?? 0;
        if (a.ear) ears.push(a.nick.toLowerCase());
        if (a.shut) shuts.push(a.nick.toLowerCase());
      }
    }
    return { nicks: [...out.values()], looks, styles, ears, shuts, kits };
  }

  /** Each phone is told only of the players it sees, and only when that changed. */
  pushPhones() {
    const all = this.phoneList();
    const where = this.whereAll();
    for (const s of this.ctx.getWebSockets()) {
      const nick = this.nickOf(s);
      if (!nick) continue;
      this.sendChanged(s, this.sentPhones, { t: "phones", ...this.phonesFor(nick, all, where) });
    }
  }

  sendChanged(ws, sent, obj) {
    const text = JSON.stringify(obj);
    if (sent.get(ws) === text) return;
    try {
      ws.send(text);
      sent.set(ws, text);
    } catch {
      // closed socket; the close handler cleans up
    }
  }

  /**
   * The part of the phone list about the players this one sees. One with a hidden status is left out unless this player
   * is let in or stands on the same Minecraft server, where the phone in their hand is there to be looked at.
   */
  phonesFor(nick, all = this.phoneList(), where = this.whereAll()) {
    const seen = this.sees(nick);
    const here = where[nick.toLowerCase()];
    const sees = (n) => seen(n) && (!this.quiets(n, nick) || (!!here && where[n.toLowerCase()] === here));
    const pick = (o) => Object.fromEntries(Object.entries(o).filter(([k]) => sees(k)));
    return {
      nicks: all.nicks.filter(sees), looks: pick(all.looks), styles: pick(all.styles),
      ears: all.ears.filter(sees), shuts: all.shuts.filter(sees), kits: pick(all.kits),
    };
  }

  // ---- who sees whom ----

  /** The nicks (lower case) this phone asked for. A phone too old to ask sees the people it has chats with. */
  followOf(nick) {
    const key = nick.toLowerCase();
    let set = this.followCache.get(key);
    if (set) return set;
    const row = this.sql.exec("SELECT list FROM follows WHERE nick = ?", key).toArray()[0];
    set = new Set(row ? JSON.parse(row.list)
      : this.sql.exec("SELECT DISTINCT o.nick AS nick FROM members m JOIN members o ON o.chat = m.chat WHERE m.nick = ?", nick)
        .toArray().map((r) => r.nick.toLowerCase()));
    if (!row) set.older = true; // that phone has not sent its contacts: a version before 2.4.0
    this.followCache.set(key, set);
    return set;
  }

  /** Written only when it changed. */
  setFollow(nick, names) {
    const key = nick.toLowerCase();
    if (!Array.isArray(names)) { // an older phone: whatever a newer one left here no longer holds
      this.sql.exec("DELETE FROM follows WHERE nick = ?", key);
      this.followCache.delete(key);
      return;
    }
    const list = [...new Set(names.filter((n) => typeof n === "string" && isNick(n)).map((n) => n.toLowerCase()))]
      .slice(0, MAX_FOLLOW).sort();
    const text = JSON.stringify(list);
    const row = this.sql.exec("SELECT list FROM follows WHERE nick = ?", key).toArray()[0];
    if (row?.list !== text) this.sql.exec("INSERT OR REPLACE INTO follows (nick, list) VALUES (?, ?)", key, text);
    this.followCache.set(key, new Set(list));
  }

  /**
   * Whom this player sees: the seller everyone, others those they follow and those who follow them (so that a call or a
   * game from somebody who added them still works). A phone too old to send its contacts lists whatever it is told on
   * its screens, so it is told only about those it has a chat with, and about who it is ringing or talking with (it
   * ends a call whose other side is not online).
   */
  sees(nick) {
    const me = nick.toLowerCase();
    if (me === SELLER) return () => true;
    const mine = this.followOf(nick);
    const talking = mine.older ? this.talkingWith(me) : null;
    return (other) => {
      const them = other.toLowerCase();
      return them === me || mine.has(them) || (talking ? talking.has(them) : this.followOf(other).has(me));
    };
  }

  /** Who rings or talks with this player, under their own name. */
  talkingWith(me) {
    const out = new Set();
    for (const ws of this.ctx.getWebSockets()) {
      const a = ws.deserializeAttachment();
      const nick = this.nickOf(ws)?.toLowerCase();
      if (nick === me) for (const them of [a?.ringing, a?.peer]) { if (them) out.add(them); }
      else if (nick && !a?.alias && (a?.ringing === me || a?.peer === me)) out.add(nick);
    }
    return out;
  }

  /**
   * Who shows themselves to this player by ringing them or being in an accepted call with them, under their own name.
   * Ringing somebody reveals nothing about them.
   */
  revealedTo(me) {
    const out = new Set();
    for (const ws of this.ctx.getWebSockets()) {
      const a = ws.deserializeAttachment();
      if (a?.nick && !a.alias && (a.ringing === me || a.peer === me)) out.add(a.nick.toLowerCase());
    }
    return out;
  }

  /** New chat partners: a phone that is told only about those must have its set read again. */
  partnersChanged(nicks) {
    let stale = false;
    for (const n of nicks) {
      const key = n.toLowerCase();
      if (this.followCache.get(key)?.older) stale = this.followCache.delete(key);
    }
    if (stale) this.broadcastOnline();
  }

  /** The Minecraft server each phone is on; told to the seller alone. */
  whereAll() {
    const out = {};
    for (const ws of this.ctx.getWebSockets()) {
      const a = ws.deserializeAttachment();
      if (a?.nick && a.at) out[a.nick.toLowerCase()] = a.at;
    }
    return out;
  }

  /** Whether {@code owner} has hidden their status from {@code viewer}: a row means hidden, its list is who still may. */
  quiets(owner, viewer) {
    const key = owner.toLowerCase();
    let allow = this.quietCache.get(key);
    if (allow === undefined) {
      const row = this.sql.exec("SELECT allow FROM presence WHERE nick = ?", key).toArray()[0];
      allow = row ? new Set(JSON.parse(row.allow)) : null;
      this.quietCache.set(key, allow);
    }
    const them = viewer.toLowerCase();
    return allow !== null && key !== them && !allow.has(them);
  }

  /** The phone's switch "hide my status", with the people it stays open to. */
  presence(ws, nick, m) {
    const key = nick.toLowerCase();
    const list = m.hide === true ? JSON.stringify([...new Set((Array.isArray(m.allow) ? m.allow : [])
      .filter((n) => typeof n === "string" && isNick(n)).map((n) => n.toLowerCase()))].slice(0, MAX_FOLLOW).sort()) : null;
    const row = this.sql.exec("SELECT allow FROM presence WHERE nick = ?", key).toArray()[0];
    if ((row?.allow ?? null) === list) return;
    if (list === null) this.sql.exec("DELETE FROM presence WHERE nick = ?", key);
    else this.sql.exec("INSERT OR REPLACE INTO presence (nick, allow) VALUES (?, ?)", key, list);
    this.quietCache.delete(key);
    this.broadcastOnline();
    this.pushPhones();
  }

  /** When the other side of a chat was last here. Told only to somebody they have written to themselves. */
  seenGet(ws, nick, m) {
    const them = m.nick ?? "";
    if (!isNick(them) || this.hides(them, nick) || this.hides(nick, them)) return;
    const wrote = this.sql.exec("SELECT 1 FROM messages WHERE chat = ? AND sender = ? COLLATE NOCASE LIMIT 1", dmId(nick, them), them).toArray();
    if (!wrote.length) return;
    if (this.quiets(them, nick)) return this.send(ws, { t: "seen", nick: them, recent: true });
    if (this.sockets(them).length) return this.send(ws, { t: "seen", nick: them, online: true });
    const at = this.sql.exec("SELECT last_seen FROM users WHERE nick = ?", them).toArray()[0]?.last_seen ?? 0;
    this.send(ws, { t: "seen", nick: them, at });
  }

  onlineFrame(nick, all = this.onlineNicks()) {
    const seller = nick.toLowerCase() === SELLER;
    // One who has hidden their status is simply not there, except for whom they ring or talk with.
    let revealed = null;
    const nicks = this.onlineFor(nick, all.filter(this.sees(nick)))
      .filter((n) => !this.quiets(n, nick) || (revealed ??= this.revealedTo(nick.toLowerCase())).has(n.toLowerCase()));
    return {
      t: "online", nicks, hidden: this.hiddenFrom(nick),
      ...(seller ? { where: Object.fromEntries(Object.entries(this.whereAll()).filter(([n]) => !this.quiets(n, nick))) } : {}),
    };
  }

  welcomeOnline(nick) {
    const { t, nicks, ...rest } = this.onlineFrame(nick);
    return { online: nicks, ...rest };
  }

  /** The phone changed its contacts, came to another server, or other players are around it. */
  view(ws, nick, m) {
    this.setFollow(nick, m.follow);
    this.keep(ws, { at: placeName(m.where), deaf: m.deaf === true });
    this.pushPhones();
    this.broadcastOnline();
  }

  setPhone(ws, nick, m) {
    const asked = Number.isInteger(m.m) && m.m >= 0 && m.m < 8 ? m.m : 0;
    const color = Number.isInteger(m.c) && m.c >= 0 && m.c < 6 ? m.c : 0;
    // Case and charm. The limit is generous so that new ones need no new relay.
    const part = (n) => (Number.isInteger(n) && n >= 0 && n < 100 ? n : 0);
    // Others are not shown what was never paid for.
    const have = new Set(this.owned(nick));
    const gone = new Set(this.gone());
    const seller = nick.toLowerCase() === SELLER;
    // On a server that is not one of the two where things are sold, the phone says so and everything is free to wear.
    const free = m.free === true;
    // A personal case is its owner's alone: others see a bare phone.
    const worn = (kind, n) => {
      const item = kind + n;
      if (item === PERSONAL) return 0;
      if (OWNER_ITEMS.has(item)) return seller ? n : 0;
      if (item === CUSTOM_CHARM || item === CUSTOM_STICKER) return have.has(item) || seller ? n : 0;
      if (have.has(item)) return n;
      if (gone.has(item)) return 0;
      return seller || free || !this.priceOf(item, nick) ? n : 0;
    };
    const make = worn("p", asked); // a model that was not paid for is shown as the first one
    const stickers = (Array.isArray(m.st) ? m.st.slice(0, 3) : []).filter(
      (v) => sticker(v) && worn("s", Math.floor(v / 10000) % 100) > 0);
    const spot = Number.isInteger(m.a) && m.a >= 0 && m.a < 1100 ? m.a : 0;
    const pair = typeof m.pr === "string" && isNick(m.pr) ? m.pr.toLowerCase() : "";
    this.keep(ws, { nick, spot, pair, buds: worn("e", part(m.b)), charm: worn("h", part(m.h)), stickers, phone: m.on === true, look: make * 10 + color + (m.s === true ? 100 : 0), ear: m.e === true, shut: m.f === true,
      cracked: Number.isInteger(m.x) && m.x > 0 && m.x <= 4 ? m.x : 0,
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
    const me = nick.toLowerCase();
    // An answer to a caller who goes by another name finds the connection that wears it.
    const masked = m.op === "invite" ? null : this.ctx.getWebSockets().find((s) => {
      const a = s.deserializeAttachment();
      return a?.alias?.toLowerCase() === to.toLowerCase() && (a.ringing === me || a.peer === me);
    });
    const there = masked ? [masked] : this.sockets(to);
    // To someone they blocked, a phone looks switched off.
    if (there.length === 0 || (m.op === "invite" && this.hides(to, nick))) {
      if (m.op === "invite") this.send(ws, { t: "call", from: to, op: "unavailable" });
      return;
    }
    const them = masked ? this.nickOf(masked).toLowerCase() : to.toLowerCase();
    // The name this connection goes by towards them: a new one at an invite, later the same.
    const before = ws.deserializeAttachment();
    let alias = before?.ringing === them || before?.peer === them ? before.alias ?? null : null;
    if (m.op === "invite") {
      alias = null;
      if (typeof m.as === "string" && m.as) {
        const code = this.ctx.storage.transactionSync(() => this.dark.wear(nick, m.as, to, m.at));
        if (code) {
          this.send(ws, { t: "dark_error", code });
          return this.send(ws, { t: "call", from: to, op: "unavailable" });
        }
        alias = m.as;
      }
    }
    if (m.op === "invite" || m.op === "accept") this.leaveRoom(ws);
    if (m.op === "invite") {
      this.keep(ws, { ringing: them, peer: null, alias });
    } else if (m.op === "accept") {
      const caller = there.find((s) => s.deserializeAttachment()?.ringing === me);
      if (caller) {
        this.keep(caller, { ringing: null, peer: me });
        this.keep(ws, { ringing: null, peer: them, alias: null });
      }
    } else {
      this.hangUp(ws, them);
      for (const s of there) this.hangUp(s, me);
    }
    // "unlisted": the phone must not end the call because no player of that name is online.
    const msg = { t: "call", from: alias ?? nick, op: m.op, video: m.video === true, ...(alias ? { unlisted: true } : {}) };
    // An older phone, or one the other side hides from, has to see the caller online before it hears of the call
    // (the one who answers too); when the call is over the list goes back. A new call also drops the one before it.
    const hidden = [them, before?.ringing, before?.peer].some((x) => x && (this.quiets(x, nick) || this.quiets(nick, x)));
    if (hidden || this.followOf(them).older || this.followOf(nick).older) this.broadcastOnline();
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
    const before = ws.deserializeAttachment();
    this.keep(ws, { room: chat, ringing: null, peer: null });
    if (before?.ringing || before?.peer) this.broadcastOnline(); // a call dropped for the group may have shown a hidden one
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
    const own = asksOf(item);
    if (own) {
      const row = this.sql.exec(`SELECT price FROM ${own.table} WHERE nick = ? AND data IS NOT NULL`, nick).toArray()[0];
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
    const own = asksOf(item);
    if (own) {
      const mine = this.sql.exec(`SELECT ts FROM ${own.table} WHERE nick = ?`, buyer).toArray()[0];
      if (!mine || row.ts < mine.ts) return undefined;
    }
    return row.price;
  }

  /** Cases and charms the seller took out of the shop; whoever bought one keeps it. */
  gone() {
    const taken = this.sql.exec("SELECT item FROM gone").toArray().map((r) => r.item);
    return Date.now() < SEASON_END ? taken : [...new Set([...taken, ...SEASONAL])];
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
    const state = ({ table, item }) => {
      const row = this.sql.exec(
        `SELECT ask IS NOT NULL AS waiting, declined, ts, data IS NOT NULL AS ready, price FROM ${table} WHERE nick = ?`,
        nick).toArray()[0];
      if (row?.ready) shop[item] = row.price;
      return { waiting: !!row?.waiting, declined: !!row?.declined, v: row?.ready ? row.ts : 0 };
    };
    const states = Object.fromEntries(ASKS.map((a) => [a.state, state(a)]));
    const gone = this.gone();
    // Money for a phone is lost on a seller's jar that cannot read it: none is sold until it can.
    if (!this.sql.exec("SELECT 1 FROM users WHERE nick = ? AND phones = 1", SELLER).toArray().length) {
      for (const item of ["p4", "p5", "p6"]) delete shop[item];
    }
    // The same for headphones, stickers and the later charms.
    if (!this.sql.exec("SELECT 1 FROM users WHERE nick = ? AND wear = 1", SELLER).toArray().length) {
      for (const item of Object.keys(shop)) if (/^[es]\d|^h(1[5-9]|2[0-6])$/.test(item)) delete shop[item];
    }
    if (!this.takesRequests()) delete shop.s99; // the same for the sticker with the buyer's own picture
    const out = { shop, gone, extra, ...states };
    const cashier = this.cashier();
    // Nobody is told to hand ore to a name that has not shown it holds the key: a mistyped one never can.
    if (cashier.active) out.ore = { to: cashier.nick, rate: cashier.rate, prices: this.orePrices() };
    // A phone older than "gone" takes every priced item for sale: what is removed is left out for those without it.
    if (nick.toLowerCase() !== SELLER) {
      const have = new Set(this.owned(nick));
      for (const item of gone) if (!have.has(item)) delete shop[item];
    }
    if (nick.toLowerCase() === SELLER) {
      const asks = ({ table }) => this.sql.exec(
        `SELECT nick, ask_ts AS v, data IS NOT NULL AS had FROM ${table} WHERE ask IS NOT NULL ORDER BY ask_ts LIMIT ?`, MAX_ASKS)
        .toArray().map((r) => ({ nick: r.nick, v: r.v, had: !!r.had }));
      for (const a of ASKS) out[a.list] = asks(a);
      out.cashier = { nick: cashier.nick ?? "", on: !!cashier.active, rate: cashier.rate, sold: cashier.sold, ores: cashier.ores, prices: this.orePrices() };
    }
    return out;
  }

  /** The seller's phone is new enough to tell an order without money from a paid one. */
  takesRequests() {
    return this.sql.exec("SELECT 1 FROM users WHERE nick = ? AND requests = 1", SELLER).toArray().length > 0;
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
    if (m.t === "number_give") return this.giveTo(ws, fail, m.nick, num);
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

  /**
   * The seller hands a player a number of their own choosing, for nothing. It must be free and the player must be known to
   * the relay; the number they had goes back to the pool, and so does a listing of it. A number the seller has on sale is
   * taken off sale (unless somebody's money is on its way to it).
   */
  giveTo(ws, fail, to, num) {
    if (typeof to !== "string" || !isNick(to)) return fail("nick");
    const target = this.sql.exec("SELECT nick FROM users WHERE nick = ?", to).toArray()[0]?.nick;
    if (!target) return fail("gift_to");
    const owner = this.ownerOf(num);
    if (owner) return fail(owner.toLowerCase() === target.toLowerCase() ? "gift_has" : "taken");
    if (this.sql.exec("SELECT 1 FROM orders WHERE item = ? AND ts > ? LIMIT 1", "n" + num, Date.now() - RESERVE_MS).toArray().length) return fail("held");
    this.sql.exec("DELETE FROM extra_numbers WHERE num = ?", num);
    this.sql.exec("DELETE FROM sales WHERE nick = ?", target);
    this.sql.exec("UPDATE wants SET ts = 0 WHERE buyer = ? AND done IS NULL", target); // asked for with the old number
    if (this.numberOf(target)) this.sql.exec("UPDATE numbers SET num = ?, ts = ? WHERE nick = ?", num, Date.now(), target);
    else this.sql.exec("INSERT INTO numbers (num, nick, ts) VALUES (?, ?, ?)", num, target, Date.now());
    this.sendTo(target, { t: "number_bought", number: num });
    this.send(ws, { t: "number_gave", number: num, nick: target });
    this.pushShop();
    this.pushNumbers();
  }

  /** A player sends a picture for a case of their own, or takes the request back. */
  askPersonal(ws, nick, m) {
    const { table } = asksByKind(m.kind);
    if (typeof m.data !== "string") return this.send(ws, { t: "error", code: "bad_media" });
    if (m.data) {
      let bytes;
      try {
        bytes = fromBase64(m.data);
      } catch {
        return this.send(ws, { t: "error", code: "bad_media" });
      }
      if (bytes.length > MAX_AVATAR || bytes[0] !== 0xff || bytes[1] !== 0xd8) return this.send(ws, { t: "error", code: "bad_media" });
      const waiting = this.sql.exec(`SELECT COUNT(*) AS n FROM ${table} WHERE ask IS NOT NULL AND nick <> ?`, nick).one().n;
      if (waiting >= MAX_ASKS) return this.send(ws, { t: "shop_error", code: "full" });
      // The approved picture, if there is one, stays until the new one is approved.
      this.sql.exec(`INSERT INTO ${table} (nick, ask, ask_ts) VALUES (?, ?, ?)
        ON CONFLICT (nick) DO UPDATE SET ask = excluded.ask, ask_ts = excluded.ask_ts, declined = 0`, nick, bytes.buffer, Date.now());
    } else {
      this.sql.exec(`UPDATE ${table} SET ask = NULL, declined = 0 WHERE nick = ?`, nick);
    }
    this.pushShop([nick.toLowerCase(), SELLER]);
  }

  /** The seller approves a waiting picture at a price, or turns it down. */
  answerPersonal(ws, nick, m) {
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "error", code: "not_seller" });
    if (!isNick(m.nick)) return this.send(ws, { t: "error", code: "bad_nick" });
    const { table, item } = asksByKind(m.kind);
    const row = this.sql.exec(`SELECT ask_ts FROM ${table} WHERE nick = ? AND ask IS NOT NULL`, m.nick).toArray()[0];
    // The picture answered must be the one that was seen.
    if (!row || row.ask_ts !== m.v) return this.pushShop([SELLER]);
    if (m.ok === true) {
      if (!isPrice(m.price)) return this.send(ws, { t: "shop_error", code: "price" });
      this.sql.exec(`UPDATE ${table} SET data = ask, ask = NULL, declined = 0, price = ?, ts = ? WHERE nick = ?`, m.price, Date.now(), m.nick);
      // A new picture is a new purchase, unless it is free.
      this.sql.exec("DELETE FROM unlocks WHERE nick = ? AND item = ?", m.nick, item);
      if (m.price === 0) this.unlock(m.nick, item);
      else this.sendTo(m.nick, { t: "owned", items: this.owned(m.nick) });
    } else {
      this.sql.exec(`UPDATE ${table} SET ask = NULL, declined = 1 WHERE nick = ?`, m.nick);
    }
    this.pushShop([m.nick.toLowerCase(), SELLER]);
    this.pushOrders(m.nick);
    this.pushOrders(nick);
  }

  /**
   * The approved picture for its owner; the seller also sees any player's, and the waiting one. An approved charm or
   * sticker that was paid for is shown to everyone, as it is in plain sight.
   */
  personalPicture(ws, nick, m) {
    if (!isNick(m.nick)) return this.send(ws, { t: "error", code: "bad_nick" });
    const seller = nick.toLowerCase() === SELLER;
    const { table, item, kind } = asksByKind(m.kind);
    const shown = item !== PERSONAL && m.ask !== true && (m.nick.toLowerCase() === SELLER || this.owned(m.nick).includes(item));
    if (!seller && !shown && m.nick.toLowerCase() !== nick.toLowerCase()) return this.send(ws, { t: "error", code: "not_seller" });
    const ask = m.ask === true && seller;
    const row = this.sql.exec(
      ask ? `SELECT ask AS data, ask_ts AS v FROM ${table} WHERE nick = ?` : `SELECT data, ts AS v FROM ${table} WHERE nick = ?`,
      m.nick).toArray()[0];
    this.send(ws, { t: "personal_data", nick: m.nick, ask, kind,
      ...(row?.data ? { v: row.v, data: toBase64(row.data) } : { v: 0 }) });
  }

  owned(nick) {
    return this.sql.exec("SELECT item FROM unlocks WHERE nick = ?", nick).toArray().map((r) => r.item);
  }

  /** The seller sees every waiting purchase, a buyer their own. */
  ordersFor(nick) {
    const rows = nick.toLowerCase() === SELLER
      // A seller's phone too old to mark them is not shown orders without money: they would look paid for.
      ? this.sql.exec(`SELECT nick, item, price, away, place, ores, gift FROM orders ${this.takesRequests() ? "" : "WHERE away IS NULL"}
          ORDER BY ts LIMIT ?`, MAX_ORDERS)
      // A personal order made for an earlier picture is not the buyer's any more: the new one is not paid for.
      : this.sql.exec(`SELECT nick, item, price, away, place, ores, gift FROM orders o WHERE nick = ? ${CURRENT} ORDER BY ts`, nick);
    // A gift is named only where it is set; an older phone does not look for the field, a null would be one more thing to read.
    return rows.toArray().map((r) => (r.gift ? r : (delete r.gift, r)));
  }

  pushOrders(nick) {
    if (this.sockets(nick).length) this.sendTo(nick, { t: "orders", orders: this.ordersFor(nick) });
    if (nick.toLowerCase() === SELLER) this.pushCashier(); // what changed for the seller may have changed for the cashier
  }

  /**
   * A thing bought for another player ("gift": their nick; "to" already names the owner of a number on sale): the buyer
   * pays as always and the order names who gets it. Only what the shop
   * sells to everyone at one price (no numbers, no personal pictures, nothing only the seller wears).
   */
  checkGift(ws, nick, m) {
    const fail = (code) => {
      this.send(ws, { t: "shop_error", code });
      return null;
    };
    if (!isNick(m.gift) || m.gift.toLowerCase() === nick.toLowerCase()) return fail("gift_to");
    const item = m.item;
    if (typeof item !== "string" || !SHOP_ITEM.test(item) || asksOf(item) || OWNER_ITEMS.has(item)) return fail("gift_item");
    const price = this.priceOf(item, nick);
    if (price === undefined || price === 0 || this.gone().includes(item)) return fail("gift_item");
    const to = this.sql.exec("SELECT nick FROM users WHERE nick = ?", m.gift).toArray()[0]?.nick;
    // A player who blocked the buyer (or was blocked by them) is not found at all.
    if (!to || this.apart(nick, to)) return fail("gift_to");
    if (this.owned(to).includes(item)) return fail("gift_has");
    const waiting = this.sql.exec("SELECT COUNT(*) AS n FROM orders WHERE nick = ? AND gift IS NOT NULL AND ts > ? AND item <> ?",
      nick, Date.now() - WANT_MS, item).one().n;
    if (waiting >= GIFTS_WAITING) return fail("gift_many");
    return to;
  }

  buy(ws, nick, m) {
    const self = typeof m.gift === "string" && m.gift.toLowerCase() === nick.toLowerCase();
    if (m.gift !== undefined && m.gift !== null && !self && typeof m.item === "string") {
      const to = this.checkGift(ws, nick, m);
      if (!to) return;
      if (m.away === true) return this.request(ws, nick, m.item, m.place, to);
      this.order(nick, m.item, false, false, to);
      this.pushOrders(nick);
      this.pushOrders(SELLER);
      return;
    }
    // Only the shop's own things are asked for without money: a number is one player's, and another's is theirs.
    if (m.away === true && !SHOP_ITEM.test(m.item ?? "")) return this.send(ws, { t: "error", code: "bad_item" });
    if (typeof m.item === "string" && MARKET_ITEM.test(m.item)) return this.buyMarket(ws, nick, m);
    const price = this.priceOf(m.item, nick);
    if (price === undefined) return this.send(ws, { t: "error", code: "bad_item" });
    if (m.item.startsWith("n")) return this.buyNumber(ws, nick, m.item);
    if (this.owned(nick).includes(m.item)) return this.send(ws, { t: "owned", items: this.owned(nick) });
    if (price === 0 || this.gone().includes(m.item)) return this.send(ws, { t: "error", code: "bad_item" });
    if (m.away === true) return this.request(ws, nick, m.item, m.place);
    this.order(nick, m.item); // for oneself: it ends a gift order of the same thing
    this.pushOrders(nick);
    this.pushOrders(SELLER);
  }

  /** From another server no money can be sent: the order waits for the seller to say yes. */
  request(ws, nick, item, place, gift = null) {
    const ore = place === ORE_PLACE && !!this.cashier().active;
    if (!ore && !this.takesRequests()) {
      this.pushOrders(nick); // the phone already shows it as sent
      return this.send(ws, { t: "error", code: "bad_item" });
    }
    if (this.hides(SELLER, nick)) return this.pushOrders(nick); // the seller blocked them
    const waiting = this.sql.exec("SELECT item, away, ts FROM orders WHERE nick = ?", nick).toArray();
    // Money that may be on its way is not turned into a request; an order nobody paid for in a day is no money.
    if (waiting.some((o) => o.item === item && !o.away && o.ts > Date.now() - WANT_MS)) {
      this.send(ws, { t: "shop_error", code: "waiting" });
    } else if (waiting.filter((o) => o.away && o.item !== item).length >= MAX_REQUESTS
        || this.sql.exec("SELECT COUNT(*) AS n FROM orders WHERE away = 1").one().n >= MAX_OPEN_REQUESTS
        || !this.order(nick, item, true, ore, gift)) {
      this.send(ws, { t: "shop_error", code: "too_many" });
    }
    this.pushOrders(nick);
    this.pushOrders(SELLER);
  }

  order(nick, item, away = false, ore = false, gift = null) {
    // One buyer cannot fill the list: there are only so many items.
    const count = this.sql.exec("SELECT COUNT(*) AS n FROM orders").one().n;
    // A number being paid for right now is never the one thrown out.
    if (count >= MAX_ORDERS) {
      // Requests go first: anyone can make them, and a paid order must outlive a crowd of them.
      const free = this.sql.exec("SELECT rowid AS id FROM orders WHERE away = 1 ORDER BY ts LIMIT 1").toArray()[0];
      if (free) this.sql.exec("DELETE FROM orders WHERE rowid = ?", free.id);
      else if (away) return false;
      else this.sql.exec("DELETE FROM orders WHERE rowid = (SELECT rowid FROM orders WHERE NOT (item LIKE 'n%' AND ts > ?) ORDER BY ts LIMIT 1)",
        Date.now() - RESERVE_MS);
    }
    // On the ore server the price may be its own: set there by the seller or the cashier, else the usual one.
    const price = (ore ? this.orePrice(item, nick) : this.priceOf(item, nick)) ?? null;
    this.sql.exec("INSERT OR REPLACE INTO orders (nick, item, ts, price, away, place, ores, gift) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", nick, item,
      Date.now(), price, away ? 1 : null, ore ? ORE_PLACE : null, ore ? Math.ceil(price / this.cashier().rate) : null, gift);
    return true;
  }

  /** What an item costs in ore money on the ore server: its own price there, or the usual one. */
  orePrice(item, nick) {
    const own = this.sql.exec("SELECT price FROM place_prices WHERE place = ? AND item = ?", ORE_PLACE, item).toArray()[0];
    return own ? own.price : this.priceOf(item, nick);
  }

  /** The prices set for the ore server alone, by item. */
  orePrices() {
    return Object.fromEntries(this.sql.exec("SELECT item, price FROM place_prices WHERE place = ?", ORE_PLACE).toArray().map((r) => [r.item, r.price]));
  }

  /**
   * A price for one server. The seller sets either; the cashier for ore only the ore one, which goes back to the usual
   * price when it is sent with null. Orders already made keep what they were made at.
   */
  placePrice(ws, nick, m) {
    const fail = (code) => this.send(ws, { t: "shop_error", code });
    const seller = nick.toLowerCase() === SELLER;
    if (m.place === ORE_PLACE ? !(seller || this.isCashier(ws, nick)) : !seller || m.place !== "neft") {
      return this.send(ws, { t: "error", code: seller ? "bad_item" : "not_seller" });
    }
    if (typeof m.item !== "string" || !SHOP_ITEM.test(m.item) || !listed(m.item)) return fail("item");
    if (m.place !== ORE_PLACE) return this.manage(ws, nick, { t: "price", item: m.item, price: m.price });
    if (m.price === null) {
      this.sql.exec("DELETE FROM place_prices WHERE place = ? AND item = ?", ORE_PLACE, m.item);
    } else {
      if (!isPrice(m.price) || m.price < 1) return fail("price");
      this.sql.exec("INSERT OR REPLACE INTO place_prices (place, item, price, who, ts) VALUES (?, ?, ?, ?, ?)", ORE_PLACE, m.item, m.price, nick, Date.now());
    }
    this.pushShop();
    this.pushOrders(SELLER);
  }

  unlock(buyer, item) {
    // An order paid for may be a gift: then the thing goes to the one it names (to the payer if they have it already).
    const gift = this.sql.exec("SELECT gift FROM orders WHERE nick = ? AND item = ?", buyer, item).toArray()[0]?.gift ?? null;
    const target = gift && !this.owned(gift).includes(item) ? gift : buyer;
    const fresh = !this.owned(target).includes(item);
    this.sql.exec("INSERT OR IGNORE INTO unlocks (nick, item, ts) VALUES (?, ?, ?)", target, item, Date.now());
    this.sql.exec("DELETE FROM orders WHERE nick = ? AND item = ?", buyer, item);
    this.sendTo(target, { t: "owned", items: this.owned(target), ...(fresh ? { fresh: item } : {}) });
    if (target !== buyer) {
      this.sendTo(target, { t: "gift", from: buyer, item });
      this.sendTo(buyer, { t: "gift_sent", to: target, item });
      this.pushOrders(target);
    }
    this.pushOrders(buyer);
    this.pushOrders(SELLER);
  }

  /** The seller only: money seen in the game ("paid"), or an order handed over or thrown away by hand. */
  selling(ws, nick, m) {
    if (m.item === TOPUP && m.t === "paid") return this.ctx.storage.transactionSync(() => this.dark.topup(ws, nick, m));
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

  // ---- the cashier for ore ----

  cashier() {
    return this.sql.exec("SELECT * FROM cashiers WHERE place = ?", ORE_PLACE).one();
  }

  /** Whether this connection has shown the key that stands now, under the nick it was made for. */
  isCashier(ws, nick) {
    const c = this.cashier();
    return !!c.key_hash && c.nick.toLowerCase() === nick.toLowerCase() && ws.deserializeAttachment()?.cashier === c.key_hash;
  }

  /** The orders for ore that wait, all a cashier sees. Their own are the seller's to answer. */
  cashierOrders(nick) {
    return this.sql.exec(`SELECT nick, item, ores FROM orders o WHERE away = 1 AND place = ? AND nick <> ? ${CURRENT} ORDER BY ts LIMIT ?`,
      ORE_PLACE, nick, MAX_OPEN_REQUESTS).toArray();
  }

  /** Tells one connection whether it is named, whether its key was taken, and then what waits for it. */
  cashierState(ws, nick) {
    const on = this.isCashier(ws, nick);
    this.send(ws, { t: "cashier", named: this.cashier().nick?.toLowerCase() === nick.toLowerCase(), on });
    if (on) {
      this.send(ws, { t: "cashier_orders", orders: this.cashierOrders(nick) });
      this.sendTopups(ws, nick);
    }
  }

  pushCashier() {
    const nick = this.cashier().nick;
    if (!nick) return;
    for (const ws of this.sockets(nick)) {
      if (this.isCashier(ws, nick)) this.send(ws, { t: "cashier_orders", orders: this.cashierOrders(nick) });
    }
  }

  /** The seller names a cashier and gets their key, takes the right back, or changes the rate. */
  async manageCashier(ws, nick, m) {
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "error", code: "not_seller" });
    const fail = (code) => this.send(ws, { t: "shop_error", code });
    let key = null;
    let hash = null;
    if (m.t === "cashier_set") {
      if (!isNick(m.nick) || m.nick.toLowerCase() === SELLER) return fail("nick");
      key = randomKey();
      hash = await sha256(key); // only this stays: the key itself is told once, to the seller
    }
    const before = this.cashier().nick;
    if (m.t === "cashier_set") {
      // The count of what was handed out goes on for the same player and starts anew for another.
      this.sql.exec(`UPDATE cashiers SET sold = CASE WHEN nick = ? THEN sold ELSE 0 END, ores = CASE WHEN nick = ? THEN ores ELSE 0 END,
        nick = ?, key_hash = ?, active = 1 WHERE place = ?`, m.nick, m.nick, m.nick, hash, ORE_PLACE);
    } else if (m.t === "cashier_revoke") {
      this.sql.exec("UPDATE cashiers SET nick = NULL, key_hash = NULL, active = 0, sold = 0, ores = 0 WHERE place = ?", ORE_PLACE);
    } else {
      if (!Number.isInteger(m.rate) || m.rate < 1 || m.rate > MAX_PRICE) return fail("price");
      this.sql.exec("UPDATE cashiers SET rate = ? WHERE place = ?", m.rate, ORE_PLACE);
    }
    this.pushShop();
    for (const who of new Set([before, this.cashier().nick].filter(Boolean).map((n) => n.toLowerCase()))) {
      for (const s of this.sockets(who)) this.cashierState(s, this.nickOf(s));
    }
    if (key) this.send(ws, { t: "cashier_key", nick: m.nick, key });
  }

  /** The named player shows their key. Neither the name alone nor the key alone is enough. */
  async cashierLogin(ws, nick, m) {
    const hash = typeof m.key === "string" && m.key.length <= 100 ? await sha256(m.key) : "";
    const c = this.cashier();
    if (hash && c.key_hash === hash && c.nick.toLowerCase() === nick.toLowerCase()) {
      this.keep(ws, { cashier: hash });
      if (!c.active) {
        this.sql.exec("UPDATE cashiers SET active = 1 WHERE place = ?", ORE_PLACE);
        this.pushShop(); // buyers may be told whom to hand the ore to
      }
    }
    this.cashierState(ws, nick);
  }

  /** The cashier has the ore and hands the thing over, or throws the order away. Nothing else is theirs to do. */
  cashierAnswer(ws, nick, m) {
    if (!this.isCashier(ws, nick)) return this.send(ws, { t: "error", code: "not_cashier" });
    if (!isNick(m.nick) || typeof m.item !== "string" || typeof m.ok !== "boolean") return this.send(ws, { t: "error", code: "bad_item" });
    const row = this.cashierOrders(nick).find((o) => o.nick.toLowerCase() === m.nick.toLowerCase() && o.item === m.item);
    if (!row || (m.ok && this.priceOf(row.item, row.nick) === undefined)) return this.cashierState(ws, nick);
    if (m.ok) {
      this.sql.exec("UPDATE cashiers SET sold = sold + 1, ores = ores + ? WHERE place = ?", row.ores ?? 0, ORE_PLACE);
      this.unlock(row.nick, row.item);
      this.pushShop([SELLER]); // the count of what was handed out
    } else {
      this.sql.exec("DELETE FROM orders WHERE nick = ? AND item = ?", row.nick, row.item);
      this.pushOrders(row.nick);
      this.pushOrders(SELLER);
    }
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
    return { mine, cool, refunds: refunds.toArray(), selling, market, ...this.spinFor(nick) };
  }

  /** What the player has to spin with on each server, what a spin costs there, and the chance of a special number. */
  spinFor(nick) {
    const balance = Object.fromEntries(SPIN_PLACES.map((p) => [p, 0]));
    for (const r of this.sql.exec("SELECT place, amount FROM balances WHERE nick = ?", nick)) if (r.place in balance) balance[r.place] = r.amount;
    const cost = Object.fromEntries(SPIN_PLACES.map((p) => [p, 0]));
    for (const r of this.sql.exec("SELECT place, price FROM spin_prices")) if (r.place in cost) cost[r.place] = r.price;
    const asked = Object.fromEntries(SPIN_PLACES.map((p) => [p, 0]));
    for (const r of this.sql.exec("SELECT place, amount FROM topups WHERE nick = ?", nick)) if (r.place in asked) asked[r.place] = r.amount;
    return { spin: { balance, cost, rare: SPIN_RARE, asked } };
  }

  /** A number to spin: now and then a free special one, else a random one nobody has that is not made of one digit. */
  pickSpin(nick) {
    const current = this.numberOf(nick);
    const roll = crypto.getRandomValues(new Uint32Array(1))[0] / 4294967296;
    if (roll < SPIN_RARE) {
      const shared = this.coolState();
      const free = shared.list.filter((num) => num !== current && !shared.owners.has(num)
        && !shared.holds.some((h) => h.num === num && h.nick !== nick.toLowerCase()));
      if (free.length) return { num: free[crypto.getRandomValues(new Uint32Array(1))[0] % free.length], rare: true };
    }
    for (let i = 0; i < 100; i++) {
      const num = String(crypto.getRandomValues(new Uint32Array(1))[0] % 100_000_000).padStart(DIGITS, "0");
      if (num === current || ONE_DIGIT.test(num) || this.ownerOf(num)) continue;
      if (this.sql.exec("SELECT 1 FROM extra_numbers WHERE num = ?", num).toArray().length) continue;
      return { num, rare: false };
    }
    return null;
  }

  /** The player pays a spin from the balance of this server and gets a new number, the old one going back to the pool. */
  spin(ws, nick, m) {
    const fail = (reason) => this.send(ws, { t: "spin_fail", reason });
    if (typeof m.place !== "string" || !SPIN_PLACES.includes(m.place)) return fail("place");
    const price = this.sql.exec("SELECT price FROM spin_prices WHERE place = ?", m.place).toArray()[0]?.price ?? 0;
    if (price < 1) return fail("off");
    const now = Date.now();
    const gap = this.spinAt?.get(nick.toLowerCase()) ?? 0;
    if (now - gap < SPIN_GAP_MS) return fail("fast");
    const have = this.sql.exec("SELECT amount FROM balances WHERE nick = ? AND place = ?", nick, m.place).toArray()[0]?.amount ?? 0;
    if (have < price) return fail("poor");
    const won = this.pickSpin(nick);
    if (!won) return fail("none");
    if (!this.spinAt) this.spinAt = new Map();
    this.spinAt.set(nick.toLowerCase(), now);
    this.sql.exec("UPDATE balances SET amount = amount - ? WHERE nick = ? AND place = ?", price, nick, m.place);
    this.sql.exec("UPDATE wants SET ts = 0 WHERE buyer = ? AND done IS NULL", nick);
    this.sql.exec("DELETE FROM sales WHERE nick = ?", nick);
    if (this.numberOf(nick)) this.sql.exec("UPDATE numbers SET num = ?, ts = ? WHERE nick = ?", won.num, now, nick);
    else this.sql.exec("INSERT INTO numbers (num, nick, ts) VALUES (?, ?, ?)", won.num, nick, now);
    this.send(ws, { t: "spun", number: won.num, rare: won.rare, place: m.place, balance: have - price });
    this.pushNumbers();
  }

  /** The seller puts money on a player's balance (or takes it off with a negative sum; 0 only looks) and sets what a spin costs. */
  spinManage(ws, nick, m) {
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "error", code: "not_seller" });
    const fail = (code) => this.send(ws, { t: "shop_error", code });
    if (typeof m.place !== "string" || !SPIN_PLACES.includes(m.place)) return fail("place");
    if (m.t === "spin_price") {
      if (!isPrice(m.price)) return fail("price");
      this.sql.exec("INSERT OR REPLACE INTO spin_prices (place, price) VALUES (?, ?)", m.place, m.price);
      return this.pushNumbers();
    }
    if (!isNick(m.to ?? "") || !Number.isInteger(m.amount) || Math.abs(m.amount) > MAX_BALANCE) return fail("balance");
    const have = this.sql.exec("SELECT amount FROM balances WHERE nick = ? AND place = ?", m.to, m.place).toArray()[0]?.amount ?? 0;
    const next = Math.max(0, Math.min(MAX_BALANCE, have + m.amount));
    if (m.amount !== 0) this.sql.exec("INSERT OR REPLACE INTO balances (nick, place, amount) VALUES (?, ?, ?)", m.to, m.place, next);
    this.send(ws, { t: "balance_ok", nick: m.to, place: m.place, balance: next });
    if (m.amount !== 0) this.sendTo(m.to, { t: "numbers", ...this.numbersFor(m.to) });
  }

  // ---- asking for money on the balance ----

  /** What waits for the one who looks: the seller sees every request, the cashier those of the ore server. */
  topupsFor(ws, nick) {
    const seller = nick.toLowerCase() === SELLER;
    if (!seller && !this.isCashier(ws, nick)) return null;
    const rows = seller
      ? this.sql.exec("SELECT id, nick, place, amount, ts FROM topups ORDER BY ts LIMIT ?", MAX_OPEN_TOPUPS)
      : this.sql.exec("SELECT id, nick, place, amount, ts FROM topups WHERE place = ? AND nick <> ? ORDER BY ts LIMIT ?", ORE_PLACE, nick, MAX_OPEN_TOPUPS);
    return rows.toArray();
  }

  sendTopups(ws, nick) {
    const list = this.topupsFor(ws, nick);
    if (!list) return;
    this.send(ws, { t: "topup_list", list });
    // Withdrawals go in a message of their own: an older phone does not know it, so it can never answer one as a top-up.
    const seller = nick.toLowerCase() === SELLER;
    const rows = seller
      ? this.sql.exec("SELECT id, nick, place, amount, ts FROM withdrawals ORDER BY ts LIMIT ?", MAX_OPEN_WITHDRAWALS)
      : this.sql.exec("SELECT id, nick, place, amount, ts FROM withdrawals WHERE place = ? AND nick <> ? ORDER BY ts LIMIT ?", ORE_PLACE, nick, MAX_OPEN_WITHDRAWALS);
    this.send(ws, { t: "wd_list", list: rows.toArray() });
  }

  pushTopups() {
    // Only the two who may see requests: the seller and the one named cashier, not every open socket.
    const to = [SELLER, this.cashier().nick].filter(Boolean);
    for (const nick of new Set(to.map((n) => n.toLowerCase()))) {
      for (const ws of this.sockets(nick)) this.sendTopups(ws, this.nickOf(ws));
    }
  }

  /** The player says they paid this much on this server. A new request replaces their old one there. */
  topupAsk(ws, nick, m) {
    const fail = (reason) => this.send(ws, { t: "topup_fail", reason });
    if (typeof m.place !== "string" || !SPIN_PLACES.includes(m.place)) return fail("place");
    if (!Number.isInteger(m.amount) || m.amount < 1 || m.amount > TOPUP_MAX) return fail("amount");
    const now = Date.now();
    if (!this.topupAt) this.topupAt = new Map();
    if (now - (this.topupAt.get(nick.toLowerCase()) ?? 0) < TOPUP_GAP_MS) return fail("fast");
    const mine = this.sql.exec("SELECT 1 FROM topups WHERE nick = ? AND place = ?", nick, m.place).toArray().length;
    if (!mine && this.sql.exec("SELECT COUNT(*) AS n FROM topups").one().n >= MAX_OPEN_TOPUPS) return fail("full");
    this.topupAt.set(nick.toLowerCase(), now);
    this.sql.exec("INSERT INTO topups (nick, place, amount, ts) VALUES (?, ?, ?, ?) ON CONFLICT (nick, place) DO UPDATE SET amount = excluded.amount, ts = excluded.ts",
      nick, m.place, m.amount, now);
    this.sendTo(nick, { t: "numbers", ...this.numbersFor(nick) });
    this.pushTopups();
  }

  topupCancel(ws, nick, m) {
    if (typeof m.place !== "string") return;
    this.sql.exec("DELETE FROM topups WHERE nick = ? AND place = ?", nick, m.place);
    this.sendTo(nick, { t: "numbers", ...this.numbersFor(nick) });
    this.pushTopups();
  }

  /**
   * The seller or the cashier answers a request. The row is taken out first and only what that took out is paid, so a
   * second answer to the same request (a double tap, two phones) pays nothing. The cashier answers for the ore server
   * only and never for themselves.
   */
  topupAnswer(ws, nick, m) {
    if (!Number.isInteger(m.id) || typeof m.ok !== "boolean") return this.send(ws, { t: "error", code: "bad_item" });
    const seller = nick.toLowerCase() === SELLER;
    if (!seller && !this.isCashier(ws, nick)) return this.send(ws, { t: "error", code: "not_cashier" });
    this.ctx.storage.transactionSync(() => {
      const row = this.sql.exec("SELECT nick, place, amount FROM topups WHERE id = ?", m.id).toArray()[0];
      if (!row) return;
      if (!seller && (row.place !== ORE_PLACE || row.nick.toLowerCase() === nick.toLowerCase())) {
        return this.send(ws, { t: "error", code: "not_cashier" });
      }
      const taken = this.sql.exec("DELETE FROM topups WHERE id = ? RETURNING nick", m.id).toArray();
      if (taken.length !== 1) return;
      if (m.ok) {
        const have = this.sql.exec("SELECT amount FROM balances WHERE nick = ? AND place = ?", row.nick, row.place).toArray()[0]?.amount ?? 0;
        const next = Math.min(MAX_BALANCE, have + row.amount);
        this.sql.exec("INSERT OR REPLACE INTO balances (nick, place, amount) VALUES (?, ?, ?)", row.nick, row.place, next);
        this.sql.exec("INSERT INTO balance_log (nick, place, delta, by_nick, why, ts) VALUES (?, ?, ?, ?, 'topup', ?)",
          row.nick, row.place, next - have, nick, Date.now());
      }
      this.sendTo(row.nick, { t: "topup_done", place: row.place, amount: row.amount, ok: m.ok });
      this.sendTo(row.nick, { t: "numbers", ...this.numbersFor(row.nick) });
    });
    this.pushTopups();
  }

  // ---- casino ----

  balanceOf(nick, place) {
    return this.sql.exec("SELECT amount FROM balances WHERE nick = ? AND place = ?", nick, place).toArray()[0]?.amount ?? 0;
  }

  /** Puts a change on a balance (never below 0 or above the cap) and returns what is there now. */
  moveBalance(nick, place, delta) {
    const next = Math.max(0, Math.min(MAX_BALANCE, this.balanceOf(nick, place) + delta));
    this.sql.exec("INSERT OR REPLACE INTO balances (nick, place, amount) VALUES (?, ?, ?)", nick, place, next);
    return next;
  }

  logBalance(nick, place, delta, why) {
    if (delta !== 0) this.sql.exec("INSERT INTO balance_log (nick, place, delta, by_nick, why, ts) VALUES (?, ?, ?, 'casino', ?, ?)", nick, place, delta, why, Date.now());
  }

  /** What uzhi one AR buys; 0 while the seller has not set a rate (swapping is off). */
  casinoRate() {
    return this.sql.exec("SELECT rate FROM casino_rate WHERE k = 1").toArray()[0]?.rate ?? 0;
  }

  /** The top bet in uzhi (0 = the casino is shut), the rate, the AR the player asked to take out, and a hand in play. */
  casinoFor(nick) {
    const top = this.sql.exec("SELECT max_bet FROM casino_cfg WHERE place = ?", UZHI).toArray()[0]?.max_bet ?? 0;
    const out = this.sql.exec("SELECT amount FROM withdrawals WHERE nick = ? AND place = ?", nick, ORE_PLACE).toArray()[0]?.amount ?? 0;
    const game = this.sql.exec("SELECT nick, place, bet, deck, player, dealer, doubled FROM bj WHERE nick = ?", nick).toArray()[0];
    const poker = this.sql.exec("SELECT place, bet, hand FROM vp WHERE nick = ?", nick).toArray()[0];
    const balance = { ...this.spinFor(nick).spin.balance, [UZHI]: this.balanceOf(nick, UZHI) };
    return {
      casino: {
        max: { [UZHI]: top }, out: { [ORE_PLACE]: out }, rate: this.casinoRate(), min: CASINO_MIN_BET, wmax: WITHDRAW_MAX,
        bj: game ? this.bjView(game, null) : null,
        vp: poker ? { place: poker.place, bet: poker.bet, hand: JSON.parse(poker.hand), over: false } : null,
      },
      balance,
    };
  }

  /** The player's view of a hand: the dealer's second card stays hidden (-1) until it is over. */
  bjView(game, over) {
    const dealer = JSON.parse(game.dealer);
    return {
      place: game.place, bet: game.bet, player: JSON.parse(game.player), doubled: game.doubled === 1,
      dealer: over ? dealer : [dealer[0], -1], ...(over ?? {}),
    };
  }

  sendCasino(ws, nick) {
    this.send(ws, { t: "casino", ...this.casinoFor(nick) });
  }

  /** Checks the common things of a bet: the server, the top bet, the pause between two bets. Returns the bet, or null after telling why. */
  casinoBet(ws, nick, m, game) {
    const fail = (reason) => this.send(ws, { t: "casino_fail", game, reason });
    if (typeof m.place !== "string" || !CASINO_PLACES.includes(m.place)) return fail("place"), null;
    const top = this.sql.exec("SELECT max_bet FROM casino_cfg WHERE place = ?", m.place).toArray()[0]?.max_bet ?? 0;
    if (top < 1) return fail("off"), null;
    if (!Number.isInteger(m.bet) || m.bet < CASINO_MIN_BET) return fail("bet"), null;
    if (m.bet > top) return fail("top"), null;
    const now = Date.now();
    if (!this.casinoAt) this.casinoAt = new Map();
    if (now - (this.casinoAt.get(nick.toLowerCase()) ?? 0) < CASINO_GAP_MS) return fail("fast"), null;
    if (this.balanceOf(nick, m.place) < m.bet) return fail("poor"), null;
    this.casinoAt.set(nick.toLowerCase(), now);
    return m.bet;
  }

  /** A hand of blackjack or poker is in play: nothing else is played, and the rate does not change, until it is over. */
  inPlay(nick) {
    return this.sql.exec("SELECT 1 FROM bj WHERE nick = ? UNION ALL SELECT 1 FROM vp WHERE nick = ?", nick, nick).toArray().length > 0;
  }

  /** Three reels. The bet leaves the balance and the win comes back in the same step, so nothing is lost between them. */
  slots(ws, nick, m) {
    this.ctx.storage.transactionSync(() => {
      if (this.inPlay(nick)) return this.send(ws, { t: "casino_fail", game: "slots", reason: "busy" });
      const bet = this.casinoBet(ws, nick, m, "slots");
      if (bet === null) return;
      const reels = [slotStop(), slotStop(), slotStop()];
      const win = bet * slotMultiplier(reels);
      const balance = this.moveBalance(nick, m.place, win - bet);
      this.logBalance(nick, m.place, win - bet, "slots");
      this.send(ws, { t: "slots", place: m.place, reels, bet, win, balance });
    });
  }

  /** One spin of the wheel with a stake spread over several bets; the stake leaves the balance and the win comes back in one step. */
  roulette(ws, nick, m) {
    this.ctx.storage.transactionSync(() => {
      const fail = (reason) => this.send(ws, { t: "casino_fail", game: "roulette", reason });
      if (this.inPlay(nick)) return fail("busy");
      const bets = rouletteBets(m.bets);
      if (!bets) return fail("bad");
      const stake = bets.reduce((sum, b) => sum + b.a, 0);
      const paid = this.casinoBet(ws, nick, { place: m.place, bet: stake }, "roulette");
      if (paid === null) return;
      const number = rnd(37);
      const win = bets.reduce((sum, b) => sum + rouletteWin(b, number), 0);
      const balance = this.moveBalance(nick, m.place, win - stake);
      this.logBalance(nick, m.place, win - stake, "roulette");
      this.send(ws, { t: "roulette", place: m.place, number, bet: stake, win, balance });
    });
  }

  /** A new poker hand: five cards, the bet is taken now. The rest of the deck stays here until the draw. */
  vpDeal(ws, nick, m) {
    this.ctx.storage.transactionSync(() => {
      if (this.inPlay(nick)) {
        this.send(ws, { t: "casino_fail", game: "poker", reason: "busy" });
        return this.sendCasino(ws, nick);
      }
      const bet = this.casinoBet(ws, nick, m, "poker");
      if (bet === null) return;
      this.moveBalance(nick, m.place, -bet);
      const deck = shuffledDeck();
      const hand = [deck.pop(), deck.pop(), deck.pop(), deck.pop(), deck.pop()];
      this.sql.exec("INSERT INTO vp (nick, place, bet, deck, hand) VALUES (?, ?, ?, ?, ?)", nick, m.place, bet, JSON.stringify(deck), JSON.stringify(hand));
      this.send(ws, { t: "vp", place: m.place, bet, hand, over: false, balance: this.balanceOf(nick, m.place) });
    });
  }

  /** The draw: the cards not held are replaced once, the hand is paid by its rank and the row goes. */
  vpDraw(ws, nick, m) {
    this.ctx.storage.transactionSync(() => {
      const fail = (reason) => this.send(ws, { t: "casino_fail", game: "poker", reason });
      const row = this.sql.exec("SELECT place, bet, deck, hand FROM vp WHERE nick = ?", nick).toArray()[0];
      if (!row) return fail("none");
      if (!Array.isArray(m.hold) || m.hold.length !== 5 || !m.hold.every((h) => typeof h === "boolean")) return fail("bad");
      const now = Date.now();
      if (!this.casinoAt) this.casinoAt = new Map();
      if (now - (this.casinoAt.get(nick.toLowerCase()) ?? 0) < 250) return fail("fast");
      this.casinoAt.set(nick.toLowerCase(), now);
      const deck = JSON.parse(row.deck);
      const hand = JSON.parse(row.hand).map((c, i) => (m.hold[i] ? c : deck.pop()));
      const rank = pokerRank(hand), payout = row.bet * POKER_PAYS[rank];
      const balance = this.moveBalance(nick, row.place, payout);
      this.logBalance(nick, row.place, payout - row.bet, "poker");
      this.sql.exec("DELETE FROM vp WHERE nick = ?", nick);
      this.send(ws, { t: "vp", place: row.place, bet: row.bet, hand, over: true, rank: POKER_RANKS[rank], payout, balance });
    });
  }

  /** The hand is over: the dealer plays, the stake is settled and the row goes. */
  bjFinish(ws, nick, game, deck, player, dealer, natural) {
    const bet = game.bet;
    const pt = bjTotal(player);
    if (pt <= 21 && !natural) while (bjTotal(dealer) < 17) dealer.push(deck.pop());
    const dt = bjTotal(dealer);
    let result, payout;
    if (natural) {
      const both = bjNatural(dealer);
      result = both ? "push" : "blackjack";
      payout = both ? bet : bet + Math.floor(bet * 3 / 2);
    } else if (pt > 21) {
      result = "lose"; payout = 0;
    } else if (bjNatural(dealer)) {
      result = "lose"; payout = 0;
    } else if (dt > 21 || pt > dt) {
      result = "win"; payout = bet * 2;
    } else if (pt === dt) {
      result = "push"; payout = bet;
    } else {
      result = "lose"; payout = 0;
    }
    const balance = this.moveBalance(nick, game.place, payout);
    this.logBalance(nick, game.place, payout - bet, "blackjack");
    this.sql.exec("DELETE FROM bj WHERE nick = ?", nick);
    const view = this.bjView({ ...game, player: JSON.stringify(player), dealer: JSON.stringify(dealer) }, { result, payout, balance });
    this.send(ws, { t: "bj", ...view });
  }

  /** A new hand: two cards each. A natural 21 ends it at once. */
  bjDeal(ws, nick, m) {
    this.ctx.storage.transactionSync(() => {
      if (this.inPlay(nick)) {
        this.send(ws, { t: "casino_fail", game: "bj", reason: "busy" });
        return this.sendCasino(ws, nick);
      }
      const bet = this.casinoBet(ws, nick, m, "bj");
      if (bet === null) return;
      this.moveBalance(nick, m.place, -bet);
      const deck = shuffledDeck();
      const player = [deck.pop(), deck.pop()], dealer = [deck.pop(), deck.pop()];
      const game = { nick, place: m.place, bet, doubled: 0 };
      this.sql.exec("INSERT INTO bj (nick, place, bet, deck, player, dealer, doubled) VALUES (?, ?, ?, ?, ?, ?, 0)",
        nick, m.place, bet, JSON.stringify(deck), JSON.stringify(player), JSON.stringify(dealer));
      if (bjNatural(player) || bjNatural(dealer)) return this.bjFinish(ws, nick, game, deck, player, dealer, bjNatural(player));
      this.send(ws, { t: "bj", ...this.bjView({ ...game, player: JSON.stringify(player), dealer: JSON.stringify(dealer) }, null), balance: this.balanceOf(nick, m.place) });
    });
  }

  /** hit, stand or double on the hand in play. */
  bjAct(ws, nick, m) {
    this.ctx.storage.transactionSync(() => {
      const fail = (reason) => this.send(ws, { t: "casino_fail", game: "bj", reason });
      const row = this.sql.exec("SELECT nick, place, bet, deck, player, dealer, doubled FROM bj WHERE nick = ?", nick).toArray()[0];
      if (!row) return fail("none");
      if (!["hit", "stand", "double"].includes(m.action)) return fail("bad");
      const now = Date.now();
      if (!this.casinoAt) this.casinoAt = new Map();
      if (now - (this.casinoAt.get(nick.toLowerCase()) ?? 0) < 250) return fail("fast");
      this.casinoAt.set(nick.toLowerCase(), now);
      const deck = JSON.parse(row.deck), player = JSON.parse(row.player), dealer = JSON.parse(row.dealer);
      const game = { ...row };
      if (m.action === "double") {
        if (player.length !== 2 || row.doubled || this.balanceOf(nick, row.place) < row.bet) return fail("double");
        this.moveBalance(nick, row.place, -row.bet);
        game.bet = row.bet * 2;
        game.doubled = 1;
        player.push(deck.pop());
        return this.bjFinish(ws, nick, game, deck, player, dealer, false);
      }
      if (m.action === "hit") {
        player.push(deck.pop());
        if (bjTotal(player) < 21) {
          this.sql.exec("UPDATE bj SET deck = ?, player = ? WHERE nick = ?", JSON.stringify(deck), JSON.stringify(player), nick);
          return this.send(ws, { t: "bj", ...this.bjView({ ...game, player: JSON.stringify(player), dealer: row.dealer }, null), balance: this.balanceOf(nick, row.place) });
        }
      }
      this.bjFinish(ws, nick, game, deck, player, dealer, false);
    });
  }

  /** The seller sets the top bet in uzhi (0 shuts the casino), or the rate (uzhi for one AR, 0 switches swapping off). */
  casinoLimit(ws, nick, m) {
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "error", code: "not_seller" });
    if (m.t === "casino_rate") {
      if (!Number.isInteger(m.rate) || m.rate < 0 || m.rate > MAX_RATE) return this.send(ws, { t: "shop_error", code: "price" });
      // The rate is the price of an uzhi in AR, so a new rate must not make anyone richer or poorer: every balance of uzhi is
      // scaled by new / old and keeps its worth in AR (otherwise buy at 100, wait for a rate of 10, sell back for ten times
      // as much). "Off" (0) keeps the last rate as the base to scale from. Not while a hand is in play, whose bet is in the old uzhi.
      let busy = false;
      this.ctx.storage.transactionSync(() => {
        const row = this.sql.exec("SELECT rate, base FROM casino_rate WHERE k = 1").toArray()[0] ?? { rate: 0, base: 0 };
        if (m.rate > 0 && row.base > 0 && row.base !== m.rate) {
          if (this.sql.exec("SELECT 1 FROM bj UNION ALL SELECT 1 FROM vp LIMIT 1").toArray().length) { busy = true; return; }
          this.sql.exec("UPDATE balances SET amount = MIN(?, (amount * ?) / ?) WHERE place = ?", MAX_BALANCE, m.rate, row.base, UZHI);
        }
        this.sql.exec("INSERT OR REPLACE INTO casino_rate (k, rate, base) VALUES (1, ?, ?)", m.rate, m.rate > 0 ? m.rate : row.base);
      });
      if (busy) return this.send(ws, { t: "shop_error", code: "busy" });
      this.pushNumbers();
      return this.sendCasino(ws, nick);
    }
    if (typeof m.place !== "string" || !CASINO_PLACES.includes(m.place)) return this.send(ws, { t: "shop_error", code: "place" });
    if (!Number.isInteger(m.max) || m.max < 0 || m.max > CASINO_TOP_BET) return this.send(ws, { t: "shop_error", code: "price" });
    this.sql.exec("INSERT OR REPLACE INTO casino_cfg (place, max_bet) VALUES (?, ?)", m.place, m.max);
    this.sendCasino(ws, nick);
  }

  /** AR for uzhi or back, whole AR at the seller's rate, in one step: nothing is made or lost between the two balances. */
  swap(ws, nick, m) {
    const fail = (reason) => this.send(ws, { t: "casino_fail", game: "swap", reason });
    if (m.dir !== "buy" && m.dir !== "sell") return fail("bad");
    if (!Number.isInteger(m.ar) || m.ar < 1 || m.ar > MAX_BALANCE) return fail("amount");
    const rate = this.casinoRate();
    if (rate < 1) return fail("rate");
    const now = Date.now();
    if (!this.swapAt) this.swapAt = new Map();
    if (now - (this.swapAt.get(nick.toLowerCase()) ?? 0) < SWAP_GAP_MS) return fail("fast");
    this.ctx.storage.transactionSync(() => {
      const uzhi = m.ar * rate;
      if (uzhi > MAX_BALANCE) return fail("amount");
      if (m.dir === "buy") {
        if (this.balanceOf(nick, ORE_PLACE) < m.ar) return fail("poor");
        if (this.balanceOf(nick, UZHI) + uzhi > MAX_BALANCE) return fail("cap");
        this.moveBalance(nick, ORE_PLACE, -m.ar);
        this.moveBalance(nick, UZHI, uzhi);
        this.logBalance(nick, ORE_PLACE, -m.ar, "swap_buy");
        this.logBalance(nick, UZHI, uzhi, "swap_buy");
      } else {
        if (this.balanceOf(nick, UZHI) < uzhi) return fail("poor");
        if (this.balanceOf(nick, ORE_PLACE) + m.ar > MAX_BALANCE) return fail("cap");
        this.moveBalance(nick, UZHI, -uzhi);
        this.moveBalance(nick, ORE_PLACE, m.ar);
        this.logBalance(nick, UZHI, -uzhi, "swap_sell");
        this.logBalance(nick, ORE_PLACE, m.ar, "swap_sell");
      }
      this.swapAt.set(nick.toLowerCase(), now);
      this.sendTo(nick, { t: "numbers", ...this.numbersFor(nick) });
      this.sendCasino(ws, nick);
    });
  }

  /** The player asks to take winnings out. The sum leaves the balance now and is paid by hand; a no or a cancel gives it back. */
  withdrawAsk(ws, nick, m) {
    const fail = (reason) => this.send(ws, { t: "wd_fail", reason });
    if (typeof m.place !== "string" || !WITHDRAW_PLACES.includes(m.place)) return fail("place");
    if (!Number.isInteger(m.amount) || m.amount < 1 || m.amount > WITHDRAW_MAX) return fail("amount");
    const now = Date.now();
    if (!this.withdrawAt) this.withdrawAt = new Map();
    if (now - (this.withdrawAt.get(nick.toLowerCase()) ?? 0) < WITHDRAW_GAP_MS) return fail("fast");
    this.ctx.storage.transactionSync(() => {
      if (this.sql.exec("SELECT 1 FROM withdrawals WHERE nick = ? AND place = ?", nick, m.place).toArray().length) return fail("open");
      if (this.sql.exec("SELECT COUNT(*) AS n FROM withdrawals").one().n >= MAX_OPEN_WITHDRAWALS) return fail("full");
      if (this.balanceOf(nick, m.place) < m.amount) return fail("poor");
      this.withdrawAt.set(nick.toLowerCase(), now);
      this.moveBalance(nick, m.place, -m.amount);
      this.logBalance(nick, m.place, -m.amount, "withdraw_ask");
      this.sql.exec("INSERT INTO withdrawals (nick, place, amount, ts) VALUES (?, ?, ?, ?)", nick, m.place, m.amount, now);
    });
    this.sendTo(nick, { t: "numbers", ...this.numbersFor(nick) });
    this.sendTo(nick, { t: "casino", ...this.casinoFor(nick) });
    this.pushTopups();
  }

  withdrawCancel(ws, nick, m) {
    if (typeof m.place !== "string") return;
    this.ctx.storage.transactionSync(() => {
      const taken = this.sql.exec("DELETE FROM withdrawals WHERE nick = ? AND place = ? RETURNING amount", nick, m.place).toArray()[0];
      if (!taken) return;
      this.moveBalance(nick, m.place, taken.amount);
      this.logBalance(nick, m.place, taken.amount, "withdraw_cancel");
    });
    this.sendTo(nick, { t: "numbers", ...this.numbersFor(nick) });
    this.sendTo(nick, { t: "casino", ...this.casinoFor(nick) });
    this.pushTopups();
  }

  /**
   * The seller or the cashier says the winnings were handed over (yes) or not (no, the sum goes back). The row is taken
   * out first and only what that took out is settled, so a second answer settles nothing. The cashier answers for the ore
   * server only and never for themselves.
   */
  withdrawAnswer(ws, nick, m) {
    if (!Number.isInteger(m.id) || typeof m.ok !== "boolean") return this.send(ws, { t: "error", code: "bad_item" });
    const seller = nick.toLowerCase() === SELLER;
    if (!seller && !this.isCashier(ws, nick)) return this.send(ws, { t: "error", code: "not_cashier" });
    this.ctx.storage.transactionSync(() => {
      const row = this.sql.exec("SELECT nick, place, amount FROM withdrawals WHERE id = ?", m.id).toArray()[0];
      if (!row) return;
      if (!seller && (row.place !== ORE_PLACE || row.nick.toLowerCase() === nick.toLowerCase())) {
        return this.send(ws, { t: "error", code: "not_cashier" });
      }
      const taken = this.sql.exec("DELETE FROM withdrawals WHERE id = ? RETURNING nick", m.id).toArray();
      if (taken.length !== 1) return;
      if (m.ok) {
        this.sql.exec("INSERT INTO balance_log (nick, place, delta, by_nick, why, ts) VALUES (?, ?, 0, ?, 'withdraw_paid', ?)", row.nick, row.place, nick, Date.now());
      } else {
        this.moveBalance(row.nick, row.place, row.amount);
        this.sql.exec("INSERT INTO balance_log (nick, place, delta, by_nick, why, ts) VALUES (?, ?, ?, ?, 'withdraw_refused', ?)", row.nick, row.place, row.amount, nick, Date.now());
      }
      this.sendTo(row.nick, { t: "wd_done", place: row.place, amount: row.amount, ok: m.ok });
      this.sendTo(row.nick, { t: "numbers", ...this.numbersFor(row.nick) });
      this.sendTo(row.nick, { t: "casino", ...this.casinoFor(row.nick) });
    });
    this.pushTopups();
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

  /** A block of the music, passed to the listeners with the player's name in front. A phone that does not want
   *  others' music is not sent it at all: no traffic for what nobody hears. */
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
      if (!them || !to.has(them) || s.deserializeAttachment()?.deaf || this.hides(a.nick, them) || this.hides(them, a.nick)) continue;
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
      this.radioCut(nick, key);
      this.radioCut(x, nick);
      this.sql.exec("UPDATE market SET offer = NULL WHERE done = 0 AND ((nick = ? AND offer = ?) OR (nick = ? AND offer = ?))", nick, x, x, nick);
    }
    this.sentOnline.delete(ws); // the one who asked is always answered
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
    const key = a.nick.toLowerCase();
    let r = this.callRate.get(key);
    if (!r || now - r.start > 10_000) {
      r = { start: now, count: 0, bytes: 0 };
      this.callRate.set(key, r);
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
      if (![m.x, m.y, m.z, m.yaw].every(Number.isInteger) || !inWorld(m.x, m.y, m.z)) return this.send(ws, { t: "error", code: "bad_loc" });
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
      if (nick) this.sendChanged(ws, this.sentOnline, this.onlineFrame(nick, all));
    }
  }

  /** A connection has its own count; the player has one more, so that opening many connections gains little. */
  limited(ws, rate, max) {
    if (this.over(rate, ws, max)) return true;
    const nick = this.nickOf(ws);
    return nick !== null && this.over(rate, nick.toLowerCase(), max * PLAYER_ROOM);
  }

  over(rate, key, max) {
    const now = Date.now();
    let r = rate.get(key);
    if (!r || now - r.start > 10_000) {
      r = { start: now, count: 0 };
      rate.set(key, r);
    }
    return ++r.count > max;
  }

  async webSocketMessage(ws, data) {
    // A 4 in front is the music of a phone; every other binary frame belongs to a call.
    if (typeof data !== "string") {
      return new Uint8Array(data)[0] === BATCH ? this.batchFrame(ws, data) : this.soundFrame(ws, data);
    }
    if (data.length > MAX_UPLOAD_FRAME) return this.send(ws, { t: "error", code: "bad_frame" });
    // Faces and group calls are counted apart from messages, and so are the lists of music listeners.
    const side = data.startsWith('{"t":"avatar_get"') || data.startsWith('{"t":"case_get"') || data.startsWith('{"t":"group_avatar_get"') || data.startsWith('{"t":"group_call"')
      || data.startsWith('{"t":"personal_get"');
    const radio = data.startsWith('{"t":"radio');
    const music = data.startsWith('{"t":"music_to"') || radio;
    // Game moves have their own count too; one that is dropped is sent again by the phone.
    const game = data.startsWith('{"t":"game"');
    const table = data.startsWith('{"t":"table"');
    // The photo feed, and its photos by their "f-" ids; a photo that is dropped is asked for again by the phone.
    const feedPhoto = data.startsWith('{"t":"media","id":"f-');
    const feed = feedPhoto || data.startsWith('{"t":"feed') || data.startsWith('{"t":"story') || data.startsWith('{"t":"loop');
    const bazaar = data.startsWith('{"t":"market');
    const model = data.startsWith('{"t":"model');
    if (feed) {
      if (this.limited(ws, this.feedRate, FEED_PER_10S)) return feedPhoto ? undefined : this.send(ws, { t: "feed_error", code: "slow_down" });
    } else if (bazaar) {
      if (this.limited(ws, this.bazaarRate, BAZAAR_PER_10S)) return this.send(ws, { t: "market_error", code: "slow_down" });
    } else if (model) {
      if (this.limited(ws, this.modelRate, MODEL_PER_10S)) {
        const op = data.startsWith('{"t":"model_put"') ? "put" : data.startsWith('{"t":"model_get"') ? "get"
          : data.startsWith('{"t":"model_delete"') ? "delete" : "list";
        return this.send(ws, { t: "model_error", code: "slow_down", op });
      }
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
    const big = m?.t === "upload" || m?.t === "feed_post" || m?.t === "feed_part" || m?.t === "story_post" || m?.t === "model_put" || m?.t === "bug";
    const max = big ? MAX_UPLOAD_FRAME :m?.t === "avatar" || m?.t === "case" || m?.t === "personal" || m?.t === "group_avatar" ? MAX_AVATAR_FRAME : MAX_FRAME;
    if (!m || typeof m !== "object" || typeof m.t !== "string" || data.length > max) {
      return this.send(ws, { t: "error", code: "bad_frame" });
    }
    if (side && !["avatar_get", "case_get", "group_avatar_get", "group_call", "personal_get"].includes(m.t)) return; // a second "t" in the frame
    if (music && (radio ? !String(m.t).startsWith("radio_") : m.t !== "music_to")) return;
    if (game && m.t !== "game") return;
    if (table && m.t !== "table") return;
    if (bazaar && !BAZAAR_TYPES.includes(m.t)) return;
    if (model && !MODEL_TYPES.includes(m.t)) return; // a second "t" in the frame
    // Under the feed's count only the feed's photos are served: a second "id" in the frame must not name a chat's.
    if (feed && !(feedPhoto ? m.t === "media" && typeof m.id === "string" && m.id.startsWith("f-") : FEED_TYPES.includes(m.t) || STORY_TYPES.includes(m.t) || LOOP_TYPES.includes(m.t))) return;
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
        case "group_avatar": return this.groupPicture(ws, nick, m);
        case "group_avatar_get": return this.groupPictureGet(ws, nick, m);
        case "send": return this.sendMessage(ws, nick, m);
        case "upload": return this.upload(ws, nick, m);
        case "media": return this.media(ws, nick, m);
        case "history": return this.history(ws, nick, m);
        case "read": return this.markRead(nick, m);
        case "presence": return this.presence(ws, nick, m);
        case "seen_get": return this.seenGet(ws, nick, m);
        case "ping": return this.send(ws, { t: "pong" });
        case "phone": return this.setPhone(ws, nick, m);
        case "view": return this.view(ws, nick, m);
        case "call": return this.call(ws, nick, m);
        case "game": return this.game(ws, nick, m);
        case "table": return this.table(ws, nick, m);
        case "group_call": return this.groupCall(ws, nick, m);
        case "buy": return this.buy(ws, nick, m);
        case "price":
        case "hide":
        case "number_add":
        case "number_give":
        case "number_del": return this.manage(ws, nick, m);
        case "personal": return this.askPersonal(ws, nick, m);
        case "personal_answer": return this.answerPersonal(ws, nick, m);
        case "personal_get": return this.personalPicture(ws, nick, m);
        case "paid":
        case "grant":
        case "dismiss": return this.selling(ws, nick, m);
        case "cashier_set":
        case "cashier_revoke":
        case "cashier_rate": return await this.manageCashier(ws, nick, m);
        case "place_price": return this.placePrice(ws, nick, m);
        case "spin": return this.spin(ws, nick, m);
        case "spin_price":
        case "balance_add": return this.spinManage(ws, nick, m);
        case "topup_ask": return this.topupAsk(ws, nick, m);
        case "topup_cancel": return this.topupCancel(ws, nick, m);
        case "topup_list_get": return this.sendTopups(ws, nick);
        case "topup_answer": return this.topupAnswer(ws, nick, m);
        case "casino_get": return this.sendCasino(ws, nick);
        case "casino_limit":
        case "casino_rate": return this.casinoLimit(ws, nick, m);
        case "casino_swap": return this.swap(ws, nick, m);
        case "slots": return this.slots(ws, nick, m);
        case "bj_deal": return this.bjDeal(ws, nick, m);
        case "bj_act": return this.bjAct(ws, nick, m);
        case "roulette": return this.roulette(ws, nick, m);
        case "vp_deal": return this.vpDeal(ws, nick, m);
        case "vp_draw": return this.vpDraw(ws, nick, m);
        case "wd_ask": return this.withdrawAsk(ws, nick, m);
        case "wd_cancel": return this.withdrawCancel(ws, nick, m);
        case "wd_answer": return this.withdrawAnswer(ws, nick, m);
        case "announce": return this.announce(ws, nick, m);
        case "cashier_login": return await this.cashierLogin(ws, nick, m);
        case "cashier_answer": return this.cashierAnswer(ws, nick, m);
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
        case "skins_get":
        case "skin_like":
        case "skin_code":
        case "skin_review":
        case "skin_review_delete":
        case "skin_state": return this.skins.handle(ws, nick, m);
        case "models_list":
        case "model_put":
        case "model_get":
        case "model_delete": return this.models.handle(ws, nick, m);
        case "stash_list": return this.stashList(ws, nick, m);
        case "stash_add": return this.stashAdd(ws, nick, m);
        case "stash_take": return this.stashTake(ws, nick, m);
        case "dark": return this.dark.handle(ws, nick, m);
        case "scores": return this.scores(ws, nick, m);
        case "bug": case "my_bugs": case "bug_get": case "bug_reply": case "bug_delete": return this.bugs.handle(ws, nick, m);
        case "my_ideas": return this.send(ws, this.ideasFor(nick));
        case "idea_reply": return this.replyIdea(ws, nick, m);
        case "idea_delete": return this.deleteIdea(ws, nick, m);
        case "feed": return this.feed(ws, nick, m);
        case "feed_post": return this.feedPost(ws, nick, m);
        case "feed_like": return this.feedLike(ws, nick, m);
        case "feed_delete": return this.feedDelete(ws, nick, m);
        case "feed_comments": return this.sendComments(ws, nick, m.id);
        case "feed_comment": return this.comment(ws, nick, m);
        case "feed_comment_delete": return this.commentDelete(ws, nick, m);
        case "feed_part": return this.feedPart(ws, nick, m);
        case "loop_list":
        case "loop_post":
        case "loop_like":
        case "loop_delete":
        case "loop_seen":
        case "loop_comments":
        case "loop_comment":
        case "loop_comment_delete":
        case "loop_report":
        case "loop_reports":
        case "loop_dismiss":
        case "loop_follow":
        case "loop_profile":
        case "loop_get": return this.loops.handle(ws, nick, m);
        case "story_list": return this.send(ws, this.storiesFor(nick));
        case "story_post": return this.storyPost(ws, nick, m);
        case "story_del": return this.storyDelete(ws, nick, m);
        case "story_see": return this.storySee(ws, nick, m);
        case "radio_on": return this.radioOn(ws, nick, m);
        case "radio_off": return this.radioOff(ws);
        case "radio_list": return this.radioList(ws, nick);
        case "radio_join": return this.radioJoin(ws, nick, m);
        case "radio_leave": return this.radioLeave(ws);
        case "debts": return this.send(ws, this.debtsFor(nick));
        case "debt_add": return this.debtAdd(ws, nick, m);
        case "debt_act": return this.debtAct(ws, nick, m);
        case "health": return this.health(ws, nick, m);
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

  soundFrame(ws, data) {
    const kind = new Uint8Array(data)[0];
    return kind === 4 ? this.musicFrame(ws, data) : kind === 6 || kind === 7 ? this.radioFrame(ws, data) : this.callFrame(ws, data);
  }

  /**
   * Several blocks of sound in one message, so that a talking or playing phone costs a fraction of the requests:
   * 8, then each block with its length in two bytes. They are passed on one by one, so who hears them needs no update.
   * Each counts against the limits as if it came alone.
   */
  batchFrame(ws, data) {
    if (data.byteLength > MAX_CALL_FRAME) return;
    const bytes = new Uint8Array(data);
    for (let at = 1, n = 0; at + 2 <= bytes.length && n < MAX_BATCH; n++) {
      const length = (bytes[at] << 8) | bytes[at + 1];
      at += 2;
      if (length === 0 || at + length > bytes.length) return;
      if (bytes[at] === BATCH) return; // no batch inside a batch
      this.soundFrame(ws, data.slice(at, at + length));
      at += length;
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
    this.radioRate.delete(ws);
    this.radioOff(ws);
    this.radioLeave(ws);
    // The other end of a call under another name cannot see in the online list that the caller is gone.
    const worn = ws.deserializeAttachment();
    ws.serializeAttachment({ nick: null });
    if (worn?.alias && (worn.peer || worn.ringing)) this.sendTo(worn.peer ?? worn.ringing, { t: "call", from: worn.alias, op: "end" });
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
    // A relay with another owner in SELLER: the author's nick stays closed, since phones show it the owner's menus.
    if (SELLER !== "uzik" && m.nick.toLowerCase() === "uzik") return this.send(ws, { t: "error", code: "bad_nick" });
    if (typeof m.token !== "string" || m.token.length < 16 || m.token.length > 200) return this.send(ws, { t: "error", code: "bad_token" });
    // Banned by nick or by the Minecraft account (uuid): told so and shut out, before anything is made or read for them.
    const uuid = normUuid(m.uuid);
    const ban = this.banOf(m.nick, uuid);
    if (ban) {
      this.send(ws, { t: "banned", reason: ban.reason ?? "" });
      ws.close(4003, "banned");
      return;
    }
    if (uuid) {
      const seen = this.sql.exec("SELECT 1 AS x FROM seen_uuids WHERE nick = ? AND uuid = ?", m.nick, uuid).toArray();
      if (!seen.length) {
        // A nick keeps at most a few accounts: a script sending a new one with every hello cannot fill the database.
        this.sql.exec("INSERT OR REPLACE INTO seen_uuids (nick, uuid, ts) VALUES (?, ?, ?)", m.nick, uuid, Date.now());
        this.sql.exec("DELETE FROM seen_uuids WHERE nick = ? AND uuid NOT IN (SELECT uuid FROM seen_uuids WHERE nick = ? ORDER BY ts DESC LIMIT 5)", m.nick, m.nick);
      }
    }
    const hash = await sha256(m.token);
    const row = this.sql.exec("SELECT nick, token_hash, digits, phones, wear, requests, dark, last_seen FROM users WHERE nick = ?", m.nick).toArray()[0];
    const seen = row?.last_seen ?? 0;
    let nick = m.nick;
    const before = ws.deserializeAttachment();
    if (!row) {
      // A script that makes a name after name from one address is stopped; the real players of a house are not.
      if (before?.ip && this.tooManyNicks(before.ip)) {
        this.send(ws, { t: "error", code: "too_many_nicks" });
        ws.close(4002, "too_many_nicks");
        return;
      }
      this.sql.exec("INSERT INTO users (nick, token_hash, created, last_seen) VALUES (?, ?, ?, ?)", nick, hash, Date.now(), Date.now());
      if (before?.ip) this.sql.exec("INSERT INTO ip_nicks (ip, nick, ts) VALUES (?, ?, ?)", before.ip, nick, Date.now());
    } else if (row.token_hash !== hash) {
      this.send(ws, { t: "error", code: "nick_taken" });
      ws.close(4001, "nick_taken");
      return;
    } else {
      nick = row.nick;
    }
    // Written only when something changed: a phone that comes back again and again costs no writes.
    const flags = [m.digits === DIGITS ? DIGITS : null, m.phones === true ? 1 : null, m.wear === true ? 1 : null,
      m.requests === true ? 1 : null, m.dark === true ? 1 : null];
    const known = row ? [row.digits, row.phones, row.wear, row.requests, row.dark] : null;
    if (!known || flags.some((v, i) => v !== known[i])) {
      this.sql.exec("UPDATE users SET digits = ?, phones = ?, wear = ?, requests = ?, dark = ? WHERE nick = ?", ...flags, nick);
    }
    this.stopMusic(ws);
    this.radioOff(ws);
    this.radioLeave(ws);
    // "plain": this phone shows posts without a photo; an older one is not sent them.
    // The right of the cashier belongs to this connection: a phone that says hello again on it keeps the right under the same nick.
    const kept = before?.cashier && before.nick?.toLowerCase() === nick.toLowerCase() ? { cashier: before.cashier } : {};
    ws.serializeAttachment({ nick, ip: before?.ip ?? null, plain: m.plain === true, at: placeName(m.where), deaf: m.deaf === true, ...kept });
    this.setFollow(nick, m.follow);
    // A dropped connection that has not closed yet must not stay in a call, nor go on playing or listening.
    for (const s of this.sockets(nick)) {
      if (s === ws) continue;
      this.leaveRoom(s);
      this.stopMusic(s);
      this.radioOff(s);
      this.radioLeave(s);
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
    this.send(ws, { t: "welcome", protocol: PROTOCOL, more: true, games: true, feed: true, plain: true, loops: true, loops2: true, loops3: true, batch: true, bugs: true, gifts: true, table: true, market: true, services: true, dark: true, seen: true, nick, chats, ...this.welcomeOnline(nick), ...(m.news === true ? this.loops.news(nick) : {}),
      rooms, avatars: versions("avatars"), cases: versions("cases"), ...this.shopFor(nick), owned: this.owned(nick), orders: this.ordersFor(nick), requests: this.takesRequests(), phones: this.phonesFor(nick), numbers });
    if (this.cashier().nick?.toLowerCase() === nick.toLowerCase()) this.cashierState(ws, nick);
    if (nick.toLowerCase() === SELLER) this.sendTopups(ws, nick);
    if (nick.toLowerCase() !== SELLER && seen) this.missedAnnounce(ws, seen);
    if (nick.toLowerCase() === SELLER) { // ideas that came while the author was away
      const waiting = this.sql.exec("SELECT COUNT(*) AS n FROM ideas WHERE status = 'new' AND nick <> ?", nick).one().n;
      if (waiting > 0) this.send(ws, { t: "ideas_waiting", n: waiting });
      const broken = this.bugs.waiting(nick);
      if (broken > 0) this.send(ws, { t: "bugs_waiting", n: broken });
    }
    this.broadcastOnline();
    this.pushPhones();
  }

  /** The seller tells every phone something: those online now at once, the others when they come back. */
  announce(ws, nick, m) {
    if (nick.toLowerCase() !== SELLER) return this.send(ws, { t: "error", code: "not_seller" });
    const text = typeof m.text === "string" ? m.text.trim().slice(0, MAX_ANNOUNCE) : "";
    if (!text) return this.send(ws, { t: "shop_error", code: "empty" });
    const now = Date.now();
    if (now - (this.announcedAt ?? 0) < ANNOUNCE_GAP) return this.send(ws, { t: "shop_error", code: "too_fast" });
    this.announcedAt = now;
    this.sql.exec("INSERT INTO announces (text, ts) VALUES (?, ?)", text, now);
    this.sql.exec("DELETE FROM announces WHERE id NOT IN (SELECT id FROM announces ORDER BY id DESC LIMIT 20)");
    let n = 0;
    for (const s of this.ctx.getWebSockets()) {
      const who = this.nickOf(s);
      if (!who || who.toLowerCase() === SELLER) continue;
      if (this.send(s, { t: "announce", text, ts: now, from: "UPhone" })) n++;
    }
    this.send(ws, { t: "announce_ok", n });
  }

  /** What was announced while this player was away: the last one only. */
  missedAnnounce(ws, since) {
    const row = this.sql.exec("SELECT text, ts FROM announces WHERE ts > ? ORDER BY ts DESC LIMIT 1", since).toArray()[0];
    if (row) this.send(ws, { t: "announce", text: row.text, ts: row.ts, from: "UPhone", late: true });
  }

  /** The ban that covers this nick or this account, or null. */
  banOf(nick, uuid) {
    const byNick = this.sql.exec("SELECT reason FROM bans WHERE kind = 'nick' AND value = ?", nick ?? "").toArray()[0];
    if (byNick) return byNick;
    if (uuid) {
      const byUuid = this.sql.exec("SELECT reason FROM bans WHERE kind = 'uuid' AND value = ?", uuid).toArray()[0];
      if (byUuid) return byUuid;
    }
    return null;
  }

  /** Bans a nick or a uuid (a nick also takes every account it was seen with) and drops its open lines. */
  ban(who, reason) {
    const now = Date.now();
    const uuid = normUuid(who);
    const kinds = [];
    if (uuid) kinds.push(["uuid", uuid]);
    else if (isNick(who) && who.toLowerCase() === SELLER) return null; // the author cannot be barred by a slip
    else if (isNick(who)) {
      kinds.push(["nick", who]);
      for (const r of this.sql.exec("SELECT uuid FROM seen_uuids WHERE nick = ?", who).toArray()) kinds.push(["uuid", r.uuid]);
    } else return null;
    for (const [kind, value] of kinds) this.sql.exec("INSERT OR REPLACE INTO bans (kind, value, reason, ts) VALUES (?, ?, ?, ?)", kind, value, reason, now);
    const nicks = uuid ? this.sql.exec("SELECT nick FROM seen_uuids WHERE uuid = ?", uuid).toArray().map((r) => r.nick) : [who];
    for (const n of nicks) {
      for (const sock of this.sockets(n)) {
        this.send(sock, { t: "banned", reason });
        sock.close(4003, "banned");
      }
    }
    return kinds;
  }

  /** Lifts a ban on a nick or a uuid (a nick also lifts the accounts that were banned with it). */
  unban(who) {
    const uuid = normUuid(who);
    const drop = (kind, value) => {
      const cursor = this.sql.exec("DELETE FROM bans WHERE kind = ? AND value = ?", kind, value);
      cursor.toArray();
      return cursor.rowsWritten;
    };
    if (uuid) return drop("uuid", uuid);
    let n = drop("nick", who);
    for (const r of this.sql.exec("SELECT uuid FROM seen_uuids WHERE nick = ?", who).toArray()) n += drop("uuid", r.uuid);
    return n;
  }

  /** True when a new name from this address would be one too many (hour and day, counted from the names it made). */
  tooManyNicks(ip) {
    const now = Date.now();
    this.sql.exec("DELETE FROM ip_nicks WHERE ts < ?", now - 86_400_000);
    const day = this.sql.exec("SELECT COUNT(*) AS n FROM ip_nicks WHERE ip = ?", ip).one().n;
    const hour = this.sql.exec("SELECT COUNT(*) AS n FROM ip_nicks WHERE ip = ? AND ts > ?", ip, now - 3_600_000).one().n;
    return day >= IP_NEW_NICKS_PER_DAY || hour >= IP_NEW_NICKS_PER_HOUR;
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
    // How far the others have read; never for a masked sender, and not across a block.
    const reads = c.kind === "dm" || c.kind === "group" ? Object.fromEntries(members
      .filter((x) => x !== me && !this.hides(x.nick, forNick) && !this.hides(forNick, x.nick)).map((x) => [x.nick, x.read_id ?? 0])) : null;
    return {
      id: c.id,
      kind: c.kind,
      name: c.name,
      owner: c.owner,
      ...(reads ? { reads } : {}),
      members: members.map((x) => x.nick),
      pic: this.sql.exec("SELECT ts FROM group_avatars WHERE chat = ?", id).toArray()[0]?.ts ?? 0,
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
      this.partnersChanged([nick, m.nick]);
    }
    this.send(ws, { t: "chat", chat: this.chatInfo(id, nick), open: true });
  }

  createGroup(ws, nick, m) {
    const name = oneLine(m.name, MAX_NAME);
    if (!name) return this.send(ws, { t: "error", code: "bad_name" });
    const made = this.sql.exec("SELECT COUNT(*) AS n FROM chats WHERE kind = 'group' AND owner = ? AND created > ?",
      nick, Date.now() - 3_600_000).one().n;
    if (made >= GROUPS_PER_HOUR) return this.send(ws, { t: "error", code: "slow_down" });
    // Whoever blocked the maker is left out.
    const list = Array.isArray(m.members) ? m.members.filter((x) => isNick(x) && !this.hides(x, nick)) : [];
    const unique = new Map([[nick.toLowerCase(), nick]]);
    for (const x of list) unique.set(x.toLowerCase(), x);
    if (unique.size > MAX_GROUP) return this.send(ws, { t: "error", code: "too_many" });
    const id = "g:" + crypto.randomUUID();
    const now = Date.now();
    this.sql.exec("INSERT INTO chats (id, kind, name, owner, created, last_ts) VALUES (?, 'group', ?, ?, ?, ?)", id, name, nick, now, now);
    for (const x of unique.values()) this.sql.exec("INSERT OR IGNORE INTO members (chat, nick, read_id) VALUES (?, ?, 0)", id, x);
    this.partnersChanged([...unique.values()]);
    this.pushChat(id);
    this.send(ws, { t: "chat", chat: this.chatInfo(id, nick), open: true });
  }

  addMember(ws, nick, m) {
    const c = this.sql.exec("SELECT kind FROM chats WHERE id = ?", m.chat ?? "").toArray()[0];
    if (!c || c.kind !== "group" || !this.isMember(m.chat, nick)) return this.send(ws, { t: "error", code: "no_chat" });
    if (!isNick(m.nick ?? "")) return this.send(ws, { t: "error", code: "bad_nick" });
    const count = this.sql.exec("SELECT COUNT(*) AS n FROM members WHERE chat = ?", m.chat).one().n;
    if (count >= MAX_GROUP) return this.send(ws, { t: "error", code: "too_many" });
    if (!this.hides(m.nick, nick)) this.sql.exec("INSERT OR IGNORE INTO members (chat, nick, read_id) VALUES (?, ?, 0)", m.chat, m.nick);
    this.partnersChanged(this.sql.exec("SELECT nick FROM members WHERE chat = ?", m.chat).toArray().map((r) => r.nick));
    this.pushChat(m.chat);
    this.pushRoom(m.chat);
  }

  leave(ws, nick, m) {
    const c = this.sql.exec("SELECT kind FROM chats WHERE id = ?", m.chat ?? "").toArray()[0];
    // A chat with a masked sender is thrown away this way too.
    if (!c || (c.kind !== "group" && c.kind !== "anon") || !this.isMember(m.chat, nick)) return this.send(ws, { t: "error", code: "no_chat" });
    for (const s of this.sockets(nick)) if (s.deserializeAttachment()?.room === m.chat) this.leaveRoom(s);
    this.sql.exec("DELETE FROM members WHERE chat = ? AND nick = ?", m.chat, nick);
    this.sendTo(nick, { t: "left", chat: m.chat });
    this.pushChat(m.chat);
  }

  rename(ws, nick, m) {
    const name = oneLine(m.name, MAX_NAME);
    if (!name || !this.inGroup(m.chat, nick)) return this.send(ws, { t: "error", code: "no_chat" });
    this.sql.exec("UPDATE chats SET name = ? WHERE id = ?", name, m.chat);
    this.pushChat(m.chat);
  }

  inGroup(chat, nick) {
    if (typeof chat !== "string" || !chat.startsWith("g:")) return false;
    return this.sql.exec("SELECT 1 FROM chats WHERE id = ? AND kind = 'group'", chat).toArray().length > 0 && this.isMember(chat, nick);
  }

  /** A group's picture: any member may set it, as with its name. The frame's "nick" is the group's id. */
  groupPicture(ws, nick, m) {
    if (!this.inGroup(m.nick, nick)) return this.send(ws, { t: "error", code: "no_chat" });
    if (typeof m.data !== "string") return this.send(ws, { t: "error", code: "bad_media" });
    if (m.data) {
      let bytes;
      try {
        bytes = fromBase64(m.data);
      } catch {
        return this.send(ws, { t: "error", code: "bad_media" });
      }
      if (bytes.length > MAX_AVATAR || bytes[0] !== 0xff || bytes[1] !== 0xd8) return this.send(ws, { t: "error", code: "bad_media" });
      this.sql.exec("INSERT OR REPLACE INTO group_avatars (chat, data, ts) VALUES (?, ?, ?)", m.nick, bytes.buffer, Date.now());
    } else {
      this.sql.exec("DELETE FROM group_avatars WHERE chat = ?", m.nick);
    }
    this.pushChat(m.nick);
  }

  groupPictureGet(ws, nick, m) {
    if (!this.inGroup(m.nick, nick)) return this.send(ws, { t: "error", code: "no_chat" });
    const row = this.sql.exec("SELECT data, ts FROM group_avatars WHERE chat = ?", m.nick).toArray()[0];
    this.send(ws, { t: "group_avatar_data", nick: m.nick, ...(row ? { v: row.ts, data: toBase64(row.data) } : { v: 0 }) });
  }

  sendMessage(ws, nick, m) {
    // No colour codes or marks that turn the writing around; tabs and line breaks stay.
    const text = String(m.text ?? "").replace(/[\u0000-\u0008\u000b-\u001f\u007f§\u2028-\u202e\u2066-\u2069]/g, "").trim().slice(0, MAX_TEXT);
    if (!text) return;
    if (typeof m.as === "string" && m.as) return this.dark.maskedText(ws, nick, m, text);
    // Nobody answers into a chat with a masked sender: there is no one on the other side.
    if (!this.isMember(m.chat ?? "", nick) || String(m.chat).startsWith("a:")) return this.send(ws, { t: "error", code: "no_chat" });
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
    if (!this.isMember(m.chat ?? "", nick) || String(m.chat).startsWith("a:")) return fail("no_chat");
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
    const chat = m.chat ?? "";
    const before = this.sql.exec("SELECT read_id FROM members WHERE chat = ? AND nick = ?", chat, nick).toArray()[0];
    if (!before || upTo <= (before.read_id ?? 0)) return;
    this.sql.exec("UPDATE members SET read_id = ? WHERE chat = ? AND nick = ?", upTo, chat, nick);
    const kind = this.sql.exec("SELECT kind FROM chats WHERE id = ?", chat).toArray()[0]?.kind;
    if (kind !== "dm" && kind !== "group") return;
    for (const r of this.sql.exec("SELECT nick FROM members WHERE chat = ?", chat).toArray()) {
      if (r.nick.toLowerCase() === nick.toLowerCase() || this.hides(r.nick, nick) || this.hides(nick, r.nick)) continue;
      this.sendTo(r.nick, { t: "reads", chat, nick, id: upTo });
    }
  }

  // ---- stories ----

  /** A story this player may see, or null: one's own, or one shown to them, not yet a day old. */
  seenStory(nick, id) {
    const s = this.sql.exec("SELECT nick, data FROM stories WHERE id = ? AND ts > ?", id, Date.now() - STORY_MS).toArray()[0];
    if (!s || this.apart(nick, s.nick)) return null;
    if (s.nick.toLowerCase() === nick.toLowerCase()) return s;
    return this.sql.exec("SELECT 1 FROM story_to WHERE story = ? AND nick = ?", id, nick).toArray().length ? s : null;
  }

  storiesFor(nick) {
    const list = this.sql.exec(
      `SELECT id, nick AS "from", w, h, ts,
         (SELECT seen FROM story_to t WHERE t.story = stories.id AND t.nick = ?) AS seen,
         (SELECT COUNT(*) FROM story_to t WHERE t.story = stories.id AND t.seen = 1) AS views
       FROM stories WHERE ts > ? AND (nick = ? OR EXISTS (SELECT 1 FROM story_to t WHERE t.story = stories.id AND t.nick = ?))
       ORDER BY id LIMIT 200`, nick, Date.now() - STORY_MS, nick, nick).toArray()
      .filter((s) => !this.apart(nick, s.from))
      .map((s) => ({ ...s, seen: !!s.seen, views: s.from.toLowerCase() === nick.toLowerCase() ? s.views : 0 }));
    return { t: "stories", list };
  }

  /** Friends named by a phone, as nicks: no doubles, not oneself. */
  audience(nick, to) {
    const names = new Map();
    for (const n of Array.isArray(to) ? to : []) {
      if (typeof n === "string" && isNick(n) && n.toLowerCase() !== nick.toLowerCase()) names.set(n.toLowerCase(), n);
      if (names.size >= AUDIENCE) break;
    }
    return [...names.values()];
  }

  /** Stories that are a day old go, and the oldest when there are too many; with them whom they were shown to. */
  tidyStories() {
    this.sql.exec("DELETE FROM stories WHERE ts <= ?", Date.now() - STORY_MS);
    this.sql.exec("DELETE FROM stories WHERE id <= (SELECT id FROM stories ORDER BY id DESC LIMIT 1 OFFSET ?)", STORIES_ALL);
    this.sql.exec("DELETE FROM story_to WHERE story NOT IN (SELECT id FROM stories)");
  }

  storyPost(ws, nick, m) {
    const fail = (code) => this.send(ws, { t: "story_error", code });
    let bytes;
    try {
      bytes = fromBase64(String(m.data ?? ""));
    } catch {
      return fail("bad_photo");
    }
    if (bytes.length > MAX_MEDIA || bytes[0] !== 0xff || bytes[1] !== 0xd8) return fail("bad_photo");
    const now = Date.now();
    this.tidyStories();
    if (this.sql.exec("SELECT COUNT(*) AS n FROM stories WHERE nick = ?", nick).one().n >= STORIES_PER_NICK) return fail("limit");
    const side = (v) => (Number.isInteger(v) && v > 0 && v <= 4096 ? v : 0);
    const id = this.sql.exec("INSERT INTO stories (nick, data, w, h, ts) VALUES (?, ?, ?, ?, ?) RETURNING id",
      nick, bytes.buffer, side(m.w), side(m.h), now).one().id;
    for (const friend of this.audience(nick, m.to)) this.sql.exec("INSERT OR IGNORE INTO story_to (story, nick) VALUES (?, ?)", id, friend);
    this.tidyStories();
    this.send(ws, this.storiesFor(nick));
  }

  storyDelete(ws, nick, m) {
    if (Number.isInteger(m.id)) this.sql.exec("DELETE FROM stories WHERE id = ? AND nick = ?", m.id, nick);
    this.tidyStories();
    this.send(ws, this.storiesFor(nick));
  }

  storySee(ws, nick, m) {
    this.tidyStories();
    if (Number.isInteger(m.id)) this.sql.exec("UPDATE story_to SET seen = 1 WHERE story = ? AND nick = ?", m.id, nick);
  }

  // ---- radios ----

  /** The connection that is on air under that name, or undefined. */
  station(host) {
    return this.sockets(host).find((s) => s.deserializeAttachment()?.radio);
  }

  stationInfo(s) {
    const a = s.deserializeAttachment();
    return { t: "radio", from: a.nick, name: a.radio.name, disc: a.radio.disc, listeners: a.radio.to.length };
  }

  /** Goes on air, or says what plays now; sent again every few seconds. */
  radioOn(ws, nick, m) {
    const a = ws.deserializeAttachment();
    const before = a.radio;
    const name = oneLine(m.name, 30) || nick;
    const disc = Number.isInteger(m.disc) && m.disc >= 0 && m.disc < 100 ? m.disc : -1;
    this.keep(ws, { radio: { name, disc, to: before?.to ?? [] } });
    const info = this.stationInfo(ws);
    this.send(ws, { ...info, t: "radio_me" });
    if (before && (before.disc !== disc || before.name !== name)) for (const n of before.to) this.sendTo(n, info);
  }

  radioOff(ws) {
    const a = ws.deserializeAttachment();
    if (!a?.radio) return;
    this.keep(ws, { radio: null });
    for (const n of a.radio.to) this.sendTo(n, { t: "radio", from: a.nick, off: true });
  }

  radioList(ws, nick) {
    const list = [];
    for (const s of this.ctx.getWebSockets()) {
      const a = s.deserializeAttachment();
      if (!a?.nick || !a.radio || a.nick.toLowerCase() === nick.toLowerCase() || this.apart(nick, a.nick)) continue;
      list.push({ nick: a.nick, name: a.radio.name, listeners: a.radio.to.length });
    }
    this.send(ws, { t: "radios", list: list.slice(0, 50) });
  }

  radioJoin(ws, nick, m) {
    const host = typeof m.nick === "string" ? m.nick : "";
    this.radioLeave(ws);
    const s = isNick(host) && !this.apart(nick, host) ? this.station(host) : undefined;
    const radio = s?.deserializeAttachment().radio;
    const me = nick.toLowerCase();
    if (!radio || (!radio.to.includes(me) && radio.to.length >= RADIO_LISTENERS)) {
      return this.send(ws, { t: "radio", from: host, off: true, full: !!radio });
    }
    if (!radio.to.includes(me)) this.keep(s, { radio: { ...radio, to: [...radio.to, me] } });
    this.keep(ws, { tuned: host.toLowerCase() });
    this.send(ws, this.stationInfo(s));
  }

  /** Takes a listener off that host's radio and tells them it is over: one of the two has blocked the other. */
  radioCut(host, listener) {
    const s = this.station(host);
    const radio = s?.deserializeAttachment().radio;
    const them = listener.toLowerCase();
    if (!radio?.to.includes(them)) return;
    this.keep(s, { radio: { ...radio, to: radio.to.filter((n) => n !== them) } });
    for (const l of this.sockets(them)) {
      this.keep(l, { tuned: null });
      this.send(l, { t: "radio", from: this.nickOf(s), off: true });
    }
  }

  radioLeave(ws) {
    const a = ws.deserializeAttachment();
    if (!a?.tuned) return;
    this.keep(ws, { tuned: null });
    const s = this.station(a.tuned);
    if (!s) return;
    const radio = s.deserializeAttachment().radio;
    this.keep(s, { radio: { ...radio, to: radio.to.filter((n) => n !== a.nick.toLowerCase()) } });
  }

  /** A block of a radio's music (6) or its host's voice (7), passed to the listeners with the host's name in front. */
  radioFrame(ws, data) {
    const a = ws.deserializeAttachment();
    if (!a?.nick || !a.radio || data.byteLength < 2 || data.byteLength > MAX_MUSIC_FRAME) return;
    if (this.limited(ws, this.radioRate, RADIO_FRAMES_PER_10S)) return;
    const bytes = new Uint8Array(data), name = new TextEncoder().encode(a.nick);
    const out = new Uint8Array(1 + 1 + name.length + bytes.length - 1);
    out[0] = bytes[0];
    out[1] = name.length;
    out.set(name, 2);
    out.set(bytes.subarray(1), 2 + name.length);
    const to = new Set(a.radio.to);
    for (const s of this.ctx.getWebSockets()) {
      const them = this.nickOf(s)?.toLowerCase();
      if (!them || !to.has(them) || this.apart(a.nick, them)) continue;
      try {
        s.send(out);
      } catch {
        // closing; the close handler tidies up
      }
    }
  }

  // ---- debts: written down for both, no money passes through ----

  debtsFor(nick) {
    const me = nick.toLowerCase();
    const list = this.sql.exec("SELECT * FROM debts WHERE creditor = ? OR debtor = ? ORDER BY id DESC LIMIT 100", nick, nick).toArray()
      .filter((d) => !this.apart(nick, d.creditor.toLowerCase() === me ? d.debtor : d.creditor))
      .map((d) => {
        const owed = d.creditor.toLowerCase() === me;
        return { id: d.id, nick: owed ? d.debtor : d.creditor, owed, amount: d.amount, note: d.note, state: d.state, ts: d.ts };
      });
    return { t: "debts", list };
  }

  /** Both see the list anew; the other one is told what happened. */
  debtNews(ws, nick, other, kind, debt) {
    this.send(ws, this.debtsFor(nick));
    for (const s of this.sockets(other)) {
      this.send(s, this.debtsFor(other));
      this.send(s, { t: "debt_news", kind, from: nick, amount: debt.amount, note: debt.note });
    }
  }

  debtAdd(ws, nick, m) {
    const fail = (code) => this.send(ws, { t: "debt_error", code });
    const typed = typeof m.nick === "string" ? m.nick.trim() : "";
    if (!isNick(typed) || typed.toLowerCase() === nick.toLowerCase()) return fail("nobody");
    const user = this.sql.exec("SELECT nick FROM users WHERE nick = ?", typed).toArray()[0];
    if (!user || this.apart(nick, user.nick)) return fail("nobody");
    if (!Number.isInteger(m.amount) || m.amount < 1 || m.amount > MAX_PRICE) return fail("amount");
    // Whoever says they are owed waits for the other to agree; one who says they owe is believed.
    const theyOwe = m.theyOwe === true;
    const creditor = theyOwe ? nick : user.nick, debtor = theyOwe ? user.nick : nick;
    // Only what this player wrote counts against them, so that nobody can fill up another's limit.
    const written = this.sql.exec("SELECT COUNT(*) AS n FROM debts WHERE author = ?", nick).one().n;
    const paired = this.sql.exec("SELECT COUNT(*) AS n FROM debts WHERE author = ? AND (creditor = ? OR debtor = ?)", nick, user.nick, user.nick).one().n;
    if (written >= DEBTS_PER_NICK || paired >= DEBTS_PER_PAIR) return fail("limit");
    const note = oneLine(m.note, DEBT_NOTE);
    this.sql.exec("INSERT INTO debts (creditor, debtor, amount, note, state, ts, author) VALUES (?, ?, ?, ?, ?, ?, ?)",
      creditor, debtor, m.amount, note, theyOwe ? 0 : 1, Date.now(), nick);
    this.debtNews(ws, nick, user.nick, "new", { amount: m.amount, note });
  }

  /** States: 0 waits for the debtor to agree, 1 open, 2 the debtor says it is paid. */
  debtAct(ws, nick, m) {
    const d = Number.isInteger(m.id) ? this.sql.exec("SELECT * FROM debts WHERE id = ?", m.id).toArray()[0] : null;
    const me = nick.toLowerCase();
    const creditor = d?.creditor.toLowerCase() === me, debtor = d?.debtor.toLowerCase() === me;
    if (!creditor && !debtor) return this.send(ws, this.debtsFor(nick));
    const other = creditor ? d.debtor : d.creditor;
    if (this.apart(nick, other)) return this.send(ws, this.debtsFor(nick)); // nothing passes across a block
    const set = (state) => this.sql.exec("UPDATE debts SET state = ? WHERE id = ?", state, d.id);
    const drop = () => this.sql.exec("DELETE FROM debts WHERE id = ?", d.id);
    if (m.op === "accept" && debtor && d.state === 0) set(1);
    else if (m.op === "decline" && debtor && d.state === 0) drop();
    else if (m.op === "paid" && debtor && d.state === 1) set(2);
    else if (m.op === "deny" && creditor && d.state === 2) set(1);
    else if (m.op === "close" && creditor) drop();
    else if (m.op === "remind" && creditor && d.state === 1) {
      if (Date.now() - d.reminded < REMIND_EVERY_MS) return this.send(ws, { t: "debt_error", code: "reminded" });
      this.sql.exec("UPDATE debts SET reminded = ? WHERE id = ?", Date.now(), d.id);
    } else return this.send(ws, this.debtsFor(nick));
    this.debtNews(ws, nick, other, m.op, d);
  }

  // ---- health: the week's numbers, shown to friends who were named ----

  health(ws, nick, m) {
    const n = (v) => (Number.isInteger(v) && v >= 0 && v <= 1_000_000_000 ? v : 0);
    const friends = this.audience(nick, m.to);
    this.sql.exec("DELETE FROM health_to WHERE nick = ?", nick);
    if (m.share === true && friends.length) {
      this.sql.exec("INSERT OR REPLACE INTO health (nick, steps, mined, deaths, ts) VALUES (?, ?, ?, ?, ?)",
        nick, n(m.steps), n(m.mined), n(m.deaths), Date.now());
      for (const f of friends) this.sql.exec("INSERT OR IGNORE INTO health_to (nick, friend) VALUES (?, ?)", nick, f);
    } else {
      this.sql.exec("DELETE FROM health WHERE nick = ?", nick);
    }
    const list = this.sql.exec(
      `SELECT health.nick, steps, mined, deaths FROM health JOIN health_to ON health_to.nick = health.nick
       WHERE health_to.friend = ? AND health.ts > ? LIMIT 100`, nick, Date.now() - 8 * 86_400_000).toArray()
      .filter((r) => !this.apart(nick, r.nick));
    this.send(ws, { t: "health_top", list });
  }

  // ---- the photo feed: posts everyone sees, with likes ----

  /** Whether one of the two has blocked the other: then neither is shown the other's posts. */
  apart(a, b) {
    return this.hides(a, b) || this.hides(b, a);
  }

  /** Posts older than that one as this player gets them, newest first. The photos are fetched apart, like a chat's. */
  feedRows(nick, before, limit, plain = true) {
    return this.sql.exec(
      `SELECT id, nick AS "from", text, photo, w, h, ts, COALESCE(video, 0) AS video,
         (SELECT COUNT(*) FROM feed_comments c WHERE c.post = feed.id AND NOT EXISTS (SELECT 1 FROM blocks k
           WHERE (k.owner = ? AND k.nick = c.nick) OR (k.owner = c.nick AND k.nick = ?))) AS comments,
         (SELECT COUNT(*) FROM feed_likes WHERE post = feed.id) AS likes,
         EXISTS (SELECT 1 FROM feed_likes WHERE post = feed.id AND nick = ?) AS liked
       FROM feed WHERE id < ? AND NOT EXISTS (SELECT 1 FROM blocks b
         WHERE (b.owner = ? AND b.nick = feed.nick) OR (b.owner = feed.nick AND b.nick = ?))
         ${plain ? "" : "AND photo <> ''"}
       ORDER BY id DESC LIMIT ?`, nick, nick, nick, before, nick, nick, limit)
      .toArray().map((r) => ({ ...r, liked: !!r.liked }));
  }

  feed(ws, nick, m) {
    const before = Number.isInteger(m.before) && m.before > 0 ? m.before : 0;
    const posts = this.feedRows(nick, before || Number.MAX_SAFE_INTEGER, FEED_PAGE, ws.deserializeAttachment()?.plain === true);
    this.send(ws, { t: "feed", before, posts, more: posts.length === FEED_PAGE });
  }

  feedPost(ws, nick, m) {
    const nonce = typeof m.nonce === "string" ? m.nonce.slice(0, 40) : "";
    const fail = (code) => this.send(ws, { t: "feed_error", code, nonce });
    // No photo is a post of words only; the phone says it can show those (older ones are not sent them).
    const bare = m.data === undefined || m.data === "";
    if ((!bare && typeof m.data !== "string") || (m.text !== undefined && typeof m.text !== "string")) return fail("bad_post");
    const now = Date.now();
    this.tidyParts();
    // Counted apart from the posts, so that deleting one gives no new try.
    this.sql.exec("DELETE FROM feed_log WHERE ts <= ?", now - 3_600_000);
    if (this.sql.exec("SELECT COUNT(*) AS n FROM feed_log WHERE nick = ?", nick).one().n >= FEED_PER_HOUR) return fail("limit");
    if (this.sql.exec("SELECT COUNT(*) AS n FROM feed_log").one().n >= FEED_ALL_PER_HOUR) return fail("busy");
    // One line, without colour codes or marks that turn the writing around.
    const text = oneLine(m.text, FEED_TEXT);
    let bytes = new Uint8Array(0);
    if (bare) {
      if (!text || Number.isInteger(m.video) && m.video > 0) return fail("bad_post");
    } else {
      try {
        bytes = fromBase64(m.data);
      } catch {
        return fail("bad_photo");
      }
      if (bytes.length > MAX_MEDIA || bytes[0] !== 0xff || bytes[1] !== 0xd8) return fail("bad_photo");
    }
    // A video came ahead in parts; the photo of this post is its first picture.
    const parts = Number.isInteger(m.video) ? m.video : 0;
    let video = [];
    if (parts) {
      if (parts < 1 || parts > VIDEO_PARTS) return fail("bad_post");
      video = this.sql.exec("SELECT part, data FROM feed_parts WHERE nick = ? AND nonce = ? AND part < ? ORDER BY part", nick, nonce, parts).toArray();
      if (video.length !== parts) return fail("failed");
      const recent = this.sql.exec("SELECT COUNT(*) AS n FROM feed WHERE nick = ? AND video > 0 AND ts > ?", nick, now - 3_600_000).one().n;
      if (recent >= VIDEOS_PER_HOUR) return fail("video_limit");
    }
    const side = (v) => (Number.isInteger(v) && v > 0 && v <= 4096 ? v : 0);
    const photo = bare ? "" : "f-" + crypto.randomUUID();
    const w = bare ? 0 : side(m.w), h = bare ? 0 : side(m.h);
    const id = this.sql.exec("INSERT INTO feed (nick, text, photo, data, w, h, ts) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id",
      nick, text, photo, bytes.buffer, w, h, now).one().id;
    this.sql.exec("INSERT INTO feed_log (nick, ts) VALUES (?, ?)", nick, now);
    if (parts) {
      for (const row of video) this.sql.exec("INSERT INTO feed_video (post, part, data) VALUES (?, ?, ?)", id, row.part, row.data);
      this.sql.exec("UPDATE feed SET video = ? WHERE id = ?", parts, id);
      this.sql.exec("DELETE FROM feed_parts WHERE nick = ?", nick);
      // The oldest videos go with their posts, so that they do not fill the store.
      this.sql.exec("DELETE FROM feed WHERE id IN (SELECT id FROM feed WHERE video > 0 ORDER BY id DESC LIMIT -1 OFFSET ?)", VIDEOS_KEEP);
    }
    this.sql.exec("DELETE FROM feed WHERE id <= (SELECT id FROM feed ORDER BY id DESC LIMIT 1 OFFSET ?)", FEED_KEEP);
    this.tidyFeed();
    this.send(ws, { t: "feed_posted", nonce, post: { id, from: nick, text, photo, w, h, ts: now, likes: 0, liked: false, comments: 0, video: parts } });
  }

  /** What belonged to posts that are gone. */
  tidyFeed() {
    for (const table of ["feed_likes", "feed_comments", "feed_video"]) {
      this.sql.exec(`DELETE FROM ${table} WHERE post NOT IN (SELECT id FROM feed)`);
    }
  }

  /** Counts a like or a like taken back of this player over an hour; true when it is one too many. */
  tooManyLikes(nick) {
    return this.hourlyOver("like", nick.toLowerCase(), LIKES_PER_HOUR);
  }

  feedLike(ws, nick, m) {
    if (!Number.isInteger(m.id)) return this.send(ws, { t: "feed_error", code: "bad_post" });
    if (this.tooManyLikes(nick)) return this.send(ws, { t: "feed_error", code: "slow_down" });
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
    this.tidyFeed();
    for (const s of this.ctx.getWebSockets()) if (this.nickOf(s)) this.send(s, { t: "feed_gone", id: m.id });
  }

  /** A post this player may see, or null. */
  seenPost(nick, id) {
    if (!Number.isInteger(id)) return null;
    const post = this.sql.exec("SELECT nick FROM feed WHERE id = ?", id).toArray()[0];
    return post && !this.apart(nick, post.nick) ? post : null;
  }

  sendComments(ws, nick, id) {
    if (!this.seenPost(nick, id)) return this.send(ws, { t: "feed_gone", id });
    const list = this.sql.exec('SELECT id, nick AS "from", text, ts FROM feed_comments WHERE post = ? ORDER BY id DESC LIMIT ?', id, COMMENTS_PER_POST)
      .toArray().filter((c) => !this.apart(nick, c.from)).reverse();
    this.send(ws, { t: "feed_comments", id, list });
  }

  comment(ws, nick, m) {
    if (!this.seenPost(nick, m.id)) return this.send(ws, { t: "feed_gone", id: m.id });
    const text = oneLine(m.text, COMMENT_TEXT);
    if (!text) return this.send(ws, { t: "feed_error", code: "bad_post" });
    const now = Date.now();
    // Counted apart from the comments, so that deleting one gives no new try.
    this.sql.exec("DELETE FROM comment_log WHERE ts <= ?", now - 3_600_000);
    const recent = this.sql.exec("SELECT COUNT(*) AS n FROM comment_log WHERE nick = ?", nick).one().n;
    if (recent >= COMMENTS_PER_HOUR) return this.send(ws, { t: "feed_error", code: "comment_limit" });
    this.sql.exec("INSERT INTO feed_comments (post, nick, text, ts) VALUES (?, ?, ?, ?)", m.id, nick, text, now);
    this.sql.exec("INSERT INTO comment_log (nick, ts) VALUES (?, ?)", nick, now);
    this.sql.exec("DELETE FROM feed_comments WHERE post = ? AND id <= (SELECT id FROM feed_comments WHERE post = ? ORDER BY id DESC LIMIT 1 OFFSET ?)",
      m.id, m.id, COMMENTS_PER_POST);
    this.sendComments(ws, nick, m.id);
  }

  /** One's own comment, any under one's own post, or any at all for the seller. */
  commentDelete(ws, nick, m) {
    const row = Number.isInteger(m.id) ? this.sql.exec(
      "SELECT c.post, c.nick AS author, feed.nick AS owner FROM feed_comments c JOIN feed ON feed.id = c.post WHERE c.id = ?", m.id).toArray()[0] : null;
    if (!row) return;
    const me = nick.toLowerCase();
    if (row.author.toLowerCase() !== me && row.owner.toLowerCase() !== me && me !== SELLER) {
      return this.send(ws, { t: "feed_error", code: "not_yours" });
    }
    this.sql.exec("DELETE FROM feed_comments WHERE id = ?", m.id);
    this.sendComments(ws, nick, row.post);
  }

  /** Parts of videos that were never posted go after ten minutes, and the oldest when too many wait. */
  tidyParts() {
    this.sql.exec("DELETE FROM feed_parts WHERE ts < ?", Date.now() - 600_000);
    this.sql.exec("DELETE FROM feed_parts WHERE rowid <= (SELECT rowid FROM feed_parts ORDER BY rowid DESC LIMIT 1 OFFSET ?)", PARTS_PENDING);
  }

  /** A part of the video of a post that is about to be made; one video of a player waits at a time. */
  feedPart(ws, nick, m) {
    const nonce = typeof m.nonce === "string" ? m.nonce.slice(0, 40) : "";
    const fail = () => this.send(ws, { t: "feed_error", code: "bad_video", nonce });
    if (!nonce || !Number.isInteger(m.i) || m.i < 0 || m.i >= VIDEO_PARTS || typeof m.data !== "string") return fail();
    let bytes;
    try {
      bytes = fromBase64(m.data);
    } catch {
      return fail();
    }
    if (!bytes.length || bytes.length > MAX_MEDIA) return fail();
    const now = Date.now();
    this.sql.exec("DELETE FROM feed_parts WHERE nick = ? AND nonce <> ?", nick, nonce);
    this.sql.exec("INSERT OR REPLACE INTO feed_parts (nick, nonce, part, data, ts) VALUES (?, ?, ?, ?, ?)", nick, nonce, m.i, bytes.buffer, now);
    this.tidyParts();
  }

  /** The photo of a post or a story, or a part of a post's video, answered like a chat's. */
  feedPicture(ws, nick, id) {
    const video = /^f-v(\d{1,12})\.(\d)$/.exec(id);
    if (video) {
      const part = this.seenPost(nick, Number(video[1]))
        && this.sql.exec("SELECT data FROM feed_video WHERE post = ? AND part = ?", Number(video[1]), Number(video[2])).toArray()[0];
      return this.send(ws, part ? { t: "media", id, data: toBase64(part.data) } : { t: "media", id });
    }
    const loop = /^f-l(\d{1,12})\.(\d)$/.exec(id);
    if (loop) {
      const part = this.loops.part(nick, Number(loop[1]), Number(loop[2]));
      return this.send(ws, part ? { t: "media", id, data: toBase64(part.data) } : { t: "media", id });
    }
    const story = /^f-s(\d{1,12})$/.exec(id);
    if (story) {
      const found = this.seenStory(nick, Number(story[1]));
      return this.send(ws, found ? { t: "media", id, data: toBase64(found.data) } : { t: "media", id });
    }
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
      `SELECT m.id, m.nick AS "from", m.title, m.text, m.price, m.item, m.service, m.ends, m.bid, m.bidder, m.bids, m.buyer, m.offer, m.done, m.ts,
         (SELECT COUNT(*) FROM market_reviews WHERE seller = m.nick AND gone = 0) AS reviews,
         (SELECT AVG(stars) FROM market_reviews WHERE seller = m.nick AND gone = 0) AS rating,
         r.stars, r.text AS words
       FROM market m LEFT JOIN market_reviews r ON r.listing = m.id AND r.gone = 0
       WHERE (m.gone = 0 OR m.buyer = ?) AND (m.nick = ? OR m.buyer = ? OR NOT EXISTS (SELECT 1 FROM blocks b
         WHERE (b.owner = ? AND b.nick = m.nick) OR (b.owner = m.nick AND b.nick = ?))) AND ${where}
       ORDER BY m.id DESC LIMIT ?`, nick, nick, nick, nick, nick, ...args, limit)
      .toArray().map(({ service, ends, done, bidder, buyer, offer, rating, stars, words, ...r }) => ({
        ...r,
        service: service > 0,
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
    const service = m.service === true;
    if (hours !== 0 && (service || !BAZAAR_HOURS.includes(hours))) return fail("bad");
    const spent = this.bazaarSpent("post", nick);
    if (spent.mine >= BAZAAR_PER_HOUR) return fail("limit");
    if (spent.n >= BAZAAR_ALL_PER_HOUR) return fail("busy");
    if (this.sql.exec("SELECT COUNT(*) AS n FROM market WHERE done = 0 AND nick = ?", nick).one().n >= BAZAAR_OPEN) return fail("too_many");
    if (this.sql.exec("SELECT COUNT(*) AS n FROM market WHERE done = 0").one().n >= BAZAAR_ALL_OPEN) return fail("full");
    const item = !service && typeof m.item === "string" && BAZAAR_ITEM_ID.test(m.item) ? m.item : "";
    const now = Date.now();
    const id = this.sql.exec("INSERT INTO market (nick, title, text, price, item, service, ends, ts) VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
      nick, title, text, m.price, item, service ? 1 : 0, hours ? now + hours * 3_600_000 : 0, now).one().id;
    this.sql.exec("INSERT INTO market_log (nick, kind, ts) VALUES (?, 'post', ?)", nick, now);
    this.bazaarPrune();
    if (hours) this.bazaarAlarm();
    this.send(ws, { t: "market_posted", nonce, item: this.bazaarOne(nick, id) });
  }

  /** Drops the oldest finished ones over the limit: called where new rows appear, not at every frame. */
  bazaarPrune() {
    this.sql.exec("DELETE FROM market WHERE id IN (SELECT id FROM market WHERE done > 0 ORDER BY done DESC, id DESC LIMIT -1 OFFSET ?)",
      BAZAAR_DONE_KEEP);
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
    let deal = 0;
    if (m.yes && item.service) {
      // The service stays up for the next customer; this order is a finished deal of its own, to be paid and reviewed.
      const now = Date.now();
      deal = this.sql.exec(`INSERT INTO market (nick, title, text, price, item, service, buyer, done, told, ts)
        SELECT nick, title, text, price, item, 1, offer, ?, 2, ? FROM market WHERE id = ? RETURNING id`, now, now, m.id).one().id;
      this.bazaarPrune();
    }
    if (m.yes && !item.service) this.sql.exec("UPDATE market SET done = ?, buyer = offer, offer = NULL, told = 2 WHERE id = ?", Date.now(), m.id);
    else this.sql.exec("UPDATE market SET offer = NULL WHERE id = ?", m.id);
    this.bazaarShow(ws, nick, m.id);
    if (deal) this.send(ws, { t: "market_deal", from: m.id, item: this.bazaarOne(nick, deal) });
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

  // ---- the arcade's table of results ----

  /** A game runs on the player's own side, so a result is only as honest as their phone. Each keeps their best. */
  scores(ws, nick, m) {
    if (!SCORE_GAMES.includes(m.game)) return this.send(ws, { t: "error", code: "bad_game" });
    if (Number.isInteger(m.score) && m.score > 0 && m.score <= MAX_SCORE) {
      this.sql.exec(`INSERT INTO scores (game, nick, score, ts) VALUES (?, ?, ?, ?)
        ON CONFLICT (game, nick) DO UPDATE SET score = excluded.score, ts = excluded.ts WHERE excluded.score > scores.score`,
        m.game, nick, m.score, Date.now());
    }
    const list = this.sql.exec("SELECT nick, score FROM scores WHERE game = ? ORDER BY score DESC, ts LIMIT 50", m.game).toArray()
      .filter((r) => !this.hides(r.nick, nick) && !this.hides(nick, r.nick)).slice(0, 20);
    this.send(ws, { t: "scores", game: m.game, list });
  }

  // ---- the darknet's stashes ----

  /** Those on the player's game server that are public, left for them or their own. Who left one is never told. */
  stashList(ws, nick, m, full = false) {
    this.sql.exec("DELETE FROM stashes WHERE ts < ?", Date.now() - STASH_DAYS * 86_400_000);
    const server = String(m.server ?? "").slice(0, 128);
    const me = nick.toLowerCase();
    const list = this.sql.exec("SELECT * FROM stashes WHERE server = ? AND (dest = '' OR dest = ? OR author = ?) ORDER BY id DESC LIMIT 100",
      server, nick, nick).toArray()
      .filter((s) => !this.hides(s.author, nick) && !this.hides(nick, s.author))
      .map((s) => ({ id: s.id, dim: s.dim, x: s.x, y: s.y, z: s.z, note: s.note,
        mine: s.author.toLowerCase() === me, forMe: s.dest.toLowerCase() === me }));
    this.send(ws, { t: "stashes", list, full });
  }

  stashAdd(ws, nick, m) {
    const note = written(m.note, MAX_STASH_NOTE);
    const to = typeof m.to === "string" && isNick(m.to) ? m.to : "";
    if (!note || ![m.x, m.y, m.z].every(Number.isInteger) || !inWorld(m.x, m.y, m.z) || (m.to && !to)) return this.stashList(ws, nick, m);
    const out = this.sql.exec("SELECT COUNT(*) AS n FROM stashes WHERE author = ?", nick).one().n;
    if (out >= STASHES_PER_NICK) return this.stashList(ws, nick, m, true);
    this.sql.exec("INSERT INTO stashes (author, dest, server, dim, x, y, z, note, ts) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
      nick, to, String(m.server ?? "").slice(0, 128), String(m.dim ?? "").slice(0, 64), m.x, m.y, m.z, note, Date.now());
    if (to && !this.hides(to, nick)) this.sendTo(to, { t: "stash_new" });
    this.stashList(ws, nick, m);
  }

  /** Its author, or the one it was left for, removes it. */
  stashTake(ws, nick, m) {
    if (Number.isInteger(m.id)) this.sql.exec("DELETE FROM stashes WHERE id = ? AND (author = ? OR dest = ?)", m.id, nick, nick);
    this.stashList(ws, nick, m);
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

    // Bans: POST /admin/ban  key=…&who=<nick or uuid>&reason=…   POST /admin/unban  key=…&who=…   GET /admin/bans?key=…
    if (url.pathname === "/admin/bans") {
      return Response.json(this.sql.exec("SELECT kind, value, reason, ts FROM bans ORDER BY ts DESC").toArray());
    }
    if (url.pathname === "/admin/ban" && request.method === "POST") {
      const done = this.ban(String(params.get("who") ?? "").trim(), written(params.get("reason"), 200));
      return done ? Response.json({ banned: done.map(([kind, value]) => ({ kind, value })) }) : new Response("Not a nick or a uuid", { status: 400 });
    }
    if (url.pathname === "/admin/unban" && request.method === "POST") {
      return Response.json({ lifted: this.unban(String(params.get("who") ?? "").trim()) });
    }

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
