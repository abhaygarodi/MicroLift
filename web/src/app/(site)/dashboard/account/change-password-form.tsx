"use client";
import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { TextField } from "@/components/form";
import { Button, Notice } from "@/components/ui";
import { browserApi, problemMessage } from "@/lib/api/browser";
import { type ChangePasswordInput, changePasswordSchema } from "@/lib/validation";
import { loadFreshPage } from "@/lib/full-page-load";

export function ChangePasswordForm({ email }: { email: string }) {
  const [error, setError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    setError: setFieldError,
    formState: { errors, isSubmitting },
  } = useForm<ChangePasswordInput>({
    resolver: zodResolver(changePasswordSchema),
    defaultValues: { currentPassword: "", newPassword: "", confirmPassword: "" },
  });

  async function change(values: ChangePasswordInput) {
    setError(null);
    const { error: failure, response } = await browserApi.POST("/api/v1/auth/change-password", {
      body: { currentPassword: values.currentPassword, newPassword: values.newPassword },
    });
    if (!response.ok) {
      if (response.status === 401) {
        setFieldError("currentPassword", { message: "Your current password is not right" });
        return;
      }
      setError(problemMessage(failure, response.status, "Your password could not be changed."));
      return;
    }
    // Every session of the account has ended, this one included: clear its cookies too.
    await fetch("/api/session", { method: "DELETE" }).catch(() => undefined);
    loadFreshPage("/login?changed=1");
  }

  return (
    <form method="post" onSubmit={handleSubmit(change)} noValidate className="flex flex-col gap-4">
      {error ? <Notice tone="error">{error}</Notice> : null}
      {/* Tells password managers which account the new password belongs to. */}
      <input type="text" name="username" autoComplete="username" value={email} readOnly hidden />
      <TextField
        id="current-password"
        label="Current password"
        type="password"
        autoComplete="current-password"
        error={errors.currentPassword?.message}
        {...register("currentPassword")}
      />
      <TextField
        id="new-password"
        label="New password"
        type="password"
        autoComplete="new-password"
        hint="8 to 72 characters."
        error={errors.newPassword?.message}
        {...register("newPassword")}
      />
      <TextField
        id="confirm-new-password"
        label="New password again"
        type="password"
        autoComplete="new-password"
        error={errors.confirmPassword?.message}
        {...register("confirmPassword")}
      />
      <p className="text-[13px] text-muted">Changing your password signs you out on every device, this one included.</p>
      <Button type="submit" disabled={isSubmitting} className="self-start">
        {isSubmitting ? "Changing…" : "Change password"}
      </Button>
    </form>
  );
}
