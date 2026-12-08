"use client";
import { type ReactNode, createContext, useCallback, useContext, useEffect, useState } from "react";

const SHOWN_FOR_MS = 8_000;

const AnnounceContext = createContext<(message: string) => void>(() => undefined);

/**
 * One place for the outcome of administrator actions. An action often moves its item to
 * another list (a payout from "waiting" to "approved"), which removes the buttons that were
 * pressed, so the message cannot live next to them. The live region is always in the page,
 * so screen readers announce each message.
 */
export function Announcer({ children }: { children: ReactNode }) {
  const [message, setMessage] = useState<{ text: string; id: number } | null>(null);

  useEffect(() => {
    if (!message) return;
    const timer = window.setTimeout(() => setMessage(null), SHOWN_FOR_MS);
    return () => window.clearTimeout(timer);
  }, [message]);

  const announce = useCallback((text: string) => setMessage({ text, id: Date.now() }), []);

  return (
    <AnnounceContext value={announce}>
      {children}
      <div role="status" className="pointer-events-none fixed inset-x-0 bottom-6 z-50 flex justify-center px-5">
        {message ? (
          <div
            key={message.id}
            className="pointer-events-auto flex max-w-[600px] items-start gap-3 rounded-control border border-ok/30 bg-ok-soft px-4 py-3 text-sm text-ok-ink shadow-lg"
          >
            <span>{message.text}</span>
            <button
              type="button"
              onClick={() => setMessage(null)}
              className="font-semibold text-ok-ink underline-offset-2 hover:underline"
            >
              Close
            </button>
          </div>
        ) : null}
      </div>
    </AnnounceContext>
  );
}

/** Shows and announces the outcome of an action for a few seconds. */
export function useAnnounce(): (message: string) => void {
  return useContext(AnnounceContext);
}
