import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { Card, Pill } from "@/components/ui";
import type { User } from "@/lib/api/types";
import { formatDate } from "@/lib/campaigns";
import { adminApi } from "@/lib/server/admin";
import { ApiUnavailable } from "@/lib/server/api";
import { identityState } from "@/lib/status";
import { DeleteAccount, InviteAdministrator } from "./user-actions";

export const metadata: Metadata = { title: "Users" };

export default function UsersPage() {
  return (
    <Suspense fallback={<div className="h-[560px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <Users />
    </Suspense>
  );
}

async function Users() {
  const { api, user } = await adminApi("/admin/users");
  const [beneficiaries, administrators] = await Promise.all([
    api.GET("/api/v1/admin/beneficiaries"),
    api.GET("/api/v1/admin/administrators"),
  ]);
  if (!beneficiaries.data) throw new ApiUnavailable("Beneficiaries", beneficiaries.response.status);
  if (!administrators.data) throw new ApiUnavailable("Administrators", administrators.response.status);
  const byName = (a: User, b: User) => (a.fullName ?? "").localeCompare(b.fullName ?? "");

  return (
    <>
      <div>
        <h1 className="text-[30px] font-bold">Users</h1>
        <p className="mt-1.5 text-[15px] text-muted">
          {beneficiaries.data.length} beneficiaries and {administrators.data.length} administrators. Donor accounts are
          not listed here.
        </p>
      </div>

      <Card className="p-6">
        <h2 className="text-lg font-bold">Beneficiaries</h2>
        {beneficiaries.data.length === 0 ? (
          <p className="mt-3 text-sm text-muted">No beneficiaries yet.</p>
        ) : (
          <div className="mt-4 overflow-x-auto">
            <table className="w-full min-w-[760px] border-collapse text-sm">
              <thead>
                <tr className="text-left text-muted">
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Name</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Email</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Phone</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Identity</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Joined</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">
                    <span className="sr-only">Actions</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {[...beneficiaries.data].sort(byName).map((person) => {
                  const identity = identityState(person.kycStatus, Boolean(person.kycDocumentUrl));
                  return (
                    <tr key={person.id} className="align-top">
                      <td className="border-b border-line-soft px-2 py-3 font-medium">
                        <Link href={`/admin?person=${person.id}`}>{person.fullName}</Link>
                        {!person.emailVerified ? (
                          <div className="text-xs font-normal text-muted">Email not confirmed</div>
                        ) : null}
                      </td>
                      <td className="border-b border-line-soft px-2 py-3 break-all">{person.email}</td>
                      <td className="border-b border-line-soft px-2 py-3">{person.phoneNumber || "—"}</td>
                      <td className="border-b border-line-soft px-2 py-3">
                        <Pill className={identity.className}>{identity.label}</Pill>
                      </td>
                      <td className="border-b border-line-soft px-2 py-3 text-muted">{formatDate(person.createdAt)}</td>
                      <td className="border-b border-line-soft px-2 py-3 text-right">
                        <DeleteAccount
                          userId={person.id as number}
                          name={person.fullName ?? "this person"}
                          kind="beneficiary"
                        />
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </Card>

      <div className="flex flex-wrap items-start gap-6">
        <Card className="min-w-0 flex-[999_1_520px] p-6">
          <h2 className="text-lg font-bold">Administrators</h2>
          <ul className="mt-3 flex flex-col">
            {[...administrators.data].sort(byName).map((admin) => (
              <li
                key={admin.id}
                className="flex flex-wrap items-center justify-between gap-3 border-b border-line-soft py-3 last:border-b-0"
              >
                <span className="min-w-0">
                  <span className="font-medium">{admin.fullName}</span>{" "}
                  {admin.id === user.id ? <Pill className="bg-brand-soft text-brand-dark">You</Pill> : null}
                  <span className="block text-[13px] break-all text-muted">
                    {admin.email} · since {formatDate(admin.createdAt)}
                  </span>
                </span>
                {admin.id !== user.id ? (
                  <DeleteAccount
                    userId={admin.id as number}
                    name={admin.fullName ?? "this administrator"}
                    kind="administrator"
                  />
                ) : null}
              </li>
            ))}
          </ul>
        </Card>
        <Card className="flex min-w-0 flex-[1_1_340px] flex-col gap-4 p-6">
          <h2 className="text-lg font-bold">Invite an administrator</h2>
          <InviteAdministrator />
        </Card>
      </div>
    </>
  );
}
