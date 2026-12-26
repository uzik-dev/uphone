// Tik-Tak (comments, views, profiles, following, complaints) and batched sound frames.
// Run on a clean base: npx wrangler dev --port 8787 --persist-to <new folder>   then   node test/tiktak.test.mjs
import assert from "node:assert/strict";

const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 6);
const pause = (ms = 300) => new Promise((r) => setTimeout(r, ms));

async function client(nick, extra) {
  const ws = new WebSocket(URL_);
  const got = [];
  const sound = [];
  ws.binaryType = "arraybuffer";
  ws.onmessage = (e) => { if (typeof e.data === "string") got.push(JSON.parse(e.data)); else sound.push(new Uint8Array(e.data)); };
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const c = {
    nick, got, sound,
    raw: (bytes) => ws.send(new Uint8Array(bytes)),
    send: (o) => ws.send(JSON.stringify(o)),
    async ask(o, ...types) {
      got.length = 0;
      c.send(o);
      for (let i = 0; i < 40; i++) {
        const found = got.find((m) => types.includes(m.t));
        if (found) return found;
        await pause(50);
      }
      throw new Error("no " + types + " for " + JSON.stringify(o) + ", got " + JSON.stringify(got));
    },
    close: () => ws.close(),
  };
  c.send({ t: "hello", nick, token: "token-token-token-" + nick, v: 1, ...extra });
  for (let i = 0; i < 40 && !got.some((m) => m.t === "welcome"); i++) await pause(50);
  c.welcome = got.find((m) => m.t === "welcome");
  assert.ok(c.welcome, nick + " got no welcome: " + JSON.stringify(got));
  return c;
}

const CLIP = Buffer.from("UPV1" + "x".repeat(200)).toString("base64");
async function post(who, nonce, text) {
  who.send({ t: "feed_part", nonce, i: 0, data: CLIP });
  await pause(100);
  return who.ask({ t: "loop_post", nonce, parts: 1, text }, "loop_posted", "loop_error");
}

const ann = await client("Ann" + run, { follow: [] });
const bob = await client("Bob" + run, { follow: [] });
const cat = await client("Cat" + run, { follow: [] });
const boss = await client("UZIK", { follow: [] });
assert.equal(ann.welcome.loops2, true);
assert.equal(ann.welcome.batch, true);

const made = await post(ann, "n1", "first");
assert.equal(made.t, "loop_posted", JSON.stringify(made));
const id = made.loop.id;

// Views: a number only, one's own do not count, a repeated id in one frame counts once.
ann.send({ t: "loop_seen", ids: [id] });
bob.send({ t: "loop_seen", ids: [id, id, "x", -1] });
await pause();
bob.send({ t: "loop_seen", ids: [id] }); // the same video again within the hour
await pause();
let row = (await bob.ask({ t: "loop_list" }, "loops")).list.find((l) => l.id === id);
assert.equal(row.views, 1);
assert.equal(row.comments, 0);

// Comments.
let r = await bob.ask({ t: "loop_comment", id, text: "nice §c one" }, "loop_comments", "loop_error");
assert.equal(r.list.length, 1);
const bobs = r.list[0].id;
r = await cat.ask({ t: "loop_comment_delete", id: bobs }, "loop_error", "loop_comments");
assert.equal(r.code, "not_yours");
r = await cat.ask({ t: "loop_comment", id, text: "cat was here" }, "loop_comments");
assert.equal(r.list.length, 2);
const cats = r.list[1].id;
r = await ann.ask({ t: "loop_comment_delete", id: cats }, "loop_comments"); // the clip's author may
assert.equal(r.list.length, 1);
r = await bob.ask({ t: "loop_comment_delete", id: bobs }, "loop_comments"); // one's own
assert.equal(r.list.length, 0);
await bob.ask({ t: "loop_comment", id, text: "again" }, "loop_comments");

// Following and the profile.
r = await bob.ask({ t: "loop_follow", nick: ann.nick, on: true }, "loop_follow", "loop_error");
assert.equal(r.followers, 1);
r = await bob.ask({ t: "loop_follow", nick: bob.nick, on: true }, "loop_follow", "loop_error");
assert.equal(r.t, "loop_error");
r = await bob.ask({ t: "loop_follow", nick: "nobody_" + run, on: true }, "loop_follow", "loop_error");
assert.equal(r.t, "loop_error");
r = await bob.ask({ t: "loop_profile", nick: ann.nick }, "loop_profile");
assert.deepEqual(r.stats, { clips: 1, views: 1, likes: 0, comments: 1, followers: 1 });
assert.equal(r.following, true);
assert.equal(r.list.length, 1);
r = await ann.ask({ t: "loop_profile" }, "loop_profile"); // no nick: one's own
assert.equal(r.nick, ann.nick);
r = await bob.ask({ t: "loop_list", following: true }, "loops");
assert.ok(r.following && r.list.every((l) => l.from === ann.nick) && r.list.length === 1);
r = await cat.ask({ t: "loop_list", following: true }, "loops");
assert.equal(r.list.length, 0);

// Complaints: the reporter stops seeing it, only the seller is shown the list, and may keep it.
r = await cat.ask({ t: "loop_report", id }, "loop_reported", "loop_error");
assert.equal(r.id, id);
assert.ok(!(await cat.ask({ t: "loop_list" }, "loops")).list.some((l) => l.id === id));
assert.ok((await bob.ask({ t: "loop_list" }, "loops")).list.some((l) => l.id === id));
r = await bob.ask({ t: "loop_reports" }, "loop_reports", "loop_error");
assert.equal(r.code, "not_yours");
r = await boss.ask({ t: "loop_reports" }, "loop_reports");
assert.equal(r.clips.find((c) => c.id === id).reports, 1);
r = await boss.ask({ t: "loop_dismiss", id }, "loop_reports");
assert.ok(!r.clips.some((c) => c.id === id));
assert.ok((await cat.ask({ t: "loop_list" }, "loops")).list.some((l) => l.id === id));

// Deleting one's video takes its comments along.
r = await ann.ask({ t: "loop_delete", id }, "loop_gone", "loop_error");
assert.equal(r.t, "loop_gone");
r = await ann.ask({ t: "loop_profile" }, "loop_profile");
assert.deepEqual(r.stats, { clips: 0, views: 0, likes: 0, comments: 0, followers: 1 });

// ---- batched sound: listeners get the blocks one by one, as if the phone had sent them so ----
const frame = (kind, fill) => [kind, ...new Array(160).fill(fill)];
const batch = (...frames) => [8, ...frames.flatMap((f) => [f.length >> 8, f.length & 255, ...f])];

ann.send({ t: "music_to", nicks: [bob.nick] });
await pause();
bob.sound.length = 0;
ann.raw(batch(frame(4, 1), frame(4, 2), frame(4, 3)));
await pause();
assert.equal(bob.sound.length, 3, "three blocks of music");
assert.deepEqual(bob.sound.map((f) => [f[0], f[1], f.length]), [1, 2, 3].map(() => [5, ann.nick.length, 2 + ann.nick.length + 160]));
assert.deepEqual(bob.sound.map((f) => f.at(-1)), [1, 2, 3], "in order");

// Broken and nested batches carry nothing and close nothing.
bob.sound.length = 0;
ann.raw([8, 0, 200, 4, 1]);
ann.raw([8, 0, 0]);
ann.raw(batch(batch(frame(4, 9))));
ann.raw(frame(4, 7)); // a single block still goes through
await pause();
assert.equal(bob.sound.length, 1);

// A call: voice in a batch reaches the other end block by block.
ann.send({ t: "call", to: cat.nick, op: "invite" });
await pause();
cat.send({ t: "call", to: ann.nick, op: "accept" });
await pause();
cat.sound.length = 0;
ann.raw(batch(frame(1, 5), frame(1, 6)));
await pause();
assert.deepEqual(cat.sound.map((f) => [f[0], f.length, f.at(-1)]), [[1, 161, 5], [1, 161, 6]]);

// Tags, music by name, a duet, one video by its number, and the news at the next login.
const dan = await client("Dan" + run, { news: true });
const eve = await client("Eve" + run, { news: true });
assert.equal(dan.welcome.loops3, true);
assert.equal(dan.welcome.loopNews, undefined);
dan.send({ t: "feed_part", nonce: "n9", i: 0, data: CLIP });
await pause(100);
const tagged = await dan.ask({ t: "loop_post", nonce: "n9", parts: 1, text: "Мой #Дом and #base",
  track: { id: "abc123", title: "Song", artist: "Someone" } }, "loop_posted", "loop_error");
assert.equal(tagged.t, "loop_posted", JSON.stringify(tagged));
assert.deepEqual(tagged.loop.track, { id: "abc123", title: "Song", artist: "Someone" });
const tid = tagged.loop.id;
let found = await eve.ask({ t: "loop_list", tag: "дом" }, "loops");
assert.deepEqual([found.tag, found.list.map((l) => l.id)], ["дом", [tid]]);
assert.equal(found.list[0].track.id, "abc123");
assert.equal((await eve.ask({ t: "loop_list", tag: "до" }, "loops")).list.length, 0, "a whole tag only");
assert.equal((await eve.ask({ t: "loop_get", id: tid }, "loop_one", "loop_gone")).loop.from, dan.nick);
assert.equal((await eve.ask({ t: "loop_get", id: 999999 }, "loop_one", "loop_gone")).t, "loop_gone");

eve.send({ t: "feed_part", nonce: "n10", i: 0, data: CLIP });
await pause(100);
const duet = await eve.ask({ t: "loop_post", nonce: "n10", parts: 1, text: "", reply: tid, track: { id: "../x" } }, "loop_posted", "loop_error");
assert.deepEqual([duet.loop.reply, duet.loop.replyFrom, duet.loop.track], [tid, dan.nick, undefined]);

await eve.ask({ t: "loop_like", id: tid, on: true }, "loop_like");
await eve.ask({ t: "loop_like", id: tid, on: true }, "loop_like"); // counted once
await eve.ask({ t: "loop_comment", id: tid, text: "nice" }, "loop_comments");
await eve.ask({ t: "loop_follow", nick: dan.nick, on: true }, "loop_follow");
dan.close();
await pause();
const back = await client(dan.nick, { news: true });
assert.deepEqual(back.welcome.loopNews, { likes: 1, comments: 1, follows: 1 });
back.close();
await pause();
const again = await client(dan.nick, { news: true });
assert.equal(again.welcome.loopNews, undefined, "told once");
again.close();
eve.close();

for (const c of [ann, bob, cat, boss]) c.close();
console.log("tiktak ok");
