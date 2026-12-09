// What the media service accepts (see docs/files.md). Checking it here only gives a faster
// answer; the media service checks the type from the file's first bytes and decides.

export type UploadPurpose = "CAMPAIGN_IMAGE" | "KYC_DOCUMENT" | "CAMPAIGN_DOCUMENT";

const MEGABYTE = 1024 * 1024;
const IMAGE_TYPES = ["image/png", "image/jpeg", "image/gif", "image/webp"] as const;
const DOCUMENT_TYPES = [...IMAGE_TYPES, "application/pdf"] as const;

type Rule = { types: readonly string[]; maxBytes: number; accept: string; describe: string };

export const UPLOAD_RULES: Record<UploadPurpose, Rule> = {
  CAMPAIGN_IMAGE: {
    types: IMAGE_TYPES,
    maxBytes: 5 * MEGABYTE,
    accept: IMAGE_TYPES.join(","),
    describe: "JPG, PNG, GIF or WebP, up to 5 MB",
  },
  KYC_DOCUMENT: {
    types: DOCUMENT_TYPES,
    maxBytes: 10 * MEGABYTE,
    accept: DOCUMENT_TYPES.join(","),
    describe: "PDF, JPG, PNG, GIF or WebP, up to 10 MB",
  },
  CAMPAIGN_DOCUMENT: {
    types: DOCUMENT_TYPES,
    maxBytes: 10 * MEGABYTE,
    accept: DOCUMENT_TYPES.join(","),
    describe: "PDF, JPG, PNG, GIF or WebP, up to 10 MB",
  },
};

/** Why a chosen file cannot be sent, or null when it can. */
export function fileProblem(file: { type: string; size: number }, purpose: UploadPurpose): string | null {
  const rule = UPLOAD_RULES[purpose];
  if (!rule.types.includes(file.type)) return `This kind of file is not accepted. Use ${rule.describe}.`;
  if (file.size <= 0) return "This file is empty.";
  if (file.size > rule.maxBytes) return `This file is larger than ${rule.maxBytes / MEGABYTE} MB.`;
  return null;
}

/** "1.4 MB", "820 KB", "96 bytes". */
export function formatFileSize(bytes: number): string {
  if (bytes >= MEGABYTE) return `${(bytes / MEGABYTE).toFixed(1)} MB`;
  if (bytes >= 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${bytes} bytes`;
}

const PRIVATE_DOCUMENT =
  /\/api\/v1\/media\/documents\/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$/i;

/** The file ID of a private document's address (".../api/v1/media/documents/<id>"), or null. */
export function documentIdOf(url: string | undefined | null): string | null {
  if (!url) return null;
  let path: string;
  try {
    path = new URL(url, "http://placeholder.invalid").pathname;
  } catch {
    return null;
  }
  return PRIVATE_DOCUMENT.exec(path)?.[1].toLowerCase() ?? null;
}
