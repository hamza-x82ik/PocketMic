// Tests of the rules in checks.mjs. Run them with: node --test tests/e2e/checks.test.mjs
import assert from "node:assert/strict";
import { test } from "node:test";
import { CheckFailed, checkMute, checkRecovery, checkStream } from "./checks.mjs";

const live = 100_000, end = live + 30_000;
const mute = live + 8000, unmute = live + 16_000;

/** 30 seconds as the test sink would report them. `silent` says when the phone sent nothing. */
function rows(silent = () => false) {
  return Array.from({ length: 30 }, (_, n) => ({
    n, state: "Live", rate: 48000, frames: 100 * n, missing: 0, underflows: 0, droppedSamples: 0, depthMs: 40, ppm: 100,
    blocks: Array.from({ length: 20 }, (_, i) => {
      const at = live + n * 1000 + (i + 1) * 50;
      return silent(at) ? { at, toneDb: -100, peakDb: -100, purity: 0 } : { at, toneDb: -20, peakDb: -20, purity: 1 };
    }),
  }));
}
const mutedRows = () => {
  const result = rows((at) => at > mute && at <= unmute);
  for (const r of result) if (r.n >= 8 && r.n < 16) r.state = "Muted";
  return result;
};
const silence = (row) => row.blocks.forEach((b) => Object.assign(b, { toneDb: -100, peakDb: -100, purity: 0 }));

const stream = (r) => checkStream(r, { live, end, seconds: 30 });
const muting = (r) => checkMute(r, { live, mute, unmute, end });
const recovery = (r) => checkRecovery(r, { back: live + 15_000, end });
const rejects = (rule, r, reason) => assert.throws(() => rule(r), (e) => e instanceof CheckFailed && reason.test(e.message));

test("clean streams pass", () => {
  assert.equal(stream(rows()).badMs, 0);
  muting(mutedRows());
  recovery(rows((at) => at > live + 5000 && at <= live + 15_000));
});

test("one short pause of the build machine passes", () => {
  const r = rows();
  Object.assign(r[7].blocks[3], { purity: 0.4 });
  for (const later of r.slice(7)) { later.underflows = 1; later.droppedSamples = 480; }
  assert.equal(stream(r).badMs, 50);
});

test("trouble while everything starts is not judged, except lost frames", () => {
  const r = rows();
  silence(r[0]);
  for (const x of r) { x.underflows = 3; x.missing = 10; }
  stream(r);
  for (const x of r) x.missing = 11;
  rejects(stream, r, /11 frames missing at the start/);
});

test("two silent seconds are rejected", () => {
  const r = rows();
  silence(r[6]); silence(r[7]);
  rejects(stream, r, /stream: disturbed for 2000 ms without a break/);
});

test("many short gaps are rejected", () => {
  const r = rows();
  for (const x of [5, 6, 7]) for (const i of [2, 6, 10, 14]) r[x].blocks[i].purity = 0.5;
  rejects(stream, r, /disturbed for 600 ms in total/);
});

test("three slightly disturbed seconds are rejected", () => {
  const r = rows();
  for (const x of [5, 9, 13]) r[x].blocks[2].purity = 0.98;
  rejects(stream, r, /3 seconds were disturbed/);
});

test("silence at the very end is rejected", () => {
  const r = rows();
  silence(r[28]); silence(r[29]);
  rejects(stream, r, /disturbed for 2000 ms/);
  rejects(recovery, r, /after the recovery: disturbed for 2000 ms/);
});

test("silence after the phone stopped sending is not judged", () => {
  const r = rows();
  r.push({ ...structuredClone(r[29]), n: 30, state: "Waiting" });
  r[30].blocks.forEach((b) => { b.at += 1000; });
  silence(r[30]);
  stream(r);
});

test("a recovery that is 40 dB too quiet is rejected, although it is a pure tone", () => {
  const r = rows();
  for (const x of r) for (const b of x.blocks) { b.toneDb = -60; b.peakDb = -60; }
  rejects(recovery, r, /tone -60 dB/);
  rejects(stream, r, /tone -60 dB/);
});

test("the first complete blocks after a recovery are judged", () => {
  const r = rows();
  for (let i = 0; i < 6; i++) Object.assign(r[16].blocks[i], { toneDb: -100, peakDb: -100, purity: 0 });
  rejects(recovery, r, /disturbed for 300 ms without a break/);
});

test("a sound in the second after the mute is rejected", () => {
  const r = mutedRows();
  r[9].blocks[0].peakDb = -5;
  rejects(muting, r, /while muted: sound leaked in 1 blocks/);
});

test("both edges of the mute are judged", () => {
  let r = mutedRows();
  r[8].blocks[6].peakDb = -60;                      // 300 to 350 ms after the mute
  rejects(muting, r, /while muted/);
  r = mutedRows();
  r[15].blocks[19].peakDb = -60;                    // the last 50 ms before the unmute
  rejects(muting, r, /while muted/);
  r = mutedRows();
  for (let i = 5; i < 12; i++) Object.assign(r[16].blocks[i], { toneDb: -100, peakDb: -100, purity: 0 });
  rejects(muting, r, /after the unmute/);
  r = mutedRows();
  silence(r[7]);
  rejects(muting, r, /before the mute/);
});

test("a stream that ended early is rejected", () => {
  assert.throws(() => checkStream(rows(), { live, end: live + 20_000, seconds: 30 }), /only 18000 ms to judge/);
  rejects(stream, rows().slice(0, 25), /only \d+ of 556 blocks/);
});

test("missing measurements are rejected", () => {
  let r = rows();
  r.splice(12, 1);
  rejects(stream, r, /rows are missing between 11 and 13/);
  r = rows();
  r[12].blocks.pop();
  rejects(stream, r, /row 12 has 19 of 20 blocks/);
});

test("a buffer that keeps running dry or dropping sound is rejected, even with a perfect tone", () => {
  let r = rows();
  r.forEach((x) => { x.underflows = x.n; });
  rejects(stream, r, /ran dry in 27 seconds/);
  r = rows();
  r.forEach((x) => { x.droppedSamples = x.n * 480; });
  rejects(stream, r, /thrown away in 27 seconds/);
});

test("lost frames, a deep buffer, a wrong pitch and a lost session are rejected", () => {
  let r = rows();
  r.slice(12).forEach((x) => { x.missing = 1; });
  rejects(stream, r, /1 frames missing after the start/);
  r = rows();
  r[12].depthMs = 101;
  rejects(stream, r, /held 101 ms/);
  r = rows();
  r[12].ppm = -5001;
  rejects(stream, r, /-5001 ppm/);
  r = rows();
  r.forEach((x) => { x.ppm = 1501; });
  rejects(stream, r, /did not settle/);
  r = rows();
  r[12].state = "Waiting";
  rejects(stream, r, /reported Waiting in second 12/);
});

// A broken measurement proves nothing. It must never look like silence or like a good stream.

test("a block without a real number is rejected, also inside the silence", () => {
  for (const key of ["at", "toneDb", "peakDb", "purity"])
    for (const value of [undefined, null, NaN, -Infinity, "-100"])
      for (const row of [5, 12, 20]) {             // before, during and after the mute
        const r = mutedRows();
        r[row].blocks[14][key] = value;
        rejects(muting, r, /is not a measurement/);
      }
  const r = rows();
  r[29].blocks.slice(-4).forEach((b) => { delete b.at; });
  rejects(stream, r, /is not a measurement/);
});

test("a counter that is missing, negative or runs backwards is rejected", () => {
  for (const key of ["frames", "missing", "underflows", "droppedSamples"]) {
    for (const value of [undefined, null, NaN, -1, 0.5, "0"]) {
      const r = rows();
      r[12][key] = value;
      rejects(stream, r, /is not a measurement/);
    }
    const r = rows();
    r.slice(0, 13).forEach((x) => { x[key] = 5000; });
    rejects(stream, r, /went back/);
  }
  const r = rows();
  delete r[12].ppm;
  rejects(stream, r, /is not a measurement/);
});

test("counters may start again with a new session", () => {
  const r = rows((at) => at > live + 5000 && at <= live + 15_000);
  r.forEach((x) => { if (x.n < 10) { x.underflows = 2; x.droppedSamples = 960; } else x.frames = Math.max(0, x.n - 14) * 100; });
  recovery(r);
});

test("times that do not fit the number of played samples are rejected", () => {
  let r = rows();
  r[12].blocks[7].at = r[12].blocks[6].at;          // the same time twice
  rejects(stream, r, /played at the wrong time/);
  r = rows();
  r.forEach((x) => x.blocks.forEach((b) => { b.at = live + x.n * 1000 + 50; }));
  rejects(stream, r, /played at the wrong time/);
  r = rows();
  r[29].blocks.slice(-3).forEach((b) => { b.at += 200; });       // moved out of the judged time
  rejects(stream, r, /played at the wrong time/);
});

test("a measuring program that runs a little late and catches up passes", () => {
  const r = rows();
  [60, 55, 20].forEach((late, i) => { r[12].blocks[7 + i].at += late; });
  assert.equal(stream(r).badMs, 0);
});

test("one burst may drop a quarter of a second of sound, not more", () => {
  let r = rows();
  r.slice(12).forEach((x) => { x.droppedSamples = 12_000; });
  stream(r);
  r = rows();
  r.slice(12).forEach((x) => { x.droppedSamples = 12_001; });
  rejects(stream, r, /thrown away/);
});

// The reviewer's impossible records (finding D03).

test("a sample rate that nobody agreed on is rejected", () => {
  for (const rate of [0, 960_000, 47_999, 8000]) {
    const r = rows();
    r.forEach((x) => { x.rate = rate; });
    rejects(stream, r, /the sample rate was/);
  }
  let r = rows();                                    // a wrong rate must not make lost sound look small
  r.slice(5).forEach((x) => { x.rate = 960_000; x.droppedSamples = 24_000; });
  rejects(stream, r, /the sample rate was 960000/);
  r = rows();
  r[12].rate = 44_100;                               // it cannot change during a session
  rejects(stream, r, /the sample rate was 44100 in second 12, expected 48000/);
  r = mutedRows();
  r[12].rate = 0;
  rejects(muting, r, /the sample rate was 0/);
  assert.throws(() => checkStream(rows(), { live, end, seconds: 30, rate: 16_000 }), /the sample rate was 48000 .* expected 16000/);
});

test("the sink may report the rate 0 while no phone is connected", () => {
  const r = rows((at) => at > live + 5000 && at <= live + 15_000);
  r.forEach((x) => { if (x.n >= 5 && x.n < 14) { x.rate = 0; x.state = "Waiting"; x.frames = 0; } else if (x.n >= 14) x.frames = (x.n - 14) * 100; });
  recovery(r);
});

test("a negative buffer is rejected", () => {
  for (const row of [0, 5, 12]) {
    const r = rows();
    r[row].depthMs = -1;
    rejects(stream, r, /depthMs of row \d+ is not a measurement/);
  }
});

test("a perfect tone without arriving frames is rejected", () => {
  let r = rows();
  r.forEach((x) => { x.frames = 0; });
  rejects(stream, r, /0 frames arrived/);
  r = rows();
  r.slice(12).forEach((x) => { x.frames -= 100; });  // one second without a frame
  rejects(stream, r, /0 frames arrived in second 12/);
  r = rows();
  r.forEach((x) => { x.frames = x.n * 90; });        // every second looks possible, all together do not
  rejects(stream, r, /frames arrived in 27 seconds, expected 2700/);
  r = rows();
  r.slice(12).forEach((x) => { x.frames += 100; });
  rejects(stream, r, /200 frames arrived in second 12/);
});

test("frames that come a little unevenly pass", () => {
  const r = rows();
  r[12].frames -= 25;                                // a pause of a quarter of a second, then all of them at once
  stream(r);
});

test("silence is no mute if the receiver calls it live", () => {
  const r = mutedRows();
  r[12].state = "Live";
  rejects(muting, r, /while muted: the receiver reported Live in second 12/);
  r[12].state = "Waiting";
  rejects(muting, r, /while muted: the receiver reported Waiting in second 12/);
});

test("a row without blocks is a failed check, not a crash", () => {
  for (const blocks of [undefined, null, "20"]) {
    const r = rows();
    r[12].blocks = blocks;
    rejects(stream, r, /row 12 has no blocks/);
  }
});
