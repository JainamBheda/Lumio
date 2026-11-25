import type { Metadata } from "next";

import { SectionPlaceholder } from "@/components/app/section-placeholder";

export const metadata: Metadata = {
  title: "Resume",
};

export default function ResumePage() {
  return (
    <SectionPlaceholder
      title="Resume"
      description="Resume data will remain private and ownership-checked on every endpoint. No sample resume is loaded in this preview."
      planned={[
        {
          title: "Private by default",
          description:
            "Resume text is excluded from logs and never returned in unexpected API errors.",
        },
        {
          title: "Evidence first",
          description:
            "Any generated content will be grounded in user or source evidence and labeled as an estimate.",
        },
        {
          title: "Structured sections",
          description:
            "The planned workspace separates profile details, experience, education, and projects.",
        },
        {
          title: "No sample content",
          description:
            "This foundation does not include a demo candidate or invented achievements.",
        },
      ]}
      table={{
        title: "Planned resume sections",
        description:
          "Section labels only. No resume text or candidate information is available.",
        columns: ["Section", "Status", "Updated", "Visibility"],
      }}
    />
  );
}
