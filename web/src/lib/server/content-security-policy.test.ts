/** @jest-environment node */
import { createHash } from "node:crypto";
import { contentSecurityPolicy, inlineScriptHashes, newNonce, parseOrigins } from "./content-security-policy";

function directives(policy: string): Map<string, string[]> {
  return new Map(
    policy.split(";").map((directive) => {
      const [name, ...sources] = directive.trim().split(/\s+/);
      return [name, sources];
    }),
  );
}

const production = {
  nonce: "bm9uY2UtZm9yLXRlc3Q=",
  prerenderedScripts: ["sha256-abc="],
  storageOrigins: ["https://files.microlift.example"],
  development: false,
};

test("scripts run only with the nonce, a build-time hash, from this site or from Razorpay's checkout", () => {
  const scripts = directives(contentSecurityPolicy(production)).get("script-src");

  expect(scripts).toEqual(["'self'", "'nonce-bm9uY2UtZm9yLXRlc3Q='", "'sha256-abc='", "https://checkout.razorpay.com"]);
  expect(scripts).not.toContain("'unsafe-inline'");
  expect(scripts).not.toContain("'unsafe-eval'");
});

test("eval is allowed only for the development server", () => {
  const scripts = directives(contentSecurityPolicy({ ...production, development: true })).get("script-src");

  expect(scripts).toContain("'unsafe-eval'");
});

test("pictures and uploads may use the storage addresses, and nothing else outside the site", () => {
  const policy = directives(contentSecurityPolicy(production));

  expect(policy.get("img-src")).toEqual(["'self'", "data:", "blob:", "https://files.microlift.example"]);
  expect(policy.get("connect-src")).toEqual([
    "'self'",
    "https://files.microlift.example",
    "https://lumberjack.razorpay.com",
  ]);
  expect(policy.get("default-src")).toEqual(["'self'"]);
});

test("the page cannot be framed, post forms elsewhere, change its base or load plug-ins", () => {
  const policy = directives(contentSecurityPolicy(production));

  expect(policy.get("frame-ancestors")).toEqual(["'none'"]);
  expect(policy.get("form-action")).toEqual(["'self'"]);
  expect(policy.get("base-uri")).toEqual(["'self'"]);
  expect(policy.get("object-src")).toEqual(["'none'"]);
  expect(policy.get("frame-src")).toEqual(["https://api.razorpay.com", "https://checkout.razorpay.com"]);
});

test("without storage addresses the policy is still well formed", () => {
  const policy = contentSecurityPolicy({ ...production, storageOrigins: [] });

  expect(policy).not.toMatch(/\s;|\s{2}/);
  expect(directives(policy).get("img-src")).toEqual(["'self'", "data:", "blob:"]);
});

test("inline scripts are hashed as the browser hashes them; script files and empty tags are left out", () => {
  const body = "requestAnimationFrame(function(){$RT=performance.now()});";
  const html =
    `<script>${body}</script><script src="/_next/static/chunks/a.js" async=""></script>` +
    `<script async="" src="/b.js"></script><script></script><script nonce="x">${body}</script>`;

  expect(inlineScriptHashes(html)).toEqual([`sha256-${createHash("sha256").update(body).digest("base64")}`]);
});

test("each nonce is new, long and safe to put in a header", () => {
  const nonces = new Set(Array.from({ length: 50 }, () => newNonce()));

  expect(nonces.size).toBe(50);
  for (const nonce of nonces) expect(nonce).toMatch(/^[A-Za-z0-9+/]{22}==$/);
});

test("storage addresses are reduced to origins and anything that is not one is dropped", () => {
  expect(
    parseOrigins(
      "https://files.microlift.example/bucket, http://localhost:9000  'unsafe-inline' * javascript:alert(1)",
    ),
  ).toEqual(["https://files.microlift.example", "http://localhost:9000"]);
  expect(parseOrigins("")).toEqual([]);
});
