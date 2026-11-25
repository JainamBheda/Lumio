import type { Metadata } from "next";

import { SectionPlaceholder } from "@/components/app/section-placeholder";

export const metadata: Metadata = {
  title: "Jobs",
};

export default function JobsPage() {
  return (
    <SectionPlaceholder
      title="Jobs"
      description="Role discovery will rely on official APIs, permitted feeds, licensed data, or user-submitted content. This preview shows only the planned table structure."
      planned={[
        {
          title: "Source provenance",
          description:
            "Each role will record where it came from and whether it may be displayed or stored.",
        },
        {
          title: "Freshness metadata",
          description:
            "Roles will carry freshness information so stale entries can be reviewed separately.",
        },
        {
          title: "Eligibility rules",
          description:
            "Hard eligibility will be evaluated by deterministic rules, apart from any compatibility estimate.",
        },
        {
          title: "No invented listings",
          description:
            "No sample employers, roles, locations, or salaries are present in this foundation.",
        },
      ]}
      table={{
        title: "Planned role table",
        description:
          "Column labels only. There are no job records in the foundation preview.",
        columns: ["Role", "Source", "Freshness", "Eligibility", "Saved"],
      }}
    />
  );
}
