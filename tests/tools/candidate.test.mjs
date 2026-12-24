// Run with: node --test tests/tools/candidate.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { problems } from "./candidate.mjs";

const commit = "ab12cd3" + "0".repeat(33), sum = "1".repeat(64), key = "2".repeat(64);
const guide = (name) => readFileSync(new URL(`../../docs/${name}`, import.meta.url), "utf8").replace(/^> \*\*Pattern\.\*\*.*\r?\n(>.*\r?\n)*\r?\n/m, "")
  .replace(/\bCOMMIT\b/g, "ab12cd3").replace(/\bCHECKSUM\b/g, sum).replace(/\bKEYPRINT\b/g, key);
const good = () => {
  const files = { "Duovaaz-test-ab12cd3.apk": sum, "Duovaaz-windows-x64-unsigned.zip": "3".repeat(64) };
  return {
    commit, files, sums: { ...files }, windowsVersion: `0.1.0+${commit}`,
    apk: { signer: key, app: "io.github.hamzax82ik.pocketmic", version: "0.1.0+ab12cd3" },
    guides: { "INSTALL_A32.md": guide("INSTALL_A32.md"), "A32_CHECKLIST.md": guide("A32_CHECKLIST.md"), "PHYSICAL_TESTING.md": guide("PHYSICAL_TESTING.md") },
  };
};

test("the guides of this repository make a good folder", () => assert.deepEqual(problems(good()), []));

test("anything that does not belong together is noticed", () => {
  const wrong = (change, text) => { const c = good(); change(c); assert.match(problems(c).join("\n"), text); };
  const put = (c, name, from, to) => { assert.ok(c.guides[name].includes(from)); c.guides[name] = c.guides[name].replaceAll(from, to); };
  wrong((c) => { c.sums["Duovaaz-test-ab12cd3.apk"] = key; }, /SHA256SUMS.txt does not fit/);
  wrong((c) => { c.sums["other.apk"] = key; }, /not in the folder/);
  wrong((c) => { c.apk.version = "0.1.0"; }, /does not name ab12cd3/);
  wrong((c) => { c.apk.version = "0.1.0+b7f7da6"; }, /does not name ab12cd3/);
  wrong((c) => { c.apk.app = "org.example"; }, /the APK is org.example/);
  wrong((c) => { c.apk.signer = "4".repeat(64); }, /key of the APK/);
  wrong((c) => { c.windowsVersion = "0.1.0+" + "b".repeat(40); }, /Windows program/);
  wrong((c) => put(c, "INSTALL_A32.md", sum, "5".repeat(64)), /checksum of the APK/);
  wrong((c) => put(c, "INSTALL_A32.md", "Duovaaz-test-ab12cd3", "Duovaaz-test-b7f7da6"), /names the file of b7f7da6/);
  wrong((c) => put(c, "A32_CHECKLIST.md", "ab12cd3", "b7f7da6"), /names commit b7f7da6/);      // the fault that the reviewer found
  wrong((c) => put(c, "A32_CHECKLIST.md", "ab12cd3", "COMMIT"), /still has an empty place/);
});
