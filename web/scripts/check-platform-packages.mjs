// Checks that npm installed every package the lock file has for this computer's system,
// processor and C library, such as Next.js' compiler (@next/swc-linux-x64-gnu on most Linux
// machines). Those packages are optional to npm, and npm skips an optional package whose
// download fails or times out without an error. The build then fails much later, or Next.js
// tries to download the package again by itself. Run after npm ci: npm run check:install.
import { existsSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const lock = JSON.parse(readFileSync(join(root, "package-lock.json"), "utf8"));

// The C library matters on Linux only. Node.js reports a glibc version where glibc is used.
const libc =
  process.platform === "linux" ? (process.report.getReport().header.glibcVersionRuntime ? "glibc" : "musl") : null;

// The rules npm applies to a package's "os", "cpu" and "libc" lists: "!x" excludes x, and if
// any entry is not an exclusion, the value must be one of those entries.
function allows(list, value) {
  const entries = Array.isArray(list) ? list : [list];
  if (entries.includes(`!${value}`)) return false;
  const required = entries.filter((entry) => !entry.startsWith("!"));
  return required.length === 0 || required.includes("any") || required.includes(value);
}

function isForThisComputer(entry) {
  if (entry.os && !allows(entry.os, process.platform)) return false;
  if (entry.cpu && !allows(entry.cpu, process.arch)) return false;
  // npm installs a package that names a C library only on Linux.
  if (entry.libc && (libc === null || !allows(entry.libc, libc))) return false;
  return true;
}

const missing = Object.entries(lock.packages ?? {})
  .filter(([path, entry]) => path !== "" && (entry.optional || entry.devOptional))
  .filter(([, entry]) => entry.os || entry.cpu || entry.libc)
  .filter(([, entry]) => isForThisComputer(entry))
  .filter(([path]) => !existsSync(join(root, path)))
  .map(([path, entry]) => `${path.replace(/^.*node_modules\//, "")}@${entry.version}`);

if (missing.length > 0) {
  console.error(
    `npm did not install ${missing.length} package(s) built for this computer ` +
      `(${process.platform}, ${process.arch}${libc ? `, ${libc}` : ""}):`,
  );
  for (const name of missing) console.error(`  ${name}`);
  console.error(
    "npm skips such a package without an error when its download fails or times out. " +
      "Run npm ci again; on a slow connection, raise npm's fetch-timeout (milliseconds).",
  );
  process.exit(1);
}
console.log(`All packages built for this computer are installed (${process.platform}, ${process.arch}).`);
