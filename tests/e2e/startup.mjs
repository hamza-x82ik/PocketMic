// Where does the first sound go? Starts the real programs many times and writes down when every
// step happened, on both sides. It measures and judges nothing. The limit stays in checks.mjs.
//
// Usage: node tests/e2e/startup.mjs FOLDER [cold starts per rate and arm] [seed]
//
// Arms, in a random order that the seed repeats:
//   single  one start alone
//   six     six at the same time, like the end-to-end test
// STARTUP_ARMS="six" measures only these arms, STARTUP_SENDER=folder another build of the phone's
// program. tests/e2e/startup-compare.sh uses both.
// Controls: warm (the second connection of the same programs), slow read, slow sink, muted at first.
import { spawn } from "node:child_process";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import net from "node:net";
import { tmpdir } from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { describeGroup, readTrial } from "./startup-report.mjs";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const receiverExe = path.join(root, "windows/PocketMic.Cli/bin/Release/net10.0-windows10.0.19041.0/duovaaz-cli.exe");
const senderLib = path.join(path.resolve(process.env.STARTUP_SENDER ?? path.join(root, "android/sender-cli/build/install/sender-cli")), "lib/*");
const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, "bin/java") : "java";
const folder = path.resolve(process.argv[2] ?? "startup-results");
const perArm = Number(process.argv[3] ?? 30);
let seed = Number(process.argv[4] ?? 1);
const random = () => (seed = (seed * 48271) % 2147483647) / 2147483647;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
mkdirSync(folder, { recursive: true });

let nextPort = 21000;
const startWatch = (command, args, env = {}) => {
  const child = spawn(command, args, { env: { ...process.env, ...env } });
  const lines = [];
  let rest = "";
  const take = (chunk) => {
    const parts = (rest + chunk).split(/\r?\n/);
    rest = parts.pop();
    for (const text of parts) lines.push({ at: Number(process.hrtime.bigint()), text });
  };
  child.stdout.on("data", take);
  child.stderr.on("data", take);
  const exited = new Promise((r) => child.on("exit", r).on("error", () => r(-1)));
  return { child, lines, exited };
};
async function until(what, condition, ms = 30_000) {
  for (const end = Date.now() + ms; ; await sleep(10)) {
    const value = condition();
    if (value) return value;
    if (Date.now() > end) throw new Error(`timed out: ${what}`);
  }
}

/** One start of both programs. Never throws: a start that went wrong is a result too. */
async function trial(arm, rate, number) {
  const name = `${arm}-${rate}-${String(number).padStart(3, "0")}`;
  const port = (nextPort += 2);
  const data = mkdtempSync(path.join(tmpdir(), "duovaaz-start-"));
  const files = { phone: path.join(folder, `${name}.phone.txt`), laptop: path.join(folder, `${name}.laptop.txt`) };
  const hold = { "slow-read": ["--hold", "listening:300"], "slow-sink": ["--hold", "sink:300"] }[arm] ?? [];
  let receiver, sender, relay, sockets = [];
  try {
    receiver = startWatch(receiverExe, ["run", "--test-sink", "--port", String(port), "--pair", "--trace", files.laptop, ...hold], { POCKETMIC_DATA: data });
    let uri = (await until("pairing", () => receiver.lines.find((l) => l.text.startsWith("TEST-PAIR ")))).text.slice(10);
    if (arm === "warm") {
      relay = net.createServer((a) => {
        const b = net.connect(port, "127.0.0.1");
        for (const s of [a, b]) { s.setNoDelay(true); s.on("error", () => {}); s.on("close", () => { a.destroy(); b.destroy(); }); }
        a.pipe(b); b.pipe(a); sockets.push(a, b);
      }).listen(port + 1, "127.0.0.1");
      uri = uri.replace(`p=${port}`, `p=${port + 1}`);
    }
    const extra = arm === "muted" ? ["--mute-at", "0", "--unmute-at", "2"] : [];
    sender = startWatch(java, ["-cp", senderLib, "MainKt", uri, "8", String(rate), "--host", "127.0.0.1", "--trace", files.phone, ...extra]);
    const live = await until("live", () => sender.lines.find((l) => /STATE (Live|Muted)/.test(l.text)));
    if (arm === "warm") { await sleep(1500); sockets.forEach((s) => s.destroy()); }
    const code = await sender.exited;
    await until("the notes of the receiver", () => existsSync(files.laptop), 5000);
    await sleep(100);
    const read = (f) => readFileSync(f, "utf8").split(/\r?\n/).filter(Boolean);
    return readTrial({ name, arm, rate, code, printed: live.at, phone: read(files.phone), laptop: read(files.laptop) });
  } catch (e) {
    return { name, arm, rate, problem: `${e.message} | ${sender?.lines.map((l) => l.text).filter((t) => !t.includes("pocketmic://pair")).join(" | ") ?? ""}` };
  } finally {
    sender?.child.kill();
    receiver?.child.kill();
    sockets.forEach((s) => s.destroy());
    relay?.close();
    await receiver?.exited;
    rmSync(data, { recursive: true, force: true, maxRetries: 5, retryDelay: 100 });
  }
}

const rates = [16000, 44100, 48000];
const wanted = process.env.STARTUP_ARMS?.split(",");
let jobs = [];
for (let i = 0; i < perArm; i++) for (const rate of rates) jobs.push([["single", rate, i]]);
for (let i = 0; i < perArm / 2; i++) jobs.push([0, 1].flatMap((k) => rates.map((rate) => ["six", rate, 2 * i + k])));
for (let i = 0; i < Math.ceil(perArm / 5); i++) for (const arm of ["warm", "slow-read", "slow-sink", "muted"]) jobs.push(rates.map((rate) => [arm, rate, i]));
if (wanted) jobs = jobs.filter((job) => wanted.includes(job[0][0]));
for (let i = jobs.length - 1; i > 0; i--) { const k = Math.floor(random() * (i + 1)); [jobs[i], jobs[k]] = [jobs[k], jobs[i]]; }

const results = [];
for (const job of jobs) {
  for (const r of await Promise.all(job.map((t) => trial(...t)))) {
    results.push(r);
    if (r.problem) console.log(`${r.name}: ${r.problem}`);
    else if (r.lost > 0) console.log(`${r.name}: ${r.lost} frames lost. ${JSON.stringify(r)}`);
  }
}
writeFileSync(path.join(folder, "results.json"), JSON.stringify(results, null, 1));
for (const arm of ["single", "six", "warm", "slow-read", "slow-sink", "muted"]) for (const rate of rates)
  console.log(describeGroup(`${arm} ${rate}`, results.filter((r) => r.arm === arm && r.rate === rate)));
console.log(describeGroup("single, all", results.filter((r) => r.arm === "single")));
console.log(describeGroup("six, all", results.filter((r) => r.arm === "six")));
