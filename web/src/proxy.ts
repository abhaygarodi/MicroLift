import { NextResponse, type NextRequest } from "next/server";
import {
  ACCESS_COOKIE,
  REFRESH_COOKIE,
  USER_COOKIE,
  browserAddress,
  callAuth,
  clearSession,
  writeSession,
  type AuthAnswer,
} from "@/lib/server/session";
import { storageOrigins } from "@/lib/server/config";
import { contentSecurityPolicy, newNonce } from "@/lib/server/content-security-policy";
import { prerenderedScriptHashes } from "@/lib/server/prerendered-scripts";

// Runs before every page and API call of this site:
// 1. When the short-lived access token has run out but the refresh token is still there, it
//    gets a new pair from the auth service, so pages and API calls see a valid session.
//    Pages cannot set cookies themselves, so this is the one place that renews them.
// 2. It sends people who are not signed in away from account pages to the sign-in page.
//    The pages check again on the server; this only saves a round trip.
// 3. It gives every answer a Content Security Policy with a fresh nonce. Next.js reads the
//    policy on the request and puts the nonce on the scripts of the page it renders.

const SIGNED_IN_AREAS = ["/dashboard", "/admin"];

function needsSignIn(pathname: string): boolean {
  return SIGNED_IN_AREAS.some((area) => pathname === area || pathname.startsWith(`${area}/`));
}

function isApi(pathname: string): boolean {
  return pathname === "/api" || pathname.startsWith("/api/");
}

/** Puts the renewed cookies on the incoming request so this same request already uses them. */
function renewRequestCookies(request: NextRequest, answer: AuthAnswer | null): Headers {
  if (answer) {
    const holder = NextResponse.next();
    writeSession(holder.cookies, answer);
    for (const name of [ACCESS_COOKIE, REFRESH_COOKIE, USER_COOKIE]) {
      const value = holder.cookies.get(name)?.value;
      if (value) request.cookies.set(name, value);
    }
  } else {
    for (const name of [ACCESS_COOKIE, REFRESH_COOKIE, USER_COOKIE]) request.cookies.delete(name);
  }
  const headers = new Headers(request.headers);
  headers.set("cookie", request.cookies.toString());
  return headers;
}

export async function proxy(request: NextRequest) {
  const { pathname, search } = request.nextUrl;
  const access = request.cookies.get(ACCESS_COOKIE)?.value;
  const refresh = request.cookies.get(REFRESH_COOKIE)?.value;

  let renewed: AuthAnswer | null = null;
  let ended = false;
  if (!access && refresh) {
    const result = await callAuth("refresh", { refreshToken: refresh }, browserAddress(request.headers));
    if (result.ok) {
      renewed = result.answer;
    } else if (result.problem.status === 400 || result.problem.status === 401) {
      // The session was ended elsewhere, expired, or the token was stolen and revoked.
      ended = true;
    }
    // Any other failure (auth service down): keep the cookies and let the page report it.
  }

  const signedIn = Boolean(access) || renewed !== null || (Boolean(refresh) && !ended);
  if (!signedIn && needsSignIn(pathname)) {
    const login = new URL("/login", request.nextUrl);
    login.searchParams.set("next", `${pathname}${search}`);
    const redirect = NextResponse.redirect(login);
    if (ended) clearSession(redirect.cookies);
    return redirect;
  }

  const headers = renewed || ended ? renewRequestCookies(request, renewed) : new Headers(request.headers);
  // API answers are JSON, not pages: the fixed policy in next.config.ts covers them.
  const policy = isApi(pathname)
    ? null
    : contentSecurityPolicy({
        nonce: newNonce(),
        prerenderedScripts: prerenderedScriptHashes(),
        storageOrigins: storageOrigins(),
        development: process.env.NODE_ENV === "development",
      });
  if (policy) headers.set("content-security-policy", policy);
  if (!policy && !renewed && !ended) return NextResponse.next();

  const response = NextResponse.next({ request: { headers } });
  if (policy) response.headers.set("Content-Security-Policy", policy);
  if (renewed) writeSession(response.cookies, renewed);
  else if (ended) clearSession(response.cookies);
  return response;
}

export const config = {
  // Everything except Next's own files and static assets.
  matcher: ["/((?!_next/static|_next/image|favicon.ico|robots.txt|sitemap.xml|.*\\.(?:svg|png|jpg|jpeg|webp|ico)$).*)"],
};
