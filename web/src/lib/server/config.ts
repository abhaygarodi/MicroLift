import "server-only";
import { parseOrigins } from "./content-security-policy";

// Settings read on the server when a request is handled, so one built image runs in every
// environment. None of these reach the browser.

function setting(name: string, fallback: string): string {
  const value = process.env[name]?.trim();
  return value ? value : fallback;
}

/** Where the API gateway is, as seen from this server (inside compose: http://api-gateway:8080). */
export function apiUrl(): string {
  return setting("API_URL", "http://localhost:8080").replace(/\/+$/, "");
}

/**
 * Whether cookies are marked Secure (sent over HTTPS only). On unless this is a developer's
 * machine served over plain http; COOKIE_SECURE=false turns it off explicitly.
 */
export function secureCookies(): boolean {
  const configured = process.env.COOKIE_SECURE?.trim().toLowerCase();
  if (configured === "true") return true;
  if (configured === "false") return false;
  return process.env.NODE_ENV === "production";
}

/**
 * How many proxies in front of this site are ours: 1 behind the load balancer, which adds the
 * address it saw to X-Forwarded-For. With nothing in front, Next's own server fills the header.
 * This site must only be reachable through those proxies, or the address can be made up.
 */
export function trustedProxyHops(): number {
  const hops = Number.parseInt(setting("TRUSTED_PROXY_HOPS", "1"), 10);
  return Number.isInteger(hops) && hops >= 0 ? hops : 1;
}

/**
 * Where browsers load campaign pictures from and send uploads to: the S3 bucket's and the
 * CDN's addresses in production, RustFS on a developer's machine. Separated by spaces or
 * commas. Pages may load and send files only there (Content Security Policy).
 */
export function storageOrigins(): string[] {
  return parseOrigins(setting("STORAGE_ORIGINS", "http://localhost:9000"));
}

/** How long a call to the API may take before the page gives up. */
export const API_TIMEOUT_MS = 10_000;
