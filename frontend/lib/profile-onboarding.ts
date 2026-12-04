import type { CandidateProfileInput } from "./profile-api";

export const ONBOARDING_STEPS = [
  { title: "About you", description: "Share your education and location." },
  { title: "Job preferences", description: "Choose the work you are looking for." },
  { title: "Review", description: "Check your details before continuing." },
] as const;

export type OnboardingProfile = Omit<
  CandidateProfileInput,
  "fullName" | "degree" | "fieldOfStudy" | "institution" | "location" | "experienceBand"
> & {
  fullName: string;
  degree: string;
  fieldOfStudy: string;
  institution: string;
  location: string;
  experienceBand: string;
};

export const EMPTY_PROFILE: OnboardingProfile = {
  fullName: "",
  graduationYear: null,
  degree: "",
  fieldOfStudy: "",
  institution: "",
  location: "",
  targetRoles: [],
  employmentTypes: [],
  experienceBand: "",
  preferredWorkModes: [],
  savedStep: 0,
};

export const EMPLOYMENT_OPTIONS = [
  ["FULL_TIME", "Full-time"],
  ["PART_TIME", "Part-time"],
  ["CONTRACT", "Contract"],
  ["INTERNSHIP", "Internship"],
  ["TEMPORARY", "Temporary"],
] as const;
export const WORK_MODE_OPTIONS = [
  ["ONSITE", "On-site"],
  ["HYBRID", "Hybrid"],
  ["REMOTE", "Remote"],
] as const;
export const EXPERIENCE_OPTIONS = [
  ["ENTRY", "Entry level"],
  ["EARLY_CAREER", "Early career"],
  ["MID_CAREER", "Mid-career"],
  ["SENIOR", "Senior"],
  ["CAREER_CHANGE", "Changing careers"],
] as const;

/** Where the profile gate should send a signed-in candidate, or null to stay. */
export function onboardingRedirect(complete: boolean, pathname: string | null): string | null {
  // A finished profile may still open onboarding to edit it.
  return !complete && pathname !== "/onboarding" ? "/onboarding" : null;
}

export type OnboardingStepErrors = Partial<
  Record<"fullName" | "graduationYear" | "degree" | "fieldOfStudy" | "targetRoles" | "employmentTypes" | "experienceBand" | "preferredWorkModes", string>
>;

export function validateOnboardingStep(
  profile: OnboardingProfile,
  step: number,
): OnboardingStepErrors {
  const errors: OnboardingStepErrors = {};
  if (step === 0) {
    if (!profile.fullName.trim()) errors.fullName = "Enter your name.";
    if (!profile.graduationYear) errors.graduationYear = "Choose your graduation year.";
    if (!profile.degree.trim()) errors.degree = "Enter your degree.";
    if (!profile.fieldOfStudy.trim()) errors.fieldOfStudy = "Enter your field of study.";
  }
  if (step === 1) {
    if (profile.targetRoles.length === 0) errors.targetRoles = "Add at least one target role.";
    if (profile.employmentTypes.length === 0) errors.employmentTypes = "Choose at least one employment type.";
    if (!profile.experienceBand) errors.experienceBand = "Choose an experience band.";
    if (profile.preferredWorkModes.length === 0) errors.preferredWorkModes = "Choose at least one work mode.";
  }
  return errors;
}

export function profileCompleteness(profile: OnboardingProfile): number {
  const complete = [
    Boolean(profile.fullName.trim()),
    Boolean(profile.graduationYear),
    Boolean(profile.degree.trim()),
    Boolean(profile.fieldOfStudy.trim()),
    profile.targetRoles.length > 0,
    profile.employmentTypes.length > 0,
    Boolean(profile.experienceBand),
    profile.preferredWorkModes.length > 0,
  ].filter(Boolean).length;
  return Math.floor((complete / 8) * 100);
}
