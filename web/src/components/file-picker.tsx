"use client";
import { UPLOAD_RULES, type UploadPurpose, formatFileSize } from "@/lib/uploads";

type Props = {
  id: string;
  /** What to pick, shown until a file is chosen: "Upload your ID". */
  label: string;
  purpose: UploadPurpose;
  file: File | null;
  onChange: (file: File | null) => void;
  error?: string | null;
  disabled?: boolean;
};

/**
 * A file input dressed as the design's dashed drop area. The real input stays in the page
 * (visually hidden), so it is reached with the keyboard and named by its label.
 */
export function FilePicker({ id, label, purpose, file, onChange, error, disabled = false }: Props) {
  const rule = UPLOAD_RULES[purpose];
  const hintId = `${id}-hint`;
  const errorId = `${id}-error`;
  return (
    <div className="flex flex-col gap-1.5">
      <label
        htmlFor={id}
        className={[
          "block rounded-xl border-2 border-dashed bg-white px-5 py-6 text-center text-sm text-muted",
          "has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-brand-bright",
          error ? "border-danger" : "border-on-dark",
          disabled ? "cursor-not-allowed opacity-60" : "cursor-pointer hover:border-brand",
        ].join(" ")}
      >
        <svg
          aria-hidden="true"
          width="26"
          height="26"
          viewBox="0 0 24 24"
          fill="none"
          stroke="#0F766E"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
          className="mx-auto mb-2"
        >
          <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" />
          <path d="M17 8l-5-5-5 5" />
          <path d="M12 3v12" />
        </svg>
        <strong className="block break-all text-ink">
          {file ? (
            <>
              {/* Keeps the field's purpose in its accessible name once a file replaces the visible label. */}
              <span className="sr-only">{label}: </span>
              {file.name}
            </>
          ) : (
            label
          )}
        </strong>
        <span id={hintId}>{file ? `${formatFileSize(file.size)} · choose again to replace it` : rule.describe}</span>
        <input
          id={id}
          type="file"
          accept={rule.accept}
          disabled={disabled}
          className="sr-only"
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? `${errorId} ${hintId}` : hintId}
          onChange={(event) => onChange(event.target.files?.[0] ?? null)}
        />
      </label>
      {error ? (
        <p id={errorId} className="text-[13px] font-medium text-danger">
          {error}
        </p>
      ) : null}
    </div>
  );
}
