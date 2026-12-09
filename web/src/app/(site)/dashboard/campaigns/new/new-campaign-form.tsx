"use client";
import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useMemo, useRef, useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { FilePicker } from "@/components/file-picker";
import { SelectField, TextAreaField, TextField } from "@/components/form";
import { Button, Card, Notice } from "@/components/ui";
import { browserApi, fieldErrors, problemMessage } from "@/lib/api/browser";
import { UploadFailed, uploadFile } from "@/lib/api/upload";
import { CATEGORIES, DOCUMENT_KINDS, type DocumentKind, categoryLabel } from "@/lib/campaigns";
import { type UploadPurpose, fileProblem } from "@/lib/uploads";
import {
  MAX_CAMPAIGN_DAYS,
  type CampaignFormInput,
  type CampaignFormOutput,
  campaignSchema,
  indiaDate,
} from "@/lib/validation";

type DocumentRow = { key: number; kind: DocumentKind | ""; file: File | null; error: string | null };

const MAX_DOCUMENTS = 10;
const SERVER_FIELDS: Record<string, keyof CampaignFormInput> = {
  title: "title",
  description: "description",
  category: "category",
  goalAmountMinor: "goal",
  endDate: "endDate",
  location: "location",
};

export function NewCampaignForm({ beneficiaryId }: { beneficiaryId: number }) {
  const router = useRouter();
  const schema = useMemo(() => campaignSchema(), []);
  const firstDay = indiaDate(1);
  const lastDay = indiaDate(MAX_CAMPAIGN_DAYS);

  const {
    register,
    handleSubmit,
    control,
    setError: setFieldError,
    formState: { errors },
  } = useForm<CampaignFormInput, unknown, CampaignFormOutput>({
    resolver: zodResolver(schema),
    defaultValues: { title: "", category: undefined, description: "", goal: "", endDate: "", location: "" },
  });
  const description = useWatch({ control, name: "description" }) ?? "";

  const [picture, setPicture] = useState<File | null>(null);
  const [pictureError, setPictureError] = useState<string | null>(null);
  const [documents, setDocuments] = useState<DocumentRow[]>([{ key: 1, kind: "", file: null, error: null }]);
  const [documentsError, setDocumentsError] = useState<string | null>(null);
  const [progress, setProgress] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const nextKey = useRef(2);
  // Files already sent, so trying again after an error does not send them twice.
  const sent = useRef(new Map<File, string>());

  function updateDocument(key: number, change: Partial<DocumentRow>) {
    setDocuments((rows) => rows.map((row) => (row.key === key ? { ...row, ...change } : row)));
    setDocumentsError(null);
  }

  function checkDocuments(): boolean {
    let ok = true;
    const checked = documents.map((row) => {
      const problem = !row.kind
        ? "Choose what this document is"
        : !row.file
          ? "Choose the file"
          : fileProblem(row.file, "CAMPAIGN_DOCUMENT");
      if (problem) ok = false;
      return { ...row, error: problem };
    });
    setDocuments(checked);
    if (documents.length === 0) {
      setDocumentsError("Add at least one document that shows the need, such as a bill, estimate or fee notice.");
      ok = false;
    }
    return ok;
  }

  async function send(file: File, purpose: UploadPurpose): Promise<string> {
    const known = sent.current.get(file);
    if (known) return known;
    const uploaded = await uploadFile(file, purpose);
    sent.current.set(file, uploaded.url);
    return uploaded.url;
  }

  async function create(values: CampaignFormOutput) {
    setError(null);
    const pictureProblem = picture ? fileProblem(picture, "CAMPAIGN_IMAGE") : null;
    setPictureError(pictureProblem);
    if (!checkDocuments() || pictureProblem) return;

    const files = documents.length + (picture ? 1 : 0);
    let done = 0;
    try {
      setProgress(`Sending files (0 of ${files})…`);
      const imageUrl = picture ? await send(picture, "CAMPAIGN_IMAGE") : undefined;
      if (picture) setProgress(`Sending files (${++done} of ${files})…`);
      const documentUrls: { kind: DocumentKind; url: string }[] = [];
      for (const row of documents) {
        documentUrls.push({ kind: row.kind as DocumentKind, url: await send(row.file as File, "CAMPAIGN_DOCUMENT") });
        setProgress(`Sending files (${++done} of ${files})…`);
      }

      setProgress("Creating your campaign…");
      const {
        data: campaign,
        error: failure,
        response,
      } = await browserApi.POST("/api/v1/campaigns", {
        body: {
          beneficiaryId,
          title: values.title,
          category: values.category,
          description: values.description,
          goalAmountMinor: values.goal,
          endDate: values.endDate,
          location: values.location || undefined,
          imageUrl,
        },
      });
      if (!campaign?.id) {
        let placed = false;
        for (const { field, message } of fieldErrors(failure)) {
          const name = SERVER_FIELDS[field];
          if (name) {
            setFieldError(name, { message });
            placed = true;
          }
        }
        throw new UploadFailed(
          placed
            ? "Please correct the marked fields."
            : problemMessage(failure, response.status, "The campaign could not be created."),
        );
      }

      setProgress("Adding your documents…");
      let missing = 0;
      for (const document of documentUrls) {
        const { response: added } = await browserApi.POST("/api/v1/campaigns/{id}/documents", {
          params: { path: { id: campaign.id } },
          body: { type: document.kind, url: document.url },
        });
        if (!added.ok) missing += 1;
      }
      router.push(`/dashboard/campaigns/${campaign.id}?created=1${missing ? `&missing=${missing}` : ""}`);
    } catch (failure) {
      setProgress(null);
      setError(
        failure instanceof UploadFailed ? failure.message : "The campaign could not be created. Please try again.",
      );
    }
  }

  const busy = progress !== null;

  return (
    <form
      method="post"
      onSubmit={(event) => void handleSubmit(create, () => checkDocuments())(event)}
      noValidate
      className="flex flex-col gap-6"
    >
      <fieldset disabled={busy} className="flex flex-col gap-6">
        <Card className="flex flex-col gap-5 p-7">
          <h2 className="text-xl font-bold">About the need</h2>
          <TextField
            id="campaign-title"
            label="Title"
            placeholder="Help Ravi finish his electrical diploma"
            hint="Say who needs help and for what."
            error={errors.title?.message}
            {...register("title")}
          />
          <div className="grid gap-5 sm:grid-cols-2">
            <SelectField
              id="campaign-category"
              label="Category"
              error={errors.category?.message}
              defaultValue=""
              {...register("category")}
            >
              <option value="" disabled>
                Choose a category
              </option>
              {CATEGORIES.map((category) => (
                <option key={category} value={category}>
                  {categoryLabel(category)}
                </option>
              ))}
            </SelectField>
            <TextField
              id="campaign-location"
              label="Place (optional)"
              placeholder="Pune, Maharashtra"
              autoComplete="address-level2"
              error={errors.location?.message}
              {...register("location")}
            />
          </div>
          <TextAreaField
            id="campaign-description"
            label="The story"
            hint="What happened, what the money pays for, and who receives it. Donors read this before giving."
            aside={<span className="text-xs text-muted">{description.trim().length} / 10,000</span>}
            rows={9}
            error={errors.description?.message}
            {...register("description")}
          />
        </Card>

        <Card className="flex flex-col gap-5 p-7">
          <h2 className="text-xl font-bold">Goal and dates</h2>
          <div className="grid gap-5 sm:grid-cols-2">
            <TextField
              id="campaign-goal"
              label="Amount needed (₹)"
              inputMode="numeric"
              placeholder="50,000"
              hint="Whole rupees, between ₹1,000 and ₹1,00,00,000."
              error={errors.goal?.message}
              {...register("goal")}
            />
            <TextField
              id="campaign-end"
              label="Last day of the campaign"
              type="date"
              min={firstDay}
              max={lastDay}
              hint={`Up to ${MAX_CAMPAIGN_DAYS} days from today.`}
              error={errors.endDate?.message}
              {...register("endDate")}
            />
          </div>
        </Card>

        <Card className="flex flex-col gap-4 p-7">
          <h2 className="text-xl font-bold">Picture (optional)</h2>
          <p className="text-sm text-muted">
            Shown on the campaign page and in lists. Without one, a plain panel is shown.
          </p>
          <FilePicker
            id="campaign-picture"
            label="Choose a picture"
            purpose="CAMPAIGN_IMAGE"
            file={picture}
            onChange={(file) => {
              setPicture(file);
              setPictureError(file ? fileProblem(file, "CAMPAIGN_IMAGE") : null);
            }}
            error={pictureError}
          />
          {picture ? (
            <Button variant="ghost" className="self-start" onClick={() => setPicture(null)}>
              Remove picture
            </Button>
          ) : null}
        </Card>

        <Card className="flex flex-col gap-4 p-7">
          <div>
            <h2 className="text-xl font-bold">Documents for our team</h2>
            <p className="mt-1 text-sm text-muted">
              Bills, estimates, reports or fee notices that show the need. Only you and MicroLift administrators can
              open them; donors never see them.
            </p>
          </div>
          {documents.map((row, index) => (
            <div key={row.key} className="flex flex-col gap-3 rounded-control border border-line p-4">
              <div className="flex items-center justify-between gap-3">
                <h3 className="text-[15px] font-semibold">Document {index + 1}</h3>
                {documents.length > 1 ? (
                  <button
                    type="button"
                    className="text-sm font-semibold text-muted hover:text-danger"
                    onClick={() => setDocuments((rows) => rows.filter((other) => other.key !== row.key))}
                  >
                    Remove
                  </button>
                ) : null}
              </div>
              <SelectField
                id={`document-kind-${row.key}`}
                label="What is it?"
                value={row.kind}
                error={!row.kind && row.error ? row.error : undefined}
                onChange={(event) => updateDocument(row.key, { kind: event.target.value as DocumentKind, error: null })}
              >
                <option value="" disabled>
                  Choose
                </option>
                {Object.entries(DOCUMENT_KINDS).map(([kind, label]) => (
                  <option key={kind} value={kind}>
                    {label}
                  </option>
                ))}
              </SelectField>
              <FilePicker
                id={`document-file-${row.key}`}
                label="Choose the file"
                purpose="CAMPAIGN_DOCUMENT"
                file={row.file}
                onChange={(file) =>
                  updateDocument(row.key, { file, error: file ? fileProblem(file, "CAMPAIGN_DOCUMENT") : null })
                }
                error={row.kind ? row.error : null}
              />
            </div>
          ))}
          {documentsError ? <Notice tone="error">{documentsError}</Notice> : null}
          {documents.length < MAX_DOCUMENTS ? (
            <Button
              variant="secondary"
              className="self-start"
              onClick={() =>
                setDocuments((rows) => [...rows, { key: nextKey.current++, kind: "", file: null, error: null }])
              }
            >
              Add another document
            </Button>
          ) : null}
        </Card>
      </fieldset>

      {error ? <Notice tone="error">{error}</Notice> : null}
      <div className="flex flex-wrap items-center gap-4">
        <Button type="submit" size="lg" disabled={busy}>
          {progress ?? "Send for review"}
        </Button>
        <p className="text-sm text-muted" aria-live="polite">
          {busy ? "Please keep this page open." : "Nothing is shown to donors until our team approves it."}
        </p>
      </div>
    </form>
  );
}
