// Who sees whom: a player sees only those they follow or are followed by; the seller sees everyone and their servers.
// Run on a clean base: npx wrangler dev --port 8787 --persist-to <new folder>   then   node test/view.test.mjs
import assert from "node:assert/strict";

const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 7);

async function client(nick, extra) {
  const ws = new WebSocket(URL_);
  const got = [];
  const sound = [];
  ws.binaryType = "arraybuffer";
  ws.onmessage = (e) => { if (typeof e.data === "string") got.push(JSON.parse(e.data)); else sound.push(e.data); };
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const c = {
    nick, got, sound,
    raw: (bytes) => ws.send(new Uint8Array(bytes)),
    send: (o) => ws.send(JSON.stringify(o)),
    last: (t) => got.filter((m) => m.t === t).at(-1),
    close: () => ws.close(),
  };
  c.send({ t: "hello", nick, token: "token-token-token-" + nick, v: 1, ...extra });
  await pause();
  assert.ok(c.last("welcome"), nick + " got no welcome: " + JSON.stringify(got));
  return c;
}
const pause = () => new Promise((r) => setTimeout(r, 400));
const online = (c) => [...(c.last("online")?.nicks ?? c.last("welcome").online)].sort();
const phones = (c) => [...(c.last("phones")?.nicks ?? c.last("welcome").phones.nicks)].sort();

const A = "va" + run, B = "vb" + run, C = "vc" + run;
const a = await client(A, { follow: [], where: "one.example" });
const b = await client(B, { follow: [], where: "two.example" });
const c = await client(C, { follow: [], where: "two.example" });

// Strangers see only themselves.
assert.deepEqual(online(a), [A]);
assert.deepEqual(online(b), [B]);
assert.equal(a.last("online")?.where, undefined);
assert.equal(a.last("welcome").where, undefined);

// The seller sees everyone, and where they are.
const s = await client("UZIK", { follow: [], where: "neft.games" });
for (const n of [A, B, C, "UZIK"]) assert.ok(online(s).includes(n), "seller misses " + n);
assert.equal(s.last("welcome").where[B.toLowerCase()], "two.example");
assert.ok(!online(a).includes("UZIK"), "a stranger must not see the seller");

// A phone out is told only to those who see its owner.
b.send({ t: "phone", on: true, m: 0, c: 0 });
await pause();
assert.ok(phones(s).includes(B));
assert.ok(!phones(a).includes(B));

// Adding a contact shows them, and lets them see who added them (so that a call works), not the others.
a.got.length = 0;
a.send({ t: "view", follow: [B], where: "one.example" });
await pause();
assert.deepEqual(online(a), [A, B].sort());
assert.ok(phones(a).includes(B));
assert.ok(online(b).includes(A));
assert.ok(!online(c).includes(A) && !online(c).includes(B));

// Nothing is told twice.
a.got.length = 0;
a.send({ t: "view", follow: [B], where: "one.example" });
await pause();
assert.deepEqual(a.got.filter((m) => m.t === "online" || m.t === "phones"), []);

// Moving to another server reaches the seller only.
s.got.length = 0;
a.got.length = 0;
c.got.length = 0;
a.send({ t: "view", follow: [B], where: "three.example" });
await pause();
assert.equal(s.last("online").where[A.toLowerCase()], "three.example");
assert.equal(c.got.filter((m) => m.t === "online").length, 0);

// Music played aloud is not sent at all to a phone that does not want others' music.
a.send({ t: "music_to", nicks: [B, C], disc: -1 });
c.send({ t: "view", follow: [], where: "two.example", deaf: true });
await pause();
a.raw([4, 1, 2, 3, 4, 5]); // 4 marks a block of music
await pause();
assert.equal(b.sound.length, 1);
assert.equal(c.sound.length, 0);

for (const x of [a, b, c, s]) x.close();
console.log("view: ok");
process.exit(0);
