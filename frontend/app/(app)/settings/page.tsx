import type { Metadata } from "next";
import Link from "next/link";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Suspense } from "react";

import { AccountData } from "@/components/app/account-data";
import { ApplicationAnswersCard } from "@/components/app/application-answers-card";
import { EmailStyleSettings } from "@/components/app/email-style-settings";
import { ExtensionCard } from "@/components/app/extension-card";
import { GmailConnectionCard } from "@/components/app/gmail-connection-card";
import { GmailNoticeFromSearchParams } from "@/components/app/gmail-notice-from-search-params";
import { JobAlertsCard } from "@/components/app/job-alerts-card";
import { PlanCard } from "@/components/app/plan-card";
import { ReminderSettings } from "@/components/app/reminder-settings";
import { OidcStatusFromSearchParams } from "@/components/auth/oidc-status-from-search-params";
import { ProviderLinkCard } from "@/components/auth/provider-link-card";
import { PageHeader } from "@/components/common/page-header";
import { SectionTabs } from "@/components/common/section-tabs";

export const metadata: Metadata = {
  title: "Settings",
};

type SettingsPageProps = {
  searchParams: Promise<{
    oidc?: string | string[];
    provider?: string | string[];
    gmail?: string | string[];
  }>;
};

export default function SettingsPage({ searchParams }: SettingsPageProps) {
  return (
    <div className="space-y-6">
      <PageHeader title="Settings" />

      <Suspense fallback={null}>
        <OidcStatusFromSearchParams page="settings" searchParams={searchParams} />
      </Suspense>
      <Suspense fallback={null}>
        <GmailNoticeFromSearchParams searchParams={searchParams} />
      </Suspense>
      <SectionTabs label="Settings sections" sections={[
        {
          id: "profile", label: "Profile", anchors: ["application-answers", "extension"], content: (
            <>
              <Card>
                <CardHeader>
                  <CardTitle>Candidate profile</CardTitle>
                  <CardDescription>Your education, target roles and work preferences.</CardDescription>
                </CardHeader>
                <CardContent>
                  <Button asChild variant="outline">
                    <Link href="/onboarding">Edit profile</Link>
                  </Button>
                </CardContent>
              </Card>
              <ApplicationAnswersCard />
              <ExtensionCard />
            </>
          ),
        },
        { id: "email", label: "Email", anchors: ["inbox"], content: <><GmailConnectionCard /><EmailStyleSettings /></> },
        { id: "alerts", label: "Alerts", anchors: ["job-alerts"], content: <><JobAlertsCard /><ReminderSettings /></> },
        {
          id: "account", label: "Account", anchors: ["plan"], content: (
            <>
              <PlanCard />
              <ProviderLinkCard provider="google" />
              <ProviderLinkCard provider="linkedin" />
              <AccountData />
            </>
          ),
        },
      ]} />
      <nav aria-label="Legal" className="flex flex-wrap gap-x-5 gap-y-2 text-sm">
        <Link href="/privacy" className="link-brand">Privacy Policy</Link>
        <Link href="/terms" className="link-brand">Terms of Service</Link>
      </nav>
    </div>
  );
}
