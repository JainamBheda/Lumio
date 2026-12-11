import type { Metadata } from "next";

import { MatchProfileEditor } from "@/components/profile/match-profile-editor";
import { ResumeManager } from "@/components/resume/resume-manager";
import { ResumeReadiness } from "@/components/resume/resume-readiness";

export const metadata: Metadata = {
  title: "Resume",
};

export default function ResumePage() {
  return (
    <div className="space-y-6">
      <ResumeManager />
      <div className="mx-auto w-full max-w-4xl space-y-6">
        <MatchProfileEditor />
        <ResumeReadiness />
      </div>
    </div>
  );
}
