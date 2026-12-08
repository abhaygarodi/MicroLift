import { Suspense } from "react";
import { NavTabs, type NavTab } from "@/components/nav-tabs";
import { currentUser } from "@/lib/server/api";

export default function DashboardLayout({ children }: LayoutProps<"/dashboard">) {
  return (
    <div className="mx-auto flex max-w-[1240px] flex-col gap-7 px-5 py-8 sm:px-8">
      <Suspense fallback={<div className="h-[49px] border-b border-line" />}>
        <DashboardTabs />
      </Suspense>
      {children}
    </div>
  );
}

async function DashboardTabs() {
  const user = await currentUser();
  if (!user) return null;
  const tabs: NavTab[] = [{ href: "/dashboard", label: "Overview", exact: true }];
  if (user.role === "BENEFICIARY") {
    tabs.push(
      { href: "/dashboard/campaigns/new", label: "Start a campaign" },
      { href: "/dashboard/identity", label: "Identity check" },
    );
  }
  tabs.push({ href: "/dashboard/account", label: "Account" });
  return <NavTabs label="Dashboard" items={tabs} />;
}
