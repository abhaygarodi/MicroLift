import { readFileSync } from "node:fs";
import { randomUUID } from "node:crypto";
import { type APIRequestContext, type APIResponse, expect, request } from "@playwright/test";
import { indiaDate, STORY, testPassword, uniqueEmail } from "./data";
import { fixture, settings } from "./settings";

// Test data is made through the web app's own /api routes, as a signed-in browser would: the
// session is in the context's cookies, and every write names this site as its origin.

export type Role = "DONOR" | "BENEFICIARY";
export type Account = { id: number; email: string; password: string; fullName: string };

const ORIGIN = { origin: settings.baseUrl };

/** A client of the site with its own cookies; pass a saved session to act as that user. */
export function siteClient(storageState?: string): Promise<APIRequestContext> {
  return request.newContext({ baseURL: settings.baseUrl, storageState });
}

/**
 * Sends again while the answer is 429. Sign-in, registration and password links are limited
 * per address (a burst of 10, then one a second), and a test run makes several of each.
 */
async function patiently(send: () => Promise<APIResponse>): Promise<APIResponse> {
  for (let attempt = 1; ; attempt++) {
    const response = await send();
    if (response.status() !== 429 || attempt === 12) return response;
    await new Promise((resolve) => setTimeout(resolve, 1_500));
  }
}

async function answer<T>(response: APIResponse, what: string): Promise<T> {
  if (!response.ok()) throw new Error(`${what}: status ${response.status()}: ${(await response.text()).slice(0, 300)}`);
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export async function call<T = unknown>(
  client: APIRequestContext,
  method: "GET" | "POST" | "PUT" | "DELETE",
  path: string,
  body?: unknown,
  headers: Record<string, string> = {},
): Promise<T> {
  const response = await patiently(() =>
    client.fetch(path, { method, data: body, headers: { ...ORIGIN, ...headers } }),
  );
  return answer<T>(response, `${method} ${path}`);
}

/** Creates an account and signs the client in as it. */
export async function register(client: APIRequestContext, role: Role, who: string): Promise<Account> {
  const email = uniqueEmail(who);
  const password = testPassword();
  const fullName = `E2E ${who.replace(/-/g, " ")}`;
  const { user } = await call<{ user: { id: number } }>(client, "POST", "/api/session/register", {
    role,
    fullName,
    email,
    password,
    confirmPassword: password,
    acceptTerms: true,
  });
  return { id: user.id, email, password, fullName };
}

export async function signIn(client: APIRequestContext, email: string, password: string): Promise<{ id: number }> {
  const { user } = await call<{ user: { id: number } }>(client, "POST", "/api/session", { email, password });
  return user;
}

export async function signOut(client: APIRequestContext): Promise<void> {
  await client.fetch("/api/session", { method: "DELETE", headers: ORIGIN });
}

type Purpose = "KYC_DOCUMENT" | "CAMPAIGN_IMAGE" | "CAMPAIGN_DOCUMENT";

/** The media service's three steps: announce, send the bytes straight to storage, complete. */
export async function upload(client: APIRequestContext, purpose: Purpose, file: string): Promise<string> {
  const bytes = readFileSync(fixture(file));
  const contentType = file.endsWith(".pdf") ? "application/pdf" : "image/png";
  const ticket = await call<{ fileId: string; uploadUrl: string; headers?: Record<string, string> }>(
    client,
    "POST",
    "/api/v1/media/uploads",
    { purpose, contentType, sizeBytes: bytes.length },
  );
  const stored = await fetch(ticket.uploadUrl, { method: "PUT", headers: ticket.headers, body: bytes });
  expect(stored.ok, `storage accepted the ${purpose} upload`).toBe(true);
  const done = await call<{ url: string }>(client, "POST", `/api/v1/media/uploads/${ticket.fileId}/complete`);
  return done.url;
}

/**
 * A beneficiary whose identity is checked, with a live campaign: the state a campaign reaches
 * through the screens tested in the beneficiary journey, made quickly for other tests.
 */
export async function liveCampaign(admin: APIRequestContext, who: string) {
  const client = await siteClient();
  const beneficiary = await register(client, "BENEFICIARY", who);
  const kycUrl = await upload(client, "KYC_DOCUMENT", "id-card.png");
  await call(client, "POST", "/api/v1/auth/update-kyc", { email: beneficiary.email, kycUrl });
  await call(admin, "POST", `/api/v1/auth/verify-user/${beneficiary.id}?status=VERIFIED`);
  const title = `E2E campaign ${Date.now()}`;
  const campaign = await call<{ id: number }>(client, "POST", "/api/v1/campaigns", {
    beneficiaryId: beneficiary.id,
    title,
    category: "MEDICAL",
    description: STORY,
    goalAmountMinor: 5_000_000,
    endDate: indiaDate(60),
    location: "Pune, Maharashtra",
  });
  await call(admin, "POST", `/api/v1/campaigns/${campaign.id}/verify?status=ACTIVE`);
  return { client, beneficiary, campaignId: campaign.id, title };
}

/**
 * Which provider the stack pays through. The stand-in's checkout does not know the made-up
 * order and says "Order not found" (404); with Razorpay the endpoint answers 410. A service that
 * is still starting (5xx) is waited for; any other answer stops the run, so a half-started stack
 * is never mistaken for one that can take test payments.
 */
export async function paymentGateway(client: APIRequestContext): Promise<"FAKE" | "RAZORPAY"> {
  const deadline = Date.now() + 90_000;
  for (;;) {
    const probe = await client.fetch("/api/v1/donations/fake-checkout", {
      method: "POST",
      data: { orderId: "order_probe" },
      headers: ORIGIN,
    });
    if (probe.status() === 404 && (await probe.text()).includes("Order not found")) return "FAKE";
    if (probe.status() === 410) return "RAZORPAY";
    if (probe.status() < 500 || Date.now() > deadline) {
      throw new Error(
        `Could not tell which payment provider the stack uses: fake-checkout answered ${probe.status()}.`,
      );
    }
    await new Promise((resolve) => setTimeout(resolve, 3_000));
  }
}

/** A donation paid at the stand-in provider and confirmed, as the donate button does. */
export async function donate(client: APIRequestContext, campaignId: number, amountMinor: number) {
  const order = await call<{ orderId: string }>(
    client,
    "POST",
    "/api/v1/donations/orders",
    { campaignId, amountMinor, anonymous: false },
    { "idempotency-key": randomUUID() },
  );
  const paid = await call<{ paymentId: string; signature: string }>(client, "POST", "/api/v1/donations/fake-checkout", {
    orderId: order.orderId,
  });
  await call(client, "POST", "/api/v1/donations/confirm", { orderId: order.orderId, ...paid });
}

/**
 * Waits until the campaign's total includes the money. A captured donation reaches the campaign
 * through the outbox and the message broker, so the total follows a moment later.
 */
export async function untilRaised(client: APIRequestContext, campaignId: number, atLeastMinor: number) {
  await expect
    .poll(
      async () =>
        (await call<{ raisedAmountMinor?: number }>(client, "GET", `/api/v1/campaigns/${campaignId}`))
          .raisedAmountMinor ?? 0,
      { message: `campaign ${campaignId} shows the donation`, timeout: 30_000 },
    )
    .toBeGreaterThanOrEqual(atLeastMinor);
}

export { testPassword };
