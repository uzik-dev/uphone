// Checks the skins app of a running relay: hearts, one-time review codes, the artist's rights.
// Run: npx wrangler dev --port 8787   then   node test/skins.test.mjs [ws://127.0.0.1:8787/ws]
// Needs a relay whose "UZIK" is not taken by another key, such as a fresh local one.
import { readFileSync } from "node:fs";
import { WORKS } from "../src/skins.js";
const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const run = Math.random().toString(36).slice(2, 7);

async function client(nick, token) {
  const ws = new WebSocket(URL_);
  const inbox = [], waiting = [];
  ws.onmessage = (e) => {
    if (typeof e.data !== "string") return;
    const m = JSON.parse(e.data);
    const i = waiting.findIndex((w) => w.pred(m));
    if (i >= 0) waiting.splice(i, 1)[0].resolve(m); else inbox.push(m);
  };
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const ask = (obj, types = ["skins", "skins_error", "skin_code"]) => {
    inbox.length = 0;
    ws.send(JSON.stringify(obj));
    return new Promise((resolve, reject) => {
      const pred = (m) => types.includes(m.t);
      waiting.push({ pred, resolve });
      setTimeout(() => reject(new Error(nick + " timed out on " + obj.t)), 4000);
    });
  };
  const hi = await ask({ t: "hello", nick, token, v: 1 }, ["welcome", "error"]);
  if (hi.t !== "welcome") throw new Error("login of " + nick + ": " + JSON.stringify(hi));
  return { ask, close: () => ws.close() };
}

let failures = 0;
const check = (cond, what) => { console.log((cond ? "ok   " : "FAIL ") + what); if (!cond) failures++; };

const artist = await client("UZIK", "uzik-test-token-0123456789abcdef");
const buyer = await client("buyer_" + run, "buyer-token-0123456789abcdef" + run);
const other = await client("other_" + run, "other-token-0123456789abcdef" + run);
const work = "demo_cosmo";

let s = await buyer.ask({ t: "skin_like", work });
check(s.likes[work] === 1 && s.mine.includes(work) && s.artist === false, "a heart is counted and remembered");
s = await other.ask({ t: "skin_like", work });
check(s.likes[work] === 2, "two players, two hearts");
s = await buyer.ask({ t: "skin_like", work });
check(s.likes[work] === 1 && !s.mine.includes(work), "a second tap takes it back");
check((await buyer.ask({ t: "skin_like", work: "../x" })).code === "bad_work", "a bad id is refused");
check((await buyer.ask({ t: "skin_like", work: "invented_" + run })).code === "bad_work", "a work that does not exist is refused");
const listed = JSON.parse(readFileSync(new URL("../../src/main/resources/assets/uphone/skins.json", import.meta.url), "utf8")).works.map((w) => w.id);
check(listed.length === WORKS.size && listed.every((id) => WORKS.has(id)), "the relay knows the same works as the mod");

check((await buyer.ask({ t: "skin_code", work })).code === "not_artist", "only the artist makes codes");
check((await buyer.ask({ t: "skin_state", orders: "open" })).code === "not_artist", "only the artist sets the notice");
check((await buyer.ask({ t: "skin_review", work, code: "AAAAAAAA", text: "Great skin" })).code === "bad_code", "a made up code is refused");

const code = (await artist.ask({ t: "skin_code", work })).code;
check(/^[A-Z2-9]{8}$/.test(code), "the artist gets a code");
check((await other.ask({ t: "skin_review", work: "demo_elf", code, text: "Great skin" })).code === "bad_code", "a code is for its own work");
s = await buyer.ask({ t: "skin_review", work, code: code.toLowerCase(), text: "Great skin" });
const review = s.reviews?.find((r) => r.work === work);
check(review && review.nick === "buyer_" + run && review.text === "Great skin", "the buyer's review is kept");
check(s.reviewed === work, "a taken review is said apart");
check((await other.ask({ t: "skin_review", work, code, text: "Me too" })).code === "bad_code", "a code works once");
check((await other.ask({ t: "skin_review", work, code: { toString: 1 }, text: "Me too" })).code === "bad_code", "a code that is not a text is refused");
for (let i = 0; i < 61; i++) {
  await new Promise((r) => setTimeout(r, 500)); // under the relay's limit of frames in ten seconds
  s = await buyer.ask({ t: "skin_like", work: "demo_bow" });
}
check(s.code === "slow_down", "hearts given and taken back are slowed");

s = await artist.ask({ t: "skin_state", orders: "open", queue: 2 });
check(s.orders === "open" && s.queue === 2 && s.artist === true, "the artist sets orders and the queue");
s = await artist.ask({ t: "skin_review_delete", id: review.id });
check(!s.reviews.some((r) => r.id === review.id), "the artist removes a review");

let last;
for (let i = 0; i < 11; i++) last = await other.ask({ t: "skin_review", work, code: "BBBBBBBB", text: "guess" });
check(last.code === "slow_down", "guessing codes is slowed");

const julia = await client("JuliaLiver", "julia-test-token-0123456789abcdef");
check((await julia.ask({ t: "skins_get" })).artist === true, "the nick in wrangler.toml is the artist");
check(/^[A-Z2-9]{8}$/.test((await julia.ask({ t: "skin_code", work })).code ?? ""), "and makes review codes");
julia.close();
for (const c of [artist, buyer, other]) c.close();
console.log(failures ? failures + " failed" : "all passed");
process.exit(failures ? 1 : 0);
