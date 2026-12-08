import path from "node:path";
import type { NextConfig } from "next";

const projectRoot = path.resolve(__dirname);

/**
 * Sent with every answer. Pages get a full Content Security Policy with a fresh nonce from
 * src/proxy.ts, which replaces the short one here; this one covers API answers and files.
 */
const securityHeaders = [
  { key: "Content-Security-Policy", value: "base-uri 'self'; object-src 'none'; frame-ancestors 'none'" },
  { key: "X-Frame-Options", value: "DENY" },
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=()" },
  // Browsers ignore this over plain http, so it is safe on a developer's machine.
  { key: "Strict-Transport-Security", value: "max-age=31536000" },
];

const nextConfig: NextConfig = {
  // A self-contained server in .next/standalone, which the container image runs.
  output: "standalone",
  outputFileTracingRoot: projectRoot,
  poweredByHeader: false,
  cacheComponents: true,
  partialPrefetching: true,
  turbopack: {
    // Without this, a package-lock.json higher up the disk is taken for the workspace root.
    root: projectRoot,
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
  async headers() {
    return [{ source: "/:path*", headers: securityHeaders }];
  },
};

export default nextConfig;
