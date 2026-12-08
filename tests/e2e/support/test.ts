import { test as base, expect } from "@playwright/test";

// Every spec imports `test` from here. It fails a test when the site's Content Security Policy
// blocked anything in one of its pages: a script, a picture, an upload, Razorpay's checkout.
// A blocked script usually means a page that silently stops working, which the journey's own
// steps might not notice. Frames of other sites (Razorpay's checkout) keep their own policy
// and are not checked here.

type Guard = { contentSecurityPolicy: void };

export const test = base.extend<Guard>({
  contentSecurityPolicy: [
    async ({ context }, use) => {
      const violations: string[] = [];
      await context.exposeBinding("__e2eReportCspViolation", (_source, report: string) => {
        violations.push(report);
      });
      await context.addInitScript(() => {
        if (window !== window.top) return;
        window.addEventListener(
          "securitypolicyviolation",
          (event) => {
            const report = `${event.effectiveDirective} blocked ${event.blockedURI || "an inline script"} on ${location.pathname}`;
            (window as unknown as { __e2eReportCspViolation: (r: string) => void }).__e2eReportCspViolation(report);
          },
          true,
        );
      });
      await use();
      expect(violations, "the site's Content Security Policy blocked something").toEqual([]);
    },
    { auto: true },
  ],
});

export { expect };
