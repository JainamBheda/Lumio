import type { CandidateProfileInput } from "./profile-api";
import type { ReviewData } from "./resume-extraction-api";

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
    else if (profile.targetRoles.length > 10) errors.targetRoles = "Add up to 10 target roles.";
    else if (profile.targetRoles.some((role) => role.length > 80)) errors.targetRoles = "Keep each role to 80 characters or fewer.";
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

/**
 * Roles from what the candidate has typed. The field keeps the raw text, because
 * trimming it on every keystroke would remove the space or comma just typed.
 */
export function parseTargetRoles(text: string): string[] {
  return text.split(",").map((role) => role.trim()).filter(Boolean);
}

const SCHOOL_LEVEL = /\b(higher secondary|senior secondary|secondary school|hsc|ssc|class (x|xii|10|12)|10th|12th|intermediate)\b/i;

function clipped(value: unknown, max: number): string {
  return typeof value === "string" ? value.trim().slice(0, max).trim() : "";
}

function yearOf(value: unknown): number | null {
  const year = Number(clipped(value, 40).match(/(19|20)\d{2}/)?.[0]);
  return year >= 1950 && year <= 2100 ? year : null;
}

function readableName(name: string): string {
  if (name !== name.toUpperCase()) return name;
  return name.toLowerCase().replace(/(^|[\s.'-])(\p{L})/gu, (_, before: string, letter: string) => before + letter.toUpperCase());
}

/**
 * Fills empty profile fields from resume details for the candidate to check.
 * Nothing already entered is replaced, and no job preference other than a
 * suggested target role is filled.
 */
export function profileFromResume(
  profile: OnboardingProfile,
  review: ReviewData,
): { profile: OnboardingProfile; filled: string[] } {
  const next = { ...profile };
  const filled: string[] = [];
  const fill = (key: "fullName" | "degree" | "fieldOfStudy" | "institution" | "location", label: string, value: string) => {
    if (!value || next[key].trim()) return;
    next[key] = value;
    filled.push(label);
  };

  // The highest qualification: college before school, then the most recent.
  const [education] = [...(review.education ?? [])].sort((first, second) =>
    Number(SCHOOL_LEVEL.test(clipped(first.degree, 160))) - Number(SCHOOL_LEVEL.test(clipped(second.degree, 160)))
    || (yearOf(second.endDate) ?? 0) - (yearOf(first.endDate) ?? 0));

  fill("fullName", "Name", readableName(clipped(review.identity?.fullName, 120)));
  const graduationYear = yearOf(education?.endDate);
  if (graduationYear && !next.graduationYear) {
    next.graduationYear = graduationYear;
    filled.push("Graduation year");
  }
  fill("degree", "Degree", clipped(education?.degree, 120));
  fill("fieldOfStudy", "Field of study", clipped(education?.specialization, 120));
  fill("institution", "Institution", clipped(education?.institution, 160));
  fill("location", "Location", clipped(review.identity?.location, 160));

  const latestTitle = clipped(review.experience?.[0]?.designation, 160);
  const role = clipped(latestTitle.replace(/\b(intern(ship)?|trainee)\b/gi, " ").replace(/[,()|-]+\s*$/, "").replace(/\s+/g, " "), 80);
  if (role && next.targetRoles.length === 0) {
    next.targetRoles = parseTargetRoles(role);
    filled.push("Target role (suggested)");
  }
  return { profile: next, filled };
}
