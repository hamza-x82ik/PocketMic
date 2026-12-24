// Turns the notes of one start into numbers. Tested by startup-report.test.mjs.
//
// A note is: clock (ns) computing time (ns) thread event number extra.
// Both programs use the same clock of Windows. "clockOk" checks it: a message cannot arrive before it was sent.

const parse = (line) => {
  const m = /^(\d+) (\d+) (\S+) (\S+) (-?\d+) (-?\d+)$/.exec(line);
  return m && { at: Number(m[1]), cpu: Number(m[2]), thread: m[3], what: m[4], number: Number(m[5]), extra: Number(m[6]) };
};
const ms = (from, to) => (from && to ? Math.round((to.at - from.at) / 1e4) / 100 : null);

/** The last connection counts: the only one of a cold start, the second one of a warm start. */
export function readTrial({ name, arm, rate, code, printed, phone, laptop }) {
  const all = phone.map(parse).filter(Boolean), pc = laptop.map(parse).filter(Boolean);
  const begin = all.findLastIndex((e) => e.what === "ready-read");
  if (begin < 0) return { name, arm, rate, problem: "the phone program never got READY" };
  const before = all.slice(0, begin), after = all.slice(begin);
  const first = (what, list = after) => list.find((e) => e.what === what);
  const last = (what) => before.findLast((e) => e.what === what);
  const open = first("ready-open"), taken = first("taken"), written = first("written");
  const second = after.filter((e) => open && e.at - open.at < 1e9);
  const pcReady = pc.findLast((e) => e.what === "ready" || e.what === "encrypted") && pc.findLast((e) => e.what === "ready");
  const pcAfter = pcReady ? pc.slice(pc.lastIndexOf(pcReady)) : [];
  const arrived = pcAfter.filter((e) => e.what === "arrived");

  // Frames that the program offered in one go because it was late itself. A pause of 2 ms ends the group.
  const offers = second.filter((e) => e.what === "queued");
  let burst = 0, run = 0;
  offers.forEach((e, i) => { run = i > 0 && e.at - offers[i - 1].at < 2e6 ? run + 1 : 1; burst = Math.max(burst, run); });

  // How long a frame was on its way, and the longest time in which the receiver read nothing.
  const sentAt = new Map(second.filter((e) => e.what === "written").map((e) => [e.number, e.at]));
  const early = arrived.filter((e) => open && e.at - open.at < 1.5e9);
  const slowest = Math.max(0, ...early.map((e) => (sentAt.has(e.number) ? ms({ at: sentAt.get(e.number) }, e) : 0)));
  const silent = Math.max(0, ...early.slice(1).map((e, i) => ms(early[i], e)));

  let expected = 0, gaps = 0;
  for (const e of arrived) { gaps += Math.max(0, e.number - expected); expected = e.number + 1; }

  return {
    name, arm, rate, code,
    lost: after.filter((e) => e.what === "lost").length,
    gaps,                                                 // the same, counted by the receiver
    // The way to READY. Sound before it is not sent and not counted as lost, so it is reported here.
    startToReady: ms(all.find((e) => e.what === "start"), after[0]),
    offeredBeforeReady: all.slice(0, begin).filter((e) => e.what === "refused-not-ready").length,
    connect: ms(last("connect"), last("connected")), tls: ms(last("connected"), last("tls")), greeting: ms(last("hello"), after[0]),
    // From here on the phone's queue is open. Whatever delays the first "taken" fills it.
    confirm: ms(open, first("confirmed")), announce: ms(first("confirmed"), first("announced")), ping: ms(first("announced"), first("ping")),
    pingToTaken: ms(first("ping"), taken), openToTaken: ms(open, taken), openToTakenCpu: open && taken ? Math.round((taken.cpu - open.cpu) / 1e4) / 100 : null,
    firstWrite: ms(taken, written),
    longestWrite: Math.max(0, ...second.filter((e) => e.what === "written").map((e) => ms(second.findLast((t) => t.what === "taken" && t.at <= e.at) ?? e, e))),
    producerLate: Math.round(Math.max(0, ...second.filter((e) => e.what === "due").map((e) => e.extra)) / 1e4) / 100,
    producerLateBefore: Math.round(Math.max(0, ...before.filter((e) => e.what === "due").map((e) => e.extra)) / 1e4) / 100,
    burst, fullest: Math.max(0, ...offers.map((e) => e.extra)),
    // The laptop
    pcReadyToListening: ms(pcReady, pcAfter.find((e) => e.what === "listening")),
    pcReadyToFirst: ms(pcReady, arrived[0]), flight: ms(written, arrived[0]), slowestFlight: slowest, receiverSilent: silent,
    sinkAsks: ms(pcReady, pc.findLast((e) => e.what === "sink-asks")), sinkHears: ms(pcReady, pcAfter.find((e) => e.what === "sink-hears")),
    // The test program that reads the text "Live"
    printed: first("announced") && printed ? Math.round((printed - first("announced").at) / 1e4) / 100 : null,
    gcMs: Number(/^gcMs (\d+)/m.exec(phone.join("\n"))?.[1] ?? -1),
    clockOk: !pcReady || pcReady.at - after[0].at < 1e6 || pcReady.at - open?.at < 5e6,
  };
}

export function quantile(values, q) {
  const sorted = values.filter((v) => typeof v === "number").sort((a, b) => a - b);
  return sorted.length ? sorted[Math.min(sorted.length - 1, Math.ceil(q * sorted.length) - 1)] : null;
}

export function describeGroup(title, results) {
  const good = results.filter((r) => !r.problem);
  const show = (key) => `${key} ${[0.5, 0.95, 1].map((q) => quantile(good.map((r) => r[key]), q)).join("/")}`;
  const lost = good.map((r) => r.lost);
  return `${title}: ${results.length} starts, ${results.length - good.length} without a result, `
    + `${lost.filter((n) => n > 0).length} with lost frames, ${lost.filter((n) => n > 10).length} above the limit, lost ${lost.filter((n) => n > 0).join(" ") || "none"}\n`
    + `    median/95%/max in ms: ${["startToReady", "openToTaken", "openToTakenCpu", "confirm", "announce", "ping", "pingToTaken", "firstWrite", "longestWrite", "producerLate", "burst", "fullest", "pcReadyToListening", "pcReadyToFirst", "slowestFlight", "receiverSilent", "sinkHears", "printed"].map(show).join(", ")}`;
}
