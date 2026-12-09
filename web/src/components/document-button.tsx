"use client";
import { useState } from "react";
import { browserApi, problemMessage } from "@/lib/api/browser";

/**
 * Opens a private document. The media service hands out a link valid for five minutes and
 * records who asked, so the link is fetched only when the button is pressed.
 */
export function DocumentButton({ fileId, label = "View" }: { fileId: string; label?: string }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fallback, setFallback] = useState<string | null>(null);

  async function open() {
    setBusy(true);
    setError(null);
    setFallback(null);
    // Opened during the click, so the browser does not treat it as an unwanted pop-up.
    const tab = window.open("", "_blank");
    const {
      data,
      error: failure,
      response,
    } = await browserApi.GET("/api/v1/media/documents/{fileId}", {
      params: { path: { fileId } },
    });
    setBusy(false);
    if (!data?.url) {
      tab?.close();
      setError(problemMessage(failure, response.status, "The document could not be opened."));
      return;
    }
    if (tab) {
      tab.opener = null;
      tab.location.href = data.url;
    } else {
      setFallback(data.url);
    }
  }

  return (
    <span className="inline-flex flex-col items-end gap-1">
      <button
        type="button"
        onClick={open}
        disabled={busy}
        className="rounded-control px-2.5 py-1.5 text-sm font-semibold text-brand hover:bg-brand-soft disabled:opacity-60"
      >
        {busy ? "Opening…" : label}
      </button>
      {fallback ? (
        <a href={fallback} target="_blank" rel="noopener noreferrer" className="text-xs font-semibold">
          Open the document (link works for 5 minutes)
        </a>
      ) : null}
      {error ? (
        <span role="alert" className="text-xs text-danger">
          {error}
        </span>
      ) : null}
    </span>
  );
}
