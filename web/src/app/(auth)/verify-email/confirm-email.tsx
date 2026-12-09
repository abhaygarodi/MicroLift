"use client";
import Link from "next/link";
import { useState } from "react";
import { Notice, buttonClass } from "@/components/ui";
import { browserApi, problemMessage } from "@/lib/api/browser";

// Confirming takes a click rather than happening on page load: mail scanners open links in
// emails, and they must not use up the one-time link before the person does.
export function ConfirmEmail({ token }: { token: string }) {
  const [state, setState] = useState<"ready" | "busy" | "done">("ready");
  const [error, setError] = useState<string | null>(null);

  if (!token) {
    return <Notice tone="error">This link is not complete. Open the link from the email again.</Notice>;
  }

  if (state === "done") {
    return (
      <div className="flex flex-col gap-5">
        <Notice tone="ok">Thank you, your email address is confirmed.</Notice>
        <Link href="/dashboard" className={buttonClass("primary", "lg", "h-[50px]")}>
          Go to my dashboard
        </Link>
      </div>
    );
  }

  async function confirm() {
    setState("busy");
    setError(null);
    const { error: problem, response } = await browserApi.POST("/api/v1/auth/verify-email", { body: { token } });
    if (!response.ok) {
      setState("ready");
      setError(
        response.status === 400
          ? "This link has expired or was already used. Sign in and ask for a new one from your dashboard."
          : problemMessage(problem, response.status, "Your email could not be confirmed. Please try again."),
      );
      return;
    }
    setState("done");
  }

  return (
    <div className="flex flex-col gap-5">
      <p className="text-[15px] text-muted">One click and your address is confirmed.</p>
      {error ? <Notice tone="error">{error}</Notice> : null}
      <button
        type="button"
        onClick={confirm}
        disabled={state === "busy"}
        className={buttonClass("primary", "lg", "h-[50px]")}
      >
        {state === "busy" ? "Confirming…" : "Confirm my email"}
      </button>
    </div>
  );
}
