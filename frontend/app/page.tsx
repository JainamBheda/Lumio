import type { Metadata } from "next";
import Link from "next/link";
import {
  ArrowRightIcon,
  GaugeIcon,
  LockKeyholeIcon,
  MapPinCheckIcon,
  MousePointerClickIcon,
} from "lucide-react";

import { BrandMark } from "@/components/common/brand-mark";
import { LampExplorer } from "@/components/marketing/lamp-explorer";
import { Button } from "@/components/ui/button";
import { site } from "@/lib/site";

export const metadata: Metadata = {
  description: site.description,
};

const principles = [
  {
    title: "Your CV stays private",
    description:
      "It is stored privately and kept out of logs. Download or delete your data whenever you like.",
    icon: LockKeyholeIcon,
  },
  {
    title: "Every job shows its source",
    description:
      "You see where a listing came from and when it was last checked. Links you add stay visible only to you.",
    icon: MapPinCheckIcon,
  },
  {
    title: "Nothing is sent without you",
    description:
      "You read every email and click Send yourself. There is no automatic outreach.",
    icon: MousePointerClickIcon,
  },
  {
    title: "Honest fit scores",
    description:
      "Eligibility is checked separately from the score, and every score is labelled as an estimate.",
    icon: GaugeIcon,
  },
] as const;

export default function Home() {
  return (
    <div className="flex flex-1 flex-col">
      <div className="dark ember">
        <header>
          <div className="layout-container flex h-16 items-center gap-3">
            <Link href="/" className="flex items-center gap-2.5 rounded-md">
              <BrandMark className="size-9" />
              <span className="text-lg font-semibold tracking-tight">{site.name}</span>
            </Link>

            <nav aria-label="Account" className="ml-auto flex items-center gap-1 sm:gap-2">
              <Button asChild variant="ghost" className="hidden sm:inline-flex">
                <Link href="/jobs">Open workspace</Link>
              </Button>
              <Button asChild variant="ghost">
                <Link href="/login">Sign in</Link>
              </Button>
              <Button asChild className="hidden sm:inline-flex">
                <Link href="/register">Create account</Link>
              </Button>
            </nav>
          </div>
        </header>

        <main id="main-content">
          <section className="layout-container pt-8 pb-14 sm:pt-12 sm:pb-20">
            <LampExplorer>
              <div className="space-y-6">
                <p className="text-sm font-medium text-muted-foreground">{site.marketing.eyebrow}</p>
                <h1 className="text-4xl font-semibold tracking-tight text-balance sm:text-5xl lg:text-7xl">
                  {site.marketing.title}
                </h1>
                <p className="max-w-xl text-lg leading-8 text-foreground/85">{site.marketing.description}</p>
                <div className="flex flex-wrap gap-3">
                  <Button asChild size="lg">
                    <Link href="/register">
                      {site.marketing.primaryCta}
                      <ArrowRightIcon aria-hidden="true" />
                    </Link>
                  </Button>
                  <Button asChild size="lg" variant="outline">
                    <Link href="#how-it-works">{site.marketing.secondaryCta}</Link>
                  </Button>
                </div>
              </div>
            </LampExplorer>
          </section>
        </main>
      </div>

      <section aria-labelledby="principles-heading" className="layout-container section-space space-y-8">
        <div className="max-w-2xl space-y-3">
          <h2 id="principles-heading" className="text-2xl font-semibold tracking-tight sm:text-3xl">
            {site.marketing.principlesTitle}
          </h2>
          <p className="leading-7 text-muted-foreground">{site.marketing.principlesDescription}</p>
        </div>
        <ul className="grid gap-x-10 gap-y-8 sm:grid-cols-2">
          {principles.map(({ title, description, icon: Icon }) => (
            <li key={title} className="flex gap-4">
              <Icon className="mt-0.5 size-5 shrink-0 text-muted-foreground" aria-hidden="true" />
              <div className="space-y-1">
                <h3 className="font-medium">{title}</h3>
                <p className="text-sm leading-6 text-muted-foreground">{description}</p>
              </div>
            </li>
          ))}
        </ul>
      </section>

      <section aria-labelledby="workspace-heading" className="border-y bg-muted/60">
        <div className="layout-container section-space space-y-8">
          <div className="max-w-2xl space-y-3">
            <h2 id="workspace-heading" className="text-2xl font-semibold tracking-tight sm:text-3xl">
              Go straight to what you need
            </h2>
            <p className="leading-7 text-muted-foreground">Already have an account? Jump to any part of your workspace.</p>
          </div>

          <ul className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            {site.appNav.filter((item) => item.href !== "/admin").map((item) => (
              <li key={item.href}>
                <Link href={item.href} className="lift group flex h-full items-center gap-3 rounded-xl border bg-card p-4">
                  <span className="min-w-0 flex-1">
                    <span className="block font-medium">{item.label}</span>
                    <span className="block text-sm text-muted-foreground">{item.description}</span>
                  </span>
                  <ArrowRightIcon aria-hidden="true"
                    className="size-4 shrink-0 text-muted-foreground transition group-hover:text-foreground motion-safe:group-hover:translate-x-1" />
                </Link>
              </li>
            ))}
          </ul>
        </div>
      </section>

      <footer className="layout-container flex flex-col gap-3 py-8 text-xs text-muted-foreground sm:flex-row sm:items-center sm:justify-between">
        <p>
          {site.name}. {site.marketing.footerNote}
        </p>
        <nav aria-label="Legal" className="flex flex-wrap gap-x-5 gap-y-2">
          <Link href="/privacy" className="transition-colors hover:text-foreground">
            Privacy Policy
          </Link>
          <Link href="/terms" className="transition-colors hover:text-foreground">
            Terms of Service
          </Link>
          <Link href="/opt-out" className="transition-colors hover:text-foreground">
            Stop emails from {site.name} users
          </Link>
        </nav>
      </footer>
    </div>
  );
}
