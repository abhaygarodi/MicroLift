"use client";
import { useState } from "react";
import { browserApi, problemMessage } from "@/lib/api/browser";

export function ResendVerification() {
  const [state, setState] = useState<"ready" | "busy" | "sent">("ready");
  const [error, setError] = useState<string | null>(null);

  async function resend() {
    setState("busy");
    setError(null);
    const { error: problem, response } = await browserApi.POST("/api/v1/auth/resend-verification");
    if (!response.ok) {
      setState("ready");
      setError(problemMessage(problem, response.status, "The email could not be sent. Please try again later."));
      return;
    }
    setState("sent");
  }

  if (state === "sent") return <span className="font-semibold">A new link is on its way.</span>;
  return (
    <>
      <button
        type="button"
        onClick={resend}
        disabled={state === "busy"}
        className="font-semibold text-brand-dark underline"
      >
        {state === "busy" ? "Sending…" : "Send the link again"}
      </button>
      {error ? <span className="block text-danger">{error}</span> : null}
    </>
  );
}
