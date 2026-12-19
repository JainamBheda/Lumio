import { api } from "./api-client.ts";

/**
 * Answers the candidate keeps for application forms. Everything here was typed or approved by them; `fromCv` is what
 * their confirmed CV says, offered next to an empty field and saved only when they choose to.
 */
export type AnswerDetails = {
  phone: string | null; linkedinUrl: string | null; githubUrl: string | null; portfolioUrl: string | null;
  noticePeriod: string | null; expectedPay: string | null; currentPay: string | null;
  workCountries: string[]; willingToRelocate: boolean | null;
};
export type CvOffers = Pick<AnswerDetails, "phone" | "linkedinUrl" | "githubUrl" | "portfolioUrl">;
export type SavedAnswer = { id: string; question: string; answer: string; updatedAt: string };
export type ApplicationAnswers = { details: AnswerDetails; fromCv: CvOffers; saved: SavedAnswer[]; maxSaved: number };

export const getApplicationAnswers = () => api<ApplicationAnswers>("/application-answers");
export const saveAnswerDetails = (details: AnswerDetails) =>
  api<ApplicationAnswers>("/application-answers", { method: "PUT", body: JSON.stringify(details) });
/** Saving the same question again replaces its answer. */
export const saveAnswer = (question: string, answer: string) =>
  api<SavedAnswer>("/application-answers/saved", { method: "POST", body: JSON.stringify({ question, answer }) });
export const deleteAnswer = (id: string) => api<void>(`/application-answers/saved/${id}`, { method: "DELETE" });

type TextKey = Exclude<keyof AnswerDetails, "workCountries" | "willingToRelocate">;
export type AnswerField = { key: TextKey; label: string; hint?: string; placeholder: string; max: number; type: "tel" | "url" | "text"; autoComplete?: string };

export const ANSWER_FIELDS: readonly AnswerField[] = [
  { key: "phone", label: "Phone number", hint: "With the country code, as employers ask for it.", placeholder: "+91 90000 00000", max: 24, type: "tel", autoComplete: "tel" },
  { key: "linkedinUrl", label: "LinkedIn profile", placeholder: "linkedin.com/in/your-name", max: 300, type: "url" },
  { key: "githubUrl", label: "GitHub profile", placeholder: "github.com/your-name", max: 300, type: "url" },
  { key: "portfolioUrl", label: "Portfolio or website", placeholder: "your-name.dev", max: 300, type: "url", autoComplete: "url" },
  { key: "noticePeriod", label: "Notice period", hint: "Or when you can start.", placeholder: "Can start immediately", max: 80, type: "text" },
  { key: "expectedPay", label: "Expected pay", hint: "As you want employers to read it.", placeholder: "₹8 LPA", max: 80, type: "text" },
  { key: "currentPay", label: "Current pay", hint: "Leave empty if you'd rather not say.", placeholder: "₹5 LPA", max: 80, type: "text" },
];

/** What is wrong with the form as typed, by field; empty when it can be saved. The server checks again. */
export function answerProblems(details: AnswerDetails): Partial<Record<TextKey, string>> {
  const problems: Partial<Record<TextKey, string>> = {};
  if (details.phone?.trim() && !/^\+?[0-9][0-9 ()-]{6,21}[0-9]$/.test(details.phone.trim())) {
    problems.phone = "Use digits, spaces and a country code, such as +91 90000 00000.";
  }
  if (details.linkedinUrl?.trim() && !onSite(details.linkedinUrl, "linkedin.com")) problems.linkedinUrl = "Enter an address on linkedin.com.";
  if (details.githubUrl?.trim() && !onSite(details.githubUrl, "github.com")) problems.githubUrl = "Enter an address on github.com.";
  if (details.portfolioUrl?.trim() && !onSite(details.portfolioUrl, null)) problems.portfolioUrl = "Enter a web address, such as your-name.dev.";
  return problems;
}

function onSite(value: string, site: string | null): boolean {
  const text = value.trim();
  try {
    const url = new URL(/^[a-z][a-z0-9+.-]*:/i.test(text) ? text : `https://${text}`);
    if (!["https:", "http:"].includes(url.protocol) || url.username || !url.hostname.includes(".")) return false;
    return site === null || url.hostname === site || url.hostname.endsWith(`.${site}`);
  } catch {
    return false;
  }
}

/** Countries typed as "India, Nepal"; repeats are dropped, whatever their case. */
export function parseCountries(text: string): string[] {
  const seen = new Map<string, string>();
  for (const part of text.split(",")) {
    const name = part.trim().replace(/\s+/g, " ");
    if (name && !seen.has(name.toLowerCase())) seen.set(name.toLowerCase(), name.slice(0, 60));
  }
  return [...seen.values()].slice(0, 10);
}

/** Empty text means "no answer", so an untouched form compares equal to what the server sent. */
export function cleanDetails(details: AnswerDetails): AnswerDetails {
  const text = (value: string | null) => value?.trim() || null;
  return {
    phone: text(details.phone), linkedinUrl: text(details.linkedinUrl), githubUrl: text(details.githubUrl),
    portfolioUrl: text(details.portfolioUrl), noticePeriod: text(details.noticePeriod), expectedPay: text(details.expectedPay),
    currentPay: text(details.currentPay), workCountries: details.workCountries, willingToRelocate: details.willingToRelocate,
  };
}
