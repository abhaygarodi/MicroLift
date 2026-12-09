"use client";
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { Button, Notice } from "@/components/ui";
import { browserApi } from "@/lib/api/browser";
import { useAdminAction } from "../use-admin-action";

/** Starts a reconciliation now instead of waiting for the nightly one. */
export function StartRun({ running }: { running: boolean }) {
  const { run, busy, error } = useAdminAction();
  return (
    <div className="flex flex-col items-start gap-2.5">
      <Button
        disabled={busy || running}
        onClick={() =>
          run(
            () => browserApi.POST("/api/v1/reconciliation/runs"),
            "Started. The result appears below in a moment.",
            "The check could not be started.",
          )
        }
      >
        {running ? "A check is running…" : "Check now"}
      </Button>
      {error ? <Notice tone="error">{error}</Notice> : null}
    </div>
  );
}

const EVERY_MS = 3_000;
const GIVE_UP_AFTER_MS = 3 * 60_000;

/** While a run is going, reloads the page's data every few seconds, for at most three minutes. */
export function RefreshWhileRunning({ running }: { running: boolean }) {
  const router = useRouter();
  useEffect(() => {
    if (!running) return;
    const started = Date.now();
    const timer = window.setInterval(() => {
      if (Date.now() - started > GIVE_UP_AFTER_MS) window.clearInterval(timer);
      else router.refresh();
    }, EVERY_MS);
    return () => window.clearInterval(timer);
  }, [running, router]);
  return null;
}
