// Checks the ban of a running relay (wrangler dev with ADMIN_KEY set): by nick, by account (uuid), unban.
// Run: npx wrangler dev --local --port 8787 --persist-to <a new folder>   then   node test/ban.test.mjs [host:port] [admin key]
const HOST = process.argv[2] ?? "127.0.0.1:8787";
const KEY = process.argv[3] ?? "testkey";
const run = Math.random().toString(36).slice(2, 7);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let failed = 0;
const check = (ok, what) => { console.log((ok ? "ok   " : "FAIL ") + what); if (!ok) failed++; };

function hello(nick, token, uuid) {
  return new Promise((resolve) => {
    const ws = new WebSocket(`ws://${HOST}/ws`);
    const got = [];
    ws.onopen = () => ws.send(JSON.stringify({ t: "hello", nick, token, v: 1, ...(uuid ? { uuid } : {}) }));
    ws.onmessage = (e) => { if (typeof e.data === "string") got.push(JSON.parse(e.data)); };
    ws.onclose = (e) => resolve({ got, code: e.code });
    setTimeout(() => { resolve({ got, code: -1, ws }); }, 1500);
  });
}
const admin = (path, body) => fetch(`http://${HOST}${path}${body ? "" : "?key=" + KEY}`, { method: body ? "POST" : "GET", body: body && new URLSearchParams({ key: KEY, ...body }) }).then((r) => r.status === 200 ? r.json() : r.status);
const welcomed = (r) => r.got.some((m) => m.t === "welcome");
const banned = (r) => r.got.some((m) => m.t === "banned") && r.code === 4003;

const tok = "t".repeat(20) + run;
const a = "Ban" + run, b = "Alt" + run, u = "123e4567-e89b-12d3-a456-" + run.padEnd(12, "0").replace(/[^0-9a-f]/g, "a");

check(welcomed(await hello(a, tok, u)), "a normal player gets in");
check((await fetch(`http://${HOST}/admin/ban`, { method: "POST", body: new URLSearchParams({ key: "wrong", who: a }) })).status === 403, "a ban without the key is refused");
const done = await admin("/admin/ban", { who: a, reason: "test" });
check(done.banned?.length === 2, "banning a nick also bans the account it was seen with");
check(banned(await hello(a, tok, u)), "the banned nick is shut out");
check(banned(await hello(b, "u".repeat(20) + run, u)), "the same account under another nick is shut out");
check(welcomed(await hello(b, "u".repeat(20) + run, "")) , "another nick with no uuid is not touched");
check(banned(await hello(a, tok, "")), "the banned nick without a uuid is still shut out");
check((await admin("/admin/bans")).length >= 2, "the list shows the bans");
check((await admin("/admin/unban", { who: a })).lifted >= 2, "unban lifts the nick and its account");
check(welcomed(await hello(a, tok, u)), "and they can come back");
check(await admin("/admin/ban", { who: "not a nick!" }) === 400, "a bad name is refused");
await sleep(100);
console.log(failed ? failed + " failed" : "all ok");
process.exit(failed ? 1 : 0);
