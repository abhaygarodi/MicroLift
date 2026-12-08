// Small building blocks in the MicroLift style. Server-safe: no hooks, no browser APIs.
import type { ComponentPropsWithRef, ComponentPropsWithoutRef, ReactNode } from "react";

type Variant = "primary" | "secondary" | "danger" | "ghost";
type Size = "md" | "lg";

const VARIANTS: Record<Variant, string> = {
  primary: "bg-brand text-white hover:bg-brand-dark hover:text-white disabled:bg-brand/60",
  secondary: "border border-control bg-white text-ink hover:bg-page hover:text-ink",
  danger: "border border-danger-line bg-white text-danger hover:bg-danger-soft hover:text-danger",
  ghost: "text-ink hover:bg-page hover:text-ink",
};

const SIZES: Record<Size, string> = {
  md: "min-h-11 px-4 text-[15px] rounded-control",
  lg: "min-h-[52px] px-6 text-base rounded-xl",
};

/** Classes for anything that should look like a button, including links. */
export function buttonClass(variant: Variant = "primary", size: Size = "md", extra = ""): string {
  return [
    "inline-flex items-center justify-center gap-2 font-semibold no-underline transition-colors",
    "disabled:cursor-not-allowed",
    VARIANTS[variant],
    SIZES[size],
    extra,
  ].join(" ");
}

export function Button({
  variant = "primary",
  size = "md",
  className = "",
  type = "button",
  ...props
}: ComponentPropsWithRef<"button"> & { variant?: Variant; size?: Size }) {
  return <button type={type} className={buttonClass(variant, size, className)} {...props} />;
}

export function Card({ className = "", ...props }: ComponentPropsWithoutRef<"div">) {
  return <div className={`rounded-card border border-line bg-white ${className}`} {...props} />;
}

export function Pill({ className = "", children }: { className?: string; children: ReactNode }) {
  return (
    <span className={`inline-flex items-center rounded-full px-2.5 py-1 text-xs font-semibold ${className}`}>
      {children}
    </span>
  );
}

export function ProgressBar({ percent, label, thick = false }: { percent: number; label: string; thick?: boolean }) {
  const height = thick ? "h-2.5" : "h-2";
  const value = Math.max(0, Math.min(100, Math.round(percent)));
  return (
    <div
      role="progressbar"
      aria-label={label}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={value}
      className={`${height} rounded-full bg-line`}
    >
      <div className={`${height} rounded-full bg-brand`} style={{ width: `${value}%` }} />
    </div>
  );
}

export function Logo({ dark = false }: { dark?: boolean }) {
  return (
    <span className="flex items-center gap-2.5">
      <span
        className={`flex size-9 items-center justify-center rounded-control ${dark ? "bg-brand-bright" : "bg-brand"}`}
      >
        <svg
          aria-hidden="true"
          width="20"
          height="20"
          viewBox="0 0 24 24"
          fill="none"
          stroke={dark ? "#0B1B2B" : "#FFFFFF"}
          strokeWidth="2.3"
          strokeLinecap="round"
          strokeLinejoin="round"
        >
          <path d="M12 19V5" />
          <path d="M5 12l7-7 7 7" />
        </svg>
      </span>
      <span className={`font-display text-[22px] font-bold ${dark ? "text-white" : "text-ink"}`}>MicroLift</span>
    </span>
  );
}

/** A message box for errors, warnings and confirmations. Errors are announced to screen readers. */
export function Notice({ tone = "info", children }: { tone?: "info" | "ok" | "warn" | "error"; children: ReactNode }) {
  const styles = {
    info: "border-line bg-white text-body",
    ok: "border-ok/30 bg-ok-soft text-ok-ink",
    warn: "border-warn/40 bg-warn-soft text-warn-ink",
    error: "border-danger-line bg-danger-soft text-danger",
  }[tone];
  return (
    <div role={tone === "error" ? "alert" : "status"} className={`rounded-control border px-4 py-3 text-sm ${styles}`}>
      {children}
    </div>
  );
}
