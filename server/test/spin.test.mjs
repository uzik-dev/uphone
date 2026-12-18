// Checks spinning a phone number: the balance the seller sets, the price per server, and what a spin costs and gives.
// Run against a fresh wrangler dev (see cashier.test.mjs): node test/spin.test.mjs [ws://127.0.0.1:8787/ws]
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

const numbersOf = async (who) => (await who.ask({ t: "numbers" }, "numbers"));
const first = await numbersOf(ann);
check(first.spin && first.spin.balance.neft === 0 && first.spin.balance.spm === 0, "a new player has nothing to spin with");
check(first.spin.rare > 0 && first.spin.rare < 1, "the chance of a special number is sent");
check((await ann.ask({ t: "spin", place: "neft" }, "spin_fail", "spun")).reason === "off", "no spin while the seller has set no price");
check(await ann.error({ t: "spin_price", place: "neft", price: 100 }) === "not_seller", "a player cannot set the price");
check(await ann.error({ t: "balance_add", place: "neft", to: ann.nick, amount: 1000 }) === "not_seller", "nor give themselves money");
check((await boss.ask({ t: "spin_price", place: "neft", price: 100 }, "numbers")).spin.cost.neft === 100, "the seller sets the price for neft");
check((await ann.ask({ t: "numbers" }, "numbers")).spin.cost.neft === 100, "and the player sees it");
check((await ann.ask({ t: "spin", place: "neft" }, "spin_fail", "spun")).reason === "poor", "no money, no spin");
check((await ann.ask({ t: "spin", place: "mars" }, "spin_fail", "spun")).reason === "place", "a place that does not exist");
check((await ann.ask({ t: "spin", place: "spm" }, "spin_fail", "spun")).reason === "off", "no price for spm yet");
check(await boss.error({ t: "balance_add", place: "neft", to: "bad nick", amount: 5 }) === "balance", "a bad nick gets no money");
check(await boss.error({ t: "balance_add", place: "neft", to: ann.nick, amount: 1.5 }) === "balance", "nor a half sum");
const given = await boss.ask({ t: "balance_add", place: "neft", to: ann.nick, amount: 250 }, "balance_ok");
check(given.balance === 250 && given.place === "neft", "the seller puts 250 on the balance");
const seen = await ann.wait((m) => m.t === "numbers" && m.spin.balance.neft === 250).catch(() => null);
check(seen !== null, "and the player is told");
check((await boss.ask({ t: "balance_add", place: "neft", to: ann.nick, amount: 0 }, "balance_ok")).balance === 250, "a sum of 0 only looks");
check((await bob.ask({ t: "numbers" }, "numbers")).spin.balance.neft === 0, "another player has none of it");
const before = (await numbersOf(ann)).mine;
const won = await ann.ask({ t: "spin", place: "neft" }, "spin_fail", "spun");
check(won.t === "spun" && /^\d{8}$/.test(won.number) && won.number !== before && won.balance === 150, "a spin gives a new number and costs the price");
const after = await numbersOf(ann);
check(after.mine === won.number && after.spin.balance.neft === 150, "the number is theirs and the balance went down");
check((await ann.ask({ t: "spin", place: "neft" }, "spin_fail", "spun")).reason === "fast", "two spins in a row are too fast");
await sleep(1700);
check((await ann.ask({ t: "spin", place: "neft" }, "spin_fail", "spun")).t === "spun", "a second spin a moment later");
await sleep(1700);
check((await ann.ask({ t: "spin", place: "neft" }, "spin_fail", "spun")).reason === "poor", "50 is not enough for 100");
const low = await boss.ask({ t: "balance_add", place: "neft", to: ann.nick, amount: -999 }, "balance_ok");
check(low.balance === 0, "a balance never goes below 0");
check((await boss.ask({ t: "spin_price", place: "neft", price: 0 }, "numbers")).spin.cost.neft === 0, "the price can be switched off");
await boss.ask({ t: "balance_add", place: "neft", to: ann.nick, amount: 500 }, "balance_ok");
await sleep(1700);
check((await ann.ask({ t: "spin", place: "neft" }, "spin_fail", "spun")).reason === "off", "with the price off nothing is spent");
check((await numbersOf(ann)).spin.balance.neft === 500, "and the balance stays");
await boss.ask({ t: "spin_price", place: "spm", price: 10 }, "numbers");
check((await ann.ask({ t: "spin", place: "spm" }, "spin_fail", "spun")).reason === "poor", "ore has a balance of its own");
await boss.ask({ t: "balance_add", place: "spm", to: ann.nick, amount: 30 }, "balance_ok");
await sleep(1700);
const spm = await ann.ask({ t: "spin", place: "spm" }, "spin_fail", "spun");
check(spm.t === "spun" && spm.balance === 20, "a spin on spm takes from the spm balance");
check((await numbersOf(ann)).spin.balance.neft === 500, "the neft balance did not move");

for (const x of [ann, bob, boss]) x.close();
console.log(failures ? failures + " check(s) failed" : "all spin checks passed");
process.exit(failures ? 1 : 0);
