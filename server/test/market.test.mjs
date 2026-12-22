// Checks the marketplace of a running relay (default: wrangler dev on 8787).
// Run: npx wrangler dev --port 8787   then   node test/market.test.mjs [ws://127.0.0.1:8787/ws]
// Needs a relay whose "UZIK" is not taken by another key, such as a fresh local one. The end of an auction is checked
// only with HOUR_MS set to the length of an hour on a relay made shorter for the test, and the end of an unsold sale only
// with SALE_MS set to its length on such a relay (20000 or so: the other listings must outlive the other checks).
const URL_ = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const HOUR_MS = Number(process.env.HOUR_MS) || 0;
const SALE_MS = Number(process.env.SALE_MS) || 0;
const run = Math.random().toString(36).slice(2, 7);

// The relay shows a player only those they follow or are followed by: here each follows everyone before them.
const met = [];
const everyone = (nick) => (met.push(nick), met.slice(-300));

function client(nick, token) {
  const ws = new WebSocket(URL_);
  const inbox = [];
  const waiters = [];
  ws.onmessage = (e) => {
    if (typeof e.data !== "string") return;
    const m = JSON.parse(e.data);
    const w = waiters.find((x) => x.pred(m));
    if (w) { waiters.splice(waiters.indexOf(w), 1); w.resolve(m); } else inbox.push(m);
  };
  const open = new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  return {
    nick,
    async connect() { await open; this.send({ t: "hello", nick, token, v: 1, follow: everyone(nick) }); return this.wait((m) => m.t === "welcome" || m.t === "error"); },
    send(obj) { ws.send(JSON.stringify(obj)); },
    raw(text) { ws.send(text); },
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
    /** Sends a frame and waits for the answer of one of these types. */
    async ask(obj, ...types) {
      this.forget();
      this.send(obj);
      const m = await this.wait((x) => types.includes(x.t));
      // A refusal is followed by the listing as it stands: taken here, so that it does not answer the next question.
      if (m.t === "market_error" && m.id !== undefined) await this.wait((x) => x.t === "market_item", 300).catch(() => {});
      return m;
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

const make = (name) => client(name + "_" + run, "token-of-" + name + "-" + run + "-xxxxxxxx");
const a = make("Ann"), b = make("Bob"), c = make("Cid"), d = make("Dee"), e = make("Eve");
const boss = client("UZIK", "token-of-the-seller-xxxxxxxx");
const welcome = await a.connect();
check(welcome.t === "welcome" && welcome.market === true, "the relay says it has a marketplace");
for (const x of [b, c, d, e, boss]) await x.connect();

const post = (who, extra) => who.ask({ t: "market_post", title: "Sword", text: "sharp", price: 100, nonce: "n", ...extra },
  "market_posted", "market_error");
const list = (who, scope = "all") => who.ask({ t: "market", scope }, "market");
const has = (page, id) => page.items.some((x) => x.id === id);
const get = (who, id) => who.ask({ t: "market_get", id }, "market_item", "market_gone");
const name = (who, id, buyer) => who.ask({ t: "market_sold", id, buyer: buyer.nick }, "market_item", "market_error");
const answer = (who, id, yes) => who.ask({ t: "market_answer", id, yes }, "market_item", "market_gone", "market_error");
const quiet = (who, type) => who.wait((m) => m.t === type, 300).then(() => false, () => true);
const block = async (who, ...others) => {
  who.forget();
  who.send({ t: "blocks", nicks: others.map((x) => x.nick) });
  await who.wait((m) => m.t === "online");
};

// ---- listings ----
check((await post(a, { price: 1.5 })).code === "price", "a price must be whole");
check((await post(a, { price: -5 })).code === "price", "and positive");
check((await post(a, { title: "   " })).code === "title", "a title is needed");
check((await post(a, { hours: 2 })).code === "bad", "an auction runs 1, 6 or 24 hours");
const first = (await post(a, { title: "A§c\u202eB" + "x".repeat(60), text: "one\n\n\ntwo", item: "minecraft:diamond_sword", from: b.nick }))
  .item;
check(first.from === a.nick, "the seller is the connection, whatever the frame says");
check(first.title.length === 40 && !/[§\u202e]/.test(first.title), "the title is cut and cleaned");
check(first.text === "one\ntwo" && first.item === "minecraft:diamond_sword" && !first.auction, "text and item are kept");
check((await post(a, { item: "<bad>" })).item.item === "", "an item that is no id is dropped");
check(has(await list(b), first.id), "others see the listing");
check(has(await list(a, "mine"), first.id) && !has(await list(b, "mine"), first.id), "it is the seller's alone in \"mine\"");

// A second "t" must not move a frame to the marketplace's count.
a.forget();
a.raw('{"t":"market","t":"chats"}');
check(await a.wait((m) => m.t === "chats", 500).then(() => false, () => true), "a second type in the frame is ignored");

// ---- a sale and its review ----
check((await a.ask({ t: "market_review", id: first.id, stars: 5 }, "market_error")).code === "not_buyer", "no self-review");
check((await b.ask({ t: "market_review", id: first.id, stars: 5 }, "market_error")).code === "not_buyer", "no review before a deal");
check((await b.ask({ t: "market_sold", id: first.id, buyer: b.nick }, "market_error")).code === "not_yours", "only the seller closes a sale");
check((await a.ask({ t: "market_sold", id: first.id, buyer: a.nick }, "market_error")).code === "no_buyer", "not to oneself");
check((await a.ask({ t: "market_sold", id: first.id, buyer: "Nobody_" + run }, "market_error")).code === "no_buyer", "nor to a stranger");
a.send({ t: "market_news" });
b.send({ t: "market_news" });
await b.wait((m) => m.t === "market_news", 500).catch(() => {});
a.forget();
b.forget();
// Naming a buyer is only an offer.
a.send({ t: "market_sold", id: first.id, buyer: b.nick.toLowerCase() });
const offered = await a.wait((m) => m.t === "market_item" && m.item.id === first.id);
check(!offered.item.done && offered.item.buyer === "" && offered.item.offer === b.nick, "naming a buyer is only an offer");
const asked = await b.wait((m) => m.t === "market_news");
check(asked.items.some((x) => x.id === first.id && x.kind === "offer" && x.nick === a.nick && x.sum === 100), "the one named is asked");
check(has(await list(c), first.id) && (await get(c, first.id)).item.offer === "", "it stays open, and others see no name");
check(has(await list(b, "mine"), first.id), "the one named finds it in \"mine\"");
check((await b.ask({ t: "market_review", id: first.id, stars: 5 }, "market_error")).code === "not_buyer", "no review before the yes");
check((await answer(c, first.id, true)).code === "closed" && (await answer(a, first.id, true)).code === "closed",
  "only the one named answers");
b.forget();
await name(a, first.id, b);
check(await quiet(b, "market_news"), "naming the same one again tells them nothing");
a.forget();
const no = (await answer(b, first.id, false)).item;
check(!no.done && no.offer === "" && !has(await list(b, "mine"), first.id), "a no takes the offer back");
check((await a.wait((m) => m.t === "market_item" && m.item.id === first.id)).item.offer === "", "and the seller hears of it");
check((await answer(b, first.id, true)).code === "closed", "no yes after a no");
b.forget();
await name(a, first.id, b);
await b.wait((m) => m.t === "market_news" && m.items.some((x) => x.id === first.id && x.kind === "offer"));
a.forget();
const sold = await answer(b, first.id, true);
check(sold.item.done && sold.item.sold && sold.item.buyer === b.nick && sold.item.offer === "",
  "a yes closes the sale, with the buyer's own spelling");
const confirmed = await a.wait((m) => m.t === "market_news");
check(confirmed.items.some((x) => x.id === first.id && x.kind === "confirmed" && x.nick === b.nick && x.sum === 100),
  "the seller online is told");
check(!has(await list(c), first.id) && has(await list(b, "mine"), first.id), "a sold listing leaves the list, not the buyer's");
check((await c.ask({ t: "market_review", id: first.id, stars: 1 }, "market_error")).code === "not_buyer", "only the buyer reviews");
check((await b.ask({ t: "market_review", id: first.id, stars: 6 }, "market_error")).code === "bad", "one to five stars");
const reviewed = await b.ask({ t: "market_review", id: first.id, stars: 4, text: "fine" }, "market_item");
check(reviewed.item.review.stars === 4 && reviewed.item.reviews === 1 && reviewed.item.rating === 4, "the review counts");
check((await b.ask({ t: "market_review", id: first.id, stars: 5 }, "market_error")).code === "reviewed", "once per deal");
const page = await c.ask({ t: "market_seller", nick: a.nick }, "market_seller");
check(page.reviews === 1 && page.rating === 4 && page.list[0].from === b.nick, "the seller's page lists it");

// Of a third one whom the viewer blocked, or who blocked the viewer, nothing is shown.
await block(d, b);
let blind = (await get(d, first.id)).item;
check(blind.done && blind.sold && blind.buyer === "" && blind.review === undefined, "no nick and no review of one they blocked");
await block(d);
await block(b, d);
blind = (await get(d, first.id)).item;
check(blind.buyer === "" && blind.review === undefined, "nor of one who blocked them");
await block(b);
check((await get(d, first.id)).item.review.stars === 4, "all of it is back once nobody is blocked");

await a.ask({ t: "market_delete", id: first.id }, "market_gone");
check(!has(await list(a, "mine"), first.id) && has(await list(b, "mine"), first.id), "a deleted deal stays with its buyer");
check((await c.ask({ t: "market_review_delete", id: first.id }, "market_error")).code === "not_seller", "a player cannot delete a review");
await boss.ask({ t: "market_review_delete", id: first.id }, "market_review_gone");
check((await c.ask({ t: "market_seller", nick: a.nick }, "market_seller")).reviews === 0, "the moderator can");
check((await b.ask({ t: "market_review", id: first.id, stars: 5 }, "market_error")).code === "reviewed", "and it is not written again");

// ---- deleting ----
const second = (await post(a)).item;
check((await b.ask({ t: "market_delete", id: second.id }, "market_error")).code === "not_yours", "a stranger cannot delete");
await boss.ask({ t: "market_delete", id: second.id }, "market_gone");
check((await b.ask({ t: "market_get", id: second.id }, "market_item", "market_gone")).t === "market_gone", "the moderator can");

// ---- auctions ----
const auction = (await post(a, { price: 50, hours: 1 })).item;
check(auction.auction && auction.left > 0 && auction.bids === 0, "an auction has time left");
const bid = (who, sum) => who.ask({ t: "market_bid", id: auction.id, sum }, "market_error", "market_item");
check((await bid(a, 60)).code === "own", "no bidding on one's own");
check((await bid(b, 49)).code === "low", "not under the start price");
check((await bid(b, 50)).item.bid === 50, "the start price is enough for the first bid");
check((await bid(c, 50)).code === "low", "a bid must beat the current one");
check((await bid(c, 50.5)).code === "price", "by a whole number");
const top = (await bid(c, 51)).item;
check(top.bid === 51 && top.bidder === c.nick && top.bids === 2, "one more is enough");
check(has(await list(c, "mine"), auction.id) && !has(await list(b, "mine"), auction.id), "\"mine\" holds what one is winning");
check((await a.ask({ t: "market_sold", id: auction.id, buyer: b.nick }, "market_error")).code === "closed", "an auction is not sold by hand");
await block(d, c);
blind = (await list(d)).items.find((x) => x.id === auction.id);
check(blind.bidder === "" && blind.bid === 51 && blind.bids === 2, "a blocked leader has no name in the list");
await block(d);
await block(c, d);
check((await get(d, auction.id)).item.bidder === "", "nor one who blocked the viewer");
await block(c);
check((await a.ask({ t: "market_delete", id: auction.id }, "market_error", "market_gone")).code === "has_bids"
  && has(await list(a), auction.id), "an auction with bids is not its seller's to delete");
const unbid = (await post(d, { hours: 1 })).item;
check((await d.ask({ t: "market_delete", id: unbid.id }, "market_gone", "market_error")).t === "market_gone", "one without bids is");
const bidOn = (await post(d, { hours: 1 })).item;
await b.ask({ t: "market_bid", id: bidOn.id, sum: 100 }, "market_item");
check((await boss.ask({ t: "market_delete", id: bidOn.id }, "market_gone", "market_error")).t === "market_gone",
  "the moderator deletes one with bids");

// ---- blocks ----
const hidden = (await post(a)).item;
a.send({ t: "blocks", nicks: [b.nick] });
await a.wait((m) => m.t === "online");
check(!has(await list(b), hidden.id), "a blocked player does not see the listings");
check((await b.ask({ t: "market_bid", id: auction.id, sum: 99 }, "market_item", "market_gone")).t === "market_gone", "nor bids");
const theirs = (await post(b)).item;
check(!has(await list(a), theirs.id), "and the other way round");
a.send({ t: "blocks", nicks: [] });
await a.wait((m) => m.t === "online");

// ---- offers and blocks ----
const open = (await post(d)).item;
await name(d, open.id, c);
await block(c, d);
check((await get(c, open.id)).t === "market_gone", "an offer is no way past a block");
check((await answer(c, open.id, true)).t === "market_gone", "nor can it be answered");
check((await get(d, open.id)).item.offer === "", "a block takes the offer back");
check((await name(d, open.id, c)).code === "no_buyer", "and a blocked one is not named again");
await block(c);
check((await get(c, open.id)).item.offer === "" && !has(await list(c, "mine"), open.id), "an unblock does not bring it back");
await name(d, open.id, c);
await block(d, c);
check((await get(d, open.id)).item.offer === "", "the seller's block takes it back too");
await block(d);

// ---- caps ----
let last;
for (let i = 0; i < 6; i++) last = await post(c);
check(last.t === "market_error" && last.code === "limit", "five new listings an hour");

const many = (await post(e)).item;
for (let i = 0; i < 11; i++) last = await name(e, many.id, i % 2 ? b : c);
check(last.t === "market_error" && last.code === "offer_limit", "ten buyers named an hour");
check((await name(e, many.id, b)).t === "market_item", "the one already named is not counted");

// ---- tables ----
b.forget();
c.forget();
a.send({ t: "table", to: [b.nick, b.nick.toLowerCase(), b.nick.toUpperCase(), c.nick], app: "list", id: "t1", data: "x" });
await c.wait((m) => m.t === "table");
await b.wait((m) => m.t === "table");
check(await quiet(b, "table"), "one named thrice gets a table frame once, and takes one seat");

// ---- services ----
const f = make("Fay"), g = make("Gus"), h = make("Hal");
check((await f.connect()).services === true, "the relay says it takes services");
await g.connect();
await h.connect();
check((await post(f, { service: true, hours: 1 })).code === "bad", "a service is not auctioned");
const work = (await post(f, { title: "Build", service: true, item: "minecraft:diamond" })).item;
check(work.service === true && work.item === "" && first.service === false, "a service is listed, with no item");
check((await get(g, work.id)).item.service === true && has(await list(g), work.id), "others see it as a service");
f.send({ t: "market_news" });
const order = async (who) => {
  await name(f, work.id, who);
  who.forget();
  who.send({ t: "market_answer", id: work.id, yes: true });
  const left = (await who.wait((m) => m.t === "market_item" && m.item.id === work.id)).item;
  check(!left.done && left.offer === "" && left.buyer === "", who.nick.slice(0, 3) + " orders: the service stays up");
  return who.wait((m) => m.t === "market_deal");
};
const deal = await order(g);
check(deal.from === work.id && deal.item.id !== work.id && deal.item.done && deal.item.sold && deal.item.service
  && deal.item.buyer === g.nick && deal.item.price === 100 && deal.item.title === "Build", "the order is a deal of its own");
const heard = await f.wait((m) => m.t === "market_news" && m.items.some((x) => x.id === deal.item.id));
check(heard.items.some((x) => x.id === deal.item.id && x.kind === "confirmed" && x.nick === g.nick), "the seller is told of the order");
check(has(await list(g, "mine"), deal.item.id) && !has(await list(g), deal.item.id) && has(await list(g), work.id),
  "the deal is in \"mine\", the service still in the list");
check((await g.ask({ t: "market_review", id: work.id, stars: 5 }, "market_error")).code === "not_buyer", "the listing itself is not reviewed");
check((await g.ask({ t: "market_review", id: deal.item.id, stars: 4 }, "market_item", "market_error")).item?.review.stars === 4,
  "the deal is");
const twice = await g.ask({ t: "market_answer", id: work.id, yes: true }, "market_error", "market_deal");
check(twice.t === "market_error" && twice.code === "closed", "a second yes to one offer is no second order");
const again = await order(h);
check(again.item.id !== deal.item.id && again.item.buyer === h.nick && again.item.reviews === 1, "a second customer, a second deal");
await f.ask({ t: "market_delete", id: work.id }, "market_gone");
await g.wait((m) => m.t === "market_gone" && m.id === work.id); // told to all: not to be taken for the next answer
check((await get(g, work.id)).t === "market_gone" && (await get(g, deal.item.id)).item.buyer === g.nick,
  "taking the service down leaves the deals");
for (const x of [f, g, h]) x.close();

if (HOUR_MS) {
  a.send({ t: "market_news" });
  c.send({ t: "market_news" });
  await new Promise((r) => setTimeout(r, 200));
  a.forget();
  c.forget();
  const won = await c.wait((m) => m.t === "market_news" && m.items.some((x) => x.id === auction.id), HOUR_MS + 3000);
  check(won.items.find((x) => x.id === auction.id).kind === "won", "the winner is told when the time is up, unasked");
  const ended = await a.wait((m) => m.t === "market_news" && m.items.some((x) => x.id === auction.id));
  check(ended.items.find((x) => x.id === auction.id).sum === 51, "and so is the seller");
  check((await bid(b, 500)).code === "closed", "no bid after the end");
  const review = await c.ask({ t: "market_review", id: auction.id, stars: 5 }, "market_item", "market_error");
  check(review.item?.review.stars === 5, "the winner reviews the seller");
}

if (SALE_MS) {
  const stale = (await post(d)).item;
  await name(d, stale.id, b);
  await new Promise((r) => setTimeout(r, SALE_MS + 500));
  const old = (await get(b, stale.id)).item;
  check(old.done && !old.sold && old.buyer === "" && old.offer === "", "an unsold sale expires, and its offer with it");
  check((await answer(b, stale.id, true)).code === "closed", "no yes after that");
}

for (const x of [a, b, c, d, e, boss]) x.close();
console.log(failures ? failures + " check(s) failed" : "all marketplace checks passed");
process.exit(failures ? 1 : 0);
