// Bug reports: files, who may read them, limits, deletion.
// Run on a clean base: npx wrangler dev --port 8787 --persist-to <new folder>   then   node test/bugs.test.mjs
import assert from "node:assert/strict";

const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 6);
const pause = (ms = 300) => new Promise((r) => setTimeout(r, ms));

async function client(nick) {
  const ws = new WebSocket(URL_);
  const got = [];
  ws.onmessage = (e) => { if (typeof e.data === "string") got.push(JSON.parse(e.data)); };
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const c = {
    nick, got,
    send: (o) => ws.send(JSON.stringify(o)),
    async ask(o, ...types) {
      got.length = 0;
      c.send(o);
      for (let i = 0; i < 60; i++) {
        const found = got.find((m) => types.includes(m.t));
        if (found) return found;
        await pause(50);
      }
      throw new Error("no " + types + " for " + o.t + ", got " + JSON.stringify(got).slice(0, 400));
    },
    close: () => ws.close(),
  };
  c.send({ t: "hello", nick, token: "token-token-token-" + nick, v: 1, follow: [] });
  for (let i = 0; i < 40 && !got.some((m) => m.t === "welcome"); i++) await pause(50);
  c.welcome = got.find((m) => m.t === "welcome");
  assert.ok(c.welcome, nick + " got no welcome: " + JSON.stringify(got));
  return c;
}

const ann = await client("Ann" + run);
const bob = await client("Bob" + run);
const boss = await client("UZIK");
assert.equal(ann.welcome.bugs, true);

const jpeg = Buffer.from([0xff, 0xd8, 1, 2, 3]).toString("base64");
const clip = Buffer.from("UPV1" + "x".repeat(200)).toString("base64");
const text = "the map goes black when I zoom";

assert.equal((await ann.ask({ t: "bug", nonce: "a", text: "short" }, "bug_error")).code, "text");
assert.equal((await ann.ask({ t: "bug", nonce: "a", text, photo: clip }, "bug_error")).code, "file");
assert.equal((await ann.ask({ t: "bug", nonce: "a", text, parts: 1 }, "bug_error")).code, "file", "no parts sent yet");
assert.equal((await ann.ask({ t: "bug", nonce: "a", text, log: "x".repeat(60_001) }, "bug_error")).code, "log");

boss.got.length = 0;
const first = await ann.ask({ t: "bug", nonce: "p", text, photo: jpeg, log: "[INFO] fine", meta: "UPhone 2.4.0" }, "bug_ok");
assert.equal(first.bug.photo, true);
assert.equal(first.bug.log, true);
await pause();
assert.equal(boss.got.find((m) => m.t === "bug_new")?.bug.id, first.bug.id);

ann.send({ t: "feed_part", nonce: "v", i: 0, data: clip });
await pause(100);
const second = await ann.ask({ t: "bug", nonce: "v", text, parts: 1 }, "bug_ok");
assert.equal(second.bug.parts, 1);

// Files are for the writer and the author only.
for (const who of [ann, boss]) {
  assert.equal((await who.ask({ t: "bug_get", id: first.bug.id, what: "photo" }, "bug_file")).data, jpeg);
  assert.equal((await who.ask({ t: "bug_get", id: first.bug.id, what: "log" }, "bug_file")).text, "[INFO] fine");
  assert.equal((await who.ask({ t: "bug_get", id: second.bug.id, what: "video", i: 0 }, "bug_file")).data, clip);
}
for (const what of ["photo", "log", "video"]) {
  const no = await bob.ask({ t: "bug_get", id: first.bug.id, what }, "bug_file");
  assert.equal(no.data ?? no.text, undefined, "a stranger read the " + what);
}
assert.equal((await bob.ask({ t: "my_bugs" }, "bugs")).bugs.length, 0);
const all = await boss.ask({ t: "my_bugs" }, "bugs");
assert.equal(all.all, true);
assert.ok(all.bugs.some((b) => b.id === first.bug.id));

// Only the author answers; only the writer or the author deletes.
bob.send({ t: "bug_reply", id: first.bug.id, status: "declined", reply: "no" });
await pause();
assert.equal((await ann.ask({ t: "my_bugs" }, "bugs")).bugs.find((b) => b.id === first.bug.id).status, "new");
ann.got.length = 0;
await boss.ask({ t: "bug_reply", id: first.bug.id, status: "done", reply: "fixed" }, "bugs");
await pause();
assert.equal(ann.got.find((m) => m.t === "bug_update")?.bug.reply, "fixed");
assert.equal((await bob.ask({ t: "bug_delete", id: first.bug.id }, "bugs")).bugs.length, 0);
assert.equal((await ann.ask({ t: "my_bugs" }, "bugs")).bugs.length, 2, "a stranger deleted it");
assert.equal((await ann.ask({ t: "bug_delete", id: first.bug.id }, "bugs")).bugs.length, 1);
const gone = await boss.ask({ t: "bug_get", id: first.bug.id, what: "photo" }, "bug_file");
assert.equal(gone.data, undefined);

// Five a day, deleted ones counted.
for (let i = 0; i < 3; i++) await ann.ask({ t: "bug", nonce: "n" + i, text }, "bug_ok");
assert.equal((await ann.ask({ t: "bug", nonce: "n9", text }, "bug_error")).code, "limit");

for (const c of [ann, bob, boss]) c.close();
console.log("bugs: all passed");
