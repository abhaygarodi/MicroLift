import { donationSchema, loginSchema, registerSchema, resetPasswordSchema } from "./validation";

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
