/** Plain-language labels for eligibility and compatibility values. */
const ELIGIBILITY: Record<string, string> = {
  ELIGIBLE: "Eligible",
  POTENTIALLY_ELIGIBLE: "Potentially eligible",
  NOT_ELIGIBLE: "Not eligible",
  INSUFFICIENT_DATA: "Not enough information",
};
const RULES: Record<string, string> = {
  graduation_year: "Graduation year",
  experience: "Experience",
  education: "Degree",
  required_skills: "Required skills",
  employment_type: "Employment type",
  work_mode: "Work mode",
  location: "Location",
};
const RESULTS: Record<string, string> = {
  PASS: "Met",
  FAIL: "Not met",
  UNKNOWN: "Unclear",
  MATCH: "Matches",
  MISMATCH: "Differs",
};

export const eligibilityLabel = (value: string) => ELIGIBILITY[value] ?? ELIGIBILITY.INSUFFICIENT_DATA;
export const ruleLabel = (value: string) => RULES[value] ?? value;
export const resultLabel = (value: string, stated = true) => (stated ? (RESULTS[value] ?? value) : "Not stated");
export const scoreLabel = (score: number | null) =>
  score === null ? "Not enough data to estimate compatibility" : `Compatibility estimate: ${score}%`;
