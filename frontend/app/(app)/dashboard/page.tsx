import type { Metadata } from "next";
import Link from "next/link";
import { ArrowUpRightIcon, ShieldCheckIcon } from "lucide-react";

import { DevelopmentBanner } from "@/components/common/development-banner";
import { PageHeader } from "@/components/common/page-header";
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
  title: "Dashboard",
};

const foundationCards = [
  {
    title: "Responsive shell",
    description:
      "Marketing and workspace layouts adapt from small screens through desktop widths.",
    state: "Ready",
  },
  {
    title: "Shared states",
    description:
      "Loading, empty, error, and not-found patterns are defined before feature screens.",
    state: "Ready",
  },
  {
    title: "Product modules",
    description:
      "Backend capabilities are being added behind independent module boundaries.",
    state: "Planned",
  },
  {
    title: "Data connections",
    description:
      "No account, job, contact, resume, or application source is connected yet.",
    state: "Not connected",
  },
] as const;

export default function DashboardPage() {
  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Development preview"
        title="Dashboard"
        description="This workspace establishes the navigation and UI patterns for Lumio. It does not present user data or product results."
        actions={
          <Button asChild variant="outline">
            <Link href="/jobs">
              View planned sections
              <ArrowUpRightIcon aria-hidden="true" />
            </Link>
          </Button>
        }
      />

      <DevelopmentBanner />

      <section aria-labelledby="foundation-heading" className="space-y-3">
        <h2 id="foundation-heading" className="text-sm font-semibold">
          Foundation status
        </h2>
        <div className="grid gap-4 sm:grid-cols-2">
          {foundationCards.map((card) => (
            <Card key={card.title} size="sm">
              <CardHeader>
                <div className="flex items-start justify-between gap-3">
                  <CardTitle>{card.title}</CardTitle>
                  <Badge variant={card.state === "Ready" ? "default" : "outline"}>
                    {card.state}
                  </Badge>
                </div>
                <CardDescription>{card.description}</CardDescription>
              </CardHeader>
            </Card>
          ))}
        </div>
      </section>

      <Card>
        <CardHeader>
          <div className="flex items-center gap-2">
            <ShieldCheckIcon className="size-4 text-brand" aria-hidden="true" />
            <CardTitle>Privacy boundary</CardTitle>
          </div>
          <CardDescription>
            Resume text and secrets stay out of logs. Outreach remains draft-only
            and the candidate sends every message.
          </CardDescription>
        </CardHeader>
        <CardContent>
          <p className="text-sm text-muted-foreground">{site.emptyState}</p>
        </CardContent>
      </Card>
    </div>
  );
}
