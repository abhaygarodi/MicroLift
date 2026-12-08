import { cookies } from "next/headers";
import { NextResponse, type NextRequest } from "next/server";
import { crossSiteWrite, invalidInput, problem, readJson } from "@/lib/server/responses";
import {
  ACCESS_COOKIE,
  browserAddress,
  REFRESH_COOKIE,
  callAuth,
  clearSession,
  readUser,
  revokeSession,
  writeSession,
} from "@/lib/server/session";
import { loginSchema } from "@/lib/validation";

// The signed-in session of this browser. Tokens go into httpOnly cookies here and are never
// part of an answer.

/** Who is signed in, or { user: null }. */
export async function GET() {
  const user = readUser(await cookies());
  return NextResponse.json({ user }, { headers: { "cache-control": "no-store" } });
}

/** Sign in. */
export async function POST(request: NextRequest) {
  const jar = await cookies();
  const refused = crossSiteWrite(request);
  if (refused) return refused;

  const parsed = loginSchema.safeParse(await readJson(request));
  if (!parsed.success) return invalidInput(parsed.error);

  const result = await callAuth("login", parsed.data, browserAddress(request.headers));
  if (!result.ok) {
    const { status, detail } = result.problem;
    if (status === 401 || status === 400) return problem(401, "The email or password is not right.");
    if (status === 429) return problem(429, detail ?? "Too many attempts. Please wait a few minutes and try again.");
    return problem(status >= 500 ? 503 : status, detail ?? "Signing in did not work. Please try again.");
  }
  const user = writeSession(jar, result.answer);
  return NextResponse.json({ user }, { headers: { "cache-control": "no-store" } });
}

/** Sign out: ends the session at the auth service and removes the cookies. */
export async function DELETE(request: NextRequest) {
  const jar = await cookies();
  const refused = crossSiteWrite(request);
  if (refused) return refused;

  await revokeSession(jar.get(ACCESS_COOKIE)?.value, jar.get(REFRESH_COOKIE)?.value);
  clearSession(jar);
  return new NextResponse(null, { status: 204 });
}
