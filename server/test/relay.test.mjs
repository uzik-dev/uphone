// Talks to a running relay (default: wrangler dev on 8787) as three players and checks the protocol.
// Run: npx wrangler dev --port 8787   then   node test/relay.test.mjs [ws://127.0.0.1:8787/ws]
import { readFileSync } from "node:fs";

const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 7);

function client(nick, token) {
  const ws = new WebSocket(URL_);
  const inbox = [];
  const waiters = [];
  ws.binaryType = "arraybuffer";
  ws.onmessage = (e) => {
    const m = typeof e.data === "string" ? JSON.parse(e.data) : { t: "bin", bytes: [...new Uint8Array(e.data)] };
    const w = waiters.find((x) => x.pred(m));
    if (w) { waiters.splice(waiters.indexOf(w), 1); w.resolve(m); } else inbox.push(m);
  };
  const open = new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  return {
    nick,
    async connect(extra) { await open; this.send({ t: "hello", nick, token, v: 1, ...extra }); return this.wait((m) => m.t === "welcome" || m.t === "error"); },
    send(obj) { ws.send(JSON.stringify(obj)); },
    sendBytes(bytes) { ws.send(new Uint8Array(bytes)); },
    wait(pred, ms = 4000) {
      const found = inbox.find(pred);
      if (found) { inbox.splice(inbox.indexOf(found), 1); return Promise.resolve(found); }
      return new Promise((resolve, reject) => {
        const w = { pred, resolve };
        waiters.push(w);
        setTimeout(() => {
          const i = waiters.indexOf(w);
          if (i < 0) return;
          waiters.splice(i, 1); // so that it does not swallow a later message
          reject(new Error(nick + " timed out"));
        }, ms);
      });
    },
    close() { ws.close(); },
    forget() { inbox.length = 0; }, // so that the next wait cannot be answered by something older
  };
}

let failures = 0;
function check(cond, what) {
  console.log((cond ? "ok   " : "FAIL ") + what);
  if (!cond) failures++;
}

const a = client("Ann_" + run, "token-of-ann-" + run + "-xxxxxxxx");
const b = client("Bob_" + run, "token-of-bob-" + run + "-xxxxxxxx");
const c = client("Cid_" + run, "token-of-cid-" + run + "-xxxxxxxx");

const wa = await a.connect();
check(wa.t === "welcome" && wa.nick === a.nick, "Ann logs in");
await b.connect();
await c.connect();

const thief = client(a.nick, "wrong-token-xxxxxxxxxxxx");
const bad = await thief.connect();
check(bad.t === "error" && bad.code === "nick_taken", "a wrong token cannot take Ann's nick");

a.send({ t: "open_dm", nick: b.nick });
const dm = await a.wait((m) => m.t === "chat" && m.open);
check(dm.chat.kind === "dm" && dm.chat.members.length === 2, "Ann opens a DM with Bob");

a.send({ t: "send", chat: dm.chat.id, text: "привет, Боб!", nonce: "n1" });
const mine = await a.wait((m) => m.t === "msg" && m.nonce === "n1");
const theirs = await b.wait((m) => m.t === "msg" && m.chat === dm.chat.id);
check(mine.text === "привет, Боб!" && theirs.from === a.nick, "Bob gets Ann's message, Ann gets the confirmation");

b.send({ t: "chats" });
const bc = await b.wait((m) => m.t === "chats");
const bchat = bc.chats.find((x) => x.id === dm.chat.id);
check(bchat && bchat.unread === 1, "Bob has one unread message");
b.send({ t: "read", chat: dm.chat.id });
b.send({ t: "chats" });
const bc2 = await b.wait((m) => m.t === "chats");
check(bc2.chats.find((x) => x.id === dm.chat.id).unread === 0, "reading clears the unread count");

a.send({ t: "create_group", name: "Шахта", members: [b.nick, c.nick] });
const g = await a.wait((m) => m.t === "chat" && m.open && m.chat.kind === "group");
await c.wait((m) => m.t === "chat" && m.chat.id === g.chat.id);
check(g.chat.members.length === 3 && g.chat.name === "Шахта", "Ann creates a group of three; Cid is told");

c.send({ t: "send", chat: g.chat.id, text: "иду", nonce: "n2" });
const [ga, gb] = await Promise.all([
  a.wait((m) => m.t === "msg" && m.chat === g.chat.id),
  b.wait((m) => m.t === "msg" && m.chat === g.chat.id),
]);
check(ga.text === "иду" && gb.from === c.nick, "a group message reaches everyone");

c.send({ t: "send", chat: dm.chat.id, text: "влезу" });
const err = await c.wait((m) => m.t === "error");
check(err.code === "no_chat", "an outsider cannot write into a DM");

a.send({ t: "history", chat: dm.chat.id });
const h = await a.wait((m) => m.t === "history");
check(h.msgs.length === 1 && h.msgs[0].text === "привет, Боб!", "history returns the DM");

c.send({ t: "leave", chat: g.chat.id });
await c.wait((m) => m.t === "left");
const after = await a.wait((m) => m.t === "chat" && m.chat.id === g.chat.id && m.chat.members.length === 2);
check(!!after, "leaving a group updates the others");

a.send({ t: "idea", text: "добавьте карту мира" });
const ok = await a.wait((m) => m.t === "idea_ok");
check(ok.idea.status === "new" && ok.idea.text === "добавьте карту мира", "Ann sends an idea");
a.send({ t: "idea", text: "ой" });
check((await a.wait((m) => m.t === "error")).code === "idea_text", "a too short idea is refused");
a.send({ t: "my_ideas" });
const mineIdeas = await a.wait((m) => m.t === "ideas");
check(mineIdeas.ideas.length === 1, "Ann sees her own ideas");
a.send({ t: "idea", text: "эту идею удалю" });
const spare = await a.wait((m) => m.t === "idea_ok");
a.send({ t: "idea_delete", id: spare.idea.id });
const left = await a.wait((m) => m.t === "ideas");
check(left.ideas.length === 1 && left.ideas[0].id === ok.idea.id, "Ann deletes an idea of her own");
b.send({ t: "idea_delete", id: ok.idea.id });
await b.wait((m) => m.t === "ideas");
a.send({ t: "my_ideas" });
const still = await a.wait((m) => m.t === "ideas");
check(still.ideas.length === 1, "Bob cannot delete Ann's idea");

const http = URL_.replace(/^ws/, "http").replace(/\/ws$/, "");
const ADMIN = process.env.ADMIN_KEY // else the one of the local relay, which stays out of the repository
  ?? readFileSync(new URL("../.dev.vars", import.meta.url), "utf8").match(/^ADMIN_KEY="?([^"\r\n]*)/m)[1];
check((await fetch(http + "/admin?key=wrong")).status === 403, "the idea page needs the key");
const page = await fetch(http + "/admin?key=" + ADMIN);
check(page.status === 200 && (await page.text()).includes("добавьте карту мира"), "the author sees the idea");
const form = new URLSearchParams({ key: ADMIN, id: String(ok.idea.id), status: "accepted", reply: "сделаю в 0.4" });
await fetch(http + "/admin/reply", { method: "POST", body: form, redirect: "manual" });
const upd = await a.wait((m) => m.t === "idea_update");
check(upd.idea.status === "accepted" && upd.idea.reply === "сделаю в 0.4", "Ann gets the author's answer at once");

a.send({ t: "phone", on: true, m: 3, c: 4, k: 2, h: 2 });
const ph = await b.wait((m) => m.t === "phones" && m.nicks.length === 1);
check(ph.nicks[0] === a.nick || ph.nicks[0].toLowerCase() === a.nick.toLowerCase(), "others learn that Ann's phone is out");
check(ph.looks[a.nick.toLowerCase()] === 34, "and which make and colour it is");
check(ph.styles[a.nick.toLowerCase()] === 202, "and the case and charm on it");
a.send({ t: "phone", on: false });
check((await b.wait((m) => m.t === "phones" && m.nicks.length === 0)).nicks.length === 0, "and that she put it away");

a.send({ t: "call", to: b.nick, op: "invite", video: true });
const inv = await b.wait((m) => m.t === "call" && m.op === "invite");
check(inv.from === a.nick && inv.video === true, "Bob's phone rings when Ann calls");
b.send({ t: "call", to: a.nick, op: "accept", video: true });
check((await a.wait((m) => m.t === "call" && m.op === "accept")).from === b.nick, "Ann learns that Bob answered");
a.send({ t: "call", to: "Nobody_Here", op: "invite" });
check((await a.wait((m) => m.t === "call" && m.op === "unavailable")).from === "Nobody_Here", "calling someone offline says so");

a.send({ t: "loc", to: [b.nick], server: "play.example.net", dim: "overworld", x: 10, y: 64, z: -30, yaw: 90 });
const loc = await b.wait((m) => m.t === "loc");
check(loc.from === a.nick && loc.x === 10 && loc.z === -30 && loc.server === "play.example.net", "Bob, picked by Ann, gets her position");
c.send({ t: "ping" });
await c.wait((m) => m.t === "pong");
let leaked = true;
await c.wait((m) => m.t === "loc", 300).catch(() => (leaked = false));
check(!leaked, "Cid, not picked, gets nothing");
a.send({ t: "loc", to: [b.nick], off: true });
check((await b.wait((m) => m.t === "loc" && m.off)).from === a.nick, "Ann stops sharing and Bob is told");
a.send({ t: "loc", to: [b.nick], x: "1" });
check((await a.wait((m) => m.t === "error")).code === "bad_loc", "a broken position is refused");

// ---- calls: voice and pictures go only between the two who accepted each other ----
const quiet = async (who, ms = 300) => who.wait((m) => m.t === "bin", ms).then(() => false, () => true);
a.send({ t: "call", to: b.nick, op: "end" });
await b.wait((m) => m.t === "call" && m.op === "end");
a.sendBytes([1, 2, 3]);
check(await quiet(b), "nothing is passed on without a call");
a.send({ t: "call", to: b.nick, op: "invite", video: true });
await b.wait((m) => m.t === "call" && m.op === "invite");
a.sendBytes([1, 9, 9]);
check(await quiet(b), "nor while it only rings");
b.send({ t: "call", to: a.nick, op: "accept", video: true });
await a.wait((m) => m.t === "call" && m.op === "accept");
a.sendBytes([1, 2, 3, 4]);
check((await b.wait((m) => m.t === "bin")).bytes.join() === "1,2,3,4", "Bob hears Ann");
b.sendBytes([2, 5, 6]);
check((await a.wait((m) => m.t === "bin")).bytes.join() === "2,5,6", "Ann sees what Bob sends");
check(await quiet(c), "Cid gets none of it");
c.send({ t: "call", to: a.nick, op: "invite" });
await a.wait((m) => m.t === "call" && m.op === "invite" && m.from === c.nick);
a.send({ t: "call", to: c.nick, op: "decline" });
await c.wait((m) => m.t === "call" && m.op === "decline");
a.sendBytes([1, 7]);
check((await b.wait((m) => m.t === "bin")).bytes.join() === "1,7", "turning Cid away does not cut the call with Bob");
c.sendBytes([1, 1]);
check(await quiet(a), "a stranger's frames go nowhere");
b.send({ t: "call", to: a.nick, op: "end" });
await a.wait((m) => m.t === "call" && m.op === "end");
a.sendBytes([1, 8]);
check(await quiet(b), "after hanging up nothing is passed on");

// ---- photos and voice messages ----
const jpeg = Buffer.from([0xff, 0xd8, ...Array.from({ length: 30_000 }, (_, i) => i % 251)]).toString("base64");
a.send({ t: "upload", chat: dm.chat.id, kind: "photo", data: jpeg, w: 320, h: 180, nonce: "p1" });
const sentPhoto = await a.wait((m) => m.t === "msg" && m.nonce === "p1");
const gotPhoto = await b.wait((m) => m.t === "msg" && m.media);
check(sentPhoto.media.kind === "photo" && gotPhoto.media.id === sentPhoto.media.id && gotPhoto.media.w === 320, "a photo arrives in the chat");
b.send({ t: "media", id: gotPhoto.media.id });
check((await b.wait((m) => m.t === "media")).data === jpeg, "Bob downloads the very same bytes");
c.send({ t: "media", id: gotPhoto.media.id });
check((await c.wait((m) => m.t === "media")).data === undefined, "someone outside the chat gets nothing");
b.send({ t: "upload", chat: dm.chat.id, kind: "voice", data: Buffer.from([0, 0, 0, 0, 1, 2, 3]).toString("base64"), ms: 1200, nonce: "v1" });
const voice = await a.wait((m) => m.t === "msg" && m.media?.kind === "voice");
check(voice.media.ms === 1200 && voice.from === b.nick, "a voice message arrives with its length");
a.send({ t: "history", chat: dm.chat.id });
const h2 = await a.wait((m) => m.t === "history");
check(h2.msgs.filter((m) => m.media).length === 2 && h2.msgs[0].media === undefined, "history keeps the attachments");
a.send({ t: "chats" });
const withMedia = await a.wait((m) => m.t === "chats");
check(withMedia.chats.find((x) => x.id === dm.chat.id).last.media.kind === "voice", "the chat list knows the last one is a voice message");
a.send({ t: "upload", chat: dm.chat.id, kind: "photo", data: Buffer.from("not a picture").toString("base64"), nonce: "p2" });
const refused = await a.wait((m) => m.t === "error");
check(refused.code === "bad_media" && refused.nonce === "p2", "a photo that is not a JPEG is refused");
c.send({ t: "upload", chat: dm.chat.id, kind: "photo", data: jpeg, nonce: "p3" });
check((await c.wait((m) => m.t === "error")).code === "no_chat", "an outsider cannot send a photo into a DM");
a.send({ t: "send", chat: dm.chat.id, text: "x".repeat(9000) });
check((await a.wait((m) => m.t === "error")).code === "bad_frame", "only an upload may be a long frame");

const raw = new WebSocket(URL_);
await new Promise((r) => (raw.onopen = r));
raw.send("ping");
const pong = await new Promise((r) => (raw.onmessage = (e) => r(e.data)));
check(pong === "pong", "a plain ping is answered without logging in");
raw.close();

// ---- the seller's own shop: prices, cases taken out, new numbers, personal cases ----
// Needs a relay whose "UZIK" is not taken by another key, such as a fresh local one.
const boss = client("UZIK", "token-of-the-seller-xxxxxxxx");
const wb = await boss.connect();
check(wb.t === "welcome" && Array.isArray(wb.asks), "the seller logs in and gets the list of requests");
// ideas reach the author's phone
boss.send({ t: "my_ideas" });
const every = await boss.wait((m) => m.t === "ideas");
check(every.all === true && every.ideas.some((i) => i.id === ok.idea.id && i.nick === a.nick), "the author gets everyone's ideas with who wrote them");
a.send({ t: "idea", text: "идея, пока автор в сети" });
const told = await boss.wait((m) => m.t === "idea_new");
check(told.idea.nick === a.nick && told.idea.text === "идея, пока автор в сети", "the author is told of a new idea at once");
b.send({ t: "idea_reply", id: told.idea.id, status: "done", reply: "не я автор" });
check((await b.wait((m) => m.t === "error" && m.code === "not_seller")).code === "not_seller", "only the author answers from a phone");
a.forget();
boss.send({ t: "idea_reply", id: told.idea.id, status: "done", reply: "готово" });
const answered = await a.wait((m) => m.t === "idea_update");
check(answered.idea.id === told.idea.id && answered.idea.status === "done" && answered.idea.reply === "готово", "the answer from the author's phone reaches the player");
a.send({ t: "idea", text: "ещё одна, пока автора нет" });
await a.wait((m) => m.t === "idea_ok" && m.idea.text === "ещё одна, пока автора нет");
const back = client("UZIK", "token-of-the-seller-xxxxxxxx");
await back.connect();
check((await back.wait((m) => m.t === "ideas_waiting")).n >= 1, "the author hears of ideas that came while away");
back.close();
const d = client("Dee_" + run, "token-of-dee-" + run + "-xxxxxxxx");
const e = client("Eve_" + run, "token-of-eve-" + run + "-xxxxxxxx");
const wd = await d.connect();
await e.connect();
check(wd.shop.c3 !== undefined && wd.asks === undefined && wd.shop.c23 === undefined, "a player gets prices and no requests");
const shopWhere = (who, pred) => who.wait((m) => m.t === "shop" && pred(m));

d.send({ t: "price", item: "c3", price: 1 });
check((await d.wait((m) => m.t === "error")).code === "not_seller", "only the seller sets a price");
boss.send({ t: "price", item: "c3", price: 777 });
check((await shopWhere(d, (m) => m.shop.c3 === 777)).shop.c3 === 777, "players see the new price at once");
boss.send({ t: "price", item: "c23", price: 1 });
check((await boss.wait((m) => m.t === "shop_error")).code === "item", "a personal case has no common price");
d.send({ t: "buy", item: "c3" });
await d.wait((m) => m.t === "orders" && m.orders.length === 1);
boss.send({ t: "paid", from: d.nick, item: "c3", sum: 100 });
await boss.wait((m) => m.t === "paid_ok");
boss.send({ t: "paid", from: d.nick, item: "c3", sum: 777 });
check((await d.wait((m) => m.t === "owned" && m.items.includes("c3"))).items.length === 1, "the old price is not enough, the new one is");

boss.send({ t: "hide", item: "c4", on: true });
check((await shopWhere(d, (m) => m.gone.includes("c4"))).gone.includes("c4"), "a removed case is listed as gone");
d.send({ t: "buy", item: "c4" });
check((await d.wait((m) => m.t === "error")).code === "bad_item", "and cannot be bought");
d.send({ t: "phone", on: true, k: 4, h: 0 });
check((await e.wait((m) => m.t === "phones" && m.nicks.includes(d.nick))).styles[d.nick.toLowerCase()] === 0, "nor shown to others");
d.forget();
boss.send({ t: "hide", item: "c4", on: false });
check((await shopWhere(d, (m) => !m.gone.includes("c4"))).shop.c4 !== undefined, "the seller can bring it back");

boss.send({ t: "price", item: "c1", price: 50 });
check((await shopWhere(d, (m) => m.shop.c1 === 50)).shop.c1 === 50, "a free case can get a price");
boss.send({ t: "hide", item: "c2", on: true });
check((await shopWhere(d, (m) => m.gone.includes("c2"))).gone.includes("c2"), "and a free case can be removed");
boss.send({ t: "hide", item: "c2", on: false });
boss.send({ t: "hide", item: "c5", on: true });
check((await shopWhere(d, (m) => m.gone.includes("c5"))).shop.c5 === undefined, "a removed case is not offered to older phones");
boss.send({ t: "hide", item: "c5", on: false });
d.send({ t: "buy", item: "c6" });
const ordered = await d.wait((m) => m.t === "orders" && m.orders.some((o) => o.item === "c6"));
check(ordered.orders.find((o) => o.item === "c6").price === 250, "an order keeps the price it was made at");
boss.send({ t: "price", item: "c6", price: 9999 });
await shopWhere(d, (m) => m.shop.c6 === 9999);
boss.send({ t: "paid", from: d.nick, item: "c6", sum: 250 });
check((await d.wait((m) => m.t === "owned" && m.items.includes("c6"))) !== undefined, "money sent before a price rise is enough");

const num = String(2_000_000 + Math.floor(Math.random() * 6_000_000));
boss.send({ t: "number_add", num, price: 1234 });
check((await shopWhere(d, (m) => m.extra.includes(num))).shop["n" + num] === 1234, "a number the seller made is on sale at its price");
check((await d.wait((m) => m.t === "numbers" && m.cool.some((x) => x.num === num))).cool.length >= 10, "and listed with the cool ones");
boss.send({ t: "number_add", num: wd.numbers.mine, price: 5 });
check((await boss.wait((m) => m.t === "shop_error")).code === "taken", "a number somebody has cannot be made");
d.send({ t: "buy", item: "n" + num });
await d.wait((m) => m.t === "number_ok");
boss.send({ t: "number_del", num });
check((await boss.wait((m) => m.t === "shop_error")).code === "held", "not removed while someone is paying for it");
boss.send({ t: "paid", from: d.nick, item: "n" + num, sum: 1234 });
check((await d.wait((m) => m.t === "number_bought")).number === num, "paying for it gives the number");
d.forget();
boss.send({ t: "number_del", num });
check((await shopWhere(d, (m) => !m.extra.includes(num))).extra !== undefined, "afterwards it can be removed from the shop");

d.send({ t: "personal", data: jpeg });
check((await shopWhere(d, (m) => m.personal.waiting)).personal.v === 0, "Dee's picture waits for the seller");
const ask = (await shopWhere(boss, (m) => m.asks.some((x) => x.nick === d.nick))).asks.find((x) => x.nick === d.nick);
boss.send({ t: "personal_get", nick: d.nick, ask: true });
check((await boss.wait((m) => m.t === "personal_data")).data === jpeg, "the seller sees the picture");
e.send({ t: "personal_get", nick: d.nick });
check((await e.wait((m) => m.t === "error")).code === "not_seller", "another player cannot");
boss.send({ t: "personal_answer", nick: d.nick, v: ask.v, ok: true, price: 900 });
const approved = await shopWhere(d, (m) => m.personal.v > 0);
check(approved.shop.c23 === 900 && !approved.personal.waiting, "approved at the price the seller set, for Dee only");
e.send({ t: "buy", item: "c23" });
check((await e.wait((m) => m.t === "error")).code === "bad_item", "Eve has no such case to buy");
d.send({ t: "buy", item: "c23" });
await d.wait((m) => m.t === "orders" && m.orders.some((o) => o.item === "c23"));
boss.send({ t: "paid", from: d.nick, item: "c23", sum: 900 });
check((await d.wait((m) => m.t === "owned" && m.items.includes("c23"))) !== undefined, "paying unlocks it");
d.send({ t: "personal_get", nick: d.nick });
check((await d.wait((m) => m.t === "personal_data")).data === jpeg, "Dee downloads her own picture");
e.send({ t: "ping" });
await e.wait((m) => m.t === "pong");
d.send({ t: "phone", on: true, k: 23, h: 0 });
const seen = await e.wait((m) => m.t === "phones" && m.nicks.includes(d.nick) && m.styles[d.nick.toLowerCase()] === 0);
check(seen !== undefined, "others see a bare phone, not the personal case");
boss.forget();
d.forget();
d.send({ t: "personal", data: jpeg });
const again = (await shopWhere(boss, (m) => m.asks.some((x) => x.nick === d.nick))).asks.find((x) => x.nick === d.nick);
boss.send({ t: "personal_answer", nick: d.nick, v: again.v, ok: false });
const no = await shopWhere(d, (m) => m.personal.declined);
check(no.shop.c23 === 900 && no.personal.v > 0, "a refused new picture leaves the paid one in place");

// An order for a picture that has been replaced since: the buyer is offered the new one afresh.
const approve = async (price) => {
  boss.forget();
  e.send({ t: "personal", data: jpeg });
  const q = (await shopWhere(boss, (m) => m.asks.some((x) => x.nick === e.nick))).asks.find((x) => x.nick === e.nick);
  e.forget();
  boss.send({ t: "personal_answer", nick: e.nick, v: q.v, ok: true, price });
  await shopWhere(e, (m) => !m.personal.waiting && m.shop.c23 === price);
};
await approve(100);
e.send({ t: "buy", item: "c23" });
await e.wait((m) => m.t === "orders" && m.orders.some((o) => o.item === "c23"));
await approve(200);
check((await e.wait((m) => m.t === "orders")).orders.every((o) => o.item !== "c23"), "an order for the old picture is not shown to the buyer");
// ---- numbers: eight digits, the seller's own of any length ----
check(/^\d{8}$/.test(wd.numbers.mine) && wd.shop.n11111111 === 750 && wd.shop.n1111111 === undefined,
  "a player's number and the cool ones have eight digits");
const short = String(100 + Math.floor(Math.random() * 900)), long = "9" + String(Date.now()).padStart(14, "0").slice(-14);
for (const own of [short, long]) {
  boss.forget();
  boss.send({ t: "number_add", num: own, price: 10 });
  await shopWhere(boss, (m) => m.extra.includes(own));
}
check(true, "the seller makes a number of three digits and one of fifteen");
boss.send({ t: "number_add", num: long + "1", price: 10 });
check((await boss.wait((m) => m.t === "shop_error")).code === "number", "sixteen digits are too many");

// The money for such a number is seen only by an updated phone, and the seller's says nothing of the kind yet.
e.forget();
e.send({ t: "buy", item: "n" + short });
const early = await e.wait((m) => m.t === "number_busy" || m.t === "number_ok");
check(early.t === "number_busy" && early.old === true, "nothing is paid for a short number while the seller's phone is old");
d.forget();
d.send({ t: "numbers" });
check((await d.wait((m) => m.t === "numbers")).cool.find((x) => x.num === short).state === "free", "and nothing is held");
e.send({ t: "buy", item: "n44444444" });
check((await e.wait((m) => m.t === "number_busy" || m.t === "number_ok")).t === "number_busy", "nor for one of eight digits");
boss.forget();
boss.send({ t: "buy", item: "n66666666" });
check((await boss.wait((m) => m.t === "number_bought")).number === "66666666", "the seller still takes a number for free");
d.send({ t: "sell", on: true });
check((await d.wait((m) => m.t === "numbers" && m.selling)).mine === num, "an old phone still sells a number of seven digits");
d.send({ t: "sell", on: false });
await d.wait((m) => m.t === "numbers" && !m.selling);

/** The same player on a new connection: an updated phone with {digits: 8}, an old one without. */
const relog = async (who, token, extra) => {
  const next = client(who.nick, token);
  await next.connect(extra);
  who.close();
  return next;
};
const bossToken = "token-of-the-seller-xxxxxxxx", eveToken = "token-of-eve-" + run + "-xxxxxxxx";
let seller = await relog(boss, bossToken, { digits: 8 });
seller.close();
e.forget();
e.send({ t: "buy", item: "n" + short });
check((await e.wait((m) => m.t === "number_busy" || m.t === "number_ok")).t === "number_ok",
  "once the seller has logged in from an updated phone it can be bought, also while they are away");
seller = client("UZIK", bossToken);
await seller.connect({ digits: 8 });
seller.send({ t: "paid", from: e.nick, item: "n" + short, sum: 10 });
check((await e.wait((m) => m.t === "number_bought")).number === short, "a short number can be bought");
e.send({ t: "dial", number: short });
check((await e.wait((m) => m.t === "dial" && m.number === short)).nick === e.nick, "and dialled");
e.forget();
e.send({ t: "sell", on: true });
check((await e.wait((m) => m.t === "numbers")).selling === false, "a phone that does not say it reads long numbers lists nothing");
let eve = await relog(e, eveToken, { digits: 8 });
eve.send({ t: "sell", on: true });
check((await eve.wait((m) => m.t === "numbers" && m.selling)).mine === short, "an updated one does");
eve = await relog(eve, eveToken); // listed, then back on the old mod
d.forget();
d.send({ t: "buy", item: "m" + short, to: e.nick });
const stale = await d.wait((m) => m.t === "number_taken" || m.t === "number_ok");
check(stale.t === "number_taken" && stale.paid === false, "nothing is paid to an owner whose phone is old again");
eve = await relog(eve, eveToken, { digits: 8 });
d.forget();
d.send({ t: "buy", item: "m" + short, to: e.nick });
await d.wait((m) => m.t === "number_ok");
eve.forget();
eve.send({ t: "paid", from: d.nick, item: "m" + short, sum: 500, id: "pay-" + run });
check((await d.wait((m) => m.t === "number_bought")).number === short, "a player sells a short number to another");
check(/^\d{8}$/.test((await eve.wait((m) => m.t === "numbers" && m.mine !== short)).mine), "and gets an eight digit one back");

// An old 7-digit paid report: the money was sent for 4444444 before the numbers grew.
d.send({ t: "buy", item: "n44444444" });
await d.wait((m) => m.t === "number_ok");
d.forget();
seller.forget();
seller.send({ t: "paid", from: d.nick, item: "n4444444", sum: 750 });
check((await d.wait((m) => m.t === "number_bought")).number === "44444444", "money for a cool number of seven digits buys the one of eight");
check((await seller.wait((m) => m.t === "paid_ok")).item === "n4444444", "and the report is answered with the item it named");
// Seven digits the seller made are a number of their own.
seller.forget();
seller.send({ t: "number_add", num: "3333333", price: 10 });
await shopWhere(seller, (m) => m.extra.includes("3333333"));
d.forget();
seller.send({ t: "paid", from: d.nick, item: "n3333333", sum: 10 });
check((await d.wait((m) => m.t === "number_bought")).number === "3333333", "a seven digit number the seller made is sold as it is");

for (const x of [seller, d, eve]) x.close();

for (const x of [a, b, c, thief]) x.close();
console.log(failures ? failures + " check(s) failed" : "all relay checks passed");
process.exit(failures ? 1 : 0);
