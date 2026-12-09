"use client";
import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { TextField } from "@/components/form";
import { Notice, buttonClass } from "@/components/ui";
import { browserApi, problemMessage } from "@/lib/api/browser";
import { resetPasswordSchema, type ResetPasswordInput } from "@/lib/validation";

export function ResetPasswordForm({ token }: { token: string }) {
  const [done, setDone] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<ResetPasswordInput>({
    resolver: zodResolver(resetPasswordSchema),
    defaultValues: { newPassword: "", confirmPassword: "" },
  });

  if (!token) {
    return (
      <Notice tone="error">
        This link is not complete. Open the link from the email again, or{" "}
        <Link href="/forgot-password">ask for a new one</Link>.
      </Notice>
    );
  }

  if (done) {
    return (
      <div className="flex flex-col gap-5">
        <Notice tone="ok">Your new password is set.</Notice>
        <Link href="/login" className={buttonClass("primary", "lg", "h-[50px]")}>
          Sign in
        </Link>
      </div>
    );
  }

  async function save(values: ResetPasswordInput) {
    setError(null);
    const { error: problem, response } = await browserApi.POST("/api/v1/auth/reset-password", {
      body: { token, newPassword: values.newPassword },
    });
    if (!response.ok) {
      setError(
        response.status === 400
          ? "This link has expired or was already used. Ask for a new one below."
          : problemMessage(problem, response.status, "The password could not be changed. Please try again."),
      );
      return;
    }
    setDone(true);
  }

  return (
    <form method="post" onSubmit={handleSubmit(save)} noValidate className="flex flex-col gap-5">
      {error ? (
        <Notice tone="error">
          {error} <Link href="/forgot-password">Get a new link</Link>
        </Notice>
      ) : null}
      <TextField
        id="newPassword"
        label="New password"
        type="password"
        autoComplete="new-password"
        hint="8 to 72 characters."
        error={errors.newPassword?.message}
        {...register("newPassword")}
      />
      <TextField
        id="confirmPassword"
        label="Repeat the new password"
        type="password"
        autoComplete="new-password"
        error={errors.confirmPassword?.message}
        {...register("confirmPassword")}
      />
      <button type="submit" disabled={isSubmitting} className={buttonClass("primary", "lg", "h-[50px]")}>
        {isSubmitting ? "Saving…" : "Save the new password"}
      </button>
    </form>
  );
}
