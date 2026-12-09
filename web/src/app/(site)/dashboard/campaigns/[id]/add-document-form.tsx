"use client";
import { useRouter } from "next/navigation";
import { type FormEvent, useState } from "react";
import { FilePicker } from "@/components/file-picker";
import { SelectField } from "@/components/form";
import { Button, Notice } from "@/components/ui";
import { browserApi, problemMessage } from "@/lib/api/browser";
import { UploadFailed, uploadFile } from "@/lib/api/upload";
import { DOCUMENT_KINDS, type DocumentKind } from "@/lib/campaigns";
import { fileProblem } from "@/lib/uploads";

export function AddDocumentForm({ campaignId }: { campaignId: number }) {
  const router = useRouter();
  const [kind, setKind] = useState<DocumentKind | "">("");
  const [file, setFile] = useState<File | null>(null);
  const [kindError, setKindError] = useState<string | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [stage, setStage] = useState<"choose" | "sending" | "added">("choose");

  async function add(event: FormEvent) {
    event.preventDefault();
    const missingKind = kind ? null : "Choose what this document is";
    const problem = file ? fileProblem(file, "CAMPAIGN_DOCUMENT") : "Choose the file";
    setKindError(missingKind);
    setFileError(problem);
    if (missingKind || problem || !file || !kind) return;

    setStage("sending");
    setError(null);
    try {
      const uploaded = await uploadFile(file, "CAMPAIGN_DOCUMENT");
      const { error: failure, response } = await browserApi.POST("/api/v1/campaigns/{id}/documents", {
        params: { path: { id: campaignId } },
        body: { type: kind, url: uploaded.url },
      });
      if (!response.ok) {
        throw new UploadFailed(problemMessage(failure, response.status, "The document could not be added."));
      }
      setKind("");
      setFile(null);
      setStage("added");
      router.refresh();
    } catch (failure) {
      setStage("choose");
      setError(
        failure instanceof UploadFailed ? failure.message : "The document could not be added. Please try again.",
      );
    }
  }

  return (
    <form method="post" onSubmit={add} noValidate className="flex flex-col gap-3 border-t border-line pt-4">
      <h3 className="text-[15px] font-semibold">Add a document</h3>
      <SelectField
        id="new-document-kind"
        label="What is it?"
        value={kind}
        error={kindError ?? undefined}
        disabled={stage === "sending"}
        onChange={(event) => {
          setKind(event.target.value as DocumentKind);
          setKindError(null);
          setStage("choose");
        }}
      >
        <option value="" disabled>
          Choose
        </option>
        {Object.entries(DOCUMENT_KINDS).map(([value, label]) => (
          <option key={value} value={value}>
            {label}
          </option>
        ))}
      </SelectField>
      <FilePicker
        id="new-document-file"
        label="Choose the file"
        purpose="CAMPAIGN_DOCUMENT"
        file={file}
        error={fileError}
        disabled={stage === "sending"}
        onChange={(next) => {
          setFile(next);
          setFileError(next ? fileProblem(next, "CAMPAIGN_DOCUMENT") : null);
          setStage("choose");
        }}
      />
      {error ? <Notice tone="error">{error}</Notice> : null}
      {stage === "added" ? <Notice tone="ok">Document added. Our team will review it.</Notice> : null}
      <Button type="submit" variant="secondary" disabled={stage === "sending"}>
        {stage === "sending" ? "Sending securely…" : "Add document"}
      </Button>
    </form>
  );
}
