"use client";
import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { TextField } from "@/components/form";
import { Notice, buttonClass } from "@/components/ui";
import { browserApi, problemMessage } from "@/lib/api/browser";
import { forgotPasswordSchema, type ForgotPasswordInput } from "@/lib/validation";

export default function ForgotPasswordPage() {
  const [sentTo, setSentTo] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<ForgotPasswordInput>({ resolver: zodResolver(forgotPasswordSchema), defaultValues: { email: "" } });

  async function send(values: ForgotPasswordInput) {
    setError(null);
    const { error: problem, response } = await browserApi.POST("/api/v1/auth/forgot-password", { body: values });
    if (!response.ok) {
      setError(problemMessage(problem, response.status, "The email could not be sent. Please try again."));
      return;
    }
    setSentTo(values.email);
  }

  return (
    <div className="flex flex-col gap-5">
      <div>
        <h1 className="text-[30px] font-bold">Forgot your password?</h1>
        <p className="mt-1.5 text-[15px] text-muted">We will email you a link to choose a new one.</p>
      </div>
      {sentTo ? (
        <Notice tone="ok">
          If an account uses <strong>{sentTo}</strong>, a link to choose a new password is on its way. It works once and
          expires soon. Check your spam folder if it does not arrive.
        </Notice>
      ) : (
        <form method="post" onSubmit={handleSubmit(send)} noValidate className="flex flex-col gap-5">
          {error ? <Notice tone="error">{error}</Notice> : null}
          <TextField
            id="email"
            label="Email"
            type="email"
            autoComplete="email"
            error={errors.email?.message}
            {...register("email")}
          />
          <button type="submit" disabled={isSubmitting} className={buttonClass("primary", "lg", "h-[50px]")}>
            {isSubmitting ? "Sending…" : "Email me a link"}
          </button>
        </form>
      )}
      <p className="text-[15px] text-muted">
        Remembered it? <Link href="/login">Sign in</Link>
      </p>
    </div>
  );
}
