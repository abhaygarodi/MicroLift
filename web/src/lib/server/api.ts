import "server-only";
import { cookies } from "next/headers";
import createClient from "openapi-fetch";
import type { paths } from "@/lib/api/types";
import { API_TIMEOUT_MS, apiUrl } from "./config";
import { ACCESS_COOKIE, readUser, type SessionUser } from "./session";

// Calls from this server to the API gateway, typed from the OpenAPI specs.
// Nothing here is cached: each page shows the money raised as it is now.

function client(accessToken?: string) {
  return createClient<paths>({
    baseUrl: apiUrl(),
    headers: accessToken ? { authorization: `Bearer ${accessToken}` } : {},
    fetch: (request: Request) => fetch(request, { signal: AbortSignal.timeout(API_TIMEOUT_MS) }),
  });
}

/** For data anyone may see (active campaigns, a public campaign). */
export function publicApi() {
  return client();
}

/**
 * For the signed-in user's own data. Reads the session cookies, so a page using it must
 * render inside a Suspense boundary.
 */
export async function userApi(): Promise<{ api: ReturnType<typeof client>; user: SessionUser | null }> {
  const jar = await cookies();
  const user = readUser(jar);
  return { api: client(jar.get(ACCESS_COOKIE)?.value), user };
}

/** The signed-in user, from the session cookie, or null. Reads cookies: render in Suspense. */
export async function currentUser(): Promise<SessionUser | null> {
  return readUser(await cookies());
}

/** Thrown when the API cannot be reached or answers with an unexpected error. */
export class ApiUnavailable extends Error {
  constructor(what: string, status?: number) {
    super(`${what} could not be loaded${status ? ` (status ${status})` : ""}.`);
    this.name = "ApiUnavailable";
  }
}
