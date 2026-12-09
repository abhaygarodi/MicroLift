import {
  categoryLabel,
  categoryPill,
  causesHref,
  daysLeft,
  daysLeftLabel,
  documentKindLabel,
  formatDate,
  formatDateTime,
  parseCampaignId,
  parseServiceTime,
} from "./campaigns";

describe("daysLeft", () => {
  // 18:30 UTC on 5 Dec is already 6 Dec in India.
  const lateEvening = new Date("2026-12-05T18:30:00Z");

  it("counts days in India's time zone", () => {
    expect(daysLeft("2026-12-06", lateEvening)).toBe(0);
    expect(daysLeft("2026-12-15", lateEvening)).toBe(9);
  });

  it("is null for a missing or malformed date", () => {
    expect(daysLeft(undefined)).toBeNull();
    expect(daysLeft("15/12/2026")).toBeNull();
  });

  it("reads naturally", () => {
    expect(daysLeftLabel("2026-12-15", lateEvening)).toBe("9 days left");
    expect(daysLeftLabel("2026-12-07", lateEvening)).toBe("1 day left");
    expect(daysLeftLabel("2026-12-06", lateEvening)).toBe("Last day");
    expect(daysLeftLabel("2026-12-01", lateEvening)).toBe("Ended");
  });
});

it("labels and colours categories, with a fallback", () => {
  expect(categoryLabel("MEDICAL")).toBe("Medical");
  expect(categoryPill("EDUCATION")).toContain("bg-info-soft");
  expect(categoryLabel("SOMETHING_NEW")).toBe("Other");
});

it("formats dates in India's time zone", () => {
  expect(formatDate("2026-11-02T20:00:00Z")).toBe("03 Nov 2026");
  expect(formatDate("garbage")).toBe("");
});

describe("parseServiceTime", () => {
  it("reads a time without a zone as UTC, as the services mean it", () => {
    expect(parseServiceTime("2026-12-08T05:13:06.981524")).toBe(Date.parse("2026-12-08T05:13:06.981Z"));
    expect(parseServiceTime("2026-12-08T05:13")).toBe(Date.parse("2026-12-08T05:13:00Z"));
  });

  it("keeps a zone that is given", () => {
    expect(parseServiceTime("2026-12-08T05:13:06Z")).toBe(Date.parse("2026-12-08T05:13:06Z"));
    expect(parseServiceTime("2026-12-08T10:43:06+05:30")).toBe(Date.parse("2026-12-08T05:13:06Z"));
  });

  it("returns null for nothing or nonsense", () => {
    expect(parseServiceTime(undefined)).toBeNull();
    expect(parseServiceTime("soon")).toBeNull();
  });

  it("shows a late-evening UTC time on the next day in India", () => {
    expect(formatDate("2026-11-02T20:00:00")).toBe("03 Nov 2026");
  });
});

describe("parseCampaignId", () => {
  it("accepts positive whole numbers only", () => {
    expect(parseCampaignId("14")).toBe(14);
    expect(parseCampaignId("0")).toBeNull();
    expect(parseCampaignId("-3")).toBeNull();
    expect(parseCampaignId("1e3")).toBeNull();
    expect(parseCampaignId("12abc")).toBeNull();
    expect(parseCampaignId("9999999999999999")).toBeNull();
  });
});

describe("documentKindLabel", () => {
  it("names known kinds and tidies older free text", () => {
    expect(documentKindLabel("MEDICAL_REPORT")).toBe("Medical report");
    expect(documentKindLabel("VERIFICATION_DOCUMENT")).toBe("Verification document");
    expect(documentKindLabel("hospital-letter")).toBe("Hospital letter");
    expect(documentKindLabel(undefined)).toBe("Document");
  });
});

describe("formatDateTime", () => {
  it("shows the date and time in India", () => {
    expect(formatDateTime("2026-11-02T20:00:00Z")).toBe("03 Nov 2026, 01:30 am");
    expect(formatDateTime("2026-11-02T20:00:00")).toBe("03 Nov 2026, 01:30 am");
    expect(formatDateTime(undefined)).toBe("");
  });
});

describe("causesHref", () => {
  it("leaves out what is the default", () => {
    expect(causesHref(undefined, 0)).toBe("/campaigns");
    expect(causesHref("MEDICAL", 0)).toBe("/campaigns?category=MEDICAL");
    expect(causesHref(undefined, 2)).toBe("/campaigns?page=2");
  });

  it("keeps the category when turning the page", () => {
    expect(causesHref("EDUCATION", 3)).toBe("/campaigns?category=EDUCATION&page=3");
  });
});
