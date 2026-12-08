import { z } from "zod";
import { MAX_DONATION_PAISE, MIN_DONATION_PAISE, formatPaise, rupeesToPaise } from "./money";

// The same limits the services check (see the Bean Validation annotations of each request).
// Checking them here only gives a faster answer; the server still decides.

const email = z
  .string()
  .trim()
  .min(1, { error: "Enter your email address" })
  .max(255, { error: "Email is too long" })
  .pipe(z.email({ error: "Enter a valid email address" }));

const newPassword = z
  .string()
  .min(8, { error: "Use at least 8 characters" })
  .max(72, { error: "Use at most 72 characters" });

export const loginSchema = z.object({
  email,
  password: z.string().min(1, { error: "Enter your password" }),
});
export type LoginInput = z.infer<typeof loginSchema>;

/** Accounts people can create themselves. Administrators are only ever invited. */
export const SELF_SERVICE_ROLES = ["DONOR", "BENEFICIARY"] as const;

export const registerSchema = z
  .object({
    role: z.enum(SELF_SERVICE_ROLES, { error: "Choose how you will use MicroLift" }),
    fullName: z.string().trim().min(1, { error: "Enter your full name" }).max(255, { error: "Name is too long" }),
    email,
    phoneNumber: z
      .string()
      .trim()
      .max(20, { error: "Phone number is too long" })
      .regex(/^[+\d\s-]*$/, { error: "Use digits, spaces, + and - only" })
      .optional()
      .or(z.literal("")),
    password: newPassword,
    confirmPassword: z.string(),
    acceptTerms: z.literal(true, { error: "Accept the terms to continue" }),
  })
  .refine((values) => values.password === values.confirmPassword, {
    path: ["confirmPassword"],
    error: "The passwords do not match",
  });
export type RegisterInput = z.infer<typeof registerSchema>;

export const forgotPasswordSchema = z.object({ email });
export type ForgotPasswordInput = z.infer<typeof forgotPasswordSchema>;

export const resetPasswordSchema = z
  .object({
    newPassword,
    confirmPassword: z.string(),
  })
  .refine((values) => values.newPassword === values.confirmPassword, {
    path: ["confirmPassword"],
    error: "The passwords do not match",
  });
export type ResetPasswordInput = z.infer<typeof resetPasswordSchema>;

/** A donation amount typed in rupees, checked and turned into paise. */
export const donationAmountSchema = z
  .string()
  .trim()
  .min(1, { error: "Enter an amount" })
  .transform((text, ctx) => {
    const paise = rupeesToPaise(text);
    if (paise === null) {
      ctx.addIssue({ code: "custom", message: "Enter an amount in rupees, like 100 or 99.50" });
      return z.NEVER;
    }
    if (paise < MIN_DONATION_PAISE) {
      ctx.addIssue({ code: "custom", message: `The smallest donation is ${formatPaise(MIN_DONATION_PAISE)}` });
      return z.NEVER;
    }
    if (paise > MAX_DONATION_PAISE) {
      ctx.addIssue({ code: "custom", message: `The largest single donation is ${formatPaise(MAX_DONATION_PAISE)}` });
      return z.NEVER;
    }
    return paise;
  });

export const donationSchema = z.object({
  amount: donationAmountSchema,
  anonymous: z.boolean(),
});
export type DonationFormInput = z.input<typeof donationSchema>;
export type DonationFormOutput = z.output<typeof donationSchema>;
