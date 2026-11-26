import type { ReactNode } from "react";

import { AppSidebar } from "@/components/app/app-sidebar";
import { AppTopbar } from "@/components/app/app-topbar";
import { ProfileOnboardingGate } from "@/components/app/profile-onboarding-gate";

export default function AppLayout({ children }: { children: ReactNode }) {
  return (
    <ProfileOnboardingGate>
      <div className="flex min-h-dvh bg-muted/20">
        <AppSidebar />
        <div className="flex min-w-0 flex-1 flex-col">
          <AppTopbar />
          <main id="main-content" className="flex-1 px-4 py-6 sm:px-6 lg:px-8">
            <div className="mx-auto w-full max-w-6xl">{children}</div>
          </main>
        </div>
      </div>
    </ProfileOnboardingGate>
  );
}
