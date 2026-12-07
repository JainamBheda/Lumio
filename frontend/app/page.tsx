import type { Metadata } from "next";
import Link from "next/link";
import {
  ArrowRightIcon,
  CheckIcon,
  FileTextIcon,
  LayoutDashboardIcon,
  LockKeyholeIcon,
  MailIcon,
  SparklesIcon,
} from "lucide-react";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { site } from "@/lib/site";

export const metadata: Metadata = {
  description: site.description,
};

const principles = [
  {
    title: "Private by design",
    description:
      "Resume text and secrets are kept out of logs, and unexpected errors return fixed client-safe messages.",
    icon: LockKeyholeIcon,
  },
  {
    title: "Source-aware roles",
    description:
      "Each configured listing shows its source and verification time. Candidate-added links stay private.",
    icon: LayoutDashboardIcon,
  },
  {
    title: "Candidate-controlled",
    description:
      "Outreach stays in draft form. The candidate reviews and sends every message themselves.",
    icon: MailIcon,
  },
  {
    title: "Deterministic rules",
    description:
      "Hard eligibility is evaluated separately from any compatibility estimate.",
    icon: FileTextIcon,
  },
] as const;

const previewChecks = [
  "Search jobs by location, batch, experience and eligibility",
  "See why you qualify, with the line from the listing",
  "Check your resume and fix what was read wrongly",
  "Track applications and set follow-up reminders",
] as const;

export default function Home() {
  return (
    <div className="flex flex-1 flex-col">
      <header className="sticky top-0 z-40 border-b bg-background/90 backdrop-blur">
        <div className="layout-container flex h-16 items-center gap-4">
          <Link href="/" className="flex items-center gap-2 rounded-md">
            <span className="flex size-8 items-center justify-center rounded-lg bg-brand text-brand-foreground">
              <SparklesIcon className="size-4" aria-hidden="true" />
            </span>
            <span className="text-sm font-semibold tracking-tight">
              {site.name}
            </span>
          </Link>

          <nav aria-label="Primary" className="ml-auto hidden items-center gap-6 md:flex">
            <Link
              href="#principles"
              className="text-sm text-muted-foreground transition-colors hover:text-foreground"
            >
              Principles
            </Link>
            <Link
              href="#workspace"
              className="text-sm text-muted-foreground transition-colors hover:text-foreground"
            >
              Sections
            </Link>
          </nav>

          <nav aria-label="Account" className="flex items-center gap-3">
            <Link
              href="/login"
              className="text-sm text-muted-foreground transition-colors hover:text-foreground"
            >
              Login
            </Link>
            <Link
              href="/register"
              className="text-sm text-muted-foreground transition-colors hover:text-foreground"
            >
              Register
            </Link>
          </nav>

          <Button asChild size="sm">
            <Link href="/dashboard">Open workspace</Link>
          </Button>
        </div>
      </header>

      <main id="main-content" className="flex flex-1 flex-col">
        <section className="layout-container section-space grid gap-12 lg:grid-cols-[1.1fr_0.9fr] lg:items-center">
          <div className="space-y-6">
            <Badge variant="outline" className="border-brand/30 text-brand">
              {site.marketing.eyebrow}
            </Badge>
            <h1 className="text-4xl font-semibold tracking-tight text-balance sm:text-5xl lg:text-6xl">
              {site.marketing.title}
            </h1>
            <p className="max-w-2xl text-lg leading-8 text-muted-foreground">
              {site.marketing.description}
            </p>
            <div className="flex flex-wrap gap-3">
              <Button asChild size="lg">
                <Link href="/dashboard">
                  {site.marketing.primaryCta}
                  <ArrowRightIcon aria-hidden="true" />
                </Link>
              </Button>
              <Button asChild size="lg" variant="outline">
                <Link href="#foundation">{site.marketing.secondaryCta}</Link>
              </Button>
            </div>
          </div>

          <Card id="foundation" className="scroll-mt-24 shadow-sm">
            <CardHeader>
              <CardTitle>What you can do</CardTitle>
              <CardDescription>
                Free for students and fresh graduates.
              </CardDescription>
            </CardHeader>
            <CardContent>
              <ul className="space-y-3">
                {previewChecks.map((check) => (
                  <li key={check} className="flex items-start gap-3 text-sm">
                    <span className="mt-0.5 flex size-5 shrink-0 items-center justify-center rounded-full bg-success/12 text-success">
                      <CheckIcon className="size-3" aria-hidden="true" />
                    </span>
                    <span className="text-foreground/80">{check}</span>
                  </li>
                ))}
              </ul>
            </CardContent>
          </Card>
        </section>

        <section
          id="principles"
          aria-labelledby="principles-heading"
          className="border-y bg-muted/30 scroll-mt-16"
        >
          <div className="layout-container section-space space-y-8">
            <div className="max-w-2xl space-y-3">
              <p className="text-xs font-semibold tracking-[0.16em] text-brand uppercase">
                Product boundaries
              </p>
              <h2
                id="principles-heading"
                className="text-2xl font-semibold tracking-tight sm:text-3xl"
              >
                {site.marketing.principlesTitle}
              </h2>
              <p className="text-sm leading-6 text-muted-foreground">
                {site.marketing.principlesDescription}
              </p>
            </div>

            <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              {principles.map(({ title, description, icon: Icon }) => (
                <Card key={title} size="sm" className="h-full">
                  <CardHeader>
                    <span className="mb-2 flex size-8 items-center justify-center rounded-lg bg-brand/10 text-brand">
                      <Icon className="size-4" aria-hidden="true" />
                    </span>
                    <CardTitle>{title}</CardTitle>
                    <CardDescription>{description}</CardDescription>
                  </CardHeader>
                </Card>
              ))}
            </div>
          </div>
        </section>

        <section
          id="workspace"
          aria-labelledby="workspace-heading"
          className="layout-container section-space space-y-8"
        >
          <div className="max-w-2xl space-y-3">
            <p className="text-xs font-semibold tracking-[0.16em] text-brand uppercase">
              Workspace
            </p>
            <h2
              id="workspace-heading"
              className="text-2xl font-semibold tracking-tight sm:text-3xl"
            >
              Everything in one place
            </h2>
            <p className="text-sm leading-6 text-muted-foreground">
              Explore roles, manage your resume, track follow-ups, and review source health.
            </p>
          </div>

          <ul className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            {site.appNav.filter((item) => item.href !== "/admin").map((item) => (
              <li key={item.href}>
                <Link
                  href={item.href}
                  className="flex h-full flex-col gap-1 rounded-xl border bg-card p-4 transition-colors hover:border-brand/40 hover:bg-accent/40 focus-visible:border-brand focus-visible:ring-3 focus-visible:ring-ring/50"
                >
                  <span className="text-sm font-medium">{item.label}</span>
                  <span className="text-xs text-muted-foreground">
                    {item.description}
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        </section>
      </main>

      <footer className="border-t">
        <div className="layout-container flex flex-col gap-3 py-8 text-xs text-muted-foreground sm:flex-row sm:items-center sm:justify-between">
          <p>
            {site.name}. {site.marketing.footerNote}
          </p>
          <div className="flex gap-4">
            <Link href="/opt-out" className="transition-colors hover:text-foreground">
              Stop emails from Lumio users
            </Link>
            <Link href="/dashboard" className="transition-colors hover:text-foreground">
              Open workspace
            </Link>
          </div>
        </div>
      </footer>
    </div>
  );
}
