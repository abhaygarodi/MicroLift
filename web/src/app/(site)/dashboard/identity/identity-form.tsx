"use client";
import { useRouter } from "next/navigation";
import { type FormEvent, useState } from "react";
import { FilePicker } from "@/components/file-picker";
import { Button, Notice } from "@/components/ui";
import { browserApi, problemMessage } from "@/lib/api/browser";
import { UploadFailed, uploadFile } from "@/lib/api/upload";
import { fileProblem } from "@/lib/uploads";

type Props = { email: string; replacing: boolean; verified: boolean };

export function IdentityForm({ email, replacing, verified }: Props) {
  const router = useRouter();
  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [stage, setStage] = useState<"choose" | "sending" | "sent">("choose");

  function choose(next: File | null) {
    setFile(next);
    setFileError(next ? fileProblem(next, "KYC_DOCUMENT") : null);
    setError(null);
    setStage("choose");
  }

  async function send(event: FormEvent) {
    event.preventDefault();
    const problem = file ? fileProblem(file, "KYC_DOCUMENT") : "Choose the file of your ID document";
    if (!file || problem) {
      setFileError(problem);
      return;
    }
    setStage("sending");
    setError(null);
    try {
      const uploaded = await uploadFile(file, "KYC_DOCUMENT");
      const { error: failure, response } = await browserApi.POST("/api/v1/auth/update-kyc", {
        body: { email, kycUrl: uploaded.url },
      });
      if (!response.ok) {
        throw new UploadFailed(problemMessage(failure, response.status, "The document could not be recorded."));
      }
      setFile(null);
      setStage("sent");
      router.refresh();
    } catch (failure) {
      setStage("choose");
      setError(failure instanceof UploadFailed ? failure.message : "The document could not be sent. Please try again.");
    }
  }

  return (
    <form method="post" onSubmit={send} noValidate className="flex flex-col gap-4">
      <h2 className="text-lg font-bold">{replacing ? "Send a new document" : "Send your ID document"}</h2>
      <FilePicker
        id="kyc-document"
        label="Choose your ID document"
        purpose="KYC_DOCUMENT"
        file={file}
        onChange={choose}
        error={fileError}
        disabled={stage === "sending"}
      />
      {verified ? (
        <p className="text-[13px] text-warn-ink">
          Your identity is already checked. Sending a new document puts the check back to waiting for review.
        </p>
      ) : null}
      {error ? <Notice tone="error">{error}</Notice> : null}
      {stage === "sent" ? (
        <Notice tone="ok">Thank you. Your document was sent and is waiting for review by our team.</Notice>
      ) : null}
      <Button type="submit" size="lg" disabled={stage === "sending"}>
        {stage === "sending" ? "Sending securely…" : "Send for review"}
      </Button>
    </form>
  );
}
