import type { Metadata } from "next";
import Link from "next/link";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Suspense } from "react";

import { FormPreview } from "@/components/app/form-preview";
import { GoogleLinkCard } from "@/components/auth/google-link-card";
import { OidcStatusFromSearchParams } from "@/components/auth/oidc-status-from-search-params";
import { DevelopmentBanner } from "@/components/common/development-banner";
import { PageHeader } from "@/components/common/page-header";

export const metadata: Metadata = {
  title: "Settings",
};

type SettingsPageProps = {
  searchParams: Promise<{ oidc?: string | string[] }>;
};

export default function SettingsPage({ searchParams }: SettingsPageProps) {
  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Account security"
        title="Settings"
        description="Manage Google sign-in for your account and review the form-control preview. Preferences in the preview are not persisted."
      />

      <Suspense fallback={null}>
        <OidcStatusFromSearchParams page="settings" searchParams={searchParams} />
      </Suspense>
      <Card>
        <CardHeader>
          <CardTitle>Candidate profile</CardTitle>
          <CardDescription>Update your education, target roles, and work preferences.</CardDescription>
        </CardHeader>
        <CardContent>
          <Button asChild variant="outline">
            <Link href="/onboarding">Edit profile</Link>
          </Button>
        </CardContent>
      </Card>
      <GoogleLinkCard />
      <DevelopmentBanner />
      <FormPreview />
    </div>
  );
}
