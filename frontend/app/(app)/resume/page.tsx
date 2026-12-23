import type { Metadata } from "next";

import { ResumeWorkspace } from "@/components/resume/resume-workspace";

export const metadata: Metadata = {
  title: "Resume",
};

export default function ResumePage() {
  return <ResumeWorkspace />;
}
