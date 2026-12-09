"use client";
import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { ConfirmButton } from "@/components/confirm-button";
import { TextField } from "@/components/form";
import { Button, Notice } from "@/components/ui";
import { browserApi } from "@/lib/api/browser";
import { type InviteAdministratorInput, inviteAdministratorSchema } from "@/lib/validation";
import { useAdminAction } from "../use-admin-action";

/** Invites another administrator, who chooses a password from the emailed link. */
export function InviteAdministrator() {
  const { run, busy, error } = useAdminAction();
  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<InviteAdministratorInput>({
    resolver: zodResolver(inviteAdministratorSchema),
    defaultValues: { fullName: "", email: "" },
  });

  async function invite(values: InviteAdministratorInput) {
    const invited = await run(
      () => browserApi.POST("/api/v1/admin/administrators", { body: values }),
      `Invitation sent to ${values.email}. The link to choose a password lasts 24 hours.`,
      "The invitation could not be sent.",
    );
    if (invited) reset();
  }

  return (
    <form
      method="post"
      onSubmit={(event) => void handleSubmit(invite)(event)}
      noValidate
      className="flex flex-col gap-4"
    >
      {error ? <Notice tone="error">{error}</Notice> : null}
      <TextField
        id="invite-name"
        label="Full name"
        autoComplete="off"
        error={errors.fullName?.message}
        {...register("fullName")}
      />
      <TextField
        id="invite-email"
        label="Email"
        type="email"
        autoComplete="off"
        error={errors.email?.message}
        {...register("email")}
      />
      <p className="text-[13px] text-muted">
        Administrators can approve campaigns and identities, move money and open private documents. Invite only people
        who run MicroLift.
      </p>
      <Button type="submit" disabled={busy} className="self-start">
        {busy ? "Sending…" : "Send invitation"}
      </Button>
    </form>
  );
}

/** Deletes an account and ends its sessions. */
export function DeleteAccount({
  userId,
  name,
  kind,
}: {
  userId: number;
  name: string;
  kind: "beneficiary" | "administrator";
}) {
  const { run, busy, error } = useAdminAction();
  return (
    <div className="flex flex-col items-end gap-2">
      {error ? <Notice tone="error">{error}</Notice> : null}
      <ConfirmButton
        label="Delete"
        question={`Delete the account of ${name}? They are signed out everywhere and cannot sign in again. ${
          kind === "beneficiary"
            ? "Their campaigns, donations and payouts stay on record."
            : "What they did stays in the records."
        }`}
        confirmLabel="Delete account"
        busy={busy}
        onConfirm={() =>
          run(
            () => browserApi.DELETE("/api/v1/admin/users/{userId}", { params: { path: { userId } } }),
            `The account of ${name} was deleted.`,
            "The account could not be deleted.",
          )
        }
      />
    </div>
  );
}
