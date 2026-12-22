// Checks what batch E added to a running relay (default: wrangler dev on 8787): posts without a photo, gifts, the limits per
// address, loops (short videos), crack level 4 and the prices of the new paired charms.
// Run: npx wrangler dev --local --port 8787 --persist-to <a new folder>   then   node test/batchE.test.mjs [ws://127.0.0.1:8787/ws]
// Needs a relay whose "UZIK" is free or has the key used here, such as a fresh local one.
const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 7);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const b64 = (bytes) => Buffer.from(bytes).toString("base64");
const JPEG = b64([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3, 4]);
/** A video as the phone makes it: "UPV1", then whatever; the relay only looks at the start. */
const clip = (size) => new Uint8Array(size).map((_, i) => (i < 4 ? [0x55, 0x50, 0x56, 0x31][i] : i % 251));

// The relay shows a player only those they follow or are followed by: here each follows everyone before them.
const met = [];
const everyone = (nick) => (met.push(nick), met.slice(-300));

function client(nick, token, { ip, ...extra } = {}) {
  const ws = new WebSocket(URL_, ip ? { headers: { "CF-Connecting-IP": ip } } : undefined);
  const inbox = [];
  const waiters = [];
  const sent = [];
  let closed = null;
  ws.onmessage = (e) => {
    if (typeof e.data !== "string") return;
    const m = JSON.parse(e.data);
    const w = waiters.find((x) => x.pred(m));
    if (w) { waiters.splice(waiters.indexOf(w), 1); w.resolve(m); } else inbox.push(m);
  };
  ws.onclose = (e) => { closed = e.code; };
  const open = new Promise((res, rej) => { ws.onopen = res; ws.onerror = () => rej(new Error("refused")); });
  return {
    nick,
    get closed() { return closed; },
    async connect() { await open; await this.send({ t: "hello", nick, token, v: 1, requests: true, dark: true, wear: true, plain: true, follow: everyone(nick), ...extra }); return this.wait((m) => m.t === "welcome" || m.t === "error"); },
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
      await sleep(120);
      this.forget();
      await this.send(obj);
      return this.wait((x) => types.includes(x.t));
    },
    /** At once, however many were sent: for the tests of the relay's own limits. */
    raw(obj) { ws.send(JSON.stringify(obj)); },
    forget() { inbox.length = 0; },
    close() { ws.close(); },
  };
}

let failures = 0;
function check(cond, what) {
  console.log((cond ? "ok   " : "FAIL ") + what);
  if (!cond) failures++;
}
const player = async (name, extra) => {
  const c = client(name + "_" + run, "token-of-" + name + "-" + run + "-xxxxxxxx", extra);
  c.welcome = await c.connect();
  return c;
};

const boss = client("UZIK", "token-of-the-seller-xxxxxxxx");
const hello = await boss.connect();
if (hello.t !== "welcome") throw new Error("UZIK is taken on this relay: start a fresh one");
check(hello.plain === true && hello.loops === true && hello.gifts === true, "the welcome tells what this relay can do");
check(hello.shop.h23 === 200 && hello.shop.h24 === 200 && hello.shop.h25 === 200 && hello.shop.h26 === 200,
  "the four new paired charms cost 200, like the hearts (h23..h26)");
check(hello.shop.h22 === undefined && hello.shop.h20 === 200, "h22, the charm with one's own picture, has no fixed price");

// ---- the crack level ----
const ann = await player("Ann");
const bob = await player("Bob");
const cat = await player("Cat");
await ann.send({ t: "phone", on: true, x: 4 });
const phones = await bob.wait((m) => m.t === "phones" && m.kits?.[ann.nick.toLowerCase()]?.x === 4);
check(!!phones, "a phone with the fourth level of cracks is shown to the others as it is");
await ann.send({ t: "phone", on: true, x: 5 });
const none = await bob.wait((m) => m.t === "phones" && m.kits?.[ann.nick.toLowerCase()] === undefined && m.nicks.includes(ann.nick));
check(!!none, "a fifth level is not a level");

// ---- posts without a photo ----
const old = await player("Old", { plain: false });
let r = await ann.ask({ t: "feed_post", text: "just words", nonce: "p1" }, "feed_posted", "feed_error");
check(r.t === "feed_posted" && r.post.photo === "" && r.post.w === 0 && r.post.video === 0 && r.post.text === "just words", "a post of words only is made");
r = await ann.ask({ t: "feed_post", text: "   ", nonce: "p2" }, "feed_posted", "feed_error");
check(r.t === "feed_error" && r.code === "bad_post", "a post with neither photo nor words is not made");
r = await ann.ask({ t: "feed_post", text: "", data: "", nonce: "p3" }, "feed_posted", "feed_error");
check(r.t === "feed_error" && r.code === "bad_post", "an empty photo and no words is not a post either");
r = await ann.ask({ t: "feed_post", text: "x", data: 5, nonce: "p4" }, "feed_posted", "feed_error");
check(r.t === "feed_error" && r.code === "bad_post", "a photo that is not text is refused");
r = await ann.ask({ t: "feed_post", text: "with photo", data: JPEG, w: 10, h: 10, nonce: "p5" }, "feed_posted", "feed_error");
check(r.t === "feed_posted" && r.post.photo.startsWith("f-"), "a post with a photo still works");
const bare = (await bob.ask({ t: "feed" }, "feed")).posts.filter((p) => p.from === ann.nick);
check(bare.length === 2 && bare.some((p) => p.photo === "" && p.text === "just words"), "a phone that can show them is sent the post of words");
const bareId = bare.find((p) => p.photo === "").id;
const oldOnes = (await old.ask({ t: "feed" }, "feed")).posts.filter((p) => p.from === ann.nick);
check(oldOnes.length === 1 && oldOnes[0].photo !== "", "an older phone is sent only the posts with photos");
await bob.send({ t: "feed_comment", id: bareId, text: "hi" });
const talk = await bob.wait((m) => m.t === "feed_comments");
check(talk.list.length === 1, "a post of words takes comments");
old.close();

// ---- gifts ----
const rec = await player("Rec");
const blocker = await player("Blk");
await blocker.send({ t: "blocks", nicks: [ann.nick] });
await sleep(200);
r = await ann.ask({ t: "buy", item: "h23", gift: rec.nick }, "orders", "shop_error", "error");
check(r.t === "orders" && r.orders.length === 1 && r.orders[0].gift === rec.nick && r.orders[0].item === "h23" && r.orders[0].nick === ann.nick,
  "a gift is an order of the buyer that names the one who gets it");
await sleep(150);
await boss.send({ t: "paid", from: ann.nick, item: "h23", sum: 200 });
const got = await rec.wait((m) => m.t === "owned" && m.items.includes("h23"));
check(got.fresh === "h23", "after the payment the gift goes to the one it names");
const told = await rec.wait((m) => m.t === "gift");
check(told.from === ann.nick && told.item === "h23", "who gets it is told from whom");
const sentTo = await ann.wait((m) => m.t === "gift_sent");
check(sentTo.to === rec.nick, "the buyer is told it went");
r = await ann.ask({ t: "hello", nick: ann.nick, token: "token-of-Ann-" + run + "-xxxxxxxx", v: 1, wear: true, plain: true }, "welcome");
check(!r.owned.includes("h23") && r.orders.length === 0, "the buyer has not got it, and the order is gone");
r = await rec.ask({ t: "hello", nick: rec.nick, token: "token-of-Rec-" + run + "-xxxxxxxx", v: 1, wear: true, plain: true }, "welcome");
check(r.owned.includes("h23"), "and the one it was for has it");

const gift = async (who, extra) => (await who.ask({ t: "buy", ...extra }, "orders", "shop_error", "error"));
check((await gift(ann, { item: "h23", gift: rec.nick })).code === "gift_has", "a gift of what they have is refused");
check((await gift(ann, { item: "h24", gift: "Nobody_" + run })).code === "gift_to", "a gift to a name nobody has is refused");
check((await gift(blocker, { item: "h24", gift: ann.nick })).code === "gift_to", "nor to whom the buyer blocked");
check((await gift(ann, { item: "h24", gift: blocker.nick })).code === "gift_to", "nor to one who blocked the buyer");
check((await gift(ann, { item: "h24", gift: 5 })).code === "gift_to", "nor to a number");
check((await gift(ann, { item: "n11111111", gift: bob.nick })).code === "gift_item", "a phone number is not a gift");
check((await gift(ann, { item: "c23", gift: bob.nick })).code === "gift_item", "nor a picture of one's own");
check((await gift(ann, { item: "c24", gift: bob.nick })).code === "gift_item", "nor what only the seller wears");
check((await gift(ann, { item: "m12345678", gift: bob.nick })).code === "gift_item", "nor a number on sale by a player");
check((await gift(ann, { item: "h3", gift: ann.nick })).t === "orders", "a gift to oneself is a plain purchase");
r = await gift(ann, { item: "h24", gift: bob.nick });
check(r.t === "orders" && r.orders.some((o) => o.item === "h24" && o.gift === bob.nick), "a gift to another goes through");
r = await gift(ann, { item: "h24" });
check(r.t === "orders" && r.orders.some((o) => o.item === "h24" && !o.gift), "buying the same for oneself ends the gift order");
for (const i of [5, 6, 7, 8, 9, 10]) r = await gift(ann, { item: "h" + i, gift: bob.nick });
check(r.code === "gift_many", "only a few gifts wait for money at a time");
await boss.send({ t: "paid", from: ann.nick, item: "h6", sum: 50 }); // too little
await sleep(200);
const bobsOwn = await bob.ask({ t: "hello", nick: bob.nick, token: "token-of-Bob-" + run + "-xxxxxxxx", v: 1, wear: true, plain: true }, "welcome");
check(!bobsOwn.owned.includes("h6"), "too little money gives no gift");
await boss.send({ t: "grant", nick: ann.nick, item: "h6" });
const granted = await bob.wait((m) => m.t === "owned" && m.items.includes("h6"));
check(!!granted, "the seller's hand-over of a gift goes to the one it names");

// ---- loops ----
const parts = [clip(300_000), clip(300_000), clip(250_000)];
const post = async (who, nonce, items, text = "my loop", count = items.length) => {
  for (let i = 0; i < items.length; i++) await who.send({ t: "feed_part", nonce, i, data: b64(items[i]) });
  return who.ask({ t: "loop_post", nonce, parts: count, text }, "loop_posted", "loop_error");
};
const lp = await post(ann, "L1", parts);
check(lp.t === "loop_posted" && lp.loop.parts === 3 && lp.loop.text === "my loop", "a loop is posted from its parts");
const first = lp.loop.id;
r = await bob.ask({ t: "loop_list" }, "loops");
check(r.list.some((l) => l.id === first && l.from === ann.nick && l.likes === 0), "everyone sees it in the list");
const fetched = await bob.ask({ t: "media", id: "f-l" + first + ".1" }, "media");
check(fetched.data === b64(parts[1]), "its parts are fetched one by one");
check((await bob.ask({ t: "media", id: "f-l" + first + ".7" }, "media")).data === undefined, "a part it has not got is not there");
r = await bob.ask({ t: "loop_like", id: first, on: true }, "loop_like", "loop_error");
check(r.likes === 1 && r.liked === true, "a loop can be liked");
r = await bob.ask({ t: "loop_like", id: first, on: false }, "loop_like");
check(r.likes === 0 && r.liked === false, "and the like taken back");
r = await post(ann, "L2", [clip(100)], "bad", 2);
check(r.t === "loop_error" && r.code === "failed", "a loop with a part missing is not posted");
r = await post(ann, "L3", [new Uint8Array(500).fill(7)]);
check(r.t === "loop_error" && r.code === "bad_video", "what is not a clip is not posted");
r = await bob.ask({ t: "loop_post", nonce: "none", parts: 9 }, "loop_error");
check(r.code === "bad_video", "at most four parts");
const bp = await post(bob, "B1", [clip(2000)], "second");
check(bp.t === "loop_posted", "another player posts too");
const second = bp.loop.id;
r = await cat.ask({ t: "loop_delete", id: first }, "loop_error", "loop_gone");
check(r.t === "loop_error" && r.code === "not_yours", "a stranger cannot delete it");
await blocker.send({ t: "blocks", nicks: [bob.nick] });
await sleep(200);
r = await blocker.ask({ t: "loop_list" }, "loops");
check(r.list.some((l) => l.from === ann.nick) && !r.list.some((l) => l.from === bob.nick), "a loop of one who is blocked is left out");
r = await blocker.ask({ t: "media", id: "f-l" + second + ".0" }, "media");
check(r.data === undefined, "and so are its parts");
r = await post(ann, "L4", [clip(100)]);
check(r.t === "loop_posted", "a second loop of one player within the hour is let through");
r = await post(ann, "L4b", [clip(100)]);
check(r.t === "loop_posted", "so is the third");
r = await post(ann, "L5", [clip(100)]);
check(r.t === "loop_error" && r.code === "limit", "the fourth within the hour is not");
await ann.send({ t: "loop_delete", id: first });
const gone = await cat.wait((m) => m.t === "loop_gone" && m.id === first);
check(!!gone, "the author deletes their loop, and everyone is told");
r = await cat.ask({ t: "media", id: "f-l" + first + ".0" }, "media");
check(r.data === undefined, "its parts go with it");
await boss.send({ t: "loop_delete", id: second });
check(!!(await bob.wait((m) => m.t === "loop_gone" && m.id === second)), "the seller deletes any loop");

// ---- likes of one player are limited over an hour ----
const lena = await player("Lena");
await lena.send({ t: "feed_post", text: "likes", nonce: "k" });
const target = (await lena.wait((m) => m.t === "feed_posted")).post.id;
lena.forget();
// The relay's own count is 60 frames in ten seconds: stay under it, and the hour's count is what stops the 201st.
for (let i = 0; i < 210; i++) {
  lena.raw({ t: "feed_like", id: target, on: i % 2 === 0 });
  if (i % 50 === 49) await sleep(10_500);
}
const slow = await lena.wait((m) => m.t === "feed_error" && m.code === "slow_down", 3000).catch(() => null);
check(!!slow, "more than 200 likes in an hour are refused");

// ---- addresses ----
const spy = "198.51.100." + (1 + Math.floor(Math.random() * 250));
const mine = [];
for (let i = 0; i < 5; i++) {
  const c = client("Ip" + i + "_" + run, "token-of-ip" + i + "-" + run + "-xxxxxxxx", { ip: spy });
  mine.push(c);
  const w = await c.connect();
  check(w.t === "welcome", "new name " + (i + 1) + " from one address is let in");
}
const sixth = client("IpX_" + run, "token-of-ipx-" + run + "-xxxxxxxx", { ip: spy });
r = await sixth.connect();
check(r.t === "error" && r.code === "too_many_nicks", "the sixth new name within the hour from one address is not");
await sleep(300);
check(sixth.closed === 4002, "and its connection is closed");
const again = client(mine[0].nick, "token-of-ip0-" + run + "-xxxxxxxx", { ip: spy });
r = await again.connect();
check(r.t === "welcome", "a name that exists comes in from that address as ever");
const elsewhere = client("IpY_" + run, "token-of-ipy-" + run + "-xxxxxxxx", { ip: "192.0.2." + (1 + Math.floor(Math.random() * 250)) });
check((await elsewhere.connect()).t === "welcome", "another address makes new names freely");
for (const c of [...mine, sixth, again, elsewhere]) c.close();

const flood = "203.0.113." + (1 + Math.floor(Math.random() * 250));
let opened = 0, refused = 0;
const held = [];
for (let i = 0; i < 40; i++) {
  const ws = new WebSocket(URL_, { headers: { "CF-Connecting-IP": flood } });
  try {
    await new Promise((res, rej) => { ws.onopen = res; ws.onerror = () => rej(new Error("refused")); });
    opened++;
    held.push(ws);
  } catch {
    refused++;
  }
}
check(opened === 30 && refused === 10, "30 connections a minute from one address, then they are refused (" + opened + "/" + refused + ")");
for (const ws of held) ws.close();
const free = new WebSocket(URL_);
check(await new Promise((res) => { free.onopen = () => res(true); free.onerror = () => res(false); }), "a connection with no address (a local run) is never counted");
free.close();

for (const c of [boss, ann, bob, cat, rec, blocker, lena]) c.close();
console.log(failures ? failures + " check(s) failed" : "all batch E checks passed");
process.exit(failures ? 1 : 0);
