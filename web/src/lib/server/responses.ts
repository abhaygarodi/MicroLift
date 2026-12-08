import "server-only";
import { NextResponse, type NextRequest } from "next/server";
import type { ZodError } from "zod";
import { isSameOriginWrite } from "./proxy-rules";

// Answers of this site's own API routes use the same problem format as the services
// (RFC 9457), so the browser reads every error the same way.

export function problem(status: number, detail: string, title?: string): NextResponse {
  return NextResponse.json(
    { status, title: title ?? defaultTitle(status), detail },
    { status, headers: { "content-type": "application/problem+json", "cache-control": "no-store" } },
  );
}

function defaultTitle(status: number): string {
  return (
    { 400: "Bad Request", 401: "Unauthorized", 403: "Forbidden", 404: "Not Found", 503: "Service Unavailable" }[
      status
    ] ?? "Error"
  );
}

export function invalidInput(error: ZodError): NextResponse {
  const issue = error.issues[0];
  return problem(400, issue ? issue.message : "The request is not valid.");
}

/** Refuses writes that do not come from this site's own pages. */
export function crossSiteWrite(request: NextRequest): NextResponse | null {
  const host = request.headers.get("x-forwarded-host") ?? request.headers.get("host");
  return isSameOriginWrite(request.method, request.headers.get("origin"), host)
    ? null
    : problem(403, "This request did not come from a MicroLift page.");
}

export async function readJson(request: NextRequest): Promise<unknown> {
  try {
    return await request.json();
  } catch {
    return undefined;
  }
}
