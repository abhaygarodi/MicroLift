"use client";
import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { TextField } from "@/components/form";
import { Notice, buttonClass } from "@/components/ui";
import { problemMessage } from "@/lib/api/browser";
import { loginSchema, type LoginInput } from "@/lib/validation";

export function LoginForm({ next }: { next: string }) {
  const router = useRouter();
  const [error, setError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<LoginInput>({ resolver: zodResolver(loginSchema), defaultValues: { email: "", password: "" } });

  async function signIn(values: LoginInput) {
    setError(null);
    let response: Response;
    try {
      response = await fetch("/api/session", {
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
      setError(
        response.status === 401
          ? "The email or password is not right."
          : problemMessage(body, response.status, "Signing in did not work. Please try again."),
      );
      return;
    }
    router.replace(next);
    router.refresh();
  }

  return (
    <form onSubmit={handleSubmit(signIn)} noValidate className="flex flex-col gap-5">
      {error ? <Notice tone="error">{error}</Notice> : null}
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
        id="password"
        label="Password"
        type="password"
        autoComplete="current-password"
        error={errors.password?.message}
        aside={
          <Link href="/forgot-password" className="text-sm">
            Forgot?
          </Link>
        }
        {...register("password")}
      />
      <button type="submit" disabled={isSubmitting} className={buttonClass("primary", "lg", "h-[50px]")}>
        {isSubmitting ? "Signing in…" : "Sign in"}
      </button>
    </form>
  );
}
