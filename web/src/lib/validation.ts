import { z } from "zod";
import { CATEGORIES, DOCUMENT_KINDS, type DocumentKind } from "./campaigns";
import { MAX_DONATION_PAISE, MIN_DONATION_PAISE, PAISE_PER_RUPEE, formatPaise, rupeesToPaise } from "./money";

// Zod would otherwise test whether it may compile code with `new Function`. The site's Content
// Security Policy forbids that, and the browser reports the refused test as a violation.
z.config({ jitless: true });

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

export const changePasswordSchema = z
  .object({
    currentPassword: z.string().min(1, { error: "Enter your current password" }),
    newPassword,
    confirmPassword: z.string(),
  })
  .refine((values) => values.newPassword === values.confirmPassword, {
    path: ["confirmPassword"],
    error: "The passwords do not match",
  })
  .refine((values) => values.newPassword !== values.currentPassword, {
    path: ["newPassword"],
    error: "Choose a password different from the current one",
  });
export type ChangePasswordInput = z.infer<typeof changePasswordSchema>;

/** Smallest and largest fundraising goal this site offers, in rupees. */
export const MIN_GOAL_RUPEES = 1_000;
export const MAX_GOAL_RUPEES = 1_00_00_000;
/** How far ahead a campaign may end. */
export const MAX_CAMPAIGN_DAYS = 365;

/** "YYYY-MM-DD" of a day counted from today in India's time zone. */
export function indiaDate(daysFromToday: number, today: Date = new Date()): string {
  const day = new Date(today.getTime() + daysFromToday * 24 * 60 * 60 * 1000);
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(day);
}

/** A new campaign as the form has it. The goal is typed in whole rupees and comes out in paise. */
export function campaignSchema(today: Date = new Date()) {
  const first = indiaDate(1, today);
  const last = indiaDate(MAX_CAMPAIGN_DAYS, today);
  return z.object({
    title: z
      .string()
      .trim()
      .min(10, { error: "Use at least 10 characters, so donors know what the need is" })
      .max(120, { error: "Keep the title under 120 characters" }),
    category: z.enum(CATEGORIES, { error: "Choose a category" }),
    description: z
      .string()
      .trim()
      .min(100, { error: "Tell donors more: at least 100 characters" })
      .max(10_000, { error: "Keep the story under 10,000 characters" }),
    goal: z
      .string()
      .trim()
      .min(1, { error: "Enter the amount you need" })
      .transform((text, ctx) => {
        const paise = rupeesToPaise(text);
        if (paise === null || paise % PAISE_PER_RUPEE !== 0) {
          ctx.addIssue({ code: "custom", message: "Enter whole rupees, like 50000" });
          return z.NEVER;
        }
        const rupees = paise / PAISE_PER_RUPEE;
        if (rupees < MIN_GOAL_RUPEES || rupees > MAX_GOAL_RUPEES) {
          ctx.addIssue({
            code: "custom",
            message: `Choose a goal between ${formatPaise(MIN_GOAL_RUPEES * PAISE_PER_RUPEE)} and ${formatPaise(
              MAX_GOAL_RUPEES * PAISE_PER_RUPEE,
            )}`,
          });
          return z.NEVER;
        }
        return paise;
      }),
    endDate: z
      .string()
      .regex(/^\d{4}-\d{2}-\d{2}$/, { error: "Choose the last day of the campaign" })
      .refine((value) => value >= first, { error: "The campaign must run at least until tomorrow" })
      .refine((value) => value <= last, { error: `A campaign can run for at most ${MAX_CAMPAIGN_DAYS} days` }),
    location: z.string().trim().max(120, { error: "Keep the place under 120 characters" }),
  });
}
export type CampaignFormInput = z.input<ReturnType<typeof campaignSchema>>;
export type CampaignFormOutput = z.output<ReturnType<typeof campaignSchema>>;

export const campaignDocumentSchema = z.object({
  kind: z.enum(Object.keys(DOCUMENT_KINDS) as [DocumentKind, ...DocumentKind[]], {
    error: "Choose what this document is",
  }),
});

/** Another administrator, invited by name and email (they choose a password from the email). */
export const inviteAdministratorSchema = z.object({
  fullName: z.string().trim().min(1, { error: "Enter their full name" }).max(255, { error: "Name is too long" }),
  email: z
    .string()
    .trim()
    .min(1, { error: "Enter their email address" })
    .max(255, { error: "Email is too long" })
    .pipe(z.email({ error: "Enter a valid email address" })),
});
export type InviteAdministratorInput = z.infer<typeof inviteAdministratorSchema>;

/** A payout typed in rupees, at most what the campaign has available. */
export function payoutSchema(availableMinor: number) {
  return z.object({
    amount: z
      .string()
      .trim()
      .min(1, { error: "Enter the amount to pay out" })
      .transform((text, ctx) => {
        const paise = rupeesToPaise(text);
        if (paise === null) {
          ctx.addIssue({ code: "custom", message: "Enter an amount in rupees, like 25000 or 1250.50" });
          return z.NEVER;
        }
        if (paise > availableMinor) {
          ctx.addIssue({ code: "custom", message: `Only ${formatPaise(availableMinor)} is available` });
          return z.NEVER;
        }
        return paise;
      }),
  });
}
export type PayoutFormInput = z.input<ReturnType<typeof payoutSchema>>;
export type PayoutFormOutput = z.output<ReturnType<typeof payoutSchema>>;

/** The reference of the bank transfer that paid a payout. */
export const bankReferenceSchema = z.object({
  bankReference: z
    .string()
    .trim()
    .min(1, { error: "Enter the reference of the bank transfer" })
    .max(64, { error: "The reference is too long" })
    .regex(/^[A-Za-z0-9][A-Za-z0-9 ._/-]*$/, { error: "Use letters, digits, spaces and . _ / - only" }),
});
export type BankReferenceInput = z.infer<typeof bankReferenceSchema>;

/** Why a payout is not made. The beneficiary sees it. */
export const rejectReasonSchema = z.object({
  reason: z
    .string()
    .trim()
    .min(1, { error: "Say why, so the beneficiary knows" })
    .max(255, { error: "Keep the reason under 255 characters" }),
});
export type RejectReasonInput = z.infer<typeof rejectReasonSchema>;
