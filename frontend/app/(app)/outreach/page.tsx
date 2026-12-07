import type { Metadata } from "next";
import { Suspense } from "react";

import { LoadingPanel } from "@/components/common/loading-panel";
import { DraftsBoard } from "@/components/outreach/drafts-board";

export const metadata: Metadata = {
  title: "Outreach",
};

/** Outreach: the filter is read from the address bar, so the board renders in the browser inside Suspense. */
export default function OutreachPage() {
  return (
    <Suspense fallback={<LoadingPanel />}>
      <DraftsBoard />
    </Suspense>
  );
}
