import type { FieldValue, ResumeSuggestion, ReviewData } from "./resume-extraction-api.ts";

/** What the resume page's cards show and edit. The rules here match the server's, which checks everything again. */
export type Entry = Record<string, string | string[] | null>;
export type ListKey = "experience" | "projects" | "education" | "certifications" | "achievements";
export type SectionKey = "contact" | "summary" | "skills" | ListKey;
export type FieldKind = "text" | "long" | "lines" | "email" | "url" | "urls" | "date";
export type Field = { key: string; label: string; kind: FieldKind; hint?: string };

const text = (key: string, label: string): Field => ({ key, label, kind: "text" });
const url = (key: string, label: string): Field => ({ key, label, kind: "url" });
const date = (key: string, label: string): Field => ({ key, label, kind: "date" });
const lines = (key: string, label: string, hint = "One per line"): Field => ({ key, label, kind: "lines", hint });

export const CONTACT_FIELDS: Field[] = [
  text("fullName", "Name"), { ...text("headline", "Job title"), hint: "Shown under your name, such as Software Engineer" },
  { key: "email", label: "Email", kind: "email" }, text("phone", "Phone"), text("location", "Location"),
  url("linkedIn", "LinkedIn"), url("gitHub", "GitHub"), url("portfolio", "Portfolio"),
  { key: "otherProfessionalLinks", label: "Other links", kind: "urls", hint: "One per line" },
];
export const LIST_FIELDS: Record<ListKey, Field[]> = {
  experience: [text("designation", "Job title"), text("company", "Company"), date("startDate", "Start"), date("endDate", "End"),
    text("employmentType", "Employment type"), text("location", "Location"), lines("responsibilities", "What you did"),
    lines("accomplishments", "Results"), lines("technologies", "Technologies")],
  projects: [text("name", "Project name"), text("role", "Your role"), { key: "description", label: "Description", kind: "long" },
    lines("contributions", "What you did"), lines("technologies", "Technologies"), url("gitHubUrl", "GitHub link"), url("demoUrl", "Demo link")],
  education: [text("degree", "Degree"), text("specialization", "Field of study"), text("institution", "Institution"), text("grade", "Grade"),
    date("startDate", "Start"), date("endDate", "End"), lines("achievements", "Honours and coursework")],
  certifications: [text("name", "Certification"), text("issuingOrganization", "Issued by"), date("issueDate", "Issued"), date("expiryDate", "Expires"),
    text("credentialId", "Credential ID"), url("verificationUrl", "Link")],
  achievements: [text("title", "Achievement"), text("organization", "Organization"), date("date", "Date"), url("verificationUrl", "Link"),
    { key: "description", label: "Description", kind: "long" }],
};
const NOUNS: Record<ListKey | "skills", [string, string]> = {
  experience: ["role", "roles"], projects: ["project", "projects"], education: ["entry", "entries"],
  certifications: ["certification", "certifications"], achievements: ["achievement", "achievements"], skills: ["skill", "skills"],
};
export const entryNoun = (key: ListKey) => NOUNS[key][0];

const isList = (kind: FieldKind) => kind === "lines" || kind === "urls";
export const shown = (value: string | string[] | null | undefined): string => typeof value === "string" ? value.trim() : "";
export const shownLines = (value: string | string[] | null | undefined): string[] =>
  Array.isArray(value) ? value.map((item) => item.trim()).filter(Boolean) : [];

export function emptyEntry(key: ListKey): Entry {
  return Object.fromEntries(LIST_FIELDS[key].map((field) => [field.key, isList(field.kind) ? [] : ""]));
}
const hasContent = (entry: Entry) => Object.values(entry).some((value) => Array.isArray(value) ? shownLines(value).length > 0 : shown(value) !== "");

/** The small label beside a card's title. */
export function countLabel(review: ReviewData, key: SectionKey): string {
  if (key === "contact") {
    const main = ["fullName", "headline", "email", "phone", "location"];
    return `${main.filter((field) => shown(review.identity[field])).length} of ${main.length} found`;
  }
  if (key === "summary") return shown(review.identity.summary) ? "" : "Nothing yet";
  const count = review[key].length;
  return count ? `${count} ${NOUNS[key][count === 1 ? 0 : 1]}` : "Nothing yet";
}

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
function dateText(value: string | string[] | null | undefined): string {
  const month = /^(\d{4})-(0[1-9]|1[0-2])$/.exec(shown(value));
  return month ? `${MONTHS[Number(month[2]) - 1]} ${month[1]}` : shown(value);
}
export const dateRange = (start: Entry[string] | undefined, end: Entry[string] | undefined) => [dateText(start), dateText(end)].filter(Boolean).join(" – ");

/** An address people type without "https://" is completed, the way the parser does it. */
export function completeUrl(value: string): string {
  const typed = value.trim();
  return /^[a-z0-9-]+(\.[a-z0-9-]+)+([/?#]\S*)?$/i.test(typed) ? `https://${typed}` : typed;
}
const EMAIL = /^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}$/i;
const URL_PATTERN = /^https?:\/\/\S+$/i;
const DATE = /^(?:(?:19|20)\d{2}(?:-(?:0[1-9]|1[0-2]))?|[a-z]{3,9} (?:19|20)\d{2}|present)$/i;
export const MAX_LENGTH = 1000;

function problem(kind: FieldKind, value: string): string | null {
  if (!value) return null;
  if (value.length > MAX_LENGTH) return `Keep this under ${MAX_LENGTH} characters.`;
  if (kind === "email" && !EMAIL.test(value)) return "Enter an email address, such as name@example.com.";
  if ((kind === "url" || kind === "urls") && !URL_PATTERN.test(value)) return "Enter a full web address, such as https://github.com/name.";
  if (kind === "date" && !DATE.test(value)) return "Write a date as Jun 2024, 2024-06, 2024 or Present.";
  return null;
}

/** The entry ready to save, and a message for each field the server would refuse. */
export function checkEntry(fields: Field[], entry: Entry): { entry: Entry; errors: Record<string, string> } {
  const clean: Entry = { ...entry };
  const errors: Record<string, string> = {};
  for (const field of fields) {
    const value = entry[field.key];
    const web = field.kind === "url" || field.kind === "urls";
    if (isList(field.kind)) {
      const items = shownLines(value).map((item) => web ? completeUrl(item) : item);
      clean[field.key] = items;
      const bad = items.map((item) => problem(field.kind, item)).find(Boolean);
      if (bad) errors[field.key] = bad;
    } else {
      const typed = web ? completeUrl(shown(value)) : shown(value);
      clean[field.key] = typed || null;
      const bad = problem(field.kind, typed);
      if (bad) errors[field.key] = bad;
    }
  }
  return { entry: clean, errors };
}

/** A checked list. Entries left empty are dropped; error keys are "index.field". */
export function checkEntries(key: ListKey, entries: Entry[]): { entries: Entry[]; errors: Record<string, string> } {
  const errors: Record<string, string> = {};
  const kept: Entry[] = [];
  entries.forEach((entry, index) => {
    const checked = checkEntry(LIST_FIELDS[key], entry);
    if (hasContent(checked.entry)) kept.push(checked.entry);
    for (const [field, message] of Object.entries(checked.errors)) errors[`${index}.${field}`] = message;
  });
  return { entries: kept, errors };
}

/** Skills, one per line, each once whatever its capitals. */
export function skillsFrom(typed: string): string[] {
  const seen = new Set<string>();
  return typed.split("\n").map((skill) => skill.trim()).filter((skill) => {
    const key = skill.toLowerCase();
    if (!skill || seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

/** The line of the uploaded file a value was read from. Found by value, so it stays right when entries are moved or removed. */
export function evidenceFor(extracted: unknown, value: string): FieldValue | null {
  const wanted = value.trim();
  if (!wanted || typeof extracted !== "object" || extracted === null) return null;
  if ("normalizedValue" in extracted && "evidenceSnippet" in extracted) {
    const found = extracted as FieldValue;
    return found.normalizedValue === wanted ? found : null;
  }
  for (const child of Object.values(extracted)) {
    const found = evidenceFor(child, wanted);
    if (found) return found;
  }
  return null;
}

/** Where a suggestion belongs, in words. */
export function suggestionPlace(review: ReviewData, suggestion: ResumeSuggestion): string {
  if (suggestion.section === "identity") return "Summary";
  if (suggestion.section === "skills") return "Skills";
  const entry = review[suggestion.section][suggestion.index] ?? {};
  const [label, name] = {
    experience: ["Experience", shown(entry.company) || shown(entry.designation)],
    projects: ["Projects", shown(entry.name)],
    education: ["Education", shown(entry.institution) || shown(entry.degree)],
  }[suggestion.section];
  return name ? `${label} · ${name}` : label;
}

/** The review with the accepted changes. One whose text has changed since it was suggested is left out. */
export function applySuggestions(review: ReviewData, accepted: ResumeSuggestion[]): { review: ReviewData; applied: number } {
  const next = structuredClone(review);
  let applied = 0;
  const removed = new Set<string[]>();
  for (const { section, index, field, item, before, after } of accepted) {
    const entry = section === "identity" ? next.identity : section === "skills" ? null : next[section][index];
    const list = section === "skills" ? next.skills : field !== null && item !== null ? entry?.[field] : null;
    if (Array.isArray(list)) {
      const at = section === "skills" ? index : item ?? -1;
      if (list[at] !== before) continue;
      // Emptied first and dropped at the end, so the places of the others still hold.
      list[at] = after;
      if (!after) removed.add(list);
      applied += 1;
    } else if (entry && field !== null && item === null && entry[field] === before) {
      entry[field] = after;
      applied += 1;
    }
  }
  for (const list of removed) list.splice(0, list.length, ...list.filter((value) => value.trim()));
  return { review: next, applied };
}
