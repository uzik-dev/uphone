// Checks the cashier for ore of a running relay (default: wrangler dev on 8787): who may become one, what they see and
// that they can do nothing but answer orders for ore. Run: npx wrangler dev --port 8787   then
// node test/cashier.test.mjs [ws://127.0.0.1:8787/ws]
// Needs a relay whose "UZIK" is free or has the key of relay.test.mjs, such as a fresh local one.
const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 7);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function client(nick, token) {
  const ws = new WebSocket(URL_);
  const inbox = [];
  const waiters = [];
  const sent = [];
  ws.onmessage = (e) => {
    if (typeof e.data !== "string") return;
    const m = JSON.parse(e.data);
    const w = waiters.find((x) => x.pred(m));
    if (w) { waiters.splice(waiters.indexOf(w), 1); w.resolve(m); } else inbox.push(m);
  };
  const open = new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  return {
    nick,
    async connect() { await open; await this.send({ t: "hello", nick, token, v: 1, requests: true, dark: true }); return this.wait((m) => m.t === "welcome" || m.t === "error"); },
    /** Stays under the relay's limit of 30 frames in ten seconds. */
    async send(obj) {
      while (sent.filter((t) => Date.now() - t < 10_500).length >= 25) await sleep(500);
      sent.push(Date.now());
      ws.send(JSON.stringify(obj));
    },
    wait(pred, ms = 4000) {
      const found = inbox.find(pred);
      if (found) { inbox.splice(inbox.indexOf(found), 1); return Promise.resolve(found); }
      return new Promise((resolve, reject) => {
        const w = { pred, resolve };
        waiters.push(w);
        setTimeout(() => {
          const i = waiters.indexOf(w);
          if (i < 0) return;
          waiters.splice(i, 1);
          reject(new Error(nick + " timed out"));
        }, ms);
      });
    },
    /** Sends a frame and waits for the first answer of one of these types. */
    async ask(obj, ...types) {
      await sleep(150); // what an earlier step caused has arrived by now
      this.forget();
      await this.send(obj);
      return this.wait((x) => types.includes(x.t));
    },
    async error(obj) { return (await this.ask(obj, "error", "shop_error")).code; },
    forget() { inbox.length = 0; },
    close() { ws.close(); },
  };
}

let failures = 0;
function check(cond, what) {
  console.log((cond ? "ok   " : "FAIL ") + what);
  if (!cond) failures++;
}

const player = async (name) => {
  const c = client(name + "_" + run, "token-of-" + name + "-" + run + "-xxxxxxxx");
  c.welcome = await c.connect();
  return c;
};
const boss = client("UZIK", "token-of-the-seller-xxxxxxxx");
if ((await boss.connect()).t !== "welcome") throw new Error("UZIK is taken on this relay: start a fresh one");
await boss.send({ t: "cashier_revoke" });
await boss.send({ t: "cashier_rate", rate: 10 });
const ben = await player("Ben"); // buys
const kas = await player("Kas"); // is named the cashier
const sid = await player("Sid"); // a stranger

/** The shop as that player has it now; asking changes nothing: the seller sets the rate it already is. */
const shopOf = async (who, rate = 10) => {
  await sleep(150);
  who.forget();
  await boss.send({ t: "cashier_rate", rate });
  return who.wait((m) => m.t === "shop");
};
const ordersOf = async (who) => (await who.ask({ t: "buy", item: "c21", away: true }, "orders")).orders;
/** The list the cashier has, asked for by answering an order that is not there. */
const waiting = async (who) => (await who.ask({ t: "cashier_answer", nick: "Nobody", item: "c3", ok: true }, "cashier_orders")).orders;
const issue = async (nick) => (await boss.ask({ t: "cashier_set", nick }, "cashier_key")).key;
const login = (who, key) => who.ask({ t: "cashier_login", key }, "cashier");
const order = (item, place) => ben.ask({ t: "buy", item, away: true, ...(place ? { place } : {}) }, "orders").then((m) => m.orders);
const answer = (who, buyer, item, ok = true) => who.send({ t: "cashier_answer", nick: buyer.nick, item, ok });

// ---- only the seller names one ----
for (const t of ["cashier_set", "cashier_revoke", "cashier_rate"]) {
  check(await sid.error({ t, nick: sid.nick, rate: 1 }) === "not_seller", "a stranger may not send " + t);
}
check(await boss.error({ t: "cashier_set", nick: "UZIK" }) === "nick", "the seller is no cashier of their own");
check(await boss.error({ t: "cashier_set", nick: "no such nick!" }) === "nick", "nor is a name that is no nick");
check(await boss.error({ t: "cashier_set", nick: { toString: 1 } }) === "nick", "nor an object");

kas.forget();
const key = await issue(kas.nick);
check(/^[A-Za-z0-9_-]{43}$/.test(key), "the key is 256 random bits");
const told = await kas.wait((m) => m.t === "cashier");
check(told.named && !told.on, "the one named is told, and is not a cashier without the key");
let shop = await shopOf(ben);
check(shop.ore?.to === kas.nick && shop.cashier === undefined, "buyers are told whom to hand the ore to as soon as the key is given, the cashier list stays hidden");
check((await shopOf(boss)).cashier.nick === kas.nick, "the seller sees whom they named");

// ---- the name and the key together ----
let state = await login(sid, key);
check(!state.named && !state.on, "the key under another nick is refused");
check(await sid.error({ t: "cashier_answer", nick: ben.nick, item: "c3", ok: true }) === "not_cashier", "and gives no right to answer");
state = await login(kas, key.slice(0, -1) + (key.endsWith("A") ? "B" : "A"));
check(state.named && !state.on, "a wrong key is refused");
state = await login(kas, { toString: 1 });
check(state.named && !state.on, "so is one that is no string");
check(await kas.error({ t: "cashier_answer", nick: ben.nick, item: "c3", ok: true }) === "not_cashier", "no answering without the key");
ben.forget();
state = await login(kas, key);
check(state.named && state.on, "the nick and the key make a cashier");
check((await kas.wait((m) => m.t === "cashier_orders")).orders.length === 0, "with nothing waiting yet");
shop = await shopOf(ben);
check(shop.ore.to === kas.nick && shop.ore.rate === 10, "buyers are told whom to hand the ore to, and at what rate");

// ---- only orders for ore ----
// The seller of the other tests may have changed a price: ore is counted from what stands now.
const prices = (await shopOf(boss)).shop;
const pieces = (item, rate = 10) => Math.ceil(prices[item] / rate);
let orders = await order("c3", "spm");
let mine = orders.find((o) => o.item === "c3");
check(mine.place === "spm" && mine.ores === pieces("c3") && mine.away === 1, "an order for ore: the price at ten a piece, rounded up");
let list = await waiting(kas);
check(list.length === 1 && list[0].nick === ben.nick && list[0].item === "c3" && list[0].ores === pieces("c3")
  && Object.keys(list[0]).sort().join() === "item,nick,ores", "the cashier sees it");
await order("c4"); // from some other server
await ben.ask({ t: "buy", item: "c5", place: "spm" }, "orders"); // money, not ore
await ben.ask({ t: "buy", item: "c6", away: true, place: "elsewhere" }, "orders");
list = await waiting(kas);
check(list.length === 1, "orders from other servers and paid ones are not shown to the cashier");
for (const item of ["c4", "c5", "c6"]) await answer(kas, ben, item);
orders = await ordersOf(ben);
check(["c4", "c5", "c6"].every((item) => orders.some((o) => o.item === item)), "nor can they be answered");
for (const item of ["c4", "c5", "c6"]) await answer(kas, ben, item, false);
orders = await ordersOf(ben);
check(["c4", "c5", "c6"].every((item) => orders.some((o) => o.item === item)), "or thrown away");

// ---- nothing of the seller's ----
const before = (await shopOf(boss)).shop.c3;
for (const frame of [{ t: "price", item: "c3", price: 1 }, { t: "hide", item: "c3", on: true }, { t: "number_add", num: "555", price: 1 },
  { t: "number_del", num: "555" }, { t: "number_give", nick: ben.nick, num: "555" }, { t: "grant", nick: ben.nick, item: "c4" }, { t: "dismiss", nick: ben.nick, item: "c4" },
  { t: "paid", from: ben.nick, item: "c4", sum: 100000 }, { t: "personal_answer", nick: ben.nick, v: 1, ok: true, price: 0 },
  { t: "cashier_set", nick: sid.nick }, { t: "cashier_rate", rate: 1000000 }, { t: "cashier_revoke" }]) {
  check(await kas.error(frame) === "not_seller", "the cashier may not send " + frame.t);
}
check((await shopOf(boss)).shop.c3 === before && (await ordersOf(ben)).some((o) => o.item === "c4"), "and nothing changed");

// ---- not their own ----
await kas.ask({ t: "buy", item: "c3", away: true, place: "spm" }, "orders");
check((await waiting(kas)).every((o) => o.nick !== kas.nick), "the cashier's own order is not on their list");
await answer(kas, kas, "c3");
check((await ordersOf(kas)).some((o) => o.item === "c3"), "and they cannot grant it to themselves");

// ---- the answer ----
ben.forget();
boss.forget();
await answer(kas, ben, "c3");
check((await ben.wait((m) => m.t === "owned")).items.includes("c3"), "the ore is received: the buyer has the thing");
shop = await boss.wait((m) => m.t === "shop");
check(shop.cashier.sold === 1 && shop.cashier.ores === pieces("c3"), "the seller sees how much was handed out");
ben.forget();
await answer(kas, ben, "c3");
check((await shopOf(boss)).cashier.sold === 1, "a second answer counts nothing");
orders = await order("c7", "spm");
await answer(kas, ben, "c7", false);
orders = await ordersOf(ben);
check(!orders.some((o) => o.item === "c7"), "an order for ore can be thrown away");

// ---- the rate ----
check(await boss.error({ t: "cashier_rate", rate: 0 }) === "price" && await boss.error({ t: "cashier_rate", rate: 1.5 }) === "price",
  "a rate is a whole number above zero");
orders = await order("c8", "spm");
check((await shopOf(ben, 30)).ore.rate === 30, "a new rate reaches buyers");
orders = await order("c9", "spm");
check(orders.find((o) => o.item === "c9").ores === pieces("c9", 30) && orders.find((o) => o.item === "c8").ores === pieces("c8"),
  "rounded up, and an order already made keeps its amount");

// ---- another connection of the same player ----
const second = client(kas.nick, "token-of-Kas-" + run + "-xxxxxxxx");
second.forget();
await second.connect();
state = await second.wait((m) => m.t === "cashier");
check(state.named && !state.on, "a new connection has to show the key again");
check(await second.error({ t: "cashier_answer", nick: ben.nick, item: "c8", ok: true }) === "not_cashier", "until then it answers nothing");

// ---- a price for each server ----
const setPlace = (who, place, item, price) => who.ask({ t: "place_price", place, item, price }, "shop", "error", "shop_error");
check((await sid.error({ t: "place_price", place: "spm", item: "c12", price: 5 })) === "not_seller", "a stranger sets no price for ore");
check((await kas.error({ t: "place_price", place: "neft", item: "c12", price: 5 })) === "not_seller", "the cashier sets none for the other server");
check((await kas.error({ t: "place_price", place: "spm", item: "n1234", price: 5 })) === "item", "nor for something that is no item of the shop");
check((await kas.error({ t: "place_price", place: "spm", item: "c12", price: 0 })) === "price", "ore is never free by a price");
const usual = (await shopOf(boss, 30)).shop.c12;
let got = await setPlace(kas, "spm", "c12", 45);
check(got.t === "shop" && got.cashier === undefined, "the cashier sets the price for ore");
shop = await shopOf(ben, 30);
check(shop.ore.prices.c12 === 45 && shop.shop.c12 === usual, "buyers see it for ore, the usual price stays for money");
orders = await order("c12", "spm");
check(orders.find((o) => o.item === "c12").ores === Math.ceil(45 / 30) && orders.find((o) => o.item === "c12").price === 45, "an order for ore is made at that price");
await setPlace(boss, "spm", "c12", 90);
check((await shopOf(ben, 30)).ore.prices.c12 === 90, "the seller may change it");
orders = await order("c12");
check(orders.find((o) => o.item === "c12").price === usual && !orders.find((o) => o.item === "c12").ores, "an order from the other server is made at the usual price");
check((await shopOf(boss, 30)).cashier.prices.c12 === 90, "the seller sees what is set");
await setPlace(kas, "spm", "c12", null);
check((await shopOf(ben, 30)).ore.prices.c12 === undefined, "null takes it back to the usual price");
await setPlace(boss, "neft", "c12", usual + 1);
check((await shopOf(ben, 30)).shop.c12 === usual + 1, "the seller sets the price for the money server too");
await setPlace(boss, "neft", "c12", usual);

// ---- a word to every phone ----
check((await sid.error({ t: "announce", text: "hi" })) === "not_seller", "only the seller may tell every phone");
check((await boss.error({ t: "announce", text: "   " })) === "empty", "an empty word is not sent");
ben.forget();
kas.forget();
await boss.send({ t: "announce", text: "Hello all" });
check((await ben.wait((m) => m.t === "announce")).text === "Hello all", "a player online gets it");
check((await kas.wait((m) => m.t === "announce")).from === "UPhone", "and the cashier too, from the phone itself");
check((await boss.wait((m) => m.t === "announce_ok")).n >= 3, "the seller is told how many were reached");
check((await boss.error({ t: "announce", text: "again" })) === "too_fast", "one word at a time");

// ---- hello again on the same connection ----
kas.forget();
await kas.send({ t: "hello", nick: kas.nick, token: "token-of-Kas-" + run + "-xxxxxxxx", v: 1 });
await kas.wait((m) => m.t === "welcome");
check(Array.isArray(await waiting(kas)), "a cashier who says hello again on the same connection stays one");
await boss.send({ t: "cashier_revoke" });
await sleep(300);
check(await kas.error({ t: "place_price", place: "spm", item: "c12", price: 5 }) === "not_seller", "and loses the right when it is taken back");
await issue(kas.nick);
kas.forget();
await kas.send({ t: "hello", nick: kas.nick, token: "token-of-Kas-" + run + "-xxxxxxxx", v: 1 });
await kas.wait((m) => m.t === "welcome");
check(await kas.error({ t: "place_price", place: "spm", item: "c12", price: 5 }) === "not_seller", "a new key must be shown again, hello does not bring the right back");

// ---- taking the right back ----
kas.forget();
ben.forget();
await boss.send({ t: "cashier_revoke" });
state = await kas.wait((m) => m.t === "cashier");
check(!state.named && !state.on, "the cashier is told the right is gone");
check((await ben.wait((m) => m.t === "shop")).ore === undefined, "and buyers are told of no one");
check(await kas.error({ t: "cashier_answer", nick: ben.nick, item: "c8", ok: true }) === "not_cashier", "a revoked key answers nothing");
state = await login(kas, key);
check(!state.named && !state.on, "and opens nothing");
orders = await order("c10", "spm");
check(orders.find((o) => o.item === "c10").place === null, "with no cashier an order for ore is an ordinary request");

// ---- a new key ----
const newer = await issue(kas.nick);
check(newer !== key, "every key is another");
state = await login(kas, key);
check(state.named && !state.on, "the old one no longer works");
state = await login(kas, newer);
check(state.on, "the new one does");
const other = await issue(sid.nick);
check(await kas.error({ t: "cashier_answer", nick: ben.nick, item: "c8", ok: true }) === "not_cashier", "naming another takes the right away");
state = await login(sid, newer);
check(state.named && !state.on, "and their key is not the other's");
check((await login(sid, other)).on, "while the new cashier's works");

await boss.send({ t: "cashier_revoke" });
await sleep(300);
for (const x of [ben, kas, sid, second, boss]) x.close();
console.log(failures ? failures + " check(s) failed" : "all cashier checks passed");
process.exit(failures ? 1 : 0);
