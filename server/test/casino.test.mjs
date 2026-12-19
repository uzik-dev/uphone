// Checks the casino of a running relay: that it is shut until the seller opens it, that AR and uzhi swap at the
// seller's rate, that slots and blackjack take and pay exactly what the rules say, that nothing can be played without
// money, and that withdrawals (in AR) leave the balance at once, come back on a no or a cancel and pay once. Run against a FRESH local relay (see cashier.test.mjs):
//   npx wrangler dev --port 8787      then      node test/casino.test.mjs [ws://127.0.0.1:8787/ws]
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
    async ask(obj, ...types) {
      await sleep(150);
      this.forget();
      await this.send(obj);
      return this.wait((x) => types.includes(x.t));
    },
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
const poor = await player("Poor");

const ar = async (who) => (await who.ask({ t: "numbers" }, "numbers")).spin.balance.spm;
const balance = async (who) => (await who.ask({ t: "casino_get" }, "casino")).balance.uzhi;
const fail = (m) => (m.t === "casino_fail" ? m.reason : m.t);

// The casino is shut until the seller opens it, and only the seller can
let c = (await ann.ask({ t: "casino_get" }, "casino")).casino;
check(c.max.uzhi === 0 && c.rate === 0, "shut by default, no rate");
check(fail(await ann.ask({ t: "slots", place: "uzhi", bet: 1 }, "casino_fail", "slots")) === "off", "no slots while shut");
check(fail(await ann.ask({ t: "bj_deal", place: "uzhi", bet: 1 }, "casino_fail", "bj")) === "off", "no blackjack while shut");
check((await ann.ask({ t: "casino_limit", place: "uzhi", max: 100 }, "error")).code === "not_seller", "a player cannot open it");
check((await ann.ask({ t: "casino_rate", rate: 10 }, "error")).code === "not_seller", "nor set the rate");
check((await boss.ask({ t: "casino_limit", place: "mars", max: 100 }, "shop_error")).code === "place", "a place that does not exist");
check((await boss.ask({ t: "casino_limit", place: "spm", max: 100 }, "shop_error")).code === "place", "AR itself is not played, only uzhi");
check((await boss.ask({ t: "casino_limit", place: "uzhi", max: -1 }, "shop_error")).code === "price", "a bad top bet");
check((await boss.ask({ t: "casino_rate", rate: -1 }, "shop_error")).code === "price", "a bad rate");
check((await boss.ask({ t: "casino_rate", rate: 1.5 }, "shop_error")).code === "price", "a rate that is not whole");
check((await boss.ask({ t: "casino_limit", place: "uzhi", max: 100 }, "casino")).casino.max.uzhi === 100, "the seller opens it with a top bet of 100 uzhi");

// Swapping AR and uzhi
await boss.ask({ t: "balance_add", place: "spm", to: ann.nick, amount: 100 }, "balance_ok");
check(fail(await ann.ask({ t: "casino_swap", dir: "buy", ar: 10 }, "casino_fail")) === "rate", "no swapping without a rate");
check((await boss.ask({ t: "casino_rate", rate: 100 }, "casino")).casino.rate === 100, "the seller sets 100 uzhi for one AR");
for (const bad of [0, -1, 1.5, "3", null]) check(fail(await ann.ask({ t: "casino_swap", dir: "buy", ar: bad }, "casino_fail")) === "amount", "bad swap amount " + JSON.stringify(bad));
check(fail(await ann.ask({ t: "casino_swap", dir: "up", ar: 1 }, "casino_fail")) === "bad", "bad direction");
await sleep(600);
check(fail(await ann.ask({ t: "casino_swap", dir: "buy", ar: 101 }, "casino_fail")) === "poor", "more AR than there is");
await sleep(600);
let sw = await ann.ask({ t: "casino_swap", dir: "buy", ar: 50 }, "casino");
check(sw.balance.spm === 50 && sw.balance.uzhi === 5000, "50 AR bought 5000 uzhi and left 50 AR");
check(await balance(ann) === 5000 && await ar(ann) === 50, "and the relay agrees");
check(fail(await ann.ask({ t: "casino_swap", dir: "sell", ar: 1 }, "casino_fail")) === "fast", "two swaps in a row are too fast");
await sleep(600);
sw = await ann.ask({ t: "casino_swap", dir: "sell", ar: 10 }, "casino");
check(sw.balance.spm === 60 && sw.balance.uzhi === 4000, "selling 10 AR worth takes 1000 uzhi and gives 10 AR");
await sleep(600);
check(fail(await ann.ask({ t: "casino_swap", dir: "sell", ar: 41 }, "casino_fail")) === "poor", "cannot sell more uzhi than there are");
await sleep(600);
await ann.ask({ t: "casino_swap", dir: "buy", ar: 10 }, "casino"); // back to 50 AR and 5000 uzhi
check(await balance(ann) === 5000 && await ar(ann) === 50, "back to 5000 uzhi and 50 AR");
await sleep(600);

// A new rate must keep what players hold worth the same in AR
check((await boss.ask({ t: "casino_rate", rate: 50 }, "casino")).casino.rate === 50, "the seller halves the rate");
check(await balance(ann) === 2500 && await ar(ann) === 50, "5000 uzhi became 2500: the same worth in AR");
await sleep(600);
check((await boss.ask({ t: "casino_rate", rate: 100 }, "casino")).casino.rate === 100, "and doubles it back");
check(await balance(ann) === 5000, "5000 uzhi again");
await boss.ask({ t: "casino_rate", rate: 0 }, "casino");
check((await boss.ask({ t: "casino_rate", rate: 100 }, "casino")).casino.rate === 100 && await balance(ann) === 5000, "off and on at the same rate changes nothing");
await sleep(600);

// No money, no play
check(fail(await poor.ask({ t: "slots", place: "uzhi", bet: 5 }, "casino_fail", "slots")) === "poor", "slots need the money");
check(fail(await poor.ask({ t: "bj_deal", place: "uzhi", bet: 5 }, "casino_fail", "bj")) === "poor", "blackjack needs the money");
for (const bad of [0, -3, 1.5, "5", null]) {
  check(fail(await ann.ask({ t: "slots", place: "uzhi", bet: bad }, "casino_fail", "slots")) === "bet", "bad bet " + JSON.stringify(bad));
}
check(fail(await ann.ask({ t: "slots", place: "uzhi", bet: 101 }, "casino_fail", "slots")) === "top", "above the top bet");
check(fail(await ann.ask({ t: "slots", place: "spm", bet: 5 }, "casino_fail", "slots")) === "place", "AR is not played");
check(fail(await ann.ask({ t: "slots", place: "neft", bet: 5 }, "casino_fail", "slots")) === "place", "nor oil");
check((await ann.ask({ t: "wd_ask", place: "neft", amount: 5 }, "wd_fail")).reason === "place", "oil cannot be taken out here");
check((await ann.ask({ t: "wd_ask", place: "uzhi", amount: 5 }, "wd_fail")).reason === "place", "uzhi cannot be taken out, only AR");

// Slots: every spin settles exactly bet, reels and win agree with the rules
const PAYS = [6, 10, 16, 30, 100, 250];
const mult = (r) => (r[0] === r[1] && r[1] === r[2] ? PAYS[r[0]] : r.filter((x) => x === 0).length === 2 ? 2 : 0);
let have = 5000, wins = 0, ok = true;
for (let i = 0; i < 24; i++) {
  await sleep(520);
  const bet = 10 + (i % 5);
  const r = await ann.ask({ t: "slots", place: "uzhi", bet }, "slots", "casino_fail");
  if (r.t !== "slots" || r.reels.length !== 3 || r.reels.some((x) => !(x >= 0 && x <= 5)) || r.win !== bet * mult(r.reels) || r.balance !== have - bet + r.win) { ok = false; console.log(JSON.stringify(r)); break; }
  have = r.balance;
  if (r.win > 0) wins++;
}
check(ok, "24 spins: reels, win and balance all agree with the rules (" + wins + " won)");
check(await balance(ann) === have, "the balance on the relay is what the last spin said");
check(fail(await ann.ask({ t: "slots", place: "uzhi", bet: 10 }, "casino_fail", "slots")) === "fast", "a quick second spin is turned away");
await sleep(600);

// Blackjack: play hands with a simple rule and settle each by the rules from the cards shown
const total = (hand) => {
  let s = 0, a = 0;
  for (const x of hand) { const r = x % 13 + 1; s += r === 1 ? 11 : Math.min(r, 10); if (r === 1) a++; }
  while (s > 21 && a > 0) { s -= 10; a--; }
  return s;
};
let hands = 0, outcomes = { win: 0, lose: 0, push: 0, blackjack: 0 }, bjOk = true, bal = await balance(ann);
for (let h = 0; h < 14 && bjOk; h++) {
  await sleep(520);
  const bet = 20;
  let r = await ann.ask({ t: "bj_deal", place: "uzhi", bet }, "bj", "casino_fail");
  if (r.t !== "bj") { bjOk = false; console.log(JSON.stringify(r)); break; }
  if (!r.result) {
    if (r.dealer.length !== 2 || r.dealer[1] !== -1) { bjOk = false; console.log("hole card shown", JSON.stringify(r)); break; }
    // a second deal while one is in play is refused
    check(fail(await ann.ask({ t: "bj_deal", place: "uzhi", bet }, "casino_fail", "bj")) === "busy", "no second hand while one is in play") ;
    while (!r.result) {
      await sleep(300);
      const act = total(r.player) < 17 ? "hit" : "stand";
      r = await ann.ask({ t: "bj_act", action: act }, "bj", "casino_fail");
      if (r.t !== "bj") { bjOk = false; console.log(JSON.stringify(r)); break; }
    }
    if (!bjOk) break;
  }
  hands++;
  outcomes[r.result]++;
  const pt = total(r.player), dt = total(r.dealer);
  const natural = (x) => x.length === 2 && total(x) === 21;
  let want;
  if (natural(r.player)) want = natural(r.dealer) ? "push" : "blackjack";
  else if (pt > 21) want = "lose";
  else if (natural(r.dealer)) want = "lose";
  else if (dt > 21 || pt > dt) want = "win";
  else if (pt === dt) want = "push";
  else want = "lose";
  const pay = want === "win" ? bet * 2 : want === "push" ? bet : want === "blackjack" ? bet + Math.floor(bet * 3 / 2) : 0;
  if (r.result !== want || r.payout !== pay || r.balance !== bal - bet + pay) { bjOk = false; console.log("mismatch", want, pay, JSON.stringify(r)); break; }
  if (!natural(r.dealer) && pt <= 21 && !natural(r.player) && dt < 17) { bjOk = false; console.log("dealer stopped early", JSON.stringify(r)); break; }
  bal = r.balance;
}
check(bjOk && hands === 14, hands + " hands settled by the rules " + JSON.stringify(outcomes));
check(await balance(ann) === bal, "the balance after the hands is what the last one said");
check((await ann.ask({ t: "bj_act", action: "hit" }, "casino_fail")).reason === "none", "nothing to hit without a hand");

// A hand survives a lost connection: it is asked for again, with the hole card still hidden
let resumed = null;
for (let i = 0; i < 10 && !resumed; i++) {
  await sleep(520);
  const r = await ann.ask({ t: "bj_deal", place: "uzhi", bet: 20 }, "bj", "casino_fail");
  if (r.t === "bj" && !r.result) resumed = r;
}
if (resumed) {
  const back = (await ann.ask({ t: "casino_get" }, "casino")).casino.bj;
  check(back && back.bet === 20 && back.dealer[1] === -1 && JSON.stringify(back.player) === JSON.stringify(resumed.player), "the hand in play comes back with casino_get, hole card hidden");
  check(fail(await ann.ask({ t: "slots", place: "uzhi", bet: 10 }, "casino_fail", "slots")) === "busy", "no slots while a hand is in play");
  await sleep(300);
  let r = await ann.ask({ t: "bj_act", action: "stand" }, "bj");
  bal = r.balance;
  check(!!r.result, "and it can be finished");
} else {
  console.log("(no open hand to test the resume with; all ten were naturals)");
}
bal = await balance(ann);

// Double: costs a second stake, one card, then it ends
let doubled = false;
for (let i = 0; i < 12 && !doubled; i++) {
  await sleep(520);
  const before = await balance(ann);
  const r = await ann.ask({ t: "bj_deal", place: "uzhi", bet: 10 }, "bj", "casino_fail");
  if (r.t !== "bj" || r.result) continue;
  await sleep(300);
  const d = await ann.ask({ t: "bj_act", action: "double" }, "bj", "casino_fail");
  if (d.t !== "bj") continue;
  doubled = true;
  const pay = d.payout;
  check(d.result && d.doubled && d.bet === 20 && d.player.length === 3 && d.balance === before - 20 + pay && [0, 20, 40].includes(pay), "double: two stakes, one card, settled (" + d.result + ")");
}
check(doubled, "a double was played");

// The rules in the relay's own source, checked on hands and numbers that a few random games would never reach
import fs from "node:fs";
const source = fs.readFileSync(new URL("../src/index.js", import.meta.url), "utf8").replace(/\r\n/g, "\n");
const grab = (name) => source.slice(source.indexOf("function " + name), source.indexOf("\n}\n", source.indexOf("function " + name)) + 3);
const rules = new Function(
  'const REDS = new Set([1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36]); const ROULETTE_MAX_BETS = 12;' +
  grab("rouletteWin") + grab("rouletteBets") + grab("pokerRank") + "return { rouletteWin, rouletteBets, pokerRank };")();
const C = (rank, suit) => suit * 13 + rank - 1; // rank 1 = ace
const pokerHands = [
  ["nothing", 0, [C(2, 0), C(5, 1), C(9, 2), C(11, 3), C(13, 0)]],
  ["a pair of tens pays nothing", 0, [C(10, 0), C(10, 1), C(3, 2), C(5, 3), C(8, 0)]],
  ["a pair of jacks", 1, [C(11, 0), C(11, 1), C(3, 2), C(5, 3), C(8, 0)]],
  ["a pair of aces", 1, [C(1, 0), C(1, 1), C(3, 2), C(5, 3), C(8, 0)]],
  ["two pairs", 2, [C(4, 0), C(4, 1), C(9, 2), C(9, 3), C(8, 0)]],
  ["three of a kind", 3, [C(7, 0), C(7, 1), C(7, 2), C(9, 3), C(8, 0)]],
  ["a straight", 4, [C(5, 0), C(6, 1), C(7, 2), C(8, 3), C(9, 0)]],
  ["ace low straight", 4, [C(1, 0), C(2, 1), C(3, 2), C(4, 3), C(5, 0)]],
  ["ace high straight", 4, [C(10, 0), C(11, 1), C(12, 2), C(13, 3), C(1, 0)]],
  ["no straight round the corner", 0, [C(12, 0), C(13, 1), C(1, 2), C(2, 3), C(3, 0)]],
  ["a flush", 5, [C(2, 2), C(5, 2), C(9, 2), C(11, 2), C(13, 2)]],
  ["a full house", 6, [C(6, 0), C(6, 1), C(6, 2), C(2, 3), C(2, 0)]],
  ["four of a kind", 7, [C(6, 0), C(6, 1), C(6, 2), C(6, 3), C(2, 0)]],
  ["a straight flush", 8, [C(4, 1), C(5, 1), C(6, 1), C(7, 1), C(8, 1)]],
  ["ace low straight flush", 8, [C(1, 1), C(2, 1), C(3, 1), C(4, 1), C(5, 1)]],
  ["a royal flush", 9, [C(10, 3), C(11, 3), C(12, 3), C(13, 3), C(1, 3)]],
];
check(pokerHands.every(([what, want, h]) => rules.pokerRank(h) === want || (console.log("   wrong:", what, rules.pokerRank(h)), false)), "poker ranks of " + pokerHands.length + " known hands");
const w = (k, v, a, n) => rules.rouletteWin({ k, v, a }, n);
check(w("n", 17, 1, 17) === 36 && w("n", 17, 1, 18) === 0 && w("n", 0, 1, 0) === 36, "a number pays 36 for 1, the zero too");
check(w("red", 0, 5, 1) === 10 && w("red", 0, 5, 2) === 0 && w("black", 0, 5, 2) === 10 && w("red", 0, 5, 0) === 0 && w("black", 0, 5, 0) === 0, "red, black, and the zero is neither");
check(w("odd", 0, 5, 7) === 10 && w("even", 0, 5, 8) === 10 && w("odd", 0, 5, 0) === 0 && w("even", 0, 5, 0) === 0, "odd, even, and the zero is neither");
check(w("low", 0, 5, 18) === 10 && w("low", 0, 5, 19) === 0 && w("high", 0, 5, 19) === 10 && w("high", 0, 5, 0) === 0 && w("low", 0, 5, 0) === 0, "1-18 and 19-36");
check(w("dozen", 0, 5, 12) === 15 && w("dozen", 1, 5, 13) === 15 && w("dozen", 2, 5, 36) === 15 && w("dozen", 0, 5, 13) === 0 && w("dozen", 0, 5, 0) === 0, "dozens pay 3, not the zero");
const redCount = [...Array(37).keys()].filter((n) => w("red", 0, 1, n) > 0).length;
check(redCount === 18 && [...Array(37).keys()].filter((n) => w("black", 0, 1, n) > 0).length === 18, "18 red and 18 black pockets");
const expectOne = [...Array(37).keys()].reduce((sum, n) => sum + w("red", 0, 1, n) + w("n", 7, 1, n) + w("dozen", 1, 1, n), 0);
check(expectOne === 18 * 2 + 36 + 12 * 3, "over all 37 pockets each bet pays what it should");
check(rules.rouletteBets([]) === null && rules.rouletteBets(null) === null && rules.rouletteBets(Array(13).fill({ k: "red", a: 1 })) === null, "no bets or too many are refused");
check(rules.rouletteBets([{ k: "n", v: 37, a: 1 }]) === null && rules.rouletteBets([{ k: "dozen", v: 3, a: 1 }]) === null && rules.rouletteBets([{ k: "magic", a: 1 }]) === null, "a number 37, a dozen 3 and a made-up bet are refused");
check(rules.rouletteBets([{ k: "n", v: 17.5, a: 1 }]) === null && rules.rouletteBets([{ k: "n", v: "17", a: 1 }]) === null, "a number that is not whole is refused, not turned into 0");
check(rules.rouletteBets([{ k: "red", a: 0 }]) === null && rules.rouletteBets([{ k: "red", a: -5 }]) === null && rules.rouletteBets([{ k: "red", a: 1.5 }]) === null, "a stake must be a whole number above 0");

// Roulette on the relay
let rl = await balance(ann), spent = true, spun = 0;
const sets = [
  [{ k: "red", a: 10 }],
  [{ k: "n", v: 0, a: 5 }, { k: "n", v: 17, a: 5 }, { k: "dozen", v: 2, a: 10 }],
  [{ k: "black", a: 20 }, { k: "odd", a: 20 }, { k: "low", a: 10 }],
  [{ k: "high", a: 50 }, { k: "even", a: 25 }, { k: "n", v: 36, a: 25 }],
];
const seen37 = new Set();
for (let i = 0; i < 20; i++) {
  await sleep(520);
  const bets = sets[i % sets.length];
  const stake = bets.reduce((x, b) => x + b.a, 0);
  const r = await ann.ask({ t: "roulette", place: "uzhi", bets }, "roulette", "casino_fail");
  const win = r.t === "roulette" ? bets.reduce((x, b) => x + w(b.k, b.v ?? 0, b.a, r.number), 0) : -1;
  if (r.t !== "roulette" || !(r.number >= 0 && r.number <= 36) || r.bet !== stake || r.win !== win || r.balance !== rl - stake + win) { spent = false; console.log(JSON.stringify(r)); break; }
  rl = r.balance;
  seen37.add(r.number);
  spun++;
}
check(spent && spun === 20, "20 spins: the number, the stake, the win and the balance all agree with the rules (" + seen37.size + " different numbers)");
check(await balance(ann) === rl, "the balance on the relay is what the last spin said");
await sleep(600);
const rbad = async (bets) => fail(await ann.ask({ t: "roulette", place: "uzhi", bets }, "casino_fail", "roulette"));
check(await rbad([]) === "bad" && await rbad([{ k: "n", v: 40, a: 1 }]) === "bad", "bad bets are refused");
await sleep(600);
check(await rbad([{ k: "red", a: 60 }, { k: "black", a: 60 }]) === "top", "a stake above the top bet (100) is refused, all bets together");
await sleep(600);
check(fail(await poor.ask({ t: "roulette", place: "uzhi", bets: [{ k: "red", a: 5 }] }, "casino_fail", "roulette")) === "poor", "no money, no roulette");
await sleep(600);

// Video poker: the draw keeps what is held and pays by the rank of the five cards
const PK = [0, 1, 2, 3, 4, 5, 8, 25, 50, 250];
let vpOk = true, vpRanks = new Set(), vpPaid = 0, held = 0;
for (let i = 0; i < 16 && vpOk; i++) {
  await sleep(520);
  const before = await balance(ann);
  const d = await ann.ask({ t: "vp_deal", place: "uzhi", bet: 10 }, "vp", "casino_fail");
  if (d.t !== "vp" || d.over || d.hand.length !== 5 || new Set(d.hand).size !== 5 || d.hand.some((c) => !(c >= 0 && c < 52)) || d.balance !== before - 10) { vpOk = false; console.log(JSON.stringify(d)); break; }
  if (i === 0) {
    check(fail(await ann.ask({ t: "slots", place: "uzhi", bet: 10 }, "casino_fail", "slots")) === "busy", "no slots while a poker hand is open");
    await sleep(600);
    check(fail(await ann.ask({ t: "bj_deal", place: "uzhi", bet: 10 }, "casino_fail", "bj")) === "busy", "no blackjack while a poker hand is open");
    await sleep(600);
    check(fail(await ann.ask({ t: "roulette", place: "uzhi", bets: [{ k: "red", a: 1 }] }, "casino_fail", "roulette")) === "busy", "no roulette while a poker hand is open");
    await sleep(600);
    check(fail(await ann.ask({ t: "vp_deal", place: "uzhi", bet: 10 }, "casino_fail", "vp")) === "busy", "no second poker hand");
    const back = (await ann.ask({ t: "casino_get" }, "casino")).casino.vp;
    check(back && back.bet === 10 && JSON.stringify(back.hand) === JSON.stringify(d.hand) && back.over === false, "the open hand comes back with casino_get");
    check(await balance(ann) === before - 10, "the bet is already off the balance");
    check(fail(await ann.ask({ t: "vp_draw", hold: [true, false] }, "casino_fail", "vp")) === "bad", "a draw needs five holds");
    await sleep(300);
    const noRate = await boss.ask({ t: "casino_rate", rate: 80 }, "shop_error", "casino");
    check(noRate.t === "shop_error" && noRate.code === "busy", "the rate cannot change while a poker hand is open");
    await sleep(600);
  }
  await sleep(300); // a draw comes at least a quarter of a second after the deal
  const hold = d.hand.map((_, k) => (i + k) % 3 === 0);
  const r = await ann.ask({ t: "vp_draw", hold }, "vp", "casino_fail");
  if (r.t !== "vp" || !r.over || r.hand.length !== 5 || new Set(r.hand).size !== 5) { vpOk = false; console.log(JSON.stringify(r)); break; }
  if (hold.some((h, k) => h && r.hand[k] !== d.hand[k]) || hold.some((h, k) => !h && d.hand.includes(r.hand[k]))) { vpOk = false; console.log("held cards moved or a thrown card came back", JSON.stringify([d.hand, hold, r.hand])); break; }
  const rank = rules.pokerRank(r.hand);
  if (r.rank !== ["none", "jacks", "twopair", "trips", "straight", "flush", "full", "quads", "sflush", "royal"][rank] || r.payout !== 10 * PK[rank] || r.balance !== before - 10 + r.payout) { vpOk = false; console.log("settled wrong", JSON.stringify(r), rank); break; }
  vpRanks.add(r.rank);
  vpPaid += r.payout;
  held += hold.filter(Boolean).length;
  const after = (await ann.ask({ t: "casino_get" }, "casino")).casino.vp;
  if (after !== null) { vpOk = false; console.log("the hand is still open"); break; }
}
check(vpOk, "16 poker hands: held cards stay, the rest are new, rank, pay and balance agree with the rules (" + [...vpRanks].join(",") + ")");
check(fail(await ann.ask({ t: "vp_draw", hold: [false, false, false, false, false] }, "casino_fail", "vp")) === "none", "no draw without a hand");
await sleep(600);
check(fail(await poor.ask({ t: "vp_deal", place: "uzhi", bet: 5 }, "casino_fail", "vp")) === "poor", "no money, no poker");
await sleep(600);
check(fail(await ann.ask({ t: "vp_deal", place: "uzhi", bet: 500 }, "casino_fail", "vp")) === "top", "a bet above the top is refused in poker too");
await sleep(600);

// Withdrawals
bal = await ar(ann);
check((await ann.ask({ t: "wd_ask", place: "mars", amount: 5 }, "wd_fail")).reason === "place", "withdraw: no such server");
for (const bad of [0, -2, 1.5, 100001]) { await sleep(3100); check((await ann.ask({ t: "wd_ask", place: "spm", amount: bad }, "wd_fail")).reason === "amount", "withdraw: bad amount " + bad); }
await sleep(3100);
check((await ann.ask({ t: "wd_ask", place: "spm", amount: bal + 1 }, "wd_fail")).reason === "poor", "withdraw: more than there is");
await sleep(3100);
const asked = await ann.ask({ t: "wd_ask", place: "spm", amount: 20 }, "casino");
check(asked.casino.out.spm === 20 && asked.balance.spm === bal - 20, "the sum leaves the balance when asked");
await sleep(3100);
check((await ann.ask({ t: "wd_ask", place: "spm", amount: 10 }, "wd_fail")).reason === "open", "one request at a time");
const seen = (await boss.ask({ t: "topup_list_get" }, "wd_list")).list.find((r) => r.nick === ann.nick);
check(seen && seen.amount === 20, "the seller sees it in wd_list");
const topups = await boss.wait((m) => m.t === "topup_list", 1500).catch(() => null);
check(!topups || !topups.list.some((r) => r.nick === ann.nick && r.amount === 20), "and not in the list an older phone would answer as a top-up");
check((await ann.ask({ t: "wd_answer", id: seen.id, ok: true }, "error")).code === "not_cashier", "a player cannot pay out");
check((await ann.ask({ t: "wd_cancel", place: "spm" }, "casino")).balance.spm === bal, "a cancel gives the sum back");
await sleep(3100);
await ann.ask({ t: "wd_ask", place: "spm", amount: 15 }, "casino");
const row2 = (await boss.ask({ t: "topup_list_get" }, "wd_list")).list.find((r) => r.nick === ann.nick);
await boss.send({ t: "wd_answer", id: row2.id, ok: false });
const no = await ann.wait((m) => m.t === "wd_done", 4000).catch(() => null);
check(no && no.ok === false && await ar(ann) === bal, "a no gives the sum back");
await boss.send({ t: "wd_answer", id: row2.id, ok: false });
await sleep(400);
check(await ar(ann) === bal, "a second no gives nothing more");
await sleep(3100);
await ann.ask({ t: "wd_ask", place: "spm", amount: 10 }, "casino");
const row3 = (await boss.ask({ t: "topup_list_get" }, "wd_list")).list.find((r) => r.nick === ann.nick);
await boss.send({ t: "wd_answer", id: row3.id, ok: true });
const yes = await ann.wait((m) => m.t === "wd_done", 4000).catch(() => null);
check(yes && yes.ok === true && await ar(ann) === bal - 10, "a yes keeps the sum off the balance (it was paid by hand)");
await boss.send({ t: "wd_answer", id: row3.id, ok: true });
await sleep(400);
check(await ar(ann) === bal - 10, "and a second yes changes nothing");

// Shutting it again stops play
await boss.ask({ t: "casino_limit", place: "uzhi", max: 0 }, "casino");
check(fail(await ann.ask({ t: "slots", place: "uzhi", bet: 1 }, "casino_fail", "slots")) === "off", "the seller shuts it again");
await boss.ask({ t: "casino_rate", rate: 0 }, "casino");
await sleep(600);
check(fail(await ann.ask({ t: "casino_swap", dir: "buy", ar: 1 }, "casino_fail")) === "rate", "and swapping off");

for (const x of [ann, poor, boss]) x.close();
console.log(failures ? failures + " check(s) failed" : "all casino checks passed");
process.exit(failures ? 1 : 0);
