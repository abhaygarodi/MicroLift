// Accessible form fields: every input has a label, and its error is linked with aria-describedby.
import type { ComponentPropsWithoutRef, ReactNode } from "react";

const CONTROL =
  "w-full rounded-control border border-control bg-white px-3.5 text-[15px] text-ink " +
  "placeholder:text-faint aria-[invalid=true]:border-danger disabled:bg-page";

type Shell = {
  id: string;
  label: string;
  error?: string;
  hint?: ReactNode;
  aside?: ReactNode;
};

function describedBy(id: string, error?: string, hint?: ReactNode): string | undefined {
  return [error ? `${id}-error` : null, hint && !error ? `${id}-hint` : null].filter(Boolean).join(" ") || undefined;
}

/** Label above, hint or error below, for any one control. */
function Field({ id, label, error, hint, aside, children }: Shell & { children: ReactNode }) {
  return (
    <div className="flex flex-col gap-1.5">
      <div className="flex items-baseline justify-between gap-3">
        <label htmlFor={id} className="text-sm font-semibold">
          {label}
        </label>
        {aside}
      </div>
      {children}
      {hint && !error ? (
        <p id={`${id}-hint`} className="text-[13px] text-muted">
          {hint}
        </p>
      ) : null}
      {error ? (
        <p id={`${id}-error`} className="text-[13px] font-medium text-danger">
          {error}
        </p>
      ) : null}
    </div>
  );
}

export function TextField({
  id,
  label,
  error,
  hint,
  aside,
  className = "",
  ...input
}: Shell & ComponentPropsWithoutRef<"input">) {
  return (
    <Field id={id} label={label} error={error} hint={hint} aside={aside}>
      <input
        id={id}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy(id, error, hint)}
        className={`${CONTROL} h-12 ${className}`}
        {...input}
      />
    </Field>
  );
}

export function SelectField({
  id,
  label,
  error,
  hint,
  aside,
  className = "",
  children,
  ...select
}: Shell & ComponentPropsWithoutRef<"select">) {
  return (
    <Field id={id} label={label} error={error} hint={hint} aside={aside}>
      <select
        id={id}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy(id, error, hint)}
        className={`${CONTROL} h-12 ${className}`}
        {...select}
      >
        {children}
      </select>
    </Field>
  );
}

export function TextAreaField({
  id,
  label,
  error,
  hint,
  aside,
  className = "",
  ...textarea
}: Shell & ComponentPropsWithoutRef<"textarea">) {
  return (
    <Field id={id} label={label} error={error} hint={hint} aside={aside}>
      <textarea
        id={id}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy(id, error, hint)}
        className={`${CONTROL} min-h-40 py-3 leading-relaxed ${className}`}
        {...textarea}
      />
    </Field>
  );
}

export function Checkbox({
  id,
  label,
  error,
  ...input
}: { id: string; label: ReactNode; error?: string } & ComponentPropsWithoutRef<"input">) {
  const errorId = `${id}-error`;
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="flex items-center gap-2.5 text-sm text-body">
        <input
          id={id}
          type="checkbox"
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? errorId : undefined}
          className="size-[18px] accent-brand"
          {...input}
        />
        <span>{label}</span>
      </label>
      {error ? (
        <p id={errorId} className="text-[13px] font-medium text-danger">
          {error}
        </p>
      ) : null}
    </div>
  );
}
