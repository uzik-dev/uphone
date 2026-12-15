// Checks the darknet of a running relay (default: wrangler dev on 8787): money, escrow, rights and anonymity.
// Run: npx wrangler dev --port 8787   then   node test/dark.test.mjs [ws://127.0.0.1:8787/ws]
// Needs a relay whose "UZIK" is not taken by another key, such as a fresh local one.
const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 7);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function client(name, token, hello = { dark: true }) {
  const ws = new WebSocket(URL_);
  const inbox = [];
  const seen = []; // every text frame this player was ever sent
  const waiters = [];
  const sent = [];
  ws.binaryType = "arraybuffer";
  ws.onmessage = (e) => {
    if (typeof e.data === "string") seen.push(e.data);
    const m = typeof e.data === "string" ? JSON.parse(e.data) : { t: "bin", bytes: [...new Uint8Array(e.data)] };
    const w = waiters.find((x) => x.pred(m));
    if (w) { waiters.splice(waiters.indexOf(w), 1); w.resolve(m); } else inbox.push(m);
  };
  const open = new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const c = {
    nick: name,
    seen,
    async connect() { await open; this.send({ t: "hello", nick: name, token, v: 1, ...hello }); return this.wait((m) => m.t === "welcome" || m.t === "error"); },
    send(obj) { sent.push(Date.now()); ws.send(JSON.stringify(obj)); },
    sendBytes(bytes) { ws.send(new Uint8Array(bytes)); },
    /** Stays under the relay's limit of 30 frames in ten seconds. */
    async pace() { while (sent.filter((t) => Date.now() - t < 10_500).length >= 25) await sleep(500); },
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
          reject(new Error(name + " timed out"));
        }, ms);
      });
    },
    forget() { inbox.length = 0; },
    close() { ws.close(); },
    /** One darknet request, and the state or the error that answers it. */
    async dark(op, more = {}) {
      await this.pace();
      this.forget();
      this.send({ t: "dark", op, server: "play.example", at: here(), ...more });
      return this.wait((m) => m.t === "dark" || m.t === "dark_error");
    },
  };
  return c;
}

const here = (x = 1000, z = 2000) => ({ server: "play.example", dim: "overworld", x, y: 64, z });
let failures = 0;
function check(cond, what) {
  console.log((cond ? "ok   " : "FAIL ") + what);
  if (!cond) failures++;
}

const player = async (name) => {
  const c = client(name + "_" + run, "token-of-" + name + "-" + run + "-xxxxxxxx");
  await c.connect();
  return c;
};
const boss = client("UZIK", "token-of-the-seller-xxxxxxxx");
const welcomed = await boss.connect();
if (welcomed.t !== "welcome") throw new Error("UZIK is taken on this relay: start a fresh one");
const ann = await player("Ann");
const bob = await player("Bob");
const cid = await player("Cid");

let n = 0;
const pay = async (who, sum, id = String(++n)) => {
  await boss.pace();
  boss.forget();
  boss.send({ t: "paid", from: who.nick, item: "u1", sum, id });
  return boss.wait((m) => m.t === "paid_ok" || m.t === "error");
};
const sul = async (who) => (await who.dark("state")).sul;

check((await ann.dark("vpn")).code === "agree", "nothing before the warning is accepted");
for (const x of [ann, bob, cid, boss]) await x.dark("agree");

// ---- Sulana ----
ann.forget();
ann.send({ t: "paid", from: ann.nick, item: "u1", sum: 500, id: "1" });
check((await ann.wait((m) => m.t === "error")).code === "not_seller", "only the seller's phone tops anyone up");
for (const bad of [-5, 0, 1.5, 2_147_483_648, "100", null]) {
  check((await pay(ann, bad)).t === "error", "a top-up of " + JSON.stringify(bad) + " is refused");
}
await pay(ann, 1000, "77");
await pay(ann, 1000, "77");
check(await sul(ann) === 1000, "a report sent twice is one payment");
await pay(bob, 300);
await pay(cid, 300);

// ---- contracts ----
for (const bad of [-1, 0, 0.5, 2_147_483_647 * 4, "5"]) {
  check((await ann.dark("job_post", { kind: "kill", target: cid.nick, reward: bad })).code === "bad", "a reward of " + JSON.stringify(bad) + " is refused");
}
check((await ann.dark("job_post", { kind: "kill", target: cid.nick, reward: 5000 })).code === "money", "no reward beyond the balance");
check((await ann.dark("job_post", { kind: "kill", target: ann.nick, reward: 5 })).code === "target", "not on oneself");
let s = await ann.dark("job_post", { kind: "kill", target: cid.nick, note: "у базы", reward: 200 });
check(s.sul === 800 && s.jobs.length === 1 && s.trace === 15, "the reward is held and the post leaves a trace");
const job = s.jobs[0].id;
s = await bob.dark("state");
check(s.jobs.some((j) => j.id === job) && !JSON.stringify(s.jobs).includes(ann.nick), "others see the job and not who posted it");
check((await bob.dark("job_close", { id: job, how: "pay" })).code === "gone", "a stranger cannot close it");
check((await ann.dark("job_take", { id: job })).code === "gone", "nobody takes their own");
await bob.dark("job_take", { id: job });
check((await cid.dark("job_take", { id: job })).code === "gone", "a taken job is taken");
check((await ann.dark("job_close", { id: job, how: "cancel" })).code === "gone", "no cancelling once someone works on it");
await bob.dark("job_report", { id: job, done: true });
await ann.dark("job_close", { id: job, how: "pay" });
check(await sul(bob) === 500, "the worker is paid what was held");
check((await ann.dark("job_close", { id: job, how: "pay" })).code === "gone", "and only once");

s = await ann.dark("job_post", { kind: "steal", target: cid.nick, note: "алмазная кирка", reward: 100 });
await ann.dark("job_close", { id: s.jobs[0].id, how: "cancel" });
check(await sul(ann) === 800, "a cancelled open job is given back");

s = await ann.dark("job_post", { kind: "sabotage", spot: here(10, 20), reward: 100 });
const fought = s.jobs.find((j) => j.kind === "sabotage").id;
await bob.dark("job_take", { id: fought });
await bob.dark("job_report", { id: fought, done: true });
await ann.dark("job_close", { id: fought, how: "dispute" });
check((await bob.dark("verdict", { of: "job", id: fought, pay: true })).code === "bad", "only the referee gives a verdict");
s = await boss.dark("state");
check(s.disputes.some((d) => d.id === fought && d.client === ann.nick && d.worker === bob.nick), "the referee sees both");
await boss.dark("verdict", { of: "job", id: fought, pay: true });
check(await sul(bob) === 600, "the verdict pays the worker");
{
  const before = await sul(bob);
  check((await bob.dark("grant", { to: bob.nick, sum: 5000 })).code === "bad", "a player cannot give themselves Sulana");
  check(await sul(bob) === before, "the refused grant changed nothing");
  await boss.dark("grant", { to: bob.nick, sum: 250 });
  check(await sul(bob) === before + 250, "the referee grants Sulana");
  check((await boss.dark("grant", { to: bob.nick, sum: -5 })).code === "bad", "a negative grant is refused");
  check((await boss.dark("grant", { to: bob.nick, sum: 5000000 })).code === "bad", "a huge grant is refused");
  check(await sul(bob) === before + 250, "the refused ones changed nothing");
  await boss.dark("grant", { to: bob.nick, sum: 1 }).catch(() => {});
  await boss.dark("verdict", { of: "none" }).catch(() => {});
}

// ---- coordinate lots ----
s = await ann.dark("lot_post", { kind: "base", note: "богатая база", price: 100, at: here(-500, 700) });
check(s.sul === 680 && s.lots[0].x === -500, "a deposit of a fifth is held; the seller sees their place");
const lot = s.lots[0].id;
s = await bob.dark("state");
check(s.lots.some((l) => l.id === lot) && s.lots.find((l) => l.id === lot).x === undefined, "a buyer sees no coordinates before paying");
check((await bob.dark("lot_buy", { id: lot, price: 1 })).code === "gone", "not for a price of the buyer's own");
// Two buyers at once: one gets it.
await bob.pace();
await cid.pace();
bob.forget();
cid.forget();
const order = { t: "dark", op: "lot_buy", id: lot, price: 100, server: "play.example" };
bob.send(order);
cid.send(order);
const both = await Promise.all([bob, cid].map((x) => x.wait((m) => m.t === "dark" || m.t === "dark_error")));
check(both.filter((r) => r.t === "dark").length === 1 && both.filter((r) => r.code === "gone").length === 1, "two buyers at once: one gets it");
const [buyer, other] = both[0].t === "dark" ? [bob, cid] : [cid, bob];
s = await buyer.dark("state");
check(s.lots.find((l) => l.id === lot).x === -500, "the buyer sees the place");
check((await other.dark("state")).lots.every((l) => l.id !== lot), "nobody else does");
const bought = await sul(buyer), kept = await sul(ann);
await buyer.dark("lot_close", { id: lot, how: "dispute" });
await boss.dark("verdict", { of: "lot", id: lot, pay: false });
check(await sul(buyer) === bought + 120 && await sul(ann) === kept, "a scam gives the buyer the price and the deposit");

// ---- the sniffer ----
ann.send({ t: "stash_add", server: "play.example", dim: "overworld", x: 1030, y: 40, z: 2040, note: "клад", to: bob.nick });
await ann.wait((m) => m.t === "stashes");
let before = await sul(cid);
await cid.pace();
cid.forget();
cid.send({ t: "dark", op: "scan", at: here(), server: "play.example" });
let scan = await cid.wait((m) => m.t === "dark_scan");
check(scan.found.length <= 1 && Object.keys(scan).sort().join() === "found,t", "only what was found is told, no counts of the rest");
check(scan.found.every((p) => p.x === 1030 && !("note" in p) && !("author" in p)), "a found one gives a place and nothing else");
s = await cid.wait((m) => m.t === "dark");
check(s.sul === before - 5 && s.scanIn > 0, "a scan costs and needs a pause");
check((await cid.dark("scan")).code === "wait", "no second scan at once");
await ann.dark("vpn");
await boss.pace();
await pay(boss, 100);
ann.forget();
boss.forget();
boss.send({ t: "dark", op: "scan", at: here(), server: "play.example" });
scan = await boss.wait((m) => m.t === "dark_scan");
check(scan.found.length === 0 && Object.keys(scan).sort().join() === "found,t", "a VPN keeps the stash dark, and does not show it was there");
check((await ann.wait((m) => m.t === "dark_alert")).kind === "scan", "and its owner is warned");

// ---- trace, burner, onion ----
bob.forget();
await bob.pace();
bob.send({ t: "dark", op: "onion_join" });
const room = await bob.wait((m) => m.t === "onion_room");
check(/^User_[0-9a-f]{4}$/.test(room.you), "a temporary name");
bob.send({ t: "dark", op: "onion_say", text: "§cпривет‮" });
const said = await bob.wait((m) => m.t === "onion" && m.msg.text);
check(said.msg.from === room.you && !/[§‮]/.test(said.msg.text), "said under it, without codes");
bob.send({ t: "dark", op: "onion_join" });
const second = await bob.wait((m) => m.t === "onion_room");
check(second.you !== room.you, "another name the next time");

await pay(cid, 1000);
await cid.dark("burner");
s = await cid.dark("arm", { on: true });
check(s.armed && s.burners === 1, "a burner goes into the phone");
s = await cid.dark("job_post", { kind: "kill", target: ann.nick, reward: 1 });
check(s.trace === 0 && s.burners === 0 && !s.armed, "it takes the trace with it and is gone");
bob.forget();
for (let i = 0; i < 4; i++) s = await cid.dark("job_post", { kind: "kill", target: ann.nick, reward: 1 });
for (const j of s.jobs.filter((x) => x.mine).slice(0, 4)) await cid.dark("job_close", { id: j.id, how: "cancel" });
check(s.trace === 60, "trace adds up");
for (let i = 0; i < 3; i++) {
  s = await cid.dark("job_post", { kind: "kill", target: ann.nick, reward: 1, at: here(1234, -987) });
}
const leak = await bob.wait((m) => m.t === "onion" && m.msg.leak);
check(leak.msg.leak.nick === cid.nick && leak.msg.leak.x === 1200 && leak.msg.leak.z === -1000 && s.trace === 0, "at 100 the rough place leaks and the trace starts over");

// ---- the mask ----
const dee = await player("Dee");
const eve = await player("Eve");
await dee.dark("agree");
await pay(dee, 100);
dee.send({ t: "open_dm", nick: eve.nick });
const dm = (await dee.wait((m) => m.t === "chat" && m.open)).chat.id;
for (const name of ["UZIK", "UPhone", eve.nick, dee.nick, "a b"]) {
  await dee.pace();
  dee.forget();
  dee.send({ t: "send", chat: dm, text: "x", as: name, at: here(), nonce: "r" });
  check((await dee.wait((m) => m.t === "dark_error")).code === "name", "no going by " + name.replace(dee.nick, "one's own").replace(eve.nick, "the reader's"));
}
eve.forget();
eve.seen.length = 0;
dee.send({ t: "send", chat: dm, text: "это мама", as: "Mama", at: here(), nonce: "m1" });
await dee.wait((m) => m.t === "dark_masked" && m.nonce === "m1");
const got = await eve.wait((m) => m.t === "msg" && m.text === "это мама");
check(got.from === "Mama" && got.chat.startsWith("a:"), "the text arrives under the other name");
check(eve.seen.every((f) => !f.includes(dee.nick)), "and nothing sent to the reader names the sender");
eve.send({ t: "chats" });
const chats = (await eve.wait((m) => m.t === "chats")).chats;
check(chats.find((c) => c.id === got.chat)?.kind === "anon" && chats.find((c) => c.id === got.chat).owner === null, "a chat of its own, with no owner");
eve.send({ t: "send", chat: got.chat, text: "ты кто?" });
check((await eve.wait((m) => m.t === "error")).code === "no_chat", "it cannot be answered");
eve.send({ t: "leave", chat: got.chat });
check((await eve.wait((m) => m.t === "left")).chat === got.chat, "but can be thrown away");

// A call under another name, answered and ended.
eve.forget();
eve.seen.length = 0;
dee.forget();
await dee.pace();
dee.send({ t: "call", to: eve.nick, op: "invite", as: "Sheriff", at: here() });
const ring = await eve.wait((m) => m.t === "call" && m.op === "invite");
check(ring.from === "Sheriff" && ring.unlisted === true, "the call shows the other name");
eve.send({ t: "call", to: "Sheriff", op: "accept" });
check((await dee.wait((m) => m.t === "call" && m.op === "accept")).from === eve.nick, "the answer reaches the caller");
eve.sendBytes([1, 2, 3]);
check((await dee.wait((m) => m.t === "bin")).bytes.length === 3, "voice goes one way");
dee.sendBytes([2, 5]); // a first byte of 4, 6 or 7 is music or radio
check((await eve.wait((m) => m.t === "bin")).bytes.length === 2, "and the other");
dee.send({ t: "call", to: eve.nick, op: "end" });
check((await eve.wait((m) => m.t === "call" && m.op === "end")).from === "Sheriff", "the end comes under the same name");
check(eve.seen.every((f) => !f.includes(dee.nick)), "the callee was never told the caller");
dee.send({ t: "call", to: eve.nick, op: "invite", as: "Sheriff", at: here() });
await eve.wait((m) => m.t === "call" && m.op === "invite");
dee.close();
check((await eve.wait((m) => m.t === "call" && m.op === "end")).from === "Sheriff", "a caller who drops hangs up");

// ---- cashing out, and the books ----
before = await sul(ann);
check((await ann.dark("cashout", { amount: 99 })).code === "amount", "too little to cash out");
check((await ann.dark("cashout", { amount: before + 1 })).code === "money", "not more than there is");
s = await ann.dark("cashout", { amount: 100 });
check(s.sul === before - 100 && s.cashouts.length === 1, "cashing out holds the sum");
await boss.dark("verdict", { of: "cashout", id: s.cashouts[0].id, pay: false });
check(await sul(ann) === before, "a refused one gives it back");
for (const bad of [{ t: "dark" }, { t: "dark", op: "__proto__" }, { t: "dark", op: "verdict", id: {} }, { t: "dark", op: "job_post", at: "x", target: {} }]) {
  await ann.pace();
  ann.send(bad);
}
await sleep(1000); // their answers come first
check((await ann.dark("state")).t === "dark" && !ann.seen.some((f) => f.includes('"code":"server"')), "nonsense breaks nothing");

// The runner's table: each keeps their best, and nonsense is not taken.
for (const [who, score] of [[ann, 500], [bob, 900], [ann, 200], [ann, -5], [ann, 2_000_000_000], [ann, "9999"]]) {
  await who.pace();
  who.forget();
  who.send({ t: "scores", game: "runner", score });
  await who.wait((m) => m.t === "scores");
}
ann.forget();
ann.send({ t: "scores", game: "runner" });
const table = (await ann.wait((m) => m.t === "scores")).list.filter((r) => [ann.nick, bob.nick].includes(r.nick));
check(table.length === 2 && table[0].nick === bob.nick && table[1].score === 500, "the table keeps each one's best result");
// A group's picture: members set and fetch it, others do neither.
const jpeg = Buffer.from([0xff, 0xd8, 0xff, 0xd9]).toString("base64");
ann.forget();
await ann.pace();
ann.send({ t: "create_group", name: "miners", members: [bob.nick] });
const group = (await ann.wait((m) => m.t === "chat" && m.open)).chat;
check(group.pic === 0, "a new group has no picture");
ann.forget();
bob.forget();
ann.send({ t: "group_avatar", nick: group.id, data: jpeg });
check((await bob.wait((m) => m.t === "chat" && m.chat.id === group.id)).chat.pic > 0, "members are told of the group's picture");
bob.send({ t: "group_avatar_get", nick: group.id });
check((await bob.wait((m) => m.t === "group_avatar_data")).data === jpeg, "a member fetches it");
await eve.pace();
eve.forget();
eve.send({ t: "group_avatar_get", nick: group.id });
check((await eve.wait((m) => m.t === "error")).code === "no_chat", "an outsider does not get the picture");
eve.forget();
eve.send({ t: "group_avatar", nick: group.id, data: "" });
check((await eve.wait((m) => m.t === "error")).code === "no_chat", "nor takes it off");
ann.forget();
ann.send({ t: "group_avatar", nick: group.id, data: Buffer.from("not a picture").toString("base64") });
check((await ann.wait((m) => m.t === "error")).code === "bad_media", "what is not a JPEG is refused");
// ---- a crowd of newer lots ----
// A buyer's held lot and a seller's own stay in sight, whatever others list after them and wherever the player now is.
const fay = await player("Fay");
const gus = await player("Gus");
for (const x of [fay, gus]) await x.dark("agree");
await pay(fay, 100);
await pay(gus, 100);
s = await fay.dark("lot_post", { kind: "base", note: "за которую заплатили", price: 10, at: here(3, 4) });
const held = s.lots.find((l) => l.mine && l.note === "за которую заплатили").id;
await gus.dark("lot_buy", { id: held, price: 10 });
const crowd = [];
for (let i = 0; i < 13; i++) {
  const x = await player("Lot" + i);
  crowd.push(x);
  await x.dark("agree");
  await pay(x, 20);
  for (let j = 0; j < 5; j++) await x.dark("lot_post", { kind: "base", note: "толпа " + i + "." + j, price: 1 });
}
s = await gus.dark("state");
const mine = s.lots.find((l) => l.id === held);
check(mine && mine.bought && mine.state === 1 && mine.x === 3 && mine.server === "play.example", "a held lot stays with its buyer after 65 newer lots");
check(s.lots.filter((l) => !l.bought && !l.mine).length === 60, "while others' open lots are cut at 60");
check(s.lots.filter((l) => !l.bought && !l.mine).every((l) => l.x === undefined && l.server === undefined), "with no place in them");
s = await gus.dark("state", { server: "other.example" });
check(s.lots.length >= 1 && s.lots.every((l) => l.bought) && s.lots.find((l) => l.id === held)?.x === 3,
  "on another server one's own deals are still there, and only those");
s = await fay.dark("state", { server: "other.example" });
check(s.lots.find((l) => l.id === held)?.mine === true, "for the seller too");
check(s.topup === true, "the seller's phone reads payments for Sulana");
s = await gus.dark("state", { server: { toString: 1 }, at: { server: { toString: 1 }, dim: { toString: 1 }, x: 1, y: 1, z: 1 } });
check(s.t === "dark" && s.lots.some((l) => l.id === held), "an object for a server is taken as no server, and breaks nothing");
for (const x of [fay, gus, ...crowd]) x.close();

for (const x of [ann, bob, cid, eve, boss]) x.close();
console.log(failures ? failures + " check(s) failed" : "all darknet checks passed");
process.exit(failures ? 1 : 0);
