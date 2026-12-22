// Talks to a running relay (default: wrangler dev on 8787) as three players and checks the protocol.
// Run: npx wrangler dev --port 8787   then   node test/relay.test.mjs [ws://127.0.0.1:8787/ws]
import { readFileSync } from "node:fs";

const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 7);

// The relay shows a player only those they follow or are followed by: here each follows everyone before them.
const met = [];
const everyone = (nick) => (met.push(nick), met.slice(-300));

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
    async connect(extra) { await open; this.send({ t: "hello", nick, token, v: 1, follow: everyone(nick), ...extra }); return this.wait((m) => m.t === "welcome" || m.t === "error"); },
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
// The relay says nothing when nothing changed, so the phone is put away first.
e.forget();
d.send({ t: "phone", on: false });
await e.wait((m) => m.t === "phones" && !m.nicks.includes(d.nick));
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

// ---- the seller gives numbers away ----
await new Promise((r) => setTimeout(r, 10_500)); // the seller's connection may send 30 frames in ten seconds, and has
const gil = client("Gil_" + run, "token-of-gil-" + run + "-xxxxxxxx"); // sent most of them by now
await gil.connect();
const gift = String(30_000_000 + Math.floor(Math.random() * 60_000_000));
gil.send({ t: "number_give", nick: gil.nick, num: gift });
check((await gil.wait((m) => m.t === "error")).code === "not_seller", "only the seller can give a number away");
boss.forget();
boss.send({ t: "number_give", nick: "Nobody_" + run, num: gift });
check((await boss.wait((m) => m.t === "shop_error")).code === "gift_to", "a player the relay does not know gets nothing");
boss.send({ t: "number_give", nick: gil.nick, num: "12ab" });
check((await boss.wait((m) => m.t === "shop_error")).code === "number", "and the number must be digits");
const before = (await (async () => { gil.send({ t: "numbers" }); return gil.wait((m) => m.t === "numbers"); })()).mine;
boss.send({ t: "number_give", nick: gil.nick, num: gift });
check((await gil.wait((m) => m.t === "number_bought")).number === gift, "the player is told that the number is theirs");
check((await boss.wait((m) => m.t === "number_gave")).nick === gil.nick, "and the seller that it was given");
gil.send({ t: "number_of", nick: gil.nick });
check((await gil.wait((m) => m.t === "number_of")).number === gift, "it replaces the one they had");
boss.send({ t: "number_give", nick: gil.nick, num: gift });
check((await boss.wait((m) => m.t === "shop_error")).code === "gift_has", "giving the same number again is refused");
boss.send({ t: "number_give", nick: d.nick, num: gift });
check((await boss.wait((m) => m.t === "shop_error")).code === "taken", "and so is a number somebody else has");
boss.send({ t: "number_give", nick: d.nick, num: before });
check((await d.wait((m) => m.t === "number_bought")).number === before, "the number they let go is free to give");
gil.close();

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

// ---- headphones, stickers and the later charms ----
const gina = client("Gin_" + run, "token-of-gin-" + run + "-xxxxxxxx");
const hal = client("Hal_" + run, "token-of-hal-" + run + "-xxxxxxxx");
// Money for them is lost on a seller's jar that cannot read it.
let shopkeeper = client("UZIK", bossToken);
await shopkeeper.connect({ digits: 8, phones: true });
const early2 = await gina.connect();
check(early2.shop.e2 === undefined && early2.shop.s1 === undefined && early2.shop.h18 === undefined, "nothing new is sold while the seller's phone is old");
shopkeeper.close();
shopkeeper = client("UZIK", bossToken);
await shopkeeper.connect({ digits: 8, phones: true, wear: true, requests: true });
const later = await hal.connect();
check(later.shop.e2 === 250 && later.shop.e6 === 150 && later.shop.e1 === undefined && later.shop.s1 === 50 && later.shop.h18 === 300 && later.shop.h22 === undefined,
  "headphones, stickers and charms are priced, the wired pair is free");
check(later.personalCharm.v === 0 && !later.personalCharm.waiting, "no charm of one's own yet");

gina.forget();
gina.send({ t: "phone", on: false, b: 1, st: [10000 * 1 + 2030] });
const kitsOf = (m) => m.t === "phones" && m.kits?.[gina.nick.toLowerCase()];
let kit = (await hal.wait(kitsOf)).kits[gina.nick.toLowerCase()];
check(kit.b === 1 && kit.s.length === 0, "free headphones show with the phone away, an unpaid sticker does not");
gina.send({ t: "buy", item: "s1" });
await gina.wait((m) => m.t === "orders" && m.orders.some((o) => o.item === "s1"));
shopkeeper.send({ t: "paid", from: gina.nick, item: "s1", sum: 50 });
await gina.wait((m) => m.t === "owned" && m.items.includes("s1"));
hal.forget();
gina.send({ t: "phone", on: true, b: 2, st: [10000 * 1 + 2030, 10000 * 2 + 5050, "x", 99999999] });
kit = (await hal.wait(kitsOf)).kits[gina.nick.toLowerCase()];
check(kit.b === 0 && kit.s.length === 1 && kit.s[0] === 12030, "only what was paid for is shown");

gina.send({ t: "personal", kind: "charm", data: jpeg });
check((await shopWhere(gina, (m) => m.personalCharm.waiting)).personal.waiting === false, "a charm request is its own, not a case request");
const wanted2 = (await shopWhere(shopkeeper, (m) => m.charmAsks.some((x) => x.nick === gina.nick))).charmAsks.find((x) => x.nick === gina.nick);
shopkeeper.send({ t: "personal_answer", kind: "charm", nick: gina.nick, v: wanted2.v, ok: true, price: 1000 });
check((await shopWhere(gina, (m) => m.personalCharm.v > 0)).shop.h22 === 1000, "approved at the seller's price");
hal.send({ t: "personal_get", kind: "charm", nick: gina.nick });
check((await hal.wait((m) => m.t === "error")).code === "not_seller", "nobody else sees it before it is paid for");
hal.forget();
gina.send({ t: "phone", on: true, h: 22 });
check((await hal.wait((m) => m.t === "phones")).kits[gina.nick.toLowerCase()] === undefined, "nor is it shown hanging");

// A sticker turned: the number past a million is the turn.
const turned = 41 * 1_000_000 + 10000 * 1 + 4050; // the one she paid for
gina.send({ t: "phone", on: false, b: 0, st: [turned, 72 * 1_000_000 + 10000 + 1, 41 * 1_000_000 + 10000 * 2 + 1] });
kit = (await hal.wait((m) => kitsOf(m) && m.kits[gina.nick.toLowerCase()].s.includes(turned))).kits[gina.nick.toLowerCase()];
check(kit.s.length === 1, "a turned sticker is passed on; a turn too far and an unpaid one are not");
// A sticker of one's own: asked for, approved at a price, paid and then shown to others.
const face = Buffer.from([0xff, 0xd8, 1, 2, 3]).toString("base64");
gina.send({ t: "personal", kind: "sticker", data: face });
const asked = await shopkeeper.wait((m) => m.t === "shop" && m.stickerAsks?.some((a) => a.nick === gina.nick));
check(asked.asks.length === 0 || !asked.asks.some((a) => a.nick === gina.nick), "a sticker's picture is not a case's");
const want = asked.stickerAsks.find((a) => a.nick === gina.nick);
shopkeeper.send({ t: "personal_answer", kind: "sticker", nick: gina.nick, v: want.v, ok: true, price: 200 });
const priced = await gina.wait((m) => m.t === "shop" && m.personalSticker?.v > 0);
check(priced.shop.s99 === 200, "the approved sticker has the seller's price");
hal.send({ t: "personal_get", kind: "sticker", nick: gina.nick, ask: false });
check((await hal.wait((m) => m.t === "error" || (m.t === "personal_data" && m.kind === "sticker"))).t === "error",
  "an unpaid sticker's picture is nobody else's");
shopkeeper.send({ t: "paid", from: gina.nick, item: "s99", sum: 200 });
await gina.wait((m) => m.t === "owned" && m.items.includes("s99"));
hal.send({ t: "personal_get", kind: "sticker", nick: gina.nick, ask: false });
const shownSticker = await hal.wait((m) => m.t === "personal_data" && m.kind === "sticker" && m.data);
check(shownSticker.data === face, "once paid it is shown to others");
gina.send({ t: "phone", on: false, b: 0, st: [10000 * 99 + 5050] });
kit = (await hal.wait((m) => kitsOf(m) && m.kits[gina.nick.toLowerCase()].s.includes(995050))).kits[gina.nick.toLowerCase()];
check(kit.s.length === 1, "and hangs on the back in others' games");
gina.send({ t: "buy", item: "h22" });
await gina.wait((m) => m.t === "orders" && m.orders.some((o) => o.item === "h22"));
shopkeeper.send({ t: "paid", from: gina.nick, item: "h22", sum: 1000 });
await gina.wait((m) => m.t === "owned" && m.items.includes("h22"));
hal.send({ t: "personal_get", kind: "charm", nick: gina.nick });
const shown = await hal.wait((m) => m.t === "personal_data");
check(shown.data === jpeg && shown.kind === "charm", "once paid for, others fetch the charm to draw it");

// From another server nothing is paid: the order waits for the seller.
const ivy = client("Ivy_" + run, "token-of-ivy-" + run + "-xxxxxxxx");
const wi = await ivy.connect({ digits: 8, phones: true, wear: true, requests: true });
check(wi.requests === true, "the seller's phone takes orders without money");
const ivys = (m, item) => m.t === "orders" && m.orders.find((o) => o.item === item && o.nick.toLowerCase() === ivy.nick.toLowerCase());
ivy.send({ t: "buy", item: "c7", away: true });
check(ivys(await ivy.wait((m) => ivys(m, "c7")), "c7").away === 1, "an order from another server is marked");
check(ivys(await shopkeeper.wait((m) => ivys(m, "c7")), "c7").away === 1, "the seller sees it as one");
ivy.forget();
ivy.send({ t: "buy", item: "n1111111", away: true });
check((await ivy.wait((m) => m.t === "error")).code === "bad_item", "a number is not ordered without money");
shopkeeper.send({ t: "grant", nick: ivy.nick, item: "c7" });
check((await ivy.wait((m) => m.t === "owned" && m.items.includes("c7"))).fresh === "c7", "the seller hands it over for nothing");
ivy.forget();
ivy.send({ t: "buy", item: "c9" });
await ivy.wait((m) => ivys(m, "c9"));
ivy.send({ t: "buy", item: "c9", away: true });
check(!ivys(await ivy.wait((m) => ivys(m, "c9")), "c9").away, "money on the way is not turned into a request");
check((await ivy.wait((m) => m.t === "shop_error")).code === "waiting", "and the player is told it waits already");
for (const i of [3, 4, 5, 6, 8, 10, 11, 12, 13, 14]) ivy.send({ t: "buy", item: "c" + i, away: true });
await ivy.wait((m) => ivys(m, "c14"));
ivy.forget();
ivy.send({ t: "buy", item: "c15", away: true });
check((await ivy.wait((m) => m.t === "shop_error")).code === "too_many", "one player's requests are limited");
shopkeeper.send({ t: "dismiss", nick: ivy.nick, item: "c14" });
await ivy.wait((m) => m.t === "orders" && !ivys(m, "c14") && ivys(m, "c13"));
check(true, "a refused request leaves the buyer's list");
shopkeeper.send({ t: "blocks", nicks: [ivy.nick] });
await new Promise((r) => setTimeout(r, 300));
ivy.forget();
ivy.send({ t: "buy", item: "c16", away: true });
check(!ivys(await ivy.wait((m) => m.t === "orders"), "c16"), "a blocked player's request is not taken");
shopkeeper.send({ t: "blocks", nicks: [] });

// A seller's phone too old to show the difference gets no requests.
shopkeeper.close();
shopkeeper = client("UZIK", bossToken);
const older = await shopkeeper.connect({ digits: 8, phones: true, wear: true });
check(!older.orders.some((o) => o.away), "an old seller's phone is not shown requests as if they were paid");
const jay = client("Jay_" + run, "token-of-jay-" + run + "-xxxxxxxx");
check((await jay.connect({ digits: 8, phones: true, wear: true })).requests === false, "an old seller's phone takes none");
jay.send({ t: "buy", item: "c7", away: true });
check((await jay.wait((m) => m.t === "error")).code === "bad_item", "and the relay refuses them");
for (const x of [ivy, jay]) x.close();

for (const x of [shopkeeper, gina, hal]) x.close();

// A paired heart: the relay names a partner only when both named each other.
const kim = client("Kim_" + run, "token-of-kim-" + run + "-xxxxxxxx");
const lou = client("Lou_" + run, "token-of-lou-" + run + "-xxxxxxxx");
await kim.connect();
await lou.connect();
const kitOf = (m, x) => m.kits?.[x.nick.toLowerCase()];
kim.forget();
kim.send({ t: "phone", on: true, h: 1, a: 2, pr: lou.nick });
let paired = await kim.wait((m) => m.t === "phones" && kitOf(m, kim));
check(kitOf(paired, kim).a === 2 && !kitOf(paired, kim).p, "a one-sided partner is told to nobody; the charm's place is");
kim.forget();
lou.send({ t: "phone", on: true, h: 2, pr: kim.nick, k: 24 });
paired = await kim.wait((m) => m.t === "phones" && kitOf(m, lou));
check(kitOf(paired, lou).p === kim.nick.toLowerCase() && kitOf(paired, kim).p === lou.nick.toLowerCase(), "partners who named each other are told");
check(paired.styles[lou.nick.toLowerCase()] === 2, "the owner's case is shown on nobody else");

// Stashes of the darknet.
const where = { server: "play.example", dim: "overworld", x: 10, y: 64, z: -5 };
kim.send({ t: "stash_add", ...where, note: "у дуба", to: "" });
let st = await kim.wait((m) => m.t === "stashes");
check(st.list[0]?.mine && st.list[0].note === "у дуба", "a public stash is left");
lou.forget();
lou.send({ t: "stash_list", server: where.server });
let theirStashes = await lou.wait((m) => m.t === "stashes");
const spot = theirStashes.list.find((s) => s.note === "у дуба" && s.x === 10);
check(spot && !spot.mine && !("author" in spot), "another player sees it and not who left it");
lou.send({ t: "stash_take", server: where.server, id: spot.id });
theirStashes = await lou.wait((m) => m.t === "stashes");
check(theirStashes.list.some((s) => s.id === spot.id), "a stranger cannot remove a public one");
kim.send({ t: "stash_add", ...where, note: "тебе", to: lou.nick });
await lou.wait((m) => m.t === "stash_new");
await kim.wait((m) => m.t === "stashes");
lou.send({ t: "stash_list", server: where.server });
theirStashes = await lou.wait((m) => m.t === "stashes" && m.list.some((s) => s.forMe));
lou.send({ t: "stash_take", server: where.server, id: theirStashes.list.find((s) => s.forMe).id });
theirStashes = await lou.wait((m) => m.t === "stashes" && !m.list.some((s) => s.forMe));
check(true, "the one it was left for removes it");
lou.send({ t: "stash_list", server: "other.example" });
theirStashes = await lou.wait((m) => m.t === "stashes" && m.list.length === 0);
check(true, "another game server has its own");
kim.send({ t: "stash_take", server: where.server, id: spot.id });
for (const x of [kim, lou]) x.close();

{
// What 1.6 added: shut and cracked phones, comments, videos, stories, radios, debts, health.
const max = client("Max_" + run, "token-of-max-" + run + "-xxxxxxxx");
const ned = client("Ned_" + run, "token-of-ned-" + run + "-xxxxxxxx");
const ola = client("Ola_" + run, "token-of-ola-" + run + "-xxxxxxxx");
const wm = await max.connect();
check(wm.more === true, "the relay says it knows the new things");
await ned.connect();
await ola.connect();

ned.forget();
max.send({ t: "phone", on: true, m: 0, f: true, x: 2 });
const seen = await ned.wait((m) => m.t === "phones" && m.shuts.includes(max.nick.toLowerCase()));
check(seen.kits[max.nick.toLowerCase()].x === 2, "others are told that a phone is shut and how cracked it is");

const tiny = Buffer.from([0xff, 0xd8, 0xff, 0xd9]).toString("base64");
max.send({ t: "feed_part", nonce: "v1", i: 0, data: Buffer.from("part-zero").toString("base64") });
max.send({ t: "feed_part", nonce: "v1", i: 1, data: Buffer.from("part-one").toString("base64") });
max.send({ t: "feed_post", nonce: "v1", text: "clip", data: tiny, w: 100, h: 200, video: 2 });
const posted = await max.wait((m) => m.t === "feed_posted" && m.nonce === "v1");
check(posted.post.video === 2, "a video post is made of its parts");
ned.send({ t: "media", id: "f-v" + posted.post.id + ".1" });
const part = await ned.wait((m) => m.t === "media" && m.id === "f-v" + posted.post.id + ".1");
check(Buffer.from(part.data ?? "", "base64").toString() === "part-one", "a part of a video is fetched");
max.send({ t: "feed_post", nonce: "v2", text: "", data: tiny, video: 1 });
check((await max.wait((m) => m.t === "feed_error")).code === "failed", "a video that never came is not posted");

ned.send({ t: "feed_comment", id: posted.post.id, text: "  §класс\n  " });
let cm = await ned.wait((m) => m.t === "feed_comments" && m.id === posted.post.id);
check(cm.list.length === 1 && cm.list[0].text === "класс", "a comment is left as one clean line");
const comment = cm.list[0].id;
ola.send({ t: "feed_comment_delete", id: comment });
check((await ola.wait((m) => m.t === "feed_error")).code === "not_yours", "a stranger cannot delete it");
ola.send({ t: "feed", before: 0 });
const page = await ola.wait((m) => m.t === "feed");
check(page.posts.find((p) => p.id === posted.post.id)?.comments === 1, "the feed counts comments");
max.send({ t: "feed_comment_delete", id: comment });
cm = await max.wait((m) => m.t === "feed_comments" && m.id === posted.post.id);
check(cm.list.length === 0, "the post's owner removes a comment under it");

max.send({ t: "story_post", data: tiny, w: 10, h: 20, to: [ned.nick] });
let stories = await max.wait((m) => m.t === "stories");
const story = stories.list.find((s) => s.from === max.nick);
check(!!story, "a story is added");
ned.send({ t: "story_list" });
stories = await ned.wait((m) => m.t === "stories");
check(stories.list.some((s) => s.id === story.id && !s.seen), "a named friend sees it");
ola.send({ t: "story_list" });
check(!(await ola.wait((m) => m.t === "stories")).list.some((s) => s.id === story.id), "nobody else does");
ola.send({ t: "media", id: "f-s" + story.id });
check(!(await ola.wait((m) => m.t === "media" && m.id === "f-s" + story.id)).data, "nor can fetch its photo");
ned.send({ t: "story_see", id: story.id });
max.forget();
max.send({ t: "story_list" });
check((await max.wait((m) => m.t === "stories")).list.find((s) => s.id === story.id).views === 1, "the owner sees the view");
max.send({ t: "story_del", id: story.id });
check(!(await max.wait((m) => m.t === "stories")).list.some((s) => s.id === story.id), "and takes the story down");

max.send({ t: "radio_on", name: "Волна", disc: -1 });
await max.wait((m) => m.t === "radio_me");
ned.send({ t: "radio_list" });
const air = await ned.wait((m) => m.t === "radios");
check(air.list.some((s) => s.nick === max.nick && s.name === "Волна"), "a station is listed");
ned.send({ t: "radio_join", nick: max.nick });
check((await ned.wait((m) => m.t === "radio")).name === "Волна", "one tunes in");
ned.forget();
max.sendBytes([6, 1, 2, 3, 4, 5]);
const sound = await ned.wait((m) => m.t === "bin" && m.bytes[0] === 6);
const n = sound.bytes[1];
check(Buffer.from(sound.bytes.slice(2, 2 + n)).toString() === max.nick && sound.bytes.slice(2 + n).join() === "1,2,3,4,5",
  "the listener gets the sound with the host's name");
max.send({ t: "radio_off" });
check((await ned.wait((m) => m.t === "radio" && m.off)).from === max.nick, "and is told when it ends");

max.send({ t: "debt_add", nick: ned.nick, amount: 50, note: "за алмазы", theyOwe: true });
let dn = await ned.wait((m) => m.t === "debts" && m.list.length);
check(dn.list[0].state === 0 && !dn.list[0].owed, "a debt one is owed waits for the other to agree");
check((await ned.wait((m) => m.t === "debt_news")).kind === "new", "who is told of it");
const debt = dn.list[0].id;
ola.send({ t: "debt_act", id: debt, op: "close" });
check((await ola.wait((m) => m.t === "debts")).list.length === 0, "a stranger has no say in it");
ned.send({ t: "debt_act", id: debt, op: "accept" });
await ned.wait((m) => m.t === "debts" && m.list[0]?.state === 1);
max.forget();
max.send({ t: "debt_act", id: debt, op: "remind" });
await max.wait((m) => m.t === "debts");
max.send({ t: "debt_act", id: debt, op: "remind" });
check((await max.wait((m) => m.t === "debt_error")).code === "reminded", "a reminder is not repeated at once");
ned.forget();
ned.send({ t: "debt_act", id: debt, op: "paid" });
await ned.wait((m) => m.t === "debts" && m.list[0]?.state === 2);
max.forget();
max.send({ t: "debt_act", id: debt, op: "close" });
check(!!(await max.wait((m) => m.t === "debts" && m.list.length === 0)), "the one owed closes it");
max.send({ t: "debt_add", nick: "Nobody_" + run, amount: 1 });
check((await max.wait((m) => m.t === "debt_error")).code === "nobody", "no debts with someone who was never here");

max.send({ t: "health", share: true, steps: 120, mined: 30, deaths: 1, to: [ned.nick] });
await max.wait((m) => m.t === "health_top");
ned.send({ t: "health", share: false, to: [max.nick] });
let top = await ned.wait((m) => m.t === "health_top");
check(top.list.some((r) => r.nick === max.nick && r.steps === 120), "a named friend sees the week's numbers");
ola.send({ t: "health", share: false, to: [max.nick] });
check((await ola.wait((m) => m.t === "health_top")).list.length === 0, "a stranger does not");
max.send({ t: "health", share: false, to: [ned.nick] });
await max.wait((m) => m.t === "health_top");
ned.forget();
ned.send({ t: "health", share: false, to: [] });
top = await ned.wait((m) => m.t === "health_top");
check(!top.list.some((r) => r.nick === max.nick), "and sharing can be taken back");
max.send({ t: "health", share: true, steps: 7, mined: 0, deaths: 0, to: [ned.nick] });
await max.wait((m) => m.t === "health_top");
ned.forget();
ned.send({ t: "health", share: false, steps: 0, mined: 0, deaths: 0, to: [] });
top = await ned.wait((m) => m.t === "health_top");
check(top.list.some((r) => r.nick === max.nick && r.steps === 7), "one who shares nothing and names nobody still sees friends");

// Comments are counted apart, so that deleting one gives no new try.
const writer = client("Uma_" + run, "token-of-uma-" + run + "-xxxxxxxx");
await writer.connect();
let written;
for (let i = 0; i < 30; i++) {
  writer.send({ t: "feed_comment", id: posted.post.id, text: "c" + i });
  written = await writer.wait((m) => m.t === "feed_comments" && m.list.some((c) => c.text === "c" + i));
}
writer.send({ t: "feed_comment_delete", id: written.list.at(-1).id });
await writer.wait((m) => m.t === "feed_comments");
writer.send({ t: "feed_comment", id: posted.post.id, text: "again" });
check((await writer.wait((m) => m.t === "feed_error")).code === "comment_limit", "a deleted comment gives no new try");
writer.close();

// Only so many parts of videos wait at once, of all players together: the oldest go.
const uploaders = [];
for (let i = 0; i < 11; i++) {
  const x = client("Vid" + i + "_" + run, "token-of-vid" + i + "-" + run + "-xxxxxxxx");
  await x.connect();
  for (let part = 0; part < 4; part++) x.send({ t: "feed_part", nonce: "p", i: part, data: "cGFydA==" });
  x.send({ t: "ping" });
  await x.wait((m) => m.t === "pong");
  uploaders.push(x);
}
uploaders[0].send({ t: "feed_post", nonce: "p", text: "", data: tiny, video: 4 });
check((await uploaders[0].wait((m) => m.t === "feed_error")).code === "failed", "the oldest waiting parts make room");
uploaders[10].send({ t: "feed_post", nonce: "p", text: "", data: tiny, video: 4 });
check((await uploaders[10].wait((m) => m.t === "feed_posted")).post.video === 4, "the newest stay");
for (const x of uploaders) x.close();

// A block ends a radio between the two, whichever of them blocks.
const pamToken = "token-of-pam-" + run + "-xxxxxxxx", rexToken = "token-of-rex-" + run + "-xxxxxxxx";
const pam = client("Pam_" + run, pamToken);
const rex = client("Rex_" + run, rexToken);
await pam.connect();
await rex.connect();
const air_ = async () => {
  pam.forget();
  pam.send({ t: "radio_on", name: "Pam", disc: -1 });
  return pam.wait((m) => m.t === "radio_me");
};
const tune = async () => {
  rex.forget();
  rex.send({ t: "radio_join", nick: pam.nick });
  return rex.wait((m) => m.t === "radio" && !m.off);
};
const block = async (who, nicks) => {
  who.forget();
  who.send({ t: "blocks", nicks });
  await who.wait((m) => m.t === "online");
};
await air_();
await tune();
rex.forget();
await block(pam, [rex.nick]);
check((await rex.wait((m) => m.t === "radio" && m.off)).from === pam.nick, "a listener the host blocks is taken off");
rex.forget();
pam.sendBytes([6, 1, 2, 3]);
check((await air_()).listeners === 0, "and is not counted");
check(!(await rex.wait((m) => m.t === "bin", 500).catch(() => null)), "nor hears it");
await block(pam, []);
await tune();
rex.forget();
await block(rex, [pam.nick]);
check((await rex.wait((m) => m.t === "radio" && m.off)).from === pam.nick, "a host the listener blocks is left");
check((await air_()).listeners === 0, "and has that listener no more");
await block(rex, []);

// A second hello on the same connection ends its radio and its tuning.
await tune();
rex.forget();
pam.send({ t: "hello", nick: pam.nick, token: pamToken, v: 1 });
check((await rex.wait((m) => m.t === "radio" && m.off)).from === pam.nick, "a second hello of the host ends the radio");
await pam.wait((m) => m.t === "welcome");
await air_();
await tune();
rex.send({ t: "hello", nick: rex.nick, token: rexToken, v: 1 });
await rex.wait((m) => m.t === "welcome");
check((await air_()).listeners === 0, "a second hello of a listener takes them off");
pam.send({ t: "radio_off" });

// Nothing about a debt passes across a block.
pam.forget();
rex.forget();
pam.send({ t: "debt_add", nick: rex.nick, amount: 5, note: "block", theyOwe: true });
const owed = (await rex.wait((m) => m.t === "debts" && m.list.length)).list[0].id;
await rex.wait((m) => m.t === "debt_news");
rex.send({ t: "debt_act", id: owed, op: "accept" });
await rex.wait((m) => m.t === "debts" && m.list[0]?.state === 1);
await block(rex, [pam.nick]);
rex.send({ t: "debts" });
check((await rex.wait((m) => m.t === "debts")).list.length === 0, "a debt across a block is not listed");
rex.forget();
pam.forget();
pam.send({ t: "debt_act", id: owed, op: "remind" });
check((await pam.wait((m) => m.t === "debts")).list.length === 0, "nor to the other one");
pam.send({ t: "debt_act", id: owed, op: "close" });
await pam.wait((m) => m.t === "debts");
check(!(await rex.wait((m) => m.t === "debt_news", 500).catch(() => null)), "no reminder comes through");
await block(rex, []);
rex.send({ t: "debts" });
check((await rex.wait((m) => m.t === "debts")).list.find((d) => d.id === owed)?.state === 1, "and nothing was done to it");
for (const x of [pam, rex]) x.close();

// A debt counts against the one who wrote it down, not against the one it names.
const tia = client("Tia_" + run, "token-of-tia-" + run + "-xxxxxxxx");
await tia.connect();
const lenders = [];
for (let i = 0; i < 6; i++) {
  const x = client("Len" + i + "_" + run, "token-of-len" + i + "-" + run + "-xxxxxxxx");
  await x.connect();
  for (let j = 0; j < 5; j++) {
    x.forget();
    x.send({ t: "debt_add", nick: tia.nick, amount: j + 1, theyOwe: false });
    await x.wait((m) => m.t === "debts");
  }
  lenders.push(x);
}
lenders[0].send({ t: "debt_add", nick: tia.nick, amount: 1, theyOwe: false });
check((await lenders[0].wait((m) => m.t === "debt_error")).code === "limit", "one player writes only a few with the same other");
tia.forget();
tia.send({ t: "debt_add", nick: lenders[0].nick, amount: 9, note: "mine", theyOwe: true });
const answer = await tia.wait((m) => m.t === "debt_error" || m.t === "debts" && m.list.some((d) => d.note === "mine"));
check(answer.t === "debts", "what strangers wrote does not use up one's limit");
for (const x of [tia, ...lenders]) x.close();

for (const x of [max, ned, ola]) x.close();

}

// Hardening: blocks in groups, limits kept per player, cleaned text, coordinates of a real world.
{
const uma = client("Uma_" + run, "token-of-uma-" + run + "-xxxxxxxx");
const vic = client("Vic_" + run, "token-of-vic-" + run + "-xxxxxxxx");
await uma.connect();
await vic.connect();
vic.send({ t: "blocks", nicks: [uma.nick] });
await new Promise((r) => setTimeout(r, 300));
uma.forget();
uma.send({ t: "create_group", name: "§cРед\u202eгруппа", members: [vic.nick] });
const own = await uma.wait((m) => m.t === "chat" && m.open);
check(own.chat.members.length === 1, "one who blocked the maker is not put into the group");
check(!/[§\u202e]/.test(own.chat.name), "a group's name carries no colour codes or turned writing");
uma.send({ t: "add_member", chat: own.chat.id, nick: vic.nick });
const after = await uma.wait((m) => m.t === "chat" && m.chat.id === own.chat.id);
check(after.chat.members.length === 1, "nor added to it later");
uma.send({ t: "send", chat: own.chat.id, text: "§4a\u202eb\nc", nonce: "s1" });
check((await uma.wait((m) => m.t === "msg" && m.nonce === "s1")).text === "4ab\nc", "a message keeps its lines and loses the marks");
uma.forget();
uma.send({ t: "stash_add", server: "far.example", dim: "overworld", x: 2000000000, y: 64, z: 0, note: "далеко", to: "" });
check((await uma.wait((m) => m.t === "stashes")).list.length === 0, "a stash outside the world is not kept");
for (let i = 1; i < 10; i++) {
  uma.send({ t: "create_group", name: "g" + i, members: [] });
  await uma.wait((m) => m.t === "chat" && m.open);
}
uma.send({ t: "create_group", name: "one too many", members: [] });
check((await uma.wait((m) => m.t === "error")).code === "slow_down", "groups made in an hour are limited");
await new Promise((r) => setTimeout(r, 10_500)); // a fresh count
const more = [uma];
for (let i = 0; i < 3; i++) {
  const x = client(uma.nick, "token-of-uma-" + run + "-xxxxxxxx");
  await x.connect(); // the greeting comes before the connection has a name, so it is not counted for the player
  more.push(x);
}
// Four connections of 25 frames each: every one is under its own limit, together they are over the player's.
for (const x of more) {
  for (let i = 0; i < 25; i++) x.send({ t: "ping" });
}
check((await more[3].wait((m) => m.t === "error")).code === "slow_down", "more connections give little more room");
for (const x of [vic, ...more]) x.close();
}
for (const x of [a, b, c, thief]) x.close();
console.log(failures ? failures + " check(s) failed" : "all relay checks passed");
process.exit(failures ? 1 : 0);
