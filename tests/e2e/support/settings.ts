import { existsSync, readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
export const e2eRoot = path.resolve(here, "..");
const repoRoot = path.resolve(e2eRoot, "../..");

/**
 * A value from the stack's .env, so a local run needs no extra setup. A pipeline passes the
 * E2E_* variables instead. Values read here are never printed or written to a report.
 */
function fromDotEnv(name: string): string | undefined {
  const file = process.env.E2E_ENV_FILE ?? path.join(repoRoot, ".env");
  if (!existsSync(file)) return undefined;
  for (const line of readFileSync(file, "utf8").split(/\r?\n/)) {
    if (line.startsWith(`${name}=`)) return line.slice(name.length + 1).trim() || undefined;
  }
  return undefined;
}

export const settings = {
  /** The web app under test. */
  baseUrl: process.env.E2E_BASE_URL ?? `http://localhost:${fromDotEnv("WEB_V2_PORT") ?? "3001"}`,
  /** Mailpit, which catches the emails the stack sends (confirmation, reset and invitation links). */
  mailUrl: process.env.E2E_MAIL_URL ?? "http://localhost:8025",
};

/** The administrator the stack was started with. It only invites the suite's own administrators. */
export function bootstrapAdmin(): { email: string; password: string } {
  const email = process.env.E2E_ADMIN_EMAIL ?? fromDotEnv("MICROLIFT_BOOTSTRAP_ADMIN_EMAIL");
  const password = process.env.E2E_ADMIN_PASSWORD ?? fromDotEnv("MICROLIFT_BOOTSTRAP_ADMIN_PASSWORD");
  if (!email || !password) {
    throw new Error("Set E2E_ADMIN_EMAIL and E2E_ADMIN_PASSWORD, or run next to the stack's .env file.");
  }
  return { email, password };
}

/** Files written by the global setup for the tests: sessions of the suite's administrators. */
export const authDir = path.join(e2eRoot, ".auth");
export const runFile = path.join(authDir, "run.json");
export const adminState = (which: "A" | "B") => path.join(authDir, `admin-${which}.json`);

export const fixture = (name: string) => path.join(e2eRoot, "fixtures", name);
