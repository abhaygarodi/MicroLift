import { UPLOAD_RULES, documentIdOf, fileProblem, formatFileSize } from "./uploads";

const MB = 1024 * 1024;

describe("fileProblem", () => {
  it("accepts pictures for a campaign up to 5 MB", () => {
    expect(fileProblem({ type: "image/jpeg", size: 5 * MB }, "CAMPAIGN_IMAGE")).toBeNull();
    expect(fileProblem({ type: "image/webp", size: 10 }, "CAMPAIGN_IMAGE")).toBeNull();
  });

  it("refuses a PDF as a campaign picture", () => {
    expect(fileProblem({ type: "application/pdf", size: 10 }, "CAMPAIGN_IMAGE")).toMatch(/not accepted/);
  });

  it("accepts PDFs and pictures as documents up to 10 MB", () => {
    expect(fileProblem({ type: "application/pdf", size: 10 * MB }, "KYC_DOCUMENT")).toBeNull();
    expect(fileProblem({ type: "image/png", size: 10 }, "CAMPAIGN_DOCUMENT")).toBeNull();
  });

  it("refuses files over the limit, empty files and unknown kinds", () => {
    expect(fileProblem({ type: "image/png", size: 5 * MB + 1 }, "CAMPAIGN_IMAGE")).toBe(
      "This file is larger than 5 MB.",
    );
    expect(fileProblem({ type: "application/pdf", size: 10 * MB + 1 }, "KYC_DOCUMENT")).toBe(
      "This file is larger than 10 MB.",
    );
    expect(fileProblem({ type: "application/pdf", size: 0 }, "KYC_DOCUMENT")).toBe("This file is empty.");
    expect(fileProblem({ type: "", size: 10 }, "KYC_DOCUMENT")).toMatch(/not accepted/);
    expect(fileProblem({ type: "application/x-msdownload", size: 10 }, "CAMPAIGN_DOCUMENT")).toMatch(/not accepted/);
  });

  it("offers the browser the same types it accepts", () => {
    expect(UPLOAD_RULES.CAMPAIGN_IMAGE.accept).not.toContain("pdf");
    expect(UPLOAD_RULES.KYC_DOCUMENT.accept).toContain("application/pdf");
  });
});

describe("formatFileSize", () => {
  it("uses the largest sensible unit", () => {
    expect(formatFileSize(96)).toBe("96 bytes");
    expect(formatFileSize(820 * 1024)).toBe("820 KB");
    expect(formatFileSize(1.44 * MB)).toBe("1.4 MB");
  });
});

describe("documentIdOf", () => {
  const id = "54f09668-2f8d-4210-8bf3-b8e3dbdb995d";

  it("reads the ID from the address the media service gives a document", () => {
    expect(documentIdOf(`http://localhost:8080/api/v1/media/documents/${id}`)).toBe(id);
    expect(documentIdOf(`/api/v1/media/documents/${id.toUpperCase()}`)).toBe(id);
  });

  it("returns null for anything else", () => {
    expect(documentIdOf(undefined)).toBeNull();
    expect(documentIdOf("")).toBeNull();
    expect(documentIdOf(`/api/v1/media/files/${id}.png`)).toBeNull();
    expect(documentIdOf(`/api/v1/media/documents/${id}/access-log`)).toBeNull();
    expect(documentIdOf("https://evil.example/somewhere")).toBeNull();
  });
});
