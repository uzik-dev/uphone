// A test player for the game test: logs in as UBot, answers every message right away and again 3 s later, sends
// photos and voice messages back, picks up calls and returns the caller's own voice and pictures.
// Run: node test/bot.mjs [ws://127.0.0.1:8787/ws]
const url = process.argv[2] ?? "ws://127.0.0.1:8787/ws";
const ws = new WebSocket(url);
const send = (o) => ws.send(JSON.stringify(o));
ws.binaryType = "arraybuffer";
const wanted = new Map(); // media id -> the message it came in
const frames = [0, 0, 0];
ws.onopen = () => send({ t: "hello", nick: "UBot", token: "ubot-test-token-0123456789", v: 1 });
ws.onmessage = (e) => {
  if (typeof e.data !== "string") {
    const kind = new Uint8Array(e.data)[0];
    if (++frames[kind] % 25 === 1) console.log("call frames: voice", frames[1], "pictures", frames[2]);
    ws.send(e.data);
    return;
  }
  const m = JSON.parse(e.data);
  if (m.t === "call") {
    console.log("call", m.op, m.from);
    if (m.op === "invite") setTimeout(() => send({ t: "call", to: m.from, op: "accept", video: m.video }), 600);
  }
  if (m.t === "msg" && m.from !== "UBot" && m.media) {
    console.log("got", m.media.kind, m.media.w, m.media.h, m.media.ms);
    wanted.set(m.media.id, m);
    send({ t: "media", id: m.media.id });
    return;
  }
  if (m.t === "media" && wanted.has(m.id)) {
    const from = wanted.get(m.id);
    wanted.delete(m.id);
    console.log("fetched", from.media.kind, m.data.length);
    send({ t: "upload", chat: from.chat, kind: from.media.kind, data: m.data, w: from.media.w, h: from.media.h, ms: from.media.ms });
  }
  if (m.t === "welcome") console.log("bot online");
  if (m.t === "loc" && !m.off) {
    console.log("got location", m.from, m.x, m.y, m.z);
    send({ t: "loc", to: [m.from], server: "", dim: m.dim, x: m.x + 12, y: m.y, z: m.z, yaw: 0 });
  }
  if (m.t === "msg" && m.from !== "UBot" && !m.text.startsWith("пачка")) {
    console.log("got", m.chat, m.text);
    send({ t: "send", chat: m.chat, text: "эхо: " + m.text });
    setTimeout(() => send({ t: "send", chat: m.chat, text: "А ты где сейчас? Я у спавна, приходи!" }), 3000);
  }
};
ws.onclose = () => process.exit(0);
