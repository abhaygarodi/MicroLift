import "server-only";
import { API_TIMEOUT_MS, apiUrl, secureCookies, trustedProxyHops } from "./config";
import { clientAddress } from "./proxy-rules";

// The browser never sees a token. After signing in, this server keeps the access token and
// the refresh token in httpOnly cookies and adds the access token to API calls it makes on
// the browser's behalf. Scripts on the page cannot read any of these cookies.

export const ACCESS_COOKIE = "ml_at";
export const REFRESH_COOKIE = "ml_rt";
export const USER_COOKIE = "ml_user";

export type Role = "DONOR" | "BENEFICIARY" | "ADMIN";

/** Who is signed in, as shown on pages. Not secret, but kept httpOnly like the rest. */
export type SessionUser = {
  id: number;
  fullName: string;
  email: string;
  role: Role;
  kycStatus: string;
  emailVerified: boolean;
};

/** What the auth service answers on sign-in, registration and refresh. */
export type AuthAnswer = {
  id: number;
  token: string;
  expiresIn: number;
  refreshToken: string;
  refreshExpiresIn: number;
  fullName?: string;
  email?: string;
  role?: string;
  kycStatus?: string;
  emailVerified?: boolean;
};

/** The part of Next's cookie stores this module uses (request, response or next/headers). */
export type CookieJar = {
  get(name: string): { value: string } | undefined;
  set(name: string, value: string, options?: CookieOptions): unknown;
  delete(name: string): unknown;
};

type CookieOptions = {
  httpOnly?: boolean;
  secure?: boolean;
  sameSite?: "lax" | "strict" | "none";
  path?: string;
  maxAge?: number;
};

/** Seconds taken off the access token's life so the cookie is gone before the token expires. */
const EXPIRY_MARGIN_SECONDS = 30;

function cookieOptions(maxAge: number): CookieOptions {
  return { httpOnly: true, secure: secureCookies(), sameSite: "lax", path: "/", maxAge };
}

function toRole(value: string | undefined): Role {
  return value === "ADMIN" || value === "BENEFICIARY" ? value : "DONOR";
}

export function userFromAnswer(answer: AuthAnswer): SessionUser {
  return {
    id: answer.id,
    fullName: answer.fullName ?? "",
    email: answer.email ?? "",
    role: toRole(answer.role),
    kycStatus: answer.kycStatus ?? "PENDING",
    emailVerified: Boolean(answer.emailVerified),
  };
}

export function writeSession(jar: CookieJar, answer: AuthAnswer): SessionUser {
  const user = userFromAnswer(answer);
  const accessAge = Math.max(1, answer.expiresIn - EXPIRY_MARGIN_SECONDS);
  jar.set(ACCESS_COOKIE, answer.token, cookieOptions(accessAge));
  jar.set(REFRESH_COOKIE, answer.refreshToken, cookieOptions(answer.refreshExpiresIn));
  jar.set(USER_COOKIE, JSON.stringify(user), cookieOptions(answer.refreshExpiresIn));
  return user;
}

export function clearSession(jar: CookieJar): void {
  for (const name of [ACCESS_COOKIE, REFRESH_COOKIE, USER_COOKIE]) {
    jar.delete(name);
  }
}

export function readUser(jar: Pick<CookieJar, "get">): SessionUser | null {
  const raw = jar.get(USER_COOKIE)?.value;
  if (!raw || !jar.get(REFRESH_COOKIE)) return null;
  try {
    const parsed = JSON.parse(raw) as Partial<SessionUser>;
    if (typeof parsed.id !== "number") return null;
    return {
      id: parsed.id,
      fullName: String(parsed.fullName ?? ""),
      email: String(parsed.email ?? ""),
      role: toRole(parsed.role),
      kycStatus: String(parsed.kycStatus ?? "PENDING"),
      emailVerified: Boolean(parsed.emailVerified),
    };
  } catch {
    return null;
  }
}

/** The browser's address as our own proxies saw it, to pass on to the gateway. */
export function browserAddress(headers: Headers): string | undefined {
  return clientAddress(headers.get("x-forwarded-for"), trustedProxyHops());
}

/** A problem answer from the API (RFC 9457), reduced to what pages show. */
export type Problem = { status: number; title?: string; detail?: string; errors?: Record<string, string> };

export async function readProblem(response: Response): Promise<Problem> {
  const problem: Problem = { status: response.status };
  try {
    const body = (await response.json()) as Record<string, unknown>;
    if (typeof body.title === "string") problem.title = body.title;
    if (typeof body.detail === "string") problem.detail = body.detail;
    else if (typeof body.message === "string") problem.detail = body.message;
    if (body.errors && typeof body.errors === "object") problem.errors = body.errors as Record<string, string>;
  } catch {
    // Not JSON: the status is all there is.
  }
  return problem;
}

/** Calls an auth endpoint that answers with tokens. Only this server ever sees the answer. */
export async function callAuth(
  path: "login" | "register" | "refresh",
  body: unknown,
  forwardedFor?: string,
): Promise<{ ok: true; answer: AuthAnswer } | { ok: false; problem: Problem }> {
  let response: Response;
  try {
    response = await fetch(`${apiUrl()}/api/v1/auth/${path}`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        accept: "application/json",
        // The gateway limits sign-in attempts per address; it must see the browser's, not ours.
        ...(forwardedFor ? { "x-forwarded-for": forwardedFor } : {}),
      },
      body: JSON.stringify(body),
      cache: "no-store",
      signal: AbortSignal.timeout(API_TIMEOUT_MS),
    });
  } catch {
    return { ok: false, problem: { status: 503, detail: "MicroLift is not reachable right now. Please try again." } };
  }
  if (!response.ok) return { ok: false, problem: await readProblem(response) };
  return { ok: true, answer: (await response.json()) as AuthAnswer };
}

/** Tells the auth service to end this session; failures are ignored, the cookies go anyway. */
export async function revokeSession(accessToken: string | undefined, refreshToken: string | undefined): Promise<void> {
  if (!accessToken && !refreshToken) return;
  try {
    await fetch(`${apiUrl()}/api/v1/auth/logout`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        ...(accessToken ? { authorization: `Bearer ${accessToken}` } : {}),
      },
      body: JSON.stringify(refreshToken ? { refreshToken } : {}),
      cache: "no-store",
      signal: AbortSignal.timeout(API_TIMEOUT_MS),
    });
  } catch {
    // The tokens expire on their own; signing out locally must not fail because of this.
  }
}
