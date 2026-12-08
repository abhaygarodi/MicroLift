import { campaignProgress } from "./campaign-progress";

const today = new Date("2026-12-08T06:00:00Z");
const base = {
  createdAt: "2026-12-01T05:00:00",
  endDate: "2026-12-31",
  identitySent: false,
  payouts: [],
};

const tones = (stages: ReturnType<typeof campaignProgress>) => stages.map((stage) => stage.tone);
const notes = (stages: ReturnType<typeof campaignProgress>) => stages.map((stage) => stage.note);

describe("campaignProgress", () => {
  it("asks for the ID document first on a new campaign", () => {
    const stages = campaignProgress({ ...base, status: "PENDING", identity: "PENDING" }, today);
    expect(tones(stages)).toEqual(["done", "current", "current", "todo", "todo"]);
    expect(notes(stages)[0]).toBe("Sent 01 Dec 2026");
    expect(notes(stages)[1]).toBe("Send your ID document");
  });

  it("shows a live campaign with the days left", () => {
    const stages = campaignProgress(
      { ...base, status: "ACTIVE", identity: "VERIFIED", identitySent: true, payouts: [] },
      today,
    );
    expect(tones(stages)).toEqual(["done", "done", "done", "current", "todo"]);
    expect(notes(stages)[3]).toBe("Taking donations · 23 days left");
  });

  it("marks refusals as stopped", () => {
    const stages = campaignProgress({ ...base, status: "REJECTED", identity: "REJECTED", identitySent: true }, today);
    expect(tones(stages)).toEqual(["done", "stopped", "stopped", "todo", "todo"]);
  });

  it("counts payouts on their way before paid ones", () => {
    const paidAndOpen = campaignProgress(
      {
        ...base,
        status: "COMPLETED",
        identity: "VERIFIED",
        identitySent: true,
        payouts: [{ status: "PROCESSED" }, { status: "APPROVED" }],
      },
      today,
    );
    expect(paidAndOpen[3]).toEqual({ label: "Live", note: "Goal reached", tone: "done" });
    expect(paidAndOpen[4]).toEqual({ label: "Payouts", note: "1 on its way", tone: "current" });

    const allPaid = campaignProgress(
      { ...base, status: "COMPLETED", identity: "VERIFIED", identitySent: true, payouts: [{ status: "PROCESSED" }] },
      today,
    );
    expect(allPaid[4].note).toBe("1 paid");
  });

  it("says when an active campaign has passed its last day", () => {
    const stages = campaignProgress(
      { ...base, status: "ACTIVE", identity: "VERIFIED", identitySent: true, endDate: "2026-12-05" },
      today,
    );
    expect(stages[3]).toEqual({ label: "Live", note: "Ended 05 Dec 2026", tone: "done" });
  });
});
