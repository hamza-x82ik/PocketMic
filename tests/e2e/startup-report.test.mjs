// Run with: node --test tests/e2e/startup-report.test.mjs
import assert from "node:assert/strict";
import { test } from "node:test";
import { describeGroup, quantile, readTrial } from "./startup-report.mjs";

const T = 1_000_000_000, note = (ms, what, number = 0, extra = 0, thread = "pocketmic-net", cpu = 0) => `${T + ms * 1e6} ${cpu * 1e6} ${thread} ${what} ${number} ${extra}`;

/** The phone opens its queue at 100 ms and takes the first frame at 250 ms. 15 frames came in between. */
const phone = [
  note(0, "start", 0, 0, "main"), note(10, "connect"), note(12, "connected"), note(20, "due", 2, 83e6, "main"), note(20, "refused-not-ready", 0, 0, "main"),
  note(60, "tls"), note(62, "hello"), note(99, "ready-read"), note(100, "ready-open", 0, 0, undefined, 5), note(110, "confirmed"), note(180, "announced"),
  ...Array.from({ length: 15 }, (_, i) => [...(i >= 10 ? [note(101 + 10 * i, "lost", i - 10, 0, "main")] : []), note(101 + 10 * i, "queued", i, Math.min(i + 1, 10), "main")]).flat(),
  note(242, "ping"), note(250, "taken", 5, 9, undefined, 25), note(253, "written", 5), "gcMs 7", "cores 4",
];
const laptop = [note(50, "accepted"), note(60, "encrypted"), note(98, "ready"), note(99, "listening"), note(105, "sink-asks"),
  note(254, "arrived", 5, 10), note(255, "arrived", 6, 20), note(290, "sink-hears"), note(3000, "closing")].map((l) => l.replace("pocketmic-net", "receiver"));

test("the steps of one start", () => {
  const r = readTrial({ name: "x", arm: "six", rate: 48000, code: 0, printed: T + 200e6, phone, laptop });
  assert.deepEqual(
    { lost: r.lost, gaps: r.gaps, openToTaken: r.openToTaken, cpu: r.openToTakenCpu, announce: r.announce, ping: r.ping, firstWrite: r.firstWrite, printed: r.printed, hears: r.sinkHears, before: r.offeredBeforeReady, late: r.producerLateBefore, burst: r.burst, fullest: r.fullest, clockOk: r.clockOk },
    { lost: 5, gaps: 5, openToTaken: 150, cpu: 20, announce: 70, ping: 62, firstWrite: 3, printed: 20, hears: 192, before: 1, late: 83, burst: 1, fullest: 10, clockOk: true },
  );
});

test("only the last connection counts", () => {
  const later = (l) => l.replace(/^\d+/, (t) => String(Number(t) + 5e9));
  const r = readTrial({ name: "x", arm: "warm", rate: 48000, code: 0, printed: 0, phone: [...phone.slice(0, -2), ...phone.map(later)], laptop: [...laptop, ...laptop.map(later)] });
  assert.equal(r.lost, 5);
  assert.equal(r.gaps, 5);
  assert.equal(r.openToTaken, 150);
});

test("a start without READY is a problem, not a good result", () => {
  assert.match(readTrial({ name: "x", arm: "six", rate: 48000, phone: phone.slice(0, 5), laptop: [] }).problem, /never got READY/);
  const text = describeGroup("six", [{ problem: "x" }, readTrial({ name: "x", arm: "six", rate: 48000, phone, laptop })]);
  assert.match(text, /2 starts, 1 without a result, 1 with lost frames, 0 above the limit, lost 5/);
});

test("quantiles", () => {
  assert.deepEqual([0.5, 0.95, 1].map((q) => quantile([5, 1, 3, 2, 4], q)), [3, 5, 5]);
  assert.equal(quantile([null], 0.5), null);
});
