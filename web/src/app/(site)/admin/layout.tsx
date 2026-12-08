import { Suspense } from "react";
import { NavTabs, type NavTab } from "@/components/nav-tabs";
import { currentUser } from "@/lib/server/api";
import { Announcer } from "./announcer";

const TABS: NavTab[] = [
  { href: "/admin", label: "Verification", exact: true },
  { href: "/admin/payouts", label: "Payouts" },
  { href: "/admin/users", label: "Users" },
  { href: "/admin/reconciliation", label: "Reconciliation" },
  { href: "/admin/audit", label: "Audit log" },
];

export default function AdminLayout({ children }: LayoutProps<"/admin">) {
  return (
    <div className="mx-auto flex max-w-[1240px] flex-col gap-7 px-5 py-8 sm:px-8">
      <Suspense fallback={<div className="h-[49px] border-b border-line" />}>
        <AdminTabs />
      </Suspense>
      <Announcer>{children}</Announcer>
    </div>
  );
}

async function AdminTabs() {
  const user = await currentUser();
  if (user?.role !== "ADMIN") return null;
  return <NavTabs label="Administration" items={TABS} />;
}
