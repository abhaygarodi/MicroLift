import { cookies } from "next/headers";
import { type NextRequest } from "next/server";
import { API_TIMEOUT_MS, apiUrl } from "@/lib/server/config";
import { allowedApiPath, forwardRequestHeaders, forwardResponseHeaders } from "@/lib/server/proxy-rules";
import { crossSiteWrite, problem } from "@/lib/server/responses";
import { ACCESS_COOKIE, browserAddress } from "@/lib/server/session";

// Passes the browser's API calls to the gateway with the session's access token added.
// Only the areas listed in proxy-rules are reachable; calls that answer with tokens are not.
// The gateway and each service still check every call themselves.

/** Uploads larger than this are refused here; the media service has its own, lower limits. */
const MAX_BODY_BYTES = 12 * 1024 * 1024;

async function forward(request: NextRequest, context: RouteContext<"/api/[...path]">): Promise<Response> {
  const jar = await cookies();
  const token = jar.get(ACCESS_COOKIE)?.value;
  const { path } = await context.params;

  const target = allowedApiPath(path);
  if (!target) return problem(404, "There is nothing here.");
  const refused = crossSiteWrite(request);
  if (refused) return refused;

  const headers = forwardRequestHeaders(request.headers);
  if (token) headers.set("authorization", `Bearer ${token}`);
  const address = browserAddress(request.headers);
  if (address) headers.set("x-forwarded-for", address);

  let body: ArrayBuffer | undefined;
  if (request.method !== "GET" && request.method !== "HEAD") {
    const declared = Number(request.headers.get("content-length") ?? "0");
    if (declared > MAX_BODY_BYTES) return problem(413, "The file is too large.", "Content Too Large");
    body = await request.arrayBuffer();
    if (body.byteLength > MAX_BODY_BYTES) return problem(413, "The file is too large.", "Content Too Large");
  }

  let upstream: Response;
  try {
    upstream = await fetch(`${apiUrl()}/api/${target}${request.nextUrl.search}`, {
      method: request.method,
      headers,
      body,
      // A public file answers with a redirect to where it is stored; the browser follows it.
      redirect: "manual",
      cache: "no-store",
      signal: AbortSignal.timeout(API_TIMEOUT_MS),
    });
  } catch {
    return problem(503, "MicroLift is not reachable right now. Please try again in a moment.");
  }

  if (upstream.status === 401 && token) {
    // The access token was cancelled (signed out elsewhere, password changed). Dropping it
    // makes the next request try the refresh token, which ends the session if that is gone too.
    jar.delete(ACCESS_COOKIE);
  }

  const responseHeaders = forwardResponseHeaders(upstream.headers);
  if (!responseHeaders.has("cache-control")) responseHeaders.set("cache-control", "no-store");
  return new Response(upstream.body, { status: upstream.status, headers: responseHeaders });
}

export { forward as DELETE, forward as GET, forward as PATCH, forward as POST, forward as PUT };
