"use client";
import { useState } from "react";

/** A picture that turns into the grey placeholder if the file cannot be loaded. */
export function Picture({ src, label, className }: { src: string; label: string; className: string }) {
  const [failed, setFailed] = useState(false);
  if (failed) {
    return (
      <div className={`flex items-center justify-center bg-placeholder text-[13px] text-muted ${className}`}>
        {label}
      </div>
    );
  }
  return (
    // Pictures come from the media service through this site; next/image would fetch them again.
    // eslint-disable-next-line @next/next/no-img-element
    <img
      src={src}
      alt=""
      loading="lazy"
      onError={() => setFailed(true)}
      className={`bg-placeholder object-cover ${className}`}
    />
  );
}
