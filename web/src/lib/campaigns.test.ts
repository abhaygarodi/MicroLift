import { categoryLabel, categoryPill, daysLeft, daysLeftLabel, formatDate } from "./campaigns";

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
