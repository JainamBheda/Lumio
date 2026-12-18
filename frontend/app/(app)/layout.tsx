import type { ReactNode } from "react";
import { Suspense } from "react";

import { AppSidebar } from "@/components/app/app-sidebar";
import { AppTopbar } from "@/components/app/app-topbar";
import { ProfileOnboardingGate } from "@/components/app/profile-onboarding-gate";
import { LoadingPanel } from "@/components/common/loading-panel";

// The shell renders at once; only the page waits for the profile check, and it loads its data meanwhile.
export default function AppLayout({ children }: { children: ReactNode }) {
  return (
    <Suspense fallback={<LoadingPanel />}>
      <div className="flex min-h-dvh bg-muted/60 dark:bg-background">
        <AppSidebar />
        <div className="flex min-w-0 flex-1 flex-col">
          <AppTopbar />
          <main id="main-content" className="flex-1 px-4 py-6 sm:px-6 lg:px-8">
            <div className="mx-auto w-full max-w-6xl">
              <ProfileOnboardingGate>{children}</ProfileOnboardingGate>
            </div>
          </main>
        </div>
      </div>
    </Suspense>
  );
}
