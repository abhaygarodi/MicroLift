"use client";
import { useRouter } from "next/navigation";
import { useState, useTransition } from "react";
import { problemMessage } from "@/lib/api/browser";
import { useAnnounce } from "./announcer";

type Answer = { error?: unknown; response: Response };

/**
 * Runs one administrator action through the API and then reloads the page's data, so what is
 * shown is what the services now hold. A failure is kept to show next to the buttons; a
 * success is announced for the whole page, because the item may move elsewhere.
 */
export function useAdminAction() {
  const router = useRouter();
  const announce = useAnnounce();
  const [refreshing, startRefresh] = useTransition();
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function run(call: () => Promise<Answer>, success: string, fallback: string): Promise<boolean> {
    setSending(true);
    setError(null);
    try {
      const { error: failure, response } = await call();
      if (!response.ok) {
        setError(problemMessage(failure, response.status, fallback));
        return false;
      }
      announce(success);
      startRefresh(() => router.refresh());
      return true;
    } catch {
      setError("The server could not be reached. Check your connection and try again.");
      return false;
    } finally {
      setSending(false);
    }
  }

  return { run, busy: sending || refreshing, error };
}
