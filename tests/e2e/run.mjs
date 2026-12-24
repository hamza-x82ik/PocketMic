// End-to-end test: the real Windows receiver and the real phone-side code talk
// over TCP and TLS. Only the microphone (synthetic tone) and the sound card
// (measuring test sink) are replaced. Scenarios run in parallel.
import { spawn } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import net from "node:net";
import { tmpdir } from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { checkMute, checkRecovery, checkStream } from "./checks.mjs";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const receiverExe = path.join(root, "windows/PocketMic.Cli/bin/Release/net10.0-windows10.0.19041.0/duovaaz-cli.exe");
const senderLib = path.join(root, "android/sender-cli/build/install/sender-cli/lib/*");
const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, "bin/java") : "java";
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const seconds = Number(process.env.E2E_SECONDS ?? 30);

function run(command, args, env = {}) {
  const child = spawn(command, args, { env: { ...process.env, ...env } });
  const lines = [];
  let rest = "";
  const take = (chunk) => {
    const parts = (rest + chunk).split(/\r?\n/);
    rest = parts.pop();
    for (const text of parts) lines.push({ time: Date.now(), text });
  };
  child.stdout.on("data", take);
  child.stderr.on("data", take);
  const exited = new Promise((r) => child.on("exit", r).on("error", (e) => { lines.push({ time: Date.now(), text: String(e) }); r(-1); }));
  return { child, lines, exited };
}

async function waitFor(process, pattern, ms = 20000) {
  for (const end = Date.now() + ms; Date.now() < end; await sleep(50)) {
    const hit = process.lines.find((l) => pattern.test(l.text));
    if (hit) return hit;
  }
  throw new Error(`No line matched ${pattern}:\n${process.lines.map((l) => l.text).join("\n")}`);
}

/** A TCP relay that can be cut, to imitate Wi-Fi dropping out. */
function relay(from, to) {
  let sockets = [], up = true;
  const server = net.createServer((a) => {
    if (!up) return a.destroy();
    const b = net.connect(to, "127.0.0.1");
    for (const s of [a, b]) { s.setNoDelay(true); s.on("error", () => {}); s.on("close", () => { a.destroy(); b.destroy(); }); }
    a.pipe(b); b.pipe(a);
    sockets.push(a, b);
  }).listen(from, "127.0.0.1");
  return { cut() { up = false; sockets.forEach((s) => s.destroy()); sockets = []; }, restore() { up = true; }, close() { this.cut(); server.close(); } };
}

const check = (ok, message) => { if (!ok) throw new Error(message); };

async function scenario(name, port, { rate = 48000, extra = [], link = false, during = async () => {}, verify }) {
  const data = mkdtempSync(path.join(tmpdir(), "pocketmic-e2e-"));
  const startReceiver = (...more) => run(receiverExe, ["run", "--test-sink", "--port", String(port), ...more], { POCKETMIC_DATA: data });
  let receiver = startReceiver("--pair");
  const restartReceiver = async (pauseMs) => {
    receiver.child.kill();
    await receiver.exited;
    await sleep(pauseMs);
    receiver = startReceiver();                   // a new process that only has the saved files
    return Date.now();
  };
  let sender, proxy, rows = [];
  try {
    let uri = (await waitFor(receiver, /^TEST-PAIR /)).text.slice(10);
    if (link) { proxy = relay(port + 1000, port); uri = uri.replace(`p=${port}`, `p=${port + 1000}`); }
    sender = run(java, ["-cp", senderLib, "MainKt", uri, String(seconds), String(rate), "--host", "127.0.0.1", ...extra]);
    const live = (await waitFor(sender, /STATE Live/)).time;
    const events = await during(proxy, restartReceiver) ?? {};
    const code = await sender.exited;
    await sleep(1500);                            // the receiver reports the last second when it is complete
    rows = receiver.lines.filter((l) => l.text.startsWith("STATS ")).map((l) => JSON.parse(l.text.slice(6)));
    check(code === 0, `sender exit ${code}: ${sender.lines.map((l) => l.text).join(" | ")}`);
    for (const { text } of sender.lines) {
      const event = /^EVENT (\w+) (\d+)$/.exec(text);
      if (event) events[event[1]] = Number(event[2]);
    }
    check(events.end, "the phone program did not report its end");
    const summary = verify({ rows, events: { live, seconds, rate, ...events }, sender });
    console.log(`PASS  ${name}: ${summary}\n      ${timing(rows, sender)}`);
    return true;
  } catch (e) {
    console.log(`FAIL  ${name}: ${e.message}\n      ${sender ? timing(rows, sender) : ""}`);
    for (const { blocks, ...row } of rows) console.log(`      ${JSON.stringify(row)} tone ${blocks.map((b) => b.toneDb).join(" ")} purity ${Math.min(...blocks.map((b) => b.purity))}`);
    return false;
  } finally {
    sender?.child.kill();
    receiver.child.kill();
    proxy?.close();
    await receiver.exited;
    rmSync(data, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
  }
}

/** How punctual the test programs were. Only information: it never excuses a bad signal. */
function timing(rows, sender) {
  const sent = sender.lines.find((l) => l.text.startsWith("SENT "))?.text ?? "no SENT line";
  return `sink late by ms ${rows.map((r) => r.lateMs).join(" ")} | ${sent}`;
}

const describe = (m) => `${m.seconds} s judged, ${m.badMs} ms disturbed, ${m.underflows} underflows, ${m.missingAtStart} frames lost at the start, `
  + `buffer ${m.last.depthMs} ms, correction at most ${m.maxPpm} ppm, round trip ${m.last.rttMs} ms`;

const results = await Promise.all([
  scenario("48 kHz stream", 18765, { verify: ({ rows, events }) => describe(checkStream(rows, events)) }),
  scenario("44.1 kHz stream", 18766, { rate: 44100, verify: ({ rows, events }) => describe(checkStream(rows, events)) }),
  scenario("16 kHz stream (Bluetooth quality)", 18767, { rate: 16000, verify: ({ rows, events }) => describe(checkStream(rows, events)) }),
  scenario("mute and unmute", 18768, {
    extra: ["--mute-at", "8", "--unmute-at", "16"],
    verify: ({ rows, events, sender }) => {
      const result = checkMute(rows, events);
      // The rows prove that the laptop knew it. The phone has to say it at the right time too.
      const said = (text, from, to) => sender.lines.some((l) => text.test(l.text) && l.time >= from - 50 && l.time <= to);
      check(said(/^STATE Muted/, events.mute, events.unmute), "the phone did not report the mute");
      check(said(/^STATE Live/, events.unmute, events.end), "the phone did not report the unmute");
      return `silent while muted, afterwards ${describe(result)}`;
    },
  }),
  scenario("receiver restarts, pairing is remembered", 18770, {
    during: async (_, restart) => {
      await sleep(8000);
      return { restarted: await restart(3000) };
    },
    verify: ({ rows, events, sender }) => {
      const back = sender.lines.find((l) => l.time > events.restarted && /STATE Live/.test(l.text));
      check(back, `no recovery: ${sender.lines.map((l) => l.text).join(" | ")}`);
      const after = checkRecovery(rows, { back: back.time, end: events.end, rate: events.rate });
      return `live again ${((back.time - events.restarted) / 1000).toFixed(1)} s after the restart, without pairing. Then ${describe(after)}`;
    },
  }),
  scenario("10 second link loss", 18769, {
    link: true,
    during: async (proxy) => {
      await sleep(5000);
      const cut = Date.now();
      proxy.cut();
      await sleep(10000);
      proxy.restore();
      return { cut, restored: Date.now() };
    },
    verify: ({ rows, events, sender }) => {
      check(sender.lines.some((l) => /STATE Reconnecting/.test(l.text)), "the phone did not report reconnecting");
      const back = sender.lines.find((l) => l.time > events.restored && /STATE Live/.test(l.text));
      check(back, "no recovery");
      const recovery = (back.time - events.restored) / 1000;
      check(recovery < 15, `recovery took ${recovery} s`);
      const after = checkRecovery(rows, { back: back.time, end: events.end, rate: events.rate });
      return `recovered ${recovery.toFixed(1)} s after the link returned. Then ${describe(after)}`;
    },
  }),
]);
process.exit(results.every(Boolean) ? 0 : 1);
