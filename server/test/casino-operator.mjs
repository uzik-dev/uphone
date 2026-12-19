// Plays the seller for UPhoneCasinoGameTest (in mc-ports/port-tests): when the game test writes its nick, opens the
// casino (top bet 1000 uzhi, 100 uzhi per AR) and puts exactly 100 AR on that nick, tells the test to go on, and pays the withdrawal it asks for.
// node test/casino-operator.mjs <the game directory of the test> [ws://127.0.0.1:8791/ws]
import fs from "node:fs";
import path from "node:path";
const dir = process.argv[2];
const URL_ = process.argv[3] ?? "ws://127.0.0.1:8791/ws";
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const ws = new WebSocket(URL_);
const inbox = [];
ws.onmessage = (e) => { if (typeof e.data === "string") inbox.push(JSON.parse(e.data)); };
await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
const send = (o) => ws.send(JSON.stringify(o));
const next = async (pred, ms = 5000) => {
  const end = Date.now() + ms;
  while (Date.now() < end) {
    const i = inbox.findIndex(pred);
    if (i >= 0) return inbox.splice(i, 1)[0];
    await sleep(50);
  }
  throw new Error("timed out");
};
send({ t: "hello", nick: "UZIK", token: "token-of-the-seller-xxxxxxxx", v: 1, requests: true, dark: true });
await next((m) => m.t === "welcome");
const waitFile = async (name, ms = 240000) => {
  const f = path.join(dir, name);
  for (let t = 0; t < ms; t += 250) { if (fs.existsSync(f)) return fs.readFileSync(f, "utf8").trim(); await sleep(250); }
  throw new Error("no " + name);
};
fs.rmSync(path.join(dir, "casino_nick.txt"), { force: true });
fs.rmSync(path.join(dir, "casino_ready.txt"), { force: true });
fs.rmSync(path.join(dir, "casino_done.txt"), { force: true });
const nick = await waitFile("casino_nick.txt");
console.log("player", nick);
send({ t: "casino_limit", place: "uzhi", max: 1000 });
await next((m) => m.t === "casino");
send({ t: "casino_rate", rate: 100 });
await next((m) => m.t === "casino");
send({ t: "balance_add", place: "spm", to: nick, amount: 0 });
const have = Number((await next((m) => m.t === "balance_ok")).balance);
send({ t: "balance_add", place: "spm", to: nick, amount: 100 - have });
await next((m) => m.t === "balance_ok");
fs.writeFileSync(path.join(dir, "casino_ready.txt"), "go");
console.log("opened, 100 AR on the balance");
await waitFile("casino_done.txt");
inbox.length = 0;
send({ t: "topup_list_get" });
await sleep(1200);
const lists = inbox.filter((m) => m.t === "wd_list");
const mine = lists.at(-1)?.list.find((r) => r.nick === nick);
console.log("the seller sees", JSON.stringify(mine));
if (mine) send({ t: "wd_answer", id: mine.id, ok: true });
await sleep(1500);
ws.close();
process.exit(mine && mine.amount === 20 ? 0 : 1);
