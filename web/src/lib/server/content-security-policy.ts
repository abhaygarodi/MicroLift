import { createHash } from "node:crypto";

// The Content Security Policy of every page. An inline script runs only if it carries this
// response's nonce or is one Next.js wrote into a page at build time (allowed by its hash).
// Script files come from this site, or Razorpay's checkout. An injected <script>, an inline
// event handler or eval does not run.
//
// Why not 'strict-dynamic' with a nonce only: pages are partially prerendered (Cache
// Components). The prerendered shell is written at build time, when there is no nonce, so its
// script tags carry none. Next.js puts the nonce on everything it renders per request, and the
// shell's scripts are allowed by their source ('self') and their hash.

/** Where Razorpay's checkout lives. Our page loads its script; its form opens in a frame. */
const RAZORPAY_SCRIPT = "https://checkout.razorpay.com";
const RAZORPAY_FRAMES = ["https://api.razorpay.com", "https://checkout.razorpay.com"];
/** Razorpay's checkout reports its own errors here from inside this page. */
const RAZORPAY_REPORTS = "https://lumberjack.razorpay.com";

export type PolicyOptions = {
  /** A fresh random value for this response only. */
  nonce: string;
  /** Hashes ("sha256-...") of the inline scripts in the pages prerendered at build time. */
  prerenderedScripts: readonly string[];
  /** Where browsers fetch campaign pictures and send uploads: the storage server or CDN. */
  storageOrigins: readonly string[];
  /** `next dev` needs eval for its error overlay; a production build never does. */
  development: boolean;
};

export function contentSecurityPolicy({
  nonce,
  prerenderedScripts,
  storageOrigins,
  development,
}: PolicyOptions): string {
  const storage = storageOrigins.join(" ");
  const scripts = ["'self'", `'nonce-${nonce}'`, ...prerenderedScripts.map((hash) => `'${hash}'`), RAZORPAY_SCRIPT];
  if (development) scripts.push("'unsafe-eval'");
  const directives = [
    "default-src 'self'",
    `script-src ${scripts.join(" ")}`,
    // React writes style attributes (a progress bar's width). Styles cannot run code.
    "style-src 'self' 'unsafe-inline'",
    `img-src 'self' data: blob: ${storage}`.trim(),
    "font-src 'self'",
    `connect-src 'self' ${storage} ${RAZORPAY_REPORTS}`.replace(/\s+/g, " "),
    `frame-src ${RAZORPAY_FRAMES.join(" ")}`,
    "form-action 'self'",
    "base-uri 'self'",
    "object-src 'none'",
    "frame-ancestors 'none'",
  ];
  return directives.join("; ");
}

/**
 * The CSP hashes of a page's inline scripts: what a browser hashes is the exact text between
 * the tags. Scripts with a src are files and are left out.
 */
export function inlineScriptHashes(html: string): string[] {
  const hashes = new Set<string>();
  for (const [, attributes, body] of html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)) {
    if (/\bsrc\s*=/i.test(attributes) || body.length === 0) continue;
    hashes.add(`sha256-${createHash("sha256").update(body, "utf8").digest("base64")}`);
  }
  return [...hashes];
}

/** 128 random bits, base64: a value an attacker cannot guess for the page they inject into. */
export function newNonce(): string {
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  return Buffer.from(bytes).toString("base64");
}

/**
 * Reads the storage setting: origins separated by spaces or commas. Anything that is not an
 * http(s) origin is dropped, so a typo cannot open the policy to every address.
 */
export function parseOrigins(value: string): string[] {
  const origins = new Set<string>();
  for (const entry of value.split(/[\s,]+/)) {
    if (!entry) continue;
    try {
      const url = new URL(entry);
      if ((url.protocol === "https:" || url.protocol === "http:") && url.host) origins.add(url.origin);
    } catch {
      // Not an address: ignored.
    }
  }
  return [...origins];
}
