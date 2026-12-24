// Did every expected test really run? A green tool alone does not show that: a class that is never
// found, or a test that is skipped, does not turn anything red.
//
//   node tests/tools/check-results.mjs GROUP FILE...
//
// FILE is a JUnit report (*.xml), a folder with such reports, the raw output of Android's
// "am instrument -r", or the summary of scripts/test-windows.sh. The expected numbers are in
// tests/expected-tests.txt. Whoever adds or removes a test changes that file too.

import { readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

/** Reads "group class number" lines. */
export function expected(text, group) {
  const lines = text.split(/\r?\n/).map((l) => l.replace(/#.*/, "").trim().split(/\s+/)).filter((l) => l.length === 3);
  return new Map(lines.filter(([g]) => g === group).map(([, name, n]) => [name, Number(n)]));
}

const short = (name) => name.split(".").at(-1);

/** JUnit XML: one entry for each test, with what happened to it. */
export function fromXml(text) {
  return [...text.matchAll(/<testcase\s([^>]*?)(\/>|>([\s\S]*?)<\/testcase>)/g)].map(([, head, , body = ""]) => {
    const value = (key) => head.match(new RegExp(`(?:^|\\s)${key}="([^"]*)"`))?.[1] ?? "?";
    const bad = body.match(/<(failure|error|skipped)\b/)?.[1];
    return { test: value("name"), type: short(value("classname")), result: bad ?? "ok" };
  });
}

/** The raw output of "am instrument -r": a block of lines for the start and for the end of each test. */
export function fromInstrument(text) {
  const tests = [];
  let now = {};
  for (const line of text.split(/\r?\n/)) {
    const [, key, value] = line.match(/^INSTRUMENTATION_STATUS: (class|test)=(.*)$/) ?? [];
    if (key) now[key] = value.trim();
    const code = line.match(/^INSTRUMENTATION_STATUS_CODE: (-?\d+)/)?.[1];
    if (code === undefined) continue;
    if (code !== "1") tests.push({ test: now.test ?? "?", type: short(now.class ?? "?"), result: code === "0" ? "ok" : `code ${code}` });
    now = {};
  }
  if (!/^INSTRUMENTATION_CODE: -1\s*$/m.test(text)) tests.push({ test: "the end of the run", type: "?", result: "missing, the test program stopped early" });
  return tests;
}

/** The lines of scripts/test-windows.sh, for example "AudioTests: ok Total: 14, Errors: 0, ...". */
export function fromWindows(text) {
  return [...text.matchAll(/^(\w+): (.*)$/gm)].filter(([, , rest]) => /Total:|FAILED/.test(rest)).flatMap(([, type, rest]) => {
    const total = Number(rest.match(/^ok Total: (\d+), Errors: 0, Failed: 0, Skipped: 0, Not Run: 0,/)?.[1] ?? 0);
    return total ? Array.from({ length: total }, (_, i) => ({ test: `${i + 1}`, type, result: "ok" })) : [{ test: rest.trim(), type, result: "not all passed" }];
  });
}

/** Returns everything that is wrong. An empty list means: exactly the expected tests ran, and all passed. */
export function problems(wanted, tests) {
  const found = [], seen = new Set(), counts = new Map();
  if (!wanted.size) found.push("no tests are expected for this group, so the name of the group is wrong");
  for (const { test, type, result } of tests) {
    if (result !== "ok") found.push(`${type}.${test}: ${result}`);
    if (seen.has(`${type}.${test}`)) found.push(`${type}.${test} is there twice`);
    seen.add(`${type}.${test}`);
    counts.set(type, (counts.get(type) ?? 0) + 1);
  }
  for (const [type, n] of wanted) if ((counts.get(type) ?? 0) !== n) found.push(`${type}: ${counts.get(type) ?? 0} tests ran, expected ${n}`);
  for (const type of counts.keys()) if (!wanted.has(type)) found.push(`${type} is not in tests/expected-tests.txt`);
  return found;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const [group, ...paths] = process.argv.slice(2);
  const files = paths.flatMap((p) => statSync(p).isDirectory() ? readdirSync(p).filter((f) => f.endsWith(".xml")).map((f) => join(p, f)) : [p]);
  const tests = files.flatMap((f) => {
    const text = readFileSync(f, "utf8");
    return f.endsWith(".xml") ? fromXml(text) : /^INSTRUMENTATION_/m.test(text) ? fromInstrument(text) : fromWindows(text);
  });
  const wanted = expected(readFileSync(new URL("../expected-tests.txt", import.meta.url), "utf8"), group);
  if (group !== "windows") for (const t of tests) console.log(`  ${t.result.padEnd(8)} ${t.type}.${t.test}`);
  const wrong = problems(wanted, tests);
  for (const w of wrong) console.log(`WRONG: ${w}`);
  console.log(`${group}: ${tests.filter((t) => t.result === "ok").length} tests passed, ${[...wanted.values()].reduce((a, b) => a + b, 0)} expected${wrong.length ? "" : ", none skipped"}`);
  process.exitCode = wrong.length ? 1 : 0;
}
