import type { Metadata } from "next";

import { CandidateProfileOnboarding } from "@/components/profile/candidate-profile-onboarding";

export const metadata: Metadata = { title: "Your profile" };

export default function OnboardingPage() {
  return <CandidateProfileOnboarding />;
}
