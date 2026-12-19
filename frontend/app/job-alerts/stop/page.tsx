import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { StopAlertsPanel } from "@/components/app/stop-alerts-panel";
import { BrandMark } from "@/components/common/brand-mark";
import { Skeleton } from "@/components/ui/skeleton";
import { tokenFromParam } from "@/lib/contacts-api";

export const metadata: Metadata = {
  title: "Stop job alerts",
  description: "Stop emails about new job matches from Pentalamp.",
  // The link carries a token: keep the page out of search results and the token out of referrers.
  robots: { index: false, follow: false },
  referrer: "no-referrer",
};

type StopSearchParams = {
  searchParams: Promise<{ t?: string | string[] }>;
};

async function StopWithToken({ searchParams }: StopSearchParams) {
  const { t } = await searchParams;
  return <StopAlertsPanel token={tokenFromParam(t)} />;
}

/** Public page the stop link in every job alert opens: no sign-in needed. */
export default function StopAlertsPage({ searchParams }: StopSearchParams) {
  return (
    <main id="main-content" className="flex flex-1 items-start justify-center px-4 py-12 sm:py-20">
      <div className="w-full max-w-lg space-y-6">
        <Link href="/" className="inline-flex items-center gap-2 font-semibold" aria-label="Pentalamp home">
          <BrandMark />
          Pentalamp
        </Link>
        <h1 className="text-2xl font-semibold tracking-tight">Job alerts by email</h1>
        <Suspense fallback={<Skeleton aria-hidden="true" className="h-40 rounded-xl" />}>
          <StopWithToken searchParams={searchParams} />
        </Suspense>
      </div>
    </main>
  );
}
