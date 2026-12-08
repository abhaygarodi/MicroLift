import { identityState, payoutStatus } from "./status";

describe("identityState", () => {
  it("has not started until a document is sent", () => {
    expect(identityState("PENDING", false).label).toBe("Not started");
    expect(identityState(undefined, false).label).toBe("Not started");
    expect(identityState(null, false).label).toBe("Not started");
  });

  it("waits for review once a document is sent", () => {
    expect(identityState("PENDING", true).label).toBe("Waiting for review");
    expect(identityState(null, true).label).toBe("Waiting for review");
  });

  it("shows the decision", () => {
    expect(identityState("VERIFIED", true).label).toBe("Verified");
    expect(identityState("REJECTED", true).label).toBe("Not accepted");
  });
});

describe("payoutStatus", () => {
  it("names each state and tidies unknown ones", () => {
    expect(payoutStatus("PROCESSED").label).toBe("Paid");
    expect(payoutStatus("ON_HOLD").label).toBe("on_hold");
  });
});
