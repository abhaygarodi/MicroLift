import {
  auditActionLabel,
  auditDetail,
  campaignApprovalBlock,
  findingLabel,
  pageParam,
  parseAuditPage,
  runStatus,
} from "./admin";

describe("parseAuditPage", () => {
  it("reads the audit endpoint's page", () => {
    const page = parseAuditPage({
      items: [
        {
          id: 7,
          occurredAt: "2026-12-08T05:13:06Z",
          actorId: 1,
          actorRoles: "ADMIN",
          action: "USER_KYC_REVIEWED",
          targetType: "USER",
          targetId: "42",
          detail: "VERIFIED",
        },
      ],
      page: 0,
      size: 50,
      totalItems: 1,
      totalPages: 1,
    });
    expect(page).toEqual({
      items: [
        {
          id: 7,
          occurredAt: "2026-12-08T05:13:06Z",
          actorId: 1,
          actorRoles: "ADMIN",
          action: "USER_KYC_REVIEWED",
          targetType: "USER",
          targetId: "42",
          detail: "VERIFIED",
        },
      ],
      page: 0,
      totalPages: 1,
      totalItems: 1,
    });
  });

  it("leaves out entries without an id, time or action, and keeps missing fields empty", () => {
    const page = parseAuditPage({
      items: [
        { id: "7", occurredAt: "2026-12-08T05:13:06Z", action: "USER_DELETED" },
        { id: 8, action: "USER_DELETED" },
        { id: 9, occurredAt: "2026-12-08T05:13:06Z", action: "USER_DELETED" },
        null,
      ],
    });
    expect(page.items).toEqual([
      {
        id: 9,
        occurredAt: "2026-12-08T05:13:06Z",
        action: "USER_DELETED",
        actorId: null,
        actorRoles: null,
        targetType: null,
        targetId: null,
        detail: null,
      },
    ]);
    expect(page.totalItems).toBe(1);
  });

  it("gives an empty page for anything else", () => {
    expect(parseAuditPage(null)).toEqual({ items: [], page: 0, totalPages: 0, totalItems: 0 });
    expect(parseAuditPage("nope").items).toEqual([]);
  });
});

describe("pageParam", () => {
  it("accepts whole numbers from 0", () => {
    expect(pageParam("3")).toBe(3);
    expect(pageParam("0")).toBe(0);
  });

  it("falls back to the first page", () => {
    for (const value of [undefined, "", "-1", "1.5", "abc", "9999999"]) expect(pageParam(value)).toBe(0);
  });
});

describe("labels", () => {
  it("names known audit actions and tidies unknown ones", () => {
    expect(auditActionLabel("ADMIN_INVITED")).toBe("Invited an administrator");
    expect(auditActionLabel("SOMETHING_NEW")).toBe("something new");
    expect(auditActionLabel(undefined)).toBe("Unknown action");
  });

  it("names reconciliation results and findings", () => {
    expect(runStatus("DISCREPANCIES").label).toBe("Something does not add up");
    expect(runStatus("LATER").label).toBe("later");
    expect(findingLabel("PAYOUTS_EXCEED_FUNDS")).toBe("Payouts add up to more than the campaign has");
    expect(findingLabel("NEW_KIND")).toBe("new kind");
  });
});

describe("campaignApprovalBlock", () => {
  it("allows approval once the identity is verified", () => {
    expect(campaignApprovalBlock("VERIFIED", true)).toBeNull();
  });

  it("explains what is missing otherwise", () => {
    expect(campaignApprovalBlock("PENDING", false)).toBe("The beneficiary has not sent an identity document yet.");
    expect(campaignApprovalBlock("PENDING", true)).toBe("Check and accept the beneficiary's identity document first.");
    expect(campaignApprovalBlock("REJECTED", true)).toMatch(/not accepted/);
    expect(campaignApprovalBlock(undefined, false)).not.toBeNull();
  });
});

describe("auditDetail", () => {
  it("puts recorded outcomes in words", () => {
    expect(auditDetail("USER_KYC_REVIEWED", "VERIFIED")).toBe("Verified");
    expect(auditDetail("USER_KYC_REVIEWED", "REJECTED")).toBe("Not accepted");
    expect(auditDetail("CAMPAIGN_STATUS_CHANGED", "ACTIVE")).toBe("Live");
    expect(auditDetail("ADMIN_INVITED", null)).toBe("—");
    expect(auditDetail("SOMETHING_ELSE", "as recorded")).toBe("as recorded");
  });
});
