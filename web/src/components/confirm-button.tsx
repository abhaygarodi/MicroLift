"use client";
import { useEffect, useRef, useState } from "react";
import { Button } from "./ui";

/**
 * A button for an action that is hard to undo: it asks once more in place, and the question
 * gets the focus so keyboard and screen reader users hear it.
 */
export function ConfirmButton({
  label,
  question,
  confirmLabel,
  busy = false,
  disabled = false,
  variant = "danger",
  onConfirm,
}: {
  label: string;
  question: string;
  confirmLabel: string;
  busy?: boolean;
  disabled?: boolean;
  variant?: "primary" | "danger";
  onConfirm: () => Promise<unknown>;
}) {
  const [asking, setAsking] = useState(false);
  const confirmRef = useRef<HTMLButtonElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const answered = useRef(false);

  // Focus follows the question: onto it when asked, back to the button when it closes.
  useEffect(() => {
    if (asking) confirmRef.current?.focus();
    else if (answered.current) triggerRef.current?.focus();
  }, [asking]);

  function close() {
    answered.current = true;
    setAsking(false);
  }

  if (!asking) {
    return (
      <Button ref={triggerRef} variant={variant} disabled={disabled || busy} onClick={() => setAsking(true)}>
        {label}
      </Button>
    );
  }
  return (
    <div role="group" aria-label={label} className="flex basis-full flex-col gap-3 rounded-control bg-page p-4">
      <p className="text-sm text-ink">{question}</p>
      <div className="flex flex-wrap gap-2">
        <Button
          ref={confirmRef}
          variant={variant}
          disabled={busy}
          onClick={async () => {
            await onConfirm();
            close();
          }}
        >
          {busy ? "Working…" : confirmLabel}
        </Button>
        <Button variant="secondary" disabled={busy} onClick={close}>
          Cancel
        </Button>
      </div>
    </div>
  );
}
