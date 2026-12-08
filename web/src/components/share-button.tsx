"use client";
import { useState } from "react";
import { buttonClass } from "./ui";

/** Shares a page of this site: the phone's share sheet where there is one, else copies the link. */
export function ShareButton({ path, title }: { path: string; title: string }) {
  const [copied, setCopied] = useState(false);

  async function share() {
    const url = new URL(path, window.location.origin).toString();
    if (typeof navigator.share === "function") {
      try {
        await navigator.share({ title, url });
        return;
      } catch (failure) {
        if (failure instanceof DOMException && failure.name === "AbortError") return;
      }
    }
    try {
      await navigator.clipboard.writeText(url);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2500);
    } catch {
      window.prompt("Copy this link:", url);
    }
  }

  return (
    <button type="button" onClick={share} className={buttonClass("primary")}>
      <span aria-live="polite">{copied ? "Link copied" : "Share link"}</span>
    </button>
  );
}
