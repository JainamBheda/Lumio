import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";

import { BrandMark } from "@/components/common/brand-mark";
import { OptOutPanel } from "@/components/opt-out/opt-out-panel";
import { Skeleton } from "@/components/ui/skeleton";
import { tokenFromParam } from "@/lib/contacts-api";

export const metadata: Metadata = {
  title: "Stop emails sent through Pentalamp",
  description: "Stop job-application emails that Pentalamp users send to your address, and delete what Pentalamp holds about it.",
  // The link carries a token: keep the page out of search results and the token out of referrers.
  robots: { index: false, follow: false },
  referrer: "no-referrer",
};

type OptOutSearchParams = {
  searchParams: Promise<{ t?: string | string[] }>;
};

async function OptOutWithToken({ searchParams }: OptOutSearchParams) {
  const { t } = await searchParams;
  return <OptOutPanel token={tokenFromParam(t)} />;
}

/** Public page for people who receive outreach email: no account needed. */
export default function OptOutPage({ searchParams }: OptOutSearchParams) {
  return (
    <main id="main-content" className="flex flex-1 items-start justify-center px-4 py-12 sm:py-20">
      <div className="w-full max-w-lg space-y-6">
        <Link href="/" className="inline-flex items-center gap-2 font-semibold" aria-label="Pentalamp home">
          <BrandMark />
          Pentalamp
        </Link>
        <h1 className="text-2xl font-semibold tracking-tight">Stop emails sent through Pentalamp</h1>
        <Suspense fallback={<Skeleton aria-hidden="true" className="h-56 rounded-xl" />}>
          <OptOutWithToken searchParams={searchParams} />
        </Suspense>
        <p className="text-sm leading-6 text-muted-foreground">
          Pentalamp helps students and new graduates apply for jobs. A candidate may email an address an employer published
          for hiring, from the candidate&apos;s own inbox. Pentalamp never guesses addresses. Opting out stops every Pentalamp
          user from emailing your address. To keep the opt-out, Pentalamp stores only a one-way fingerprint of the address,
          not the address itself.
        </p>
      </div>
    </main>
  );
}
