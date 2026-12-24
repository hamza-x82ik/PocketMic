// Makes the private folder for a test on the real phone, and checks that everything in it belongs together.
//
//   node tests/tools/candidate.mjs make FOLDER COMMIT SIGNED.apk WINDOWS.zip
//   node tests/tools/candidate.mjs check FOLDER
//
// "make" copies the guides of this repository and fills in the capital words COMMIT, CHECKSUM and
// KEYPRINT. Nobody types them by hand, so a guide cannot name an older build. Nothing is uploaded.
// Build the tool that reads the APK first: cd android && ./gradlew :apk-sign:installDist

import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { cpSync, existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("../../", import.meta.url));
const APP = "io.github.hamzax82ik.pocketmic";
const GUIDES = ["INSTALL_A32.md", "A32_CHECKLIST.md", "PHYSICAL_TESTING.md"];
const WINDOWS = "Duovaaz-windows-x64-unsigned.zip";
const sha256 = (data) => createHash("sha256").update(data).digest("hex");

/** Everything that does not fit together. An empty list means the folder is good. */
export function problems({ commit, guides, sums, files, apk, windowsVersion }) {
  const found = [], short = commit.slice(0, 7), name = `Duovaaz-test-${short}.apk`;
  for (const [file, sum] of Object.entries(files)) if (sums[file] !== sum) found.push(`SHA256SUMS.txt does not fit ${file}`);
  for (const file of Object.keys(sums)) if (!files[file]) found.push(`${file} is in SHA256SUMS.txt but not in the folder`);
  if (!files[name]) found.push(`${name} is missing`);
  if (!files[WINDOWS]) found.push(`${WINDOWS} is missing`);
  if (apk.app !== APP) found.push(`the APK is ${apk.app}, not ${APP}`);
  if (!new RegExp(`^\\d+\\.\\d+\\.\\d+\\+${short}$`).test(apk.version)) found.push(`the version of the APK is ${apk.version}, it does not name ${short}`);
  if (!windowsVersion.endsWith(`+${commit}`)) found.push(`the Windows program is version ${windowsVersion}, not ${commit}`);
  for (const [guide, text] of Object.entries(guides)) {
    if (/\b(COMMIT|CHECKSUM|KEYPRINT)\b/.test(text)) found.push(`${guide} still has an empty place`);
    for (const [, other] of text.matchAll(/Duovaaz-test-([0-9a-f]{7})\b/g)) if (other !== short) found.push(`${guide} names the file of ${other}`);
    for (const [, other] of text.matchAll(/commit `([0-9a-f]{7,40})`/g)) if (!commit.startsWith(other)) found.push(`${guide} names commit ${other}`);
  }
  const install = guides["INSTALL_A32.md"] ?? "";
  if (!install.includes(files[name])) found.push("the guide does not show the checksum of the APK");
  if (!install.includes(apk.signer)) found.push("the guide does not show the key of the APK");
  if (!(guides["A32_CHECKLIST.md"] ?? "").includes(`commit \`${short}\``)) found.push("the checklist does not name the commit");
  return found;
}

/** Asks the signing tool. It fails if the signature is not valid or if it is a debug build. */
function readApk(file) {
  const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, "bin", "java") : "java";
  const out = execFileSync(java, ["-cp", join(root, "android/apk-sign/build/install/apk-sign/lib/*"), "MainKt", "check", file], { encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] });
  const value = (pattern) => out.match(pattern)?.[1] ?? "unknown";
  return { signer: value(/Key fingerprint \(SHA-256\): (\w+)/), app: value(/^App: (\S+)/m), version: value(/^Version: (\S+)/m) };
}

/** The version that Windows shows for the program. It is stored as UTF-16 text behind its name. */
function readWindows(zip) {
  const entry = execFileSync("tar", ["-tf", zip], { encoding: "utf8" }).split(/\r?\n/).find((l) => /(^|\/)Duovaaz\.exe$/.test(l));
  if (!entry) return "unknown, Duovaaz.exe is missing";
  const exe = execFileSync("tar", ["-xOf", zip, entry], { maxBuffer: 1 << 30 });
  const at = exe.lastIndexOf(Buffer.from("ProductVersion", "utf16le"));
  return at < 0 ? "unknown" : exe.subarray(at, at + 200).toString("utf16le").match(/\d+\.\d+\.\d+\+[0-9a-f]{40}/)?.[0] ?? "unknown";
}

function check(folder) {
  const all = readdirSync(folder), sums = {}, files = {}, guides = {};
  for (const [, sum, file] of readFileSync(join(folder, "SHA256SUMS.txt"), "utf8").matchAll(/^([0-9a-f]{64}) [ *](.+?)\r?$/gm)) sums[file] = sum;
  for (const file of all) if (file !== "SHA256SUMS.txt") files[file] = sha256(readFileSync(join(folder, file)));
  for (const file of GUIDES) guides[file] = existsSync(join(folder, file)) ? readFileSync(join(folder, file), "utf8") : "";
  const commit = readFileSync(join(folder, "COMMIT.txt"), "utf8").trim();
  const name = all.find((f) => /^Duovaaz-test-.*\.apk$/.test(f));
  const apk = readApk(join(folder, name)), windowsVersion = readWindows(join(folder, WINDOWS));
  console.log(`commit   ${commit}\nAPK      ${files[name]}  ${name}\nversion  ${apk.version}\nkey      ${apk.signer}\nWindows  ${files[WINDOWS]}  ${windowsVersion}`);
  const found = problems({ commit, guides, sums, files, apk, windowsVersion });
  for (const f of found) console.log(`WRONG: ${f}`);
  console.log(found.length ? "Do not use this folder." : "Everything in the folder belongs together.");
  process.exitCode = found.length ? 1 : 0;
}

function make(folder, commit, apk, windows) {
  if (!/^[0-9a-f]{40}$/.test(commit)) throw new Error("The commit must have all 40 characters.");
  if (existsSync(folder)) throw new Error(`${folder} already exists. Nothing was changed.`);
  const short = commit.slice(0, 7), name = `Duovaaz-test-${short}.apk`, { signer } = readApk(apk);
  mkdirSync(folder, { recursive: true });
  cpSync(apk, join(folder, name));
  cpSync(windows, join(folder, WINDOWS));
  writeFileSync(join(folder, "COMMIT.txt"), commit + "\n");
  for (const guide of GUIDES) {
    const text = readFileSync(join(root, "docs", guide), "utf8").replace(/^> \*\*Pattern\.\*\*.*\r?\n(>.*\r?\n)*\r?\n/m, "");
    writeFileSync(join(folder, guide), text.replace(/\bCOMMIT\b/g, short).replace(/\bCHECKSUM\b/g, sha256(readFileSync(apk))).replace(/\bKEYPRINT\b/g, signer));
  }
  const lines = readdirSync(folder).sort().map((f) => `${sha256(readFileSync(join(folder, f)))} *${f}`);
  writeFileSync(join(folder, "SHA256SUMS.txt"), lines.join("\n") + "\n");
  check(folder);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const [what, ...args] = process.argv.slice(2);
  if (what === "make" && args.length === 4) make(...args);
  else if (what === "check" && args.length === 1) check(...args);
  else { console.log("Usage: see the top of this file."); process.exitCode = 2; }
}
