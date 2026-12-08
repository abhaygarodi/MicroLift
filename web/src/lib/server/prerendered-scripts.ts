import "server-only";
import { readdirSync, readFileSync } from "node:fs";
import path from "node:path";
import { inlineScriptHashes } from "./content-security-policy";

// The inline scripts Next.js wrote into pages at build time: the shells of partially
// prerendered pages and the whole of fully static ones (the 404 page, for one). They were made
// without a nonce, so the Content Security Policy allows them by their hash. The files are part
// of every build, including the container image, and do not change while the server runs.
// `next dev` prerenders nothing, so there the list is empty and every script carries the nonce.

const PRERENDERED_PAGES = path.join(process.cwd(), ".next", "server", "app");

let hashes: string[] | undefined;

export function prerenderedScriptHashes(): string[] {
  hashes ??= readHashes(PRERENDERED_PAGES);
  return hashes;
}

function readHashes(directory: string): string[] {
  const found = new Set<string>();
  for (const file of htmlFiles(directory)) {
    for (const hash of inlineScriptHashes(readFileSync(file, "utf8"))) found.add(hash);
  }
  return [...found].sort();
}

function htmlFiles(directory: string): string[] {
  let entries;
  try {
    entries = readdirSync(directory, { withFileTypes: true });
  } catch {
    return [];
  }
  return entries.flatMap((entry) => {
    const full = path.join(directory, entry.name);
    if (entry.isDirectory()) return htmlFiles(full);
    return entry.isFile() && entry.name.endsWith(".html") ? [full] : [];
  });
}
