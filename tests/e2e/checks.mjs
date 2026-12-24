// Decides whether a measured stream is good. The end-to-end runner and
// checks.test.mjs use these same functions, so the rules themselves are tested.
//
// Input
//   The receiver's test sink cuts the sound into blocks of 50 ms and prints one row
//   for every 20 blocks (one second). A row has a number, the sample rate and counters
//   of the session and its blocks. A block has: at (when it was played), toneDb (level of the test
//   tone), peakDb (loudest sample) and purity (how much of the sound is the tone).
//
// Time
//   All times are milliseconds of the computer's clock, which the phone program, the
//   receiver and this runner share. A block counts only if it was played completely
//   inside the wanted time. The end is the moment the phone offered its last frame,
//   so silence after the stream has ended is never judged.

export const BLOCK_MS = 50;

export const LIMITS = {
  toneDb: -20,              // the phone program sends this level
  toneToleranceDb: 0.5,
  minPurity: 0.99,
  silenceDb: -90,           // everything below counts as silence
  startMs: 2000,            // time to settle after the first Live, when five Java programs start together
  recoverMs: 1000,          // time to settle after a reconnect
  muteMs: 300,              // time for a mute or unmute to travel through network and buffer
  // The receiver plays up to 0.5 % faster to shorten a full buffer. That is the most it may do, and
  // it must fade: the excess shrinks to a third every 10 s, so 20 s later little is left.
  maxPpm: 5000,
  settledPpm: 1500,
  maxDepthMs: 100,
  maxBadRunMs: 250,         // the longest single disturbance
  maxBadTotalMs: 500,       // all disturbances together
  maxDropMs: 250,           // sound thrown away in one second, for example after a burst
  // The sink counts samples, so the time of every block is known in advance. It may play a
  // block a little late when the machine pauses, but hardly ever early.
  maxLateMs: 100,
  maxEarlyMs: 20,
  maxMissingAtStart: 10,    // frames lost before the judged part begins
};

/** The only sample rates that phone and laptop agree on, see protocol/v1.md. */
export const RATES = [16000, 44100, 48000];

// A frame lasts 10 ms, so 100 of them arrive in a second. The buffer holds a tenth of a second and a
// pause of the machine is allowed, therefore a single second may be uneven. The whole time may not.
const FRAMES_PER_SECOND = 100, FRAMES_IN_ONE_SECOND = [50, 150], FRAMES_TOLERANCE = 50;

export class CheckFailed extends Error {}
const check = (ok, message) => { if (!ok) throw new CheckFailed(message); };

/** All blocks that were played completely between the two times. */
export function blocksBetween(rows, from, to) {
  return rows.flatMap((row) => row.blocks.map((b, i) => ({ ...b, id: `${row.n}.${i}`, row: row.n })))
    .filter((b) => b.at - BLOCK_MS >= from && b.at <= to);
}

const COUNTERS = ["frames", "missing", "underflows", "droppedSamples"];

/** A value that is missing or not a number proves nothing. It must not pass as silence or as zero. */
function checkNumbers(rows, what) {
  const number = (v, name) => check(typeof v === "number" && Number.isFinite(v), `${what}: ${name} is not a measurement: ${v}`);
  for (const r of rows) {
    check(Array.isArray(r.blocks), `${what}: row ${r.n} has no blocks`);
    for (const key of ["n", "rate", "depthMs", "ppm", ...COUNTERS]) number(r[key], `${key} of row ${r.n}`);
    for (const key of ["n", "rate", ...COUNTERS])
      check(Number.isInteger(r[key]) && r[key] >= 0, `${what}: ${key} of row ${r.n} is not a measurement: ${r[key]}`);
    check(r.depthMs >= 0, `${what}: depthMs of row ${r.n} is not a measurement: ${r.depthMs}`);
    r.blocks.forEach((b, i) => { for (const key of ["at", "toneDb", "peakDb", "purity"]) number(b[key], `${key} of block ${r.n}.${i}`); });
  }
}

/** Every block has its place on the clock. A wrong time could move a bad block out of the judged part. */
function checkTimes(rows, from, to, what) {
  const all = rows.flatMap((r) => r.blocks.map((b, i) => ({ id: `${r.n}.${i}`, at: b.at, played: (r.n * 20 + i) * BLOCK_MS })));
  const starts = all.map((b) => b.at - b.played).sort((a, b) => a - b);
  const start = starts[Math.floor(starts.length / 2)];
  for (const b of all) {
    const expected = start + b.played, late = b.at - expected;
    if (expected - BLOCK_MS < from || expected > to) continue;
    check(late <= LIMITS.maxLateMs && late >= -LIMITS.maxEarlyMs, `${what}: block ${b.id} was played at the wrong time, ${late} ms late`);
  }
}

/**
 * Rows that lie completely inside the judged time. Nothing reconnects there, so counters only grow and
 * the sample rate is the one that was agreed on. Outside of a session the sink reports the rate 0.
 */
function rowsInside(rows, from, to, what, rate) {
  const inside = rows.filter((r) => r.blocks[0].at - BLOCK_MS >= from && r.blocks.at(-1).at <= to);
  check(inside.length > 0, `${what}: no complete second was measured`);
  for (let i = 1; i < inside.length; i++) for (const key of COUNTERS)
    check(inside[i][key] >= inside[i - 1][key], `${what}: ${key} went back from ${inside[i - 1][key]} to ${inside[i][key]} in second ${inside[i].n}`);
  const wanted = rate ?? inside[0].rate;
  const strange = inside.find((r) => !RATES.includes(r.rate) || r.rate !== wanted);
  check(!strange, `${what}: the sample rate was ${strange?.rate} in second ${strange?.n}, expected ${RATES.includes(wanted) ? wanted : RATES.join(", ")}`);
  return inside;
}

/** The phone sends without a break, so frames must arrive all the time. Anything else is no real measurement. */
function checkFrames(inside, what) {
  const [least, most] = FRAMES_IN_ONE_SECOND;
  for (let i = 1; i < inside.length; i++) {
    const came = inside[i].frames - inside[i - 1].frames;
    check(came >= least && came <= most, `${what}: ${came} frames arrived in second ${inside[i].n}, expected about ${FRAMES_PER_SECOND}`);
  }
  const all = inside.at(-1).frames - inside[0].frames, expected = (inside.length - 1) * FRAMES_PER_SECOND;
  check(Math.abs(all - expected) <= FRAMES_TOLERANCE, `${what}: ${all} frames arrived in ${inside.length - 1} seconds, expected ${expected}`);
}

/** The measurement itself must be complete. A missing part would hide a missing sound. */
function checkCoverage(rows, blocks, from, to, what) {
  const numbers = rows.map((r) => r.n);
  for (let i = 1; i < numbers.length; i++)
    check(numbers[i] === numbers[i - 1] + 1, `${what}: measurement rows are missing between ${numbers[i - 1]} and ${numbers[i]}`);
  const short = rows.find((r) => r.blocks.length !== 20);
  check(!short, `${what}: row ${short?.n} has ${short?.blocks.length} of 20 blocks`);
  // Two blocks may be cut by the edges, and the sink may run up to 100 ms late.
  const wanted = Math.floor((to - from) / BLOCK_MS) - 4;
  check(blocks.length >= wanted, `${what}: only ${blocks.length} of ${wanted} blocks were measured`);
}

const isTone = (b) => b.purity >= LIMITS.minPurity && Math.abs(b.toneDb - LIMITS.toneDb) <= LIMITS.toneToleranceDb;

const show = (b) => `${b.id}: tone ${b.toneDb} dB, peak ${b.peakDb} dB, purity ${b.purity}`;

/**
 * The phone sent the tone during this whole time, so it must be there, at the right
 * level and undisturbed. A shared build machine can pause for a moment, therefore a
 * small, fixed amount of disturbance is allowed. Returns the measured values.
 */
export function checkTone(rows, { from, to, minMs = 4000, what = "tone", rate }) {
  check(to - from >= minMs, `${what}: only ${to - from} ms to judge, at least ${minMs} ms are needed`);
  checkNumbers(rows, what);
  const blocks = blocksBetween(rows, from, to);
  checkCoverage(rows, blocks, from, to, what);
  checkTimes(rows, from, to, what);

  const bad = blocks.filter((b) => !isTone(b));
  let run = 0, longest = 0;
  for (const b of blocks) longest = Math.max(longest, run = isTone(b) ? 0 : run + 1);
  const examples = bad.slice(0, 4).map(show).join("; ");
  check(longest * BLOCK_MS <= LIMITS.maxBadRunMs, `${what}: disturbed for ${longest * BLOCK_MS} ms without a break (${examples})`);
  check(bad.length * BLOCK_MS <= LIMITS.maxBadTotalMs, `${what}: disturbed for ${bad.length * BLOCK_MS} ms in total (${examples})`);

  // Counters belong to a session. The first row in the window is the reference for the others.
  const inside = rowsInside(rows, from, to, what, rate);
  checkFrames(inside, what);
  const dead = inside.find((r) => r.state !== "Live");
  check(!dead, `${what}: the receiver reported ${dead?.state} in second ${dead?.n}`);
  const grew = (key) => inside.filter((r, i) => i > 0 && r[key] > inside[i - 1][key]).length;
  const underflows = grew("underflows"), drops = grew("droppedSamples");
  const badSeconds = new Set(bad.map((b) => b.row)).size;
  const allowed = to - from >= 20000 ? 2 : 1;
  check(badSeconds <= allowed, `${what}: ${badSeconds} seconds were disturbed, ${allowed} are allowed (${examples})`);
  check(underflows <= allowed, `${what}: the buffer ran dry in ${underflows} seconds: ${inside.map((r) => r.underflows).join(" ")}`);
  check(drops <= allowed, `${what}: sound was thrown away in ${drops} seconds: ${inside.map((r) => r.droppedSamples).join(" ")}`);
  const burst = inside.find((r, i) => i > 0 && (r.droppedSamples - inside[i - 1].droppedSamples) * 1000 > LIMITS.maxDropMs * r.rate);
  check(!burst, `${what}: more than ${LIMITS.maxDropMs} ms of sound was thrown away in second ${burst?.n}: ${inside.map((r) => r.droppedSamples).join(" ")}`);

  const missingAtStart = inside[0].missing, missing = inside.at(-1).missing - missingAtStart;
  check(missingAtStart <= LIMITS.maxMissingAtStart, `${what}: ${missingAtStart} frames missing at the start`);
  check(missing === 0, `${what}: ${missing} frames missing after the start: ${inside.map((r) => r.missing).join(" ")}`);
  const deep = inside.find((r) => r.depthMs > LIMITS.maxDepthMs);
  check(!deep, `${what}: the buffer held ${deep?.depthMs} ms`);
  const shifted = inside.find((r) => Math.abs(r.ppm) > LIMITS.maxPpm);
  check(!shifted, `${what}: the pitch was changed by ${shifted?.ppm} ppm`);
  const last = inside.at(-1);
  check(to - from < 20000 || Math.abs(last.ppm) <= LIMITS.settledPpm, `${what}: the pitch correction did not settle: ${inside.map((r) => r.ppm).join(" ")}`);
  return { seconds: Math.round((to - from) / 1000), badMs: bad.length * BLOCK_MS, longestMs: longest * BLOCK_MS, underflows, drops, missingAtStart, maxPpm: Math.max(...inside.map((r) => Math.abs(r.ppm))), last };
}

/**
 * Every single block of this time must be silent. There is no allowance. The receiver must also know
 * that the phone is muted: silence while it reports "Live" would be lost sound, not a mute.
 */
export function checkSilence(rows, { from, to, minMs = 1000, what = "silence", rate }) {
  check(to - from >= minMs, `${what}: only ${to - from} ms to judge, at least ${minMs} ms are needed`);
  checkNumbers(rows, what);
  const blocks = blocksBetween(rows, from, to);
  checkCoverage(rows, blocks, from, to, what);
  checkTimes(rows, from, to, what);
  const unaware = rowsInside(rows, from, to, what, rate).find((r) => r.state !== "Muted");
  check(!unaware, `${what}: the receiver reported ${unaware?.state} in second ${unaware?.n}`);
  const loud = blocks.filter((b) => b.peakDb >= LIMITS.silenceDb);
  check(loud.length === 0, `${what}: sound leaked in ${loud.length} blocks (${loud.slice(0, 4).map(show).join("; ")})`);
  return { seconds: (to - from) / 1000 };
}

// ---------- One rule for each kind of scenario ----------

/** A stream without any planned interruption. */
export function checkStream(rows, { live, end, seconds, rate }) {
  return checkTone(rows, { rate, from: live + LIMITS.startMs, to: end, minMs: seconds * 800, what: "stream" });
}

/** Tone, then silence from mute to unmute, then the tone again. */
export function checkMute(rows, { live, mute, unmute, end, rate }) {
  checkTone(rows, { rate, from: live + LIMITS.startMs, to: mute, minMs: 3000, what: "before the mute" });
  checkSilence(rows, { rate, from: mute + LIMITS.muteMs, to: unmute, minMs: 5000, what: "while muted" });
  return checkTone(rows, { rate, from: unmute + LIMITS.muteMs, to: end, minMs: 5000, what: "after the unmute" });
}

/** The stream came back at the given time and must be good until the end. */
export function checkRecovery(rows, { back, end, rate }) {
  return checkTone(rows, { rate, from: back + LIMITS.recoverMs, to: end, minMs: 4000, what: "after the recovery" });
}
