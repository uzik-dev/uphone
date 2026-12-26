// Who sees whom: a player sees only those they follow or are followed by; the seller sees everyone and their servers.
// Run on a clean base: npx wrangler dev --port 8787 --persist-to <new folder>   then   node test/view.test.mjs
import assert from "node:assert/strict";

const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 7);

async function client(nick, extra) {
  const ws = new WebSocket(URL_);
  const got = [];
  const sound = [];
  const now = {}; // the lists as they stand: kept when {@code got} is cleared, as unchanged ones are not sent again
  ws.binaryType = "arraybuffer";
  ws.onmessage = (e) => {
    if (typeof e.data !== "string") return sound.push(e.data);
    const m = JSON.parse(e.data);
    got.push(m);
    if (m.t === "welcome") Object.assign(now, { online: m.online, phones: m.phones.nicks });
    if (m.t === "online" || m.t === "phones") now[m.t] = m.nicks;
  };
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const c = {
    nick, got, sound, now,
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
const online = (c) => [...c.now.online].sort();
const phones = (c) => [...c.now.phones].sort();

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

// A phone from before 2.4.0 puts all it is told on its screens: being added by a stranger shows it nobody.
const D = "vd" + run;
const d = await client(D, {});
c.send({ t: "view", follow: [D], where: "two.example" });
await pause();
assert.ok(online(c).includes(D));
assert.deepEqual(online(d), [D]);

// A call from a stranger still reaches it, with the caller online before the invite and for as long as they talk.
d.got.length = 0;
c.send({ t: "call", to: D, op: "invite" });
await pause();
const heard = d.got.map((m) => m.t).filter((t) => t === "online" || t === "call");
assert.deepEqual(heard, ["online", "call"]);
assert.deepEqual(online(d), [C, D].sort());
d.send({ t: "call", to: C, op: "accept" });
await pause();
assert.deepEqual(online(d), [C, D].sort());
d.send({ t: "call", to: C, op: "end" });
await pause();

// A new chat shows its other side to the older phone.
b.send({ t: "open_dm", nick: D });
await pause();
assert.ok(online(d).includes(B));

// A hidden status: gone from the lists of all but those let in.
const E = "ve" + run, F = "vf" + run;
const e = await client(E, { follow: [F] });
const f = await client(F, { follow: [E] });
e.send({ t: "open_dm", nick: F });
await pause();
const chat = e.last("chat").chat.id;
e.send({ t: "send", chat, text: "hi", nonce: "n1" });
await pause();
assert.ok(online(f).includes(E));
e.send({ t: "presence", hide: true, allow: [] });
await pause();
assert.ok(!online(f).includes(E));
assert.equal(f.last("online").quiet, undefined);
assert.ok(!online(s).includes(E), "the seller is no exception");
assert.equal(s.last("online").where[E.toLowerCase()], undefined);
f.send({ t: "seen_get", nick: E });
await pause();
assert.deepEqual(f.last("seen"), { t: "seen", nick: E, recent: true });

// The phone in a hidden player's hand is told to nobody elsewhere, but to who stands on the same server.
e.send({ t: "view", follow: [F], where: "hide.example" });
e.send({ t: "phone", on: true, m: 0, c: 0 });
await pause();
assert.ok(!phones(f).includes(E));
assert.ok(!phones(s).includes(E));
f.send({ t: "view", follow: [E], where: "hide.example" });
await pause();
assert.ok(phones(f).includes(E));
assert.ok(!online(f).includes(E));
f.send({ t: "view", follow: [E] });
await pause();
assert.ok(!phones(f).includes(E));

// Ringing a hidden player does not reveal them.
f.got.length = 0;
f.send({ t: "call", to: E, op: "invite" });
await pause();
assert.equal(e.last("call").op, "invite");
assert.ok(!online(f).includes(E));
assert.ok(online(e).includes(F));
// Answering does, to the other side of the call alone, and before it hears of the answer.
f.got.length = 0;
e.send({ t: "call", to: F, op: "accept" });
await pause();
assert.deepEqual(f.got.map((m) => m.t).filter((t) => t === "online" || t === "call"), ["online", "call"]);
assert.ok(online(f).includes(E));
assert.ok(online(e).includes(F));
assert.ok(!online(s).includes(E));
e.send({ t: "call", to: F, op: "end" });
await pause();
assert.ok(!online(f).includes(E));
// Ringing somebody shows the hidden one to them, until the call is declined or over.
f.got.length = 0;
e.send({ t: "call", to: F, op: "invite" });
await pause();
assert.deepEqual(f.got.map((m) => m.t).filter((t) => t === "online" || t === "call"), ["online", "call"]);
assert.ok(online(f).includes(E));
assert.ok(!online(s).includes(E));
f.send({ t: "call", to: E, op: "decline" });
await pause();
assert.ok(!online(f).includes(E));
e.send({ t: "call", to: F, op: "invite" });
await pause();
f.send({ t: "call", to: E, op: "accept" });
await pause();
assert.ok(online(f).includes(E));
assert.ok(online(e).includes(F));
f.send({ t: "call", to: E, op: "end" });
await pause();
assert.ok(!online(f).includes(E));
assert.ok([f, s].every((x) => x.got.every((m) => !("quiet" in m))));
e.send({ t: "presence", hide: true, allow: [F] });
await pause();
assert.ok(online(f).includes(E));
f.send({ t: "seen_get", nick: E });
await pause();
assert.equal(f.last("seen").online, true);

// Who has not written to you cannot ask when you were last here.
f.got.length = 0;
e.send({ t: "seen_get", nick: F });
await pause();
assert.equal(e.last("seen"), undefined);

// Read marks reach the other side once.
e.got.length = 0;
f.send({ t: "read", chat });
await pause();
assert.equal(e.last("reads").nick, F);
assert.ok(e.last("reads").id > 0);
e.got.length = 0;
f.send({ t: "read", chat });
await pause();
assert.equal(e.last("reads"), undefined);
e.send({ t: "presence", hide: false });
e.close();
await pause();
f.send({ t: "seen_get", nick: E });
await pause();
assert.ok(f.last("seen").at > 0);

for (const x of [a, b, c, d, f, s]) x.close();
console.log("view: ok");
process.exit(0);
