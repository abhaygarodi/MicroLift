"use client";
import createClient from "openapi-fetch";
import type { paths } from "./types";

// Calls from the browser go to this site's own /api routes, which add the session token on
// the server and pass the call to the API gateway. The browser never holds a token.
export const browserApi = createClient<paths>({ baseUrl: "" });

/** The message to show for an error answer of the API (RFC 9457 problem details). */
export function problemMessage(error: unknown, status: number | undefined, fallback: string): string {
  if (status === 401) return "Your session has ended. Please sign in again.";
  if (status === 429) return "Too many attempts. Please wait a minute and try again.";
  if (error && typeof error === "object") {
    const body = error as Record<string, unknown>;
    if (typeof body.detail === "string" && body.detail) return body.detail;
    if (typeof body.message === "string" && body.message) return body.message;
  }
  if (status && status >= 500) return "Something went wrong on our side. Please try again in a moment.";
  return fallback;
}

export function newIdempotencyKey(): string {
  return crypto.randomUUID();
}

/** The per-field messages of a validation problem ({ errors: [{ field, message }] }). */
export function fieldErrors(error: unknown): { field: string; message: string }[] {
  if (!error || typeof error !== "object") return [];
  const list = (error as { errors?: unknown }).errors;
  if (!Array.isArray(list)) return [];
  return list.flatMap((entry) =>
    entry && typeof entry.field === "string" && typeof entry.message === "string"
      ? [{ field: entry.field, message: entry.message }]
      : [],
  );
}
