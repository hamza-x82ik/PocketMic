// Finds the project's first name, PocketMic, in places where people would see it.
// Some names have to stay: a new one would lose pairings or settings, or break old versions.
// Usage: node tests/branding/check.mjs
import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";

const git = (...args) => execFileSync("git", args, { encoding: "utf8", maxBuffer: 1e8 });

// Text that may contain the old name, and why.
const allowed = [
  /io[./]github[./]hamzax82ik[./]pocketmic/g,                  // Android app ID and code packages
  /pocketmic:\/\/pair/g,                                       // pairing code, protocol version 1
  /getSharedPreferences\("pocketmic"/g, /pocketmic-credential/g, // the phone's saved pairing and its key
  /CN=PocketMic Receiver/g,                                    // in the certificate of the PC
  /"pocketmic"/g,                                              // host name inside the TLS connection, never shown
  /LOCALAPPDATA(%\\| ')PocketMic/g, /LocalApplicationData\), "PocketMic"/g, /Path\.Combine\(local, "PocketMic"\)/g, // the PC's data folder
  /POCKETMIC_DATA/g, /Local\\PocketMic\.Receiver/g,            // test setting, and the "already running" lock
  /PocketMic\.(App|Core|Cli|Preview|Tests)\b/g, /PocketMic\.slnx/g, /(namespace|using( static)?) PocketMic/g, // folders and namespaces
  /PocketMicTheme/g, /Theme\.PocketMic/g, /forPocketMic/g, /ic_stat_pocketmic(_muted)?/g, // names inside the code
  /pocketmic-(open|release|capture|capture-stop|net|guard|stop|watch|read|fingerprint|)(?=["$])/g, // names of threads
  /pocketmic-(test|e2e|smoke)-?/g, /\/tmp\/pocketmic-/g, /pocketmic-(failed|release|notifications-off|\*)/g, // temporary files of tests
  /github\.com\/hamza-x82ik\/PocketMic/g, /hamza-x82ik\/PocketMic/g, // until the repository is renamed
];

// Files that tell the history or explain the old name.
const history = new Set([
  "tests/branding/check.mjs", "scripts/build-msix.ps1", ".gitignore", "CHANGELOG.md", "CODEX_UI_HANDOFF.md",
  "docs/RENAMING.md", "docs/STORE.md", "docs/SIGNING.md",
  "android/app/src/androidTest/kotlin/io/github/hamzax82ik/pocketmic/KeptPairingTest.kt",
]);
// In all other documents, only a sentence that says so may name it.
const explains = /(called|named|first name|old name|formerly) .{0,40}PocketMic|(update|forgotten|contain|from) PocketMic|PocketMic (before|by Kariha)/i;

// These must exist, or existing users lose something.
const required = {
  "android/app/build.gradle.kts": ['applicationId = "io.github.hamzax82ik.pocketmic"'],
  "android/app/src/main/kotlin/io/github/hamzax82ik/pocketmic/PairingStore.kt": ['getSharedPreferences("pocketmic"', '"pocketmic-credential"'],
  "android/core/src/main/kotlin/io/github/hamzax82ik/pocketmic/core/Pairing.kt": ['"pocketmic://pair?"'],
  "windows/PocketMic.Core/Security/PairingUri.cs": ['"pocketmic://pair?"'],
  "windows/PocketMic.Core/Security/AppPaths.cs": ['LocalApplicationData), "PocketMic")'],
  "windows/PocketMic.App/Program.cs": ["Local\\PocketMic.Receiver"],
};

const problems = [];
for (const file of git("ls-files", "-z").split("\0").filter(Boolean)) {
  const clean = (text) => allowed.reduce((rest, rule) => rest.replace(rule, ""), text);
  if (/pocket ?mic/i.test(clean(file))) problems.push(`${file}: the file name`);
  if (history.has(file) || /\.(png|ico|jar)$/.test(file)) continue;
  readFileSync(file, "utf8").split("\n").forEach((line, i) => {
    if (/pocket ?mic/i.test(clean(line)) && !explains.test(line)) problems.push(`${file}:${i + 1}: ${line.trim().slice(0, 140)}`);
  });
}
for (const [file, texts] of Object.entries(required)) {
  const content = readFileSync(file, "utf8");
  for (const text of texts) if (!content.includes(text)) problems.push(`${file}: "${text}" is missing. Existing users would lose their pairing.`);
}

if (problems.length) {
  console.error(`${problems.length} problems with the name:\n` + problems.join("\n"));
  process.exit(1);
}
console.log("No forgotten PocketMic, and every name that has to stay is there.");
