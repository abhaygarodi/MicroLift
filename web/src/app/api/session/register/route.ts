import { cookies } from "next/headers";
import { NextResponse, type NextRequest } from "next/server";
import { crossSiteWrite, invalidInput, problem, readJson } from "@/lib/server/responses";
import { browserAddress, callAuth, writeSession } from "@/lib/server/session";
import { registerSchema } from "@/lib/validation";

/** Create a donor or beneficiary account and sign in. */
export async function POST(request: NextRequest) {
  const jar = await cookies();
  const refused = crossSiteWrite(request);
  if (refused) return refused;

  const parsed = registerSchema.safeParse(await readJson(request));
  if (!parsed.success) return invalidInput(parsed.error);

  const { role, fullName, email, phoneNumber, password } = parsed.data;
  const result = await callAuth(
    "register",
    { role, fullName, email, password, ...(phoneNumber ? { phoneNumber } : {}) },
    browserAddress(request.headers),
  );
  if (!result.ok) {
    const { status, detail } = result.problem;
    return problem(status >= 500 ? 503 : status, detail ?? "The account could not be created. Please try again.");
  }
  const user = writeSession(jar, result.answer);
  return NextResponse.json({ user }, { status: 201, headers: { "cache-control": "no-store" } });
}
