import "server-only";
import { notFound, redirect } from "next/navigation";
import { userApi } from "./api";

/**
 * The API client of a signed-in administrator. Others are sent to sign in or shown "not found",
 * so the page does not reveal that it exists. The services check the role again on every call.
 * Reads cookies: render inside Suspense.
 */
export async function adminApi(path: string) {
  const { api, user } = await userApi();
  if (!user) redirect(`/login?next=${path}`);
  if (user.role !== "ADMIN") notFound();
  return { api, user };
}

export type AdminApi = Awaited<ReturnType<typeof adminApi>>["api"];
