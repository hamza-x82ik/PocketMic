// Run with: node --test tests/tools/check-results.test.mjs
import assert from "node:assert/strict";
import { test } from "node:test";
import { expected, fromInstrument, fromWindows, fromXml, problems } from "./check-results.mjs";

const wanted = expected("# comment\napp ATest 2   # why\nother BTest 1\n", "app");
const xml = (a, b) => `<testsuite tests="2"><testcase name="one" classname="x.y.ATest" time="1"${a}<testcase classname="x.y.ATest" name="two"${b}</testsuite>`;
const block = (name, code) => `INSTRUMENTATION_STATUS: class=x.y.ATest\r\nINSTRUMENTATION_STATUS: test=${name}\r\nINSTRUMENTATION_STATUS_CODE: 1\r\n` +
  `INSTRUMENTATION_STATUS: class=x.y.ATest\r\nINSTRUMENTATION_STATUS: test=${name}\r\nINSTRUMENTATION_STATUS_CODE: ${code}\r\n`;
const END = "INSTRUMENTATION_RESULT: stream=\r\nOK (2 tests)\r\nINSTRUMENTATION_CODE: -1\r\n";

test("only the lines of the group count", () => assert.deepEqual([...wanted], [["ATest", 2]]));

test("a complete report passes", () => {
  assert.deepEqual(problems(wanted, fromXml(xml("/>", "></testcase>"))), []);
  assert.deepEqual(problems(wanted, fromInstrument(block("one", 0) + block("two", 0) + END)), []);
  assert.deepEqual(problems(wanted, fromWindows("ATest: ok Total: 2, Errors: 0, Failed: 0, Skipped: 0, Not Run: 0, Time: 1.0s\n")), []);
});

test("a test that is missing, skipped, failed or unknown is noticed", () => {
  const wrong = (tests) => assert.notDeepEqual(problems(wanted, tests), []);
  wrong([]);
  wrong(fromXml(xml("/>", "></testcase>")).slice(1));
  for (const bad of ["skipped", "failure", "error"]) wrong(fromXml(xml("/>", `><${bad} message="x"/></testcase>`)));
  for (const code of [-1, -2, -3, -4]) wrong(fromInstrument(block("one", 0) + block("two", code) + END));
  wrong(fromInstrument(block("one", 0) + block("one", 0) + END));                 // the same test twice
  wrong(fromInstrument(block("one", 0) + block("two", 0)));                       // the program crashed at the end
  wrong([...fromXml(xml("/>", "></testcase>")), { test: "three", type: "NewTest", result: "ok" }]);
  wrong(fromWindows("ATest: ok Total: 2, Errors: 0, Failed: 0, Skipped: 1, Not Run: 0, Time: 1.0s\n"));
  wrong(fromWindows("ATest: ok Total: 20, Errors: 0, Failed: 0, Skipped: 0, Not Run: 0, Time: 1.0s\n"));
  wrong(fromWindows("ATest: FAILED (124) \n"));
  assert.notDeepEqual(problems(expected("app ATest 2", "ap"), []), []);           // a wrong group name
});
