import type { Metadata } from "next";

import { FormPreview } from "@/components/app/form-preview";
import { DevelopmentBanner } from "@/components/common/development-banner";
import { PageHeader } from "@/components/common/page-header";

export const metadata: Metadata = {
  title: "Settings",
};

export default function SettingsPage() {
  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Development preview"
        title="Settings"
        description="The preference surface demonstrates forms, controls, buttons, and toasts. Nothing is persisted to an account or backend."
      />

      <DevelopmentBanner />
      <FormPreview />
    </div>
  );
}
