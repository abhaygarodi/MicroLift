"use client";
import { type UploadPurpose, fileProblem } from "../uploads";
import { browserApi, problemMessage } from "./browser";
import type { UploadedFile } from "./types";

/** An upload that did not work, with a message fit to show as it is. */
export class UploadFailed extends Error {}

/**
 * Sends a file to the media service in its three steps (docs/files.md): announce it, send the
 * bytes straight to storage with the signed link, then ask the service to check what arrived.
 * Resolves with the file's record; its `url` is what campaigns and accounts refer to.
 */
export async function uploadFile(file: File, purpose: UploadPurpose): Promise<UploadedFile & { url: string }> {
  const problem = fileProblem(file, purpose);
  if (problem) throw new UploadFailed(problem);

  const {
    data: ticket,
    error,
    response,
  } = await browserApi.POST("/api/v1/media/uploads", {
    body: { purpose, contentType: file.type, sizeBytes: file.size },
  });
  if (!ticket?.fileId || !ticket.uploadUrl) {
    throw new UploadFailed(problemMessage(error, response.status, "The file could not be sent."));
  }

  let sent: Response;
  try {
    sent = await fetch(ticket.uploadUrl, {
      method: ticket.method ?? "PUT",
      headers: ticket.headers ?? { "Content-Type": file.type },
      body: file,
      credentials: "omit",
    });
  } catch {
    throw new UploadFailed("The file could not be sent. Check your connection and try again.");
  }
  if (!sent.ok) throw new UploadFailed("The file could not be sent. Please try again.");

  const {
    data: done,
    error: checkError,
    response: checkResponse,
  } = await browserApi.POST("/api/v1/media/uploads/{fileId}/complete", {
    params: { path: { fileId: ticket.fileId } },
  });
  if (!done?.url) {
    throw new UploadFailed(problemMessage(checkError, checkResponse.status, "The file could not be checked."));
  }
  return { ...done, url: done.url };
}
