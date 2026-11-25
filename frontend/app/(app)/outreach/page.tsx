import type { Metadata } from "next";

import { SectionPlaceholder } from "@/components/app/section-placeholder";

export const metadata: Metadata = {
  title: "Outreach",
};

export default function OutreachPage() {
  return (
    <SectionPlaceholder
      title="Outreach"
      description="Outreach will stay draft-only. Lumio will not send email or LinkedIn messages, and no contact data is loaded here."
      planned={[
        {
          title: "Draft-only by design",
          description:
            "The candidate reviews and sends every message from their own account.",
        },
        {
          title: "No contact automation",
          description:
            "The foundation excludes scraping, login automation, CAPTCHA bypass, and protected profile crawling.",
        },
        {
          title: "Evidence-aware drafts",
          description:
            "Future suggestions will be grounded in user or source evidence and clearly labeled.",
        },
        {
          title: "No people data",
          description:
            "No sample contacts, names, email addresses, or messages are present.",
        },
      ]}
      table={{
        title: "Planned draft table",
        description:
          "Column labels only. There are no contacts or messages in the foundation preview.",
        columns: ["Draft", "Context", "Status", "Review"],
      }}
    />
  );
}
