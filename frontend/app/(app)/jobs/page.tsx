import { Suspense } from "react";

import { LoadingPanel } from "@/components/common/loading-panel";
import { ApplyJobs } from "@/components/matches/apply-jobs";

/** Apply Jobs: the tab is read from the address bar, so the list renders in the browser inside Suspense. */
export default function ApplyJobsPage() {
  return (
    <Suspense fallback={<LoadingPanel />}>
      <ApplyJobs />
    </Suspense>
  );
}
