import { api } from "./api-client.ts";

export type Seniority = "STUDENT" | "ENTRY" | "JUNIOR" | "MID" | "SENIOR";
export type WorkMode = "ONSITE" | "HYBRID" | "REMOTE";

/** `months` is time used in dated roles; null when the resume doesn't say. */
export type MatchSkill = { name: string; source: "RESUME" | "CANDIDATE"; months: number | null };
/** `months` is what matching uses: yours when `edited`, else the resume's. Internships are never added to it. */
export type MatchExperience = { months: number | null; edited: boolean; resumeMonths: number | null; internshipMonths: number; undatedEntries: number };
export type MatchAchievement = { id: string; text: string; origin: string; metrics: string[]; hidden: boolean; added: boolean };
export type MatchProfile = {
  resumeConfirmed: boolean; targetTitles: string[]; skills: MatchSkill[]; experience: MatchExperience;
  seniority: Seniority; seniorityEdited: boolean; locations: string[]; workModes: WorkMode[]; achievements: MatchAchievement[];
};
/** Null for experience or seniority keeps the value read from the resume. */
export type MatchProfileInput = {
  targetTitles: string[]; skills: string[]; experienceMonths: number | null; seniority: Seniority | null;
  locations: string[]; workModes: WorkMode[]; hiddenAchievements: string[]; addedAchievements: string[];
};

/** Offered while a candidate types a job title, so it is spelled the way matching knows it. Any other title may be typed. */
export const COMMON_TITLES = [
  "Software Engineer", "Full Stack Developer", "Frontend Developer", "Backend Developer", "Java Developer", "Python Developer",
  "Android Developer", "Data Analyst", "Business Analyst", "Data Scientist", "Machine Learning Engineer", "Data Engineer",
  "QA Engineer", "DevOps Engineer", "Cybersecurity Analyst", "Embedded Engineer", "UI/UX Designer", "Product Manager",
  "Digital Marketing Executive", "Business Development Executive", "HR Executive", "Accountant", "Operations Executive",
  "Customer Support Executive",
] as const;

export const LIMITS = { titles: 10, titleLength: 80, skills: 80, skillLength: 60, locations: 5, locationLength: 80, achievements: 10, achievementLength: 300, maxYears: 60 } as const;

export const SENIORITY_OPTIONS: { value: Seniority; label: string }[] = [
  { value: "STUDENT", label: "Student" },
  { value: "ENTRY", label: "Entry level (under 1 year)" },
  { value: "JUNIOR", label: "Junior (1–3 years)" },
  { value: "MID", label: "Mid-level (3–6 years)" },
  { value: "SENIOR", label: "Senior (6+ years)" },
];
export const WORK_MODE_OPTIONS: { value: WorkMode; label: string }[] = [
  { value: "REMOTE", label: "Remote" },
  { value: "HYBRID", label: "Hybrid" },
  { value: "ONSITE", label: "On-site" },
];

export const getMatchProfile = () => api<MatchProfile>("/profile/me/match-profile");
export const saveMatchProfile = (input: MatchProfileInput) =>
  api<MatchProfile>("/profile/me/match-profile", { method: "PUT", body: JSON.stringify(input) });

export function seniorityLabel(value: Seniority): string {
  return SENIORITY_OPTIONS.find((option) => option.value === value)?.label ?? value;
}

/** "2 years 3 months", "1 year", "5 months"; null reads as not known. */
export function formatMonths(months: number | null): string {
  if (months === null) return "Not known";
  if (months <= 0) return "None yet";
  const years = Math.floor(months / 12);
  const rest = months % 12;
  const part = (count: number, unit: string) => `${count} ${unit}${count === 1 ? "" : "s"}`;
  if (years === 0) return part(rest, "month");
  return rest === 0 ? part(years, "year") : `${part(years, "year")} ${part(rest, "month")}`;
}

/** Years as typed in the form ("2", "2.5"), shown with at most one decimal. */
export function monthsToYears(months: number | null): string {
  if (months === null) return "";
  return String(Math.round((months / 12) * 10) / 10);
}

/** Parses years typed by the candidate into whole months: "" is null, anything else must be 0–60 years. */
export function yearsToMonths(input: string): { months: number | null; error: string | null } {
  const text = input.trim().replace(",", ".");
  if (text === "") return { months: null, error: null };
  if (!/^\d{1,2}(\.\d{1,2})?$/.test(text)) return { months: null, error: "Enter years as a number, such as 1.5." };
  const years = Number(text);
  if (years > LIMITS.maxYears) return { months: null, error: `Enter ${LIMITS.maxYears} years or fewer.` };
  return { months: Math.round(years * 12), error: null };
}

/** Trims, drops blanks and case-insensitive repeats, and caps the list, keeping the first spelling. */
export function cleanList(values: string[], max: number, maxLength: number): string[] {
  const seen = new Set<string>();
  const result: string[] = [];
  for (const raw of values) {
    const value = raw.replace(/\s+/g, " ").trim().slice(0, maxLength);
    const key = value.toLowerCase();
    if (!value || seen.has(key)) continue;
    seen.add(key);
    result.push(value);
    if (result.length === max) break;
  }
  return result;
}

/** Adds what was typed into a chip list; commas separate several entries. */
export function addEntries(list: string[], typed: string, max: number, maxLength: number): string[] {
  return cleanList([...list, ...typed.split(",")], max, maxLength);
}

/** The request that saves a loaded profile unchanged. */
export function toInput(profile: MatchProfile): MatchProfileInput {
  return {
    targetTitles: profile.targetTitles,
    skills: profile.skills.map((skill) => skill.name),
    experienceMonths: profile.experience.edited ? profile.experience.months : null,
    seniority: profile.seniorityEdited ? profile.seniority : null,
    locations: profile.locations,
    workModes: profile.workModes,
    hiddenAchievements: profile.achievements.filter((item) => item.hidden).map((item) => item.id),
    addedAchievements: profile.achievements.filter((item) => item.added).map((item) => item.text),
  };
}

const FIELD_MESSAGES: Record<string, string> = {
  targetTitles: `Use up to ${LIMITS.titles} job titles of ${LIMITS.titleLength} characters or fewer.`,
  skills: `Use up to ${LIMITS.skills} skills of ${LIMITS.skillLength} characters or fewer.`,
  experienceMonths: `Enter between 0 and ${LIMITS.maxYears} years.`,
  seniority: "Choose a level from the list.",
  locations: `Use up to ${LIMITS.locations} locations.`,
  workModes: "Choose from the listed work modes.",
  hiddenAchievements: "Refresh the page and try again.",
  addedAchievements: `Add up to ${LIMITS.achievements} results of ${LIMITS.achievementLength} characters or fewer.`,
};

/** One message per invalid field, from the server's validation response. */
export function fieldMessages(fields: string[]): string[] {
  const names = new Set(fields.map((field) => (field.split(".").at(-1) ?? "").replace(/\[\d+\]$/, "")));
  return [...names].map((name) => FIELD_MESSAGES[name]).filter((message): message is string => Boolean(message));
}
