// Checks asking for money on the balance: who may ask, who may say yes, that one request pays once and nothing else moves money.
// Run against a fresh wrangler dev (see cashier.test.mjs): node test/topup.test.mjs [ws://127.0.0.1:8787/ws]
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
const ann = await player("Ann");
const bob = await player("Bob");

const kas = await player("Kas"); // is named the cashier
const sid = await player("Sid"); // is not
const numbersOf = (who) => who.ask({ t: "numbers" }, "numbers");
const waitList = async (who, pred) => (await who.wait((m) => m.t === "topup_list" && pred(m.list), 4000).catch(() => null))?.list ?? null;

// Asking
check((await ann.ask({ t: "topup_ask", place: "mars", amount: 10 }, "topup_fail")).reason === "place", "a server that does not exist");
for (const bad of [0, -5, 1.5, 100001, "10", null]) {
  await sleep(3100);
  check((await ann.ask({ t: "topup_ask", place: "neft", amount: bad }, "topup_fail")).reason === "amount", "bad amount " + JSON.stringify(bad));
}
await sleep(3100);
const asked = await ann.ask({ t: "topup_ask", place: "neft", amount: 200 }, "numbers");
check(asked.spin.asked.neft === 200 && asked.spin.asked.spm === 0 && asked.spin.balance.neft === 0, "a request is kept and moves no money");
check((await ann.ask({ t: "topup_ask", place: "neft", amount: 300 }, "topup_fail")).reason === "fast", "two requests in a row are too fast");
await sleep(3100);
check((await ann.ask({ t: "topup_ask", place: "neft", amount: 300 }, "numbers")).spin.asked.neft === 300, "a new request replaces the old one on that server");
await sleep(3100);
check((await ann.ask({ t: "topup_ask", place: "spm", amount: 50 }, "numbers")).spin.asked.spm === 50, "one request for each server");

// Nobody but the seller and the cashier sees or answers them
check(await sid.error({ t: "topup_answer", id: 1, ok: true }) === "not_cashier", "a player cannot say yes");
check(await ann.error({ t: "topup_answer", id: 1, ok: true }) === "not_cashier", "nor can the one who asked");
check((await numbersOf(ann)).spin.balance.neft === 0, "still nothing on the balance");
const key = (await boss.ask({ t: "cashier_set", nick: kas.nick }, "cashier_key")).key;
check(await kas.error({ t: "topup_answer", id: 1, ok: true }) === "not_cashier", "the one named has no right before the key");
const state = await kas.ask({ t: "cashier_login", key }, "cashier");
check(state.on, "the cashier is in");
const seenByCashier = await waitList(kas, (l) => l.length > 0);
check(seenByCashier && seenByCashier.every((r) => r.place === "spm") && seenByCashier.length === 1 && seenByCashier[0].amount === 50,
  "the cashier sees only the requests of the ore server");

// The request of the ore server: the cashier says yes, once
const spmId = seenByCashier[0].id;
check(await sid.error({ t: "topup_answer", id: spmId, ok: true }) === "not_cashier", "an outsider cannot answer for the cashier");
await kas.send({ t: "topup_answer", id: spmId, ok: true });
const paid = await ann.wait((m) => m.t === "numbers" && m.spin.balance.spm === 50, 4000).catch(() => null);
check(paid !== null && paid.spin.asked.spm === 0, "yes puts the sum on the balance and clears the request");
await kas.send({ t: "topup_answer", id: spmId, ok: true });
await sleep(500);
check((await numbersOf(ann)).spin.balance.spm === 50, "a second yes to the same request pays nothing");

// The cashier has no say over the other server, nor over their own request
const neftRow = (await boss.ask({ t: "topup_list_get" }, "topup_list")).list.find((r) => r.place === "neft" && r.nick === ann.nick);
check(neftRow && neftRow.amount === 300, "the seller sees the request of neft");
check(await kas.error({ t: "topup_answer", id: neftRow.id, ok: true }) === "not_cashier", "the cashier cannot answer for neft");
check((await numbersOf(ann)).spin.balance.neft === 0, "so neft got nothing");
await sleep(3100);
await kas.ask({ t: "topup_ask", place: "spm", amount: 999 }, "numbers");
const own = (await boss.ask({ t: "topup_list_get" }, "topup_list")).list.find((r) => r.nick === kas.nick);
check(await kas.error({ t: "topup_answer", id: own.id, ok: true }) === "not_cashier", "the cashier cannot pay themselves");
check((await numbersOf(kas)).spin.balance.spm === 0, "and has nothing");

// The seller answers neft; no is no
await boss.send({ t: "topup_answer", id: neftRow.id, ok: true });
const got = await ann.wait((m) => m.t === "numbers" && m.spin.balance.neft === 300, 4000).catch(() => null);
check(got !== null, "the seller puts the sum of neft on the balance");
await sleep(3100);
await bob.ask({ t: "topup_ask", place: "neft", amount: 70 }, "numbers");
const bobRow = (await boss.ask({ t: "topup_list_get" }, "topup_list")).list.find((r) => r.nick === bob.nick);
await boss.send({ t: "topup_answer", id: bobRow.id, ok: false });
const no = await bob.wait((m) => m.t === "topup_done", 4000).catch(() => null);
check(no && no.ok === false, "a no is told to the player");
check((await numbersOf(bob)).spin.balance.neft === 0 && (await numbersOf(bob)).spin.asked.neft === 0, "and costs nothing and clears the request");
check(await boss.error({ t: "topup_answer", id: "1", ok: true }) === "bad_item", "a bad id is refused");
await sleep(3100);
await bob.ask({ t: "topup_ask", place: "neft", amount: 5 }, "numbers");
check((await bob.ask({ t: "topup_cancel", place: "neft" }, "numbers")).spin.asked.neft === 0, "a player can take a request back");

for (const x of [ann, bob, kas, sid, boss]) x.close();
console.log(failures ? failures + " check(s) failed" : "all topup checks passed");
process.exit(failures ? 1 : 0);
