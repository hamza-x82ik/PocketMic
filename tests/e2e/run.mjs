// End-to-end test: the real Windows receiver and the real phone-side code talk
// over TCP and TLS. Only the microphone (synthetic tone) and the sound card
// (measuring test sink) are replaced. Scenarios run in parallel.
import { spawn } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import net from "node:net";
import { tmpdir } from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const receiverExe = path.join(root, "windows/PocketMic.Cli/bin/Release/net10.0-windows10.0.19041.0/pocketmic-cli.exe");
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
  let sender, proxy;
  try {
    let uri = (await waitFor(receiver, /^TEST-PAIR /)).text.slice(10);
    if (link) { proxy = relay(port + 1000, port); uri = uri.replace(`p=${port}`, `p=${port + 1000}`); }
    sender = run(java, ["-cp", senderLib, "MainKt", uri, String(seconds), String(rate), "--host", "127.0.0.1", ...extra]);
    const live = (await waitFor(sender, /STATE Live/)).time;
    const events = await during(proxy, restartReceiver) ?? {};
    const code = await sender.exited;
    const stats = receiver.lines.filter((l) => l.text.startsWith("STATS ")).map((l) => ({ at: l.time, ...JSON.parse(l.text.slice(6)) }));
    check(code === 0, `sender exit ${code}: ${sender.lines.map((l) => l.text).join(" | ")}`);
    check(stats.length > 5, "no statistics from the receiver");
    const summary = verify({ name, stats, live, events, sender, receiver });
    console.log(`PASS  ${name}: ${summary}`);
    return true;
  } catch (e) {
    console.log(`FAIL  ${name}: ${e.message}`);
    return false;
  } finally {
    sender?.child.kill();
    receiver.child.kill();
    proxy?.close();
    await receiver.exited;
    rmSync(data, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
  }
}

/** After a recovery, at most one of four seconds near the end may be disturbed. See cleanTone. */
function cleanAtEnd(stats, message) {
  const end = stats.slice(-6, -2);
  const values = end.map((s) => `${s.purity}/${s.depthMs}ms`).join(" ");
  check(end.length === 4 && end.filter((s) => s.purity < 0.99).length <= 1, `${message}: ${values}`);
  check(end.every((s) => s.depthMs <= 100), `the buffer exceeded 100 ms: ${values}`);
}

function cleanTone({ stats, name }) {
  const steady = stats.slice(3, -2);
  const last = steady.at(-1);
  // A shared build machine can pause for a moment, so a single disturbed second is tolerated.
  console.log(`  ${name}: depth ms ${steady.map((s) => s.depthMs).join(" ")}`);
  console.log(`  ${name}: correction ppm ${steady.map((s) => s.ppm).join(" ")}`);
  const bad = steady.filter((s) => s.purity < 0.99 || Math.abs(s.toneDb + 20) > 0.5).length;
  check(bad <= 2, `${bad} of ${steady.length} seconds were not a clean tone: ${JSON.stringify(steady.slice(0, 6))}`);
  // Five Java programs start at the same moment, so a few frames may be lost at the very start.
  const atStart = steady[0].missing, later = last.missing - atStart;
  check(atStart <= 10, `${atStart} frames missing at the start`);
  check(later === 0, `${later} frames missing after the start: ${steady.map((s) => s.missing).join(" ")}`);
  check(steady.every((s) => s.depthMs <= 100), "the buffer exceeded 100 ms");
  return `${steady.length} s, ${bad} disturbed, ${last.underflows} underflows, ${atStart} frames lost at the start, buffer ${last.depthMs} ms, round trip ${last.rttMs} ms`;
}

const results = await Promise.all([
  scenario("48 kHz stream", 18765, { verify: cleanTone }),
  scenario("44.1 kHz stream", 18766, { rate: 44100, verify: cleanTone }),
  scenario("16 kHz stream (Bluetooth quality)", 18767, { rate: 16000, verify: cleanTone }),
  scenario("mute and unmute", 18768, {
    extra: ["--mute-at", "8", "--unmute-at", "16"],
    verify: ({ stats }) => {
      const first = stats[0].t;
      const muted = stats.filter((s) => s.t - first > 10 && s.t - first < 13);
      check(muted.length > 0 && muted.every((s) => s.peakDb < -90), "sound leaked while muted");
      cleanAtEnd(stats, "the tone did not come back after unmuting");
      return "silent while muted, clean afterwards";
    },
  }),
  scenario("receiver restarts, pairing is remembered", 18770, {
    during: async (_, restart) => {
      await sleep(8000);
      return { restarted: await restart(3000) };
    },
    verify: ({ events, sender, stats }) => {
      const back = sender.lines.find((l) => l.time > events.restarted && /STATE Live/.test(l.text));
      check(back, `no recovery: ${sender.lines.map((l) => l.text).join(" | ")}`);
      cleanAtEnd(stats, "the stream is not clean after the restart");
      return `live again ${((back.time - events.restarted) / 1000).toFixed(1)} s after the restart, without pairing`;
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
    verify: ({ events, sender, stats }) => {
      check(sender.lines.some((l) => /STATE Reconnecting/.test(l.text)), "the phone did not report reconnecting");
      const back = sender.lines.find((l) => l.time > events.restored && /STATE Live/.test(l.text));
      check(back, "no recovery");
      const recovery = (back.time - events.restored) / 1000;
      check(recovery < 15, `recovery took ${recovery} s`);
      cleanAtEnd(stats, "the stream is not clean after recovery");
      return `recovered ${recovery.toFixed(1)} s after the link returned`;
    },
  }),
]);
process.exit(results.every(Boolean) ? 0 : 1);
