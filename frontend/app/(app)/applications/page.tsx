import type { Metadata } from "next";

import { SectionPlaceholder } from "@/components/app/section-placeholder";

export const metadata: Metadata = {
  title: "Applications",
};

export default function ApplicationsPage() {
  return (
    <SectionPlaceholder
      title="Applications"
      description="Application tracking will be owned by the candidate and connected to source-backed roles. This preview contains no application records."
      planned={[
        {
          title: "Candidate ownership",
          description:
            "Every read and write will be scoped to the signed-in account.",
        },
        {
          title: "Clear stages",
          description:
            "Stages will describe workflow state without implying a response from an employer.",
        },
        {
          title: "Reminder boundary",
          description:
            "Reminders will help candidates follow up; they will not send messages automatically.",
        },
        {
          title: "No status claims",
          description:
            "No sample submission, interview, offer, or rejection is represented here.",
        },
      ]}
      table={{
        title: "Planned application table",
        description:
          "Column labels only. There are no applications in the foundation preview.",
        columns: ["Role", "Stage", "Submitted", "Next step", "Owner"],
      }}
    />
  );
}
