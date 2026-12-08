import {
  campaignDocumentSchema,
  campaignSchema,
  changePasswordSchema,
  donationSchema,
  indiaDate,
  loginSchema,
  registerSchema,
  resetPasswordSchema,
} from "./validation";

const firstError = (result: { success: boolean; error?: { issues: { path: PropertyKey[]; message: string }[] } }) =>
  result.error?.issues.map((issue) => `${issue.path.join(".")}: ${issue.message}`)[0];

describe("donationSchema", () => {
  it("turns rupees into paise", () => {
    expect(donationSchema.parse({ amount: "100", anonymous: false })).toEqual({ amount: 10_000, anonymous: false });
  });

  it("refuses less than ₹10", () => {
    expect(firstError(donationSchema.safeParse({ amount: "9.99", anonymous: false }))).toBe(
      "amount: The smallest donation is ₹10",
    );
  });

  it("refuses more than ₹5,00,000", () => {
    expect(firstError(donationSchema.safeParse({ amount: "500001", anonymous: false }))).toBe(
      "amount: The largest single donation is ₹5,00,000",
    );
  });

  it("refuses text that is not an amount", () => {
    expect(firstError(donationSchema.safeParse({ amount: "ten", anonymous: false }))).toMatch(
      /Enter an amount in rupees/,
    );
  });
});

describe("registerSchema", () => {
  const valid = {
    role: "DONOR",
    fullName: "Kavya S",
    email: "kavya@example.com",
    phoneNumber: "",
    password: "a-long-password",
    confirmPassword: "a-long-password",
    acceptTerms: true,
  };

  it("accepts a donor or a beneficiary", () => {
    expect(registerSchema.safeParse(valid).success).toBe(true);
    expect(registerSchema.safeParse({ ...valid, role: "BENEFICIARY" }).success).toBe(true);
  });

  it("never offers an administrator account", () => {
    expect(registerSchema.safeParse({ ...valid, role: "ADMIN" }).success).toBe(false);
  });

  it("needs matching passwords of 8 to 72 characters", () => {
    expect(firstError(registerSchema.safeParse({ ...valid, confirmPassword: "different" }))).toBe(
      "confirmPassword: The passwords do not match",
    );
    expect(firstError(registerSchema.safeParse({ ...valid, password: "short", confirmPassword: "short" }))).toBe(
      "password: Use at least 8 characters",
    );
    const tooLong = "x".repeat(73);
    expect(registerSchema.safeParse({ ...valid, password: tooLong, confirmPassword: tooLong }).success).toBe(false);
  });

  it("needs the terms accepted", () => {
    expect(firstError(registerSchema.safeParse({ ...valid, acceptTerms: false }))).toBe(
      "acceptTerms: Accept the terms to continue",
    );
  });

  it("checks the email address", () => {
    expect(firstError(registerSchema.safeParse({ ...valid, email: "not-an-email" }))).toBe(
      "email: Enter a valid email address",
    );
  });
});

it("loginSchema needs both fields", () => {
  expect(loginSchema.safeParse({ email: "a@b.co", password: "" }).success).toBe(false);
  expect(loginSchema.safeParse({ email: " a@b.co ", password: "x" }).data?.email).toBe("a@b.co");
});

it("resetPasswordSchema needs matching passwords", () => {
  expect(resetPasswordSchema.safeParse({ newPassword: "long-enough", confirmPassword: "long-enough" }).success).toBe(
    true,
  );
  expect(resetPasswordSchema.safeParse({ newPassword: "long-enough", confirmPassword: "other" }).success).toBe(false);
});

describe("changePasswordSchema", () => {
  const valid = { currentPassword: "old-password-1", newPassword: "new-password-1", confirmPassword: "new-password-1" };

  it("accepts a new matching password", () => {
    expect(changePasswordSchema.safeParse(valid).success).toBe(true);
  });

  it("refuses a mismatch and an unchanged password", () => {
    const mismatch = changePasswordSchema.safeParse({ ...valid, confirmPassword: "other-password" });
    expect(mismatch.error?.issues[0].path).toEqual(["confirmPassword"]);
    const same = changePasswordSchema.safeParse({
      currentPassword: "same-password-1",
      newPassword: "same-password-1",
      confirmPassword: "same-password-1",
    });
    expect(same.error?.issues[0].message).toMatch(/different/);
  });
});

describe("campaignSchema", () => {
  // 20:00 UTC on 8 Dec is already 9 Dec in India, so "tomorrow" is 10 Dec.
  const today = new Date("2026-12-08T20:00:00Z");
  const schema = campaignSchema(today);
  const valid = {
    title: "Help Ravi finish his diploma",
    category: "EDUCATION",
    description: "Ravi is in the last year of an electrical diploma. ".repeat(3),
    goal: "50,000",
    endDate: "2027-01-31",
    location: "Pune, Maharashtra",
  };

  it("accepts a complete campaign and gives the goal in rupees", () => {
    const result = schema.safeParse(valid);
    expect(result.success).toBe(true);
    expect(result.data?.goal).toBe(50_000);
  });

  it("asks for whole rupees within the limits", () => {
    expect(schema.safeParse({ ...valid, goal: "999" }).error?.issues[0].message).toMatch(/between ₹1,000/);
    expect(schema.safeParse({ ...valid, goal: "1,00,00,001" }).success).toBe(false);
    expect(schema.safeParse({ ...valid, goal: "1500.50" }).error?.issues[0].message).toBe(
      "Enter whole rupees, like 50000",
    );
    expect(schema.safeParse({ ...valid, goal: "lots" }).success).toBe(false);
  });

  it("counts the end date in India's time zone", () => {
    expect(indiaDate(0, today)).toBe("2026-12-09");
    expect(schema.safeParse({ ...valid, endDate: "2026-12-09" }).error?.issues[0].message).toMatch(/tomorrow/);
    expect(schema.safeParse({ ...valid, endDate: "2026-12-10" }).success).toBe(true);
    expect(schema.safeParse({ ...valid, endDate: "2027-12-10" }).error?.issues[0].message).toMatch(/365 days/);
  });

  it("needs a real title, category and story", () => {
    const result = schema.safeParse({ ...valid, title: "Help", category: "SPORTS", description: "Short." });
    const fields = result.error?.issues.map((issue) => issue.path[0]);
    expect(fields).toEqual(expect.arrayContaining(["title", "category", "description"]));
  });
});

describe("campaignDocumentSchema", () => {
  it("accepts the listed kinds only", () => {
    expect(campaignDocumentSchema.safeParse({ kind: "MEDICAL_REPORT" }).success).toBe(true);
    expect(campaignDocumentSchema.safeParse({ kind: "SELFIE" }).success).toBe(false);
  });
});
