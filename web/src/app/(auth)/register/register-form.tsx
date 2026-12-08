"use client";
import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { Checkbox, TextField } from "@/components/form";
import { Notice, buttonClass } from "@/components/ui";
import { problemMessage } from "@/lib/api/browser";
import { registerSchema, type RegisterInput } from "@/lib/validation";

const ROLES = [
  { value: "DONOR", label: "Donor", hint: "Give & track" },
  { value: "BENEFICIARY", label: "Beneficiary", hint: "Raise funds" },
] as const;

export function RegisterForm({ initialRole }: { initialRole: RegisterInput["role"] }) {
  const router = useRouter();
  const [error, setError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    control,
    formState: { errors, isSubmitting },
  } = useForm<RegisterInput>({
    resolver: zodResolver(registerSchema),
    defaultValues: {
      role: initialRole,
      fullName: "",
      email: "",
      phoneNumber: "",
      password: "",
      confirmPassword: "",
    },
  });
  const role = useWatch({ control, name: "role" });

  async function createAccount(values: RegisterInput) {
    setError(null);
    let response: Response;
    try {
      response = await fetch("/api/session/register", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify(values),
      });
    } catch {
      setError("MicroLift could not be reached. Check your connection and try again.");
      return;
    }
    if (!response.ok) {
      const body = await response.json().catch(() => null);
      setError(problemMessage(body, response.status, "The account could not be created. Please try again."));
      return;
    }
    router.replace("/dashboard?welcome=1");
    router.refresh();
  }

  return (
    <form onSubmit={handleSubmit(createAccount)} noValidate className="flex flex-col gap-5">
      {error ? <Notice tone="error">{error}</Notice> : null}
      <fieldset>
        <legend className="mb-2.5 text-sm font-semibold">I want to</legend>
        <div className="grid grid-cols-2 gap-2.5">
          {ROLES.map((option) => (
            <label
              key={option.value}
              className={`flex min-h-16 cursor-pointer flex-col rounded-xl p-2.5 ${
                role === option.value ? "border-2 border-brand bg-brand-soft" : "border border-control bg-white"
              }`}
            >
              <input type="radio" value={option.value} className="sr-only" {...register("role")} />
              <span className="text-[15px] font-semibold">{option.label}</span>
              <span className="mt-0.5 text-xs text-muted">{option.hint}</span>
            </label>
          ))}
        </div>
        {errors.role ? <p className="mt-1.5 text-[13px] font-medium text-danger">{errors.role.message}</p> : null}
      </fieldset>
      <TextField
        id="fullName"
        label="Full name"
        autoComplete="name"
        error={errors.fullName?.message}
        {...register("fullName")}
      />
      <TextField
        id="email"
        label="Email"
        type="email"
        autoComplete="email"
        placeholder="you@example.com"
        error={errors.email?.message}
        {...register("email")}
      />
      <TextField
        id="phoneNumber"
        label="Phone number (optional)"
        type="tel"
        autoComplete="tel"
        error={errors.phoneNumber?.message}
        {...register("phoneNumber")}
      />
      <TextField
        id="password"
        label="Password"
        type="password"
        autoComplete="new-password"
        hint="8 to 72 characters."
        error={errors.password?.message}
        {...register("password")}
      />
      <TextField
        id="confirmPassword"
        label="Repeat the password"
        type="password"
        autoComplete="new-password"
        error={errors.confirmPassword?.message}
        {...register("confirmPassword")}
      />
      <Checkbox
        id="acceptTerms"
        label={
          <>
            I accept the <Link href="/terms">terms</Link> and the <Link href="/privacy">privacy policy</Link>
          </>
        }
        error={errors.acceptTerms?.message}
        {...register("acceptTerms")}
      />
      <button type="submit" disabled={isSubmitting} className={buttonClass("primary", "lg", "h-[50px]")}>
        {isSubmitting
          ? "Creating your account…"
          : role === "BENEFICIARY"
            ? "Create account and apply"
            : "Create account"}
      </button>
    </form>
  );
}
