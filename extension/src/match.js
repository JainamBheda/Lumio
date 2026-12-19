/**
 * Decides what to offer for each question on an application form. Everything happens in the browser: the questions
 * never leave it, and nothing here guesses. A question is matched by its wording to one of the candidate's own answers,
 * or it is left for them.
 */

/** The same question on two forms differs in case, punctuation and "required" marks. Mirrors FormQuestion.key. */
export function questionKey(question) {
  return (question ?? "").replace(/\((?:required|optional)\)/gi, " ").replace(/[^\p{L}\p{M}\p{N}+#]+/gu, " ").trim().toLowerCase();
}

/** Questions the candidate answers on the form each time: never filled, never offered for saving. Mirrors FormQuestion. */
const PRIVATE = new RegExp("\\b(?:gender|sex|pronouns?|transgender|sexual|lgbtq?\\w*|race|racial|ethnic\\w*|hispanic|latin[aox]|"
  + "caste|tribe|religio\\w*|faith|marital|married|pregnan\\w*|disabilit\\w*|disabled|veteran\\w*|military|date of birth|"
  + "birth ?date|birthday|dob|age|medical|health condition\\w*|illness\\w*|criminal|convict\\w*|felony|aadhaa?r|"
  + "pan (?:card|number|no)|passport|social security|ssn|national id\\w*|bank account|ifsc|password|passcode|otp|signature|"
  + "consent|i agree|i accept|i certify|i acknowledge|i confirm|privacy (?:policy|notice)|"
  + "terms (?:and conditions|of (?:service|use))|demographic\\w*|equal opportunity|eeoc?)\\b");

export const isPrivate = (question) => PRIVATE.test(questionKey(question));

const LINK_ASKED = "^(?:(?:please )?(?:share|provide|enter|add|include) )?(?:(?:a |the )?link to )?(?:your |my )?";
const LINK_WORDS = "(?: (?:profile|url|link|page|id|address|account|handle|username|if any|if applicable))*$";
const PAY = "(?:salary|ctc|compensation|pay|package|remuneration)";

/** First match wins. Each rule is narrow on purpose: an unmatched question is left for the candidate, not guessed. */
const RULES = [
  ["LINKEDIN", new RegExp(`${LINK_ASKED}linked ?in${LINK_WORDS}`)],
  ["GITHUB", new RegExp(`${LINK_ASKED}git ?hub${LINK_WORDS}`)],
  ["PORTFOLIO", new RegExp(`${LINK_ASKED}(?:personal |online |other )?(?:portfolio|web ?site)(?: or)?(?: (?:portfolio|web ?site))?${LINK_WORDS}`)],
  ["FIRST_NAME", /^(?:legal |preferred )?(?:first|given) name\b/],
  ["LAST_NAME", /^(?:legal )?(?:last|family) name\b|^surname\b/],
  ["FULL_NAME", /^(?:your |candidate )?(?:full |legal |full legal |complete )?name(?: as (?:per|on)\b.*)?$/],
  ["EMAIL", /^(?:your |personal )?e ?mail(?: (?:address|id))?$/],
  ["PHONE", /^(?:your )?(?:phone|mobile|contact|whatsapp|telephone)(?: (?:phone|number|no))*$/],
  ["EXPECTED_PAY", new RegExp(`\\b(?:expected|desired|expecting)\\b.*\\b${PAY}\\b|\\b${PAY}\\b.*\\b(?:expectations?|expected)\\b`)],
  ["CURRENT_PAY", new RegExp(`\\b(?:current|present|last drawn)\\b.*\\b${PAY}\\b`)],
  ["NOTICE_PERIOD", /\bnotice period\b|\b(?:how soon|when) can you (?:join|start)\b|\bearliest (?:start|joining)\b/],
  ["RELOCATE", /\b(?:willing|open|able|ready|comfortable) (?:to|with) relocat\w+/],
  ["CURRENT_COMPANY", /^(?:current|present|most recent)(?: or most recent)? (?:company|employer|organi[sz]ation)(?: name)?$/],
  ["CURRENT_TITLE", /^(?:current|present|most recent)(?: or most recent)? (?:job )?(?:title|role|designation|position)$/],
  ["LOCATION", /^(?:your )?(?:current )?(?:location|city)(?: city)?$|^where are you (?:currently )?(?:based|located)$/],
  ["INSTITUTION", /^(?:school|college|university|institution|institute)(?: (?:name|or university|university))*$/],
  ["FIELD_OF_STUDY", /^(?:discipline|field of study|major|speciali[sz]ation|branch)$/],
  ["DEGREE", /^(?:highest )?(?:degree|qualification)(?: (?:name|obtained))?$/],
  ["GRADUATION_YEAR", /^(?:year of (?:graduation|passing)|(?:graduation|passing|passout|pass out) year|graduation batch)$/],
  ["EXPERIENCE_YEARS", /^(?:total )?(?:years of )?(?:total |work |professional )*experience(?: in years| years)?$|^how many years of (?:total |work |professional )*experience do you have$/],
];

/** The kind of answer a question wants, or null. `kind` is the field's type on the page. */
export function classify(label, kind) {
  const key = questionKey(label);
  if (!key || isPrivate(label)) return null;
  const work = workQuestion(key);
  if (work !== undefined) return work;
  const rule = RULES.find(([, pattern]) => pattern.test(key));
  if (rule) return rule[0];
  // An email or phone input with an unusual label still wants only one thing.
  if (kind === "email") return "EMAIL";
  if (kind === "tel") return "PHONE";
  return null;
}

/**
 * "Do you need sponsorship?" and "may you work there without sponsorship?" share their words and want opposite answers.
 * So each is recognised only in its plain form; undefined means it isn't about work permission, null means it is but
 * can't be told apart, and is left for the candidate.
 */
function workQuestion(key) {
  const sponsor = /\bsponsor(?:s|ship|ed|ing)?\b/.test(key);
  const permission = /\b(?:authori[sz]ed|eligible|permitted|allowed|right) to work\b|\bwork (?:authori[sz]ation|permit)\b/.test(key);
  if (!sponsor && !permission) return undefined;
  if (/\b(?:not|unable|cannot|can t|don t|no longer|type|kind|which|expir\w*)\b/.test(key)) return null;
  if (/\bwithout\b.*\bsponsor/.test(key)) return "WORK_AUTHORISATION";
  if (sponsor) return !permission && /\b(?:require|need)\b.*\bsponsor/.test(key) ? "SPONSORSHIP" : null;
  return /\bwork permit\b/.test(key) ? null : "WORK_AUTHORISATION";
}

/**
 * Yes or no to "may you work there?" and "do you need sponsorship?", only for a country the question names and the
 * candidate listed. A country that isn't on their list is left for them: it isn't a "no".
 */
export function workAnswer(label, kind, countries) {
  const key = ` ${questionKey(label)} `;
  const listed = countries.some((country) => names(country).some((name) => key.includes(` ${name} `)));
  if (!listed) return null;
  return kind === "SPONSORSHIP" ? "No" : "Yes";
}

/** Other ways forms write a country. Only whole words count, so "us" in "join us" needs its own care: it is left out. */
const ALSO = [["united states", "united states of america", "usa"], ["united kingdom", "uk"], ["united arab emirates", "uae"]];
function names(country) {
  const key = questionKey(country);
  return ALSO.find((group) => group.includes(key)) ?? [key];
}

/** The one choice that means the value, or null: the same words, or the only one that starts with that yes or no. */
export function chooseOption(options, value, kind) {
  const wanted = questionKey(String(value));
  if (!wanted) return null;
  const same = options.filter((option) => questionKey(option) === wanted);
  if (same.length) return same[0];
  if (wanted === "yes" || wanted === "no") {
    const starting = options.filter((option) => questionKey(option).split(" ")[0] === wanted);
    return starting.length === 1 ? starting[0] : null;
  }
  if (kind === "LOCATION") {
    // "Pune" fits "Pune, Maharashtra, India" when only one suggestion starts that way.
    const starting = options.filter((option) => `${questionKey(option)} `.startsWith(`${wanted} `));
    return starting.length === 1 ? starting[0] : null;
  }
  return null;
}

const CHOICES = new Set(["select", "radio", "yesno"]);
const CAN_SAVE = new Set(["text", "textarea", "select", "radio", "yesno", "combobox"]);

/**
 * One row per question, in the form's order. `state`:
 *  ready    an answer to fill, which the candidate can change or leave out
 *  filled   the form already has something there; it is left alone unless they tick it
 *  choose   Pentalamp has an answer, but none of the form's choices says the same
 *  private  personal or consent question, always theirs
 *  open     no saved answer
 */
export function plan(fields, data) {
  const answers = new Map(data.answers.map((answer) => [answer.key, answer]));
  const saved = new Map(data.saved.map((entry) => [questionKey(entry.question), entry.answer]));
  return fields.map((field) => {
    const row = { id: field.id, label: field.label, kind: field.kind, required: field.required, current: field.value || "", options: field.options };
    if (field.kind === "file") return { ...row, ...filePlan(field, data) };
    if (field.kind === "checkbox" || isPrivate(field.label)) return { ...row, state: "private" };
    // A date needs a day, and Pentalamp only keeps words such as "30 days".
    if (field.kind === "date") return { ...row, state: "open" };
    const found = answerFor(field, answers, saved, data.workCountries);
    if (!found) return { ...row, state: "open" };
    let value = found.value;
    if (CHOICES.has(field.kind)) {
      value = chooseOption(field.options, found.value, found.key);
      if (value === null) return { ...row, state: "choose", value: found.value, source: found.source };
    }
    if (field.kind === "number" && !/^\d+(?:\.\d+)?$/.test(value)) return { ...row, state: "choose", value, source: found.source };
    const filled = row.current !== "";
    if (filled && questionKey(row.current) === questionKey(value)) return { ...row, state: "same", value, source: found.source };
    return { ...row, state: filled ? "filled" : "ready", value, source: found.source, answerKey: found.key };
  });
}

function filePlan(field, { cv, job, tailoredCv }) {
  const key = questionKey(field.label);
  if (!/\b(?:resume|cv|curriculum vitae)\b/.test(key) || /\bcover letter\b/.test(key)) return { state: "open" };
  // The uploaded file comes first: it is the one they have certainly read.
  const files = [...(cv ? [{ name: cv.filename, jobId: null }] : []),
    ...(tailoredCv && job ? [{ name: "Your confirmed CV, ordered for this job", jobId: job.id }] : [])];
  if (!files.length) return { state: "open", note: "No CV in Pentalamp yet." };
  return { state: field.value ? "filled" : "ready", value: files[0].name, files, source: "CV_FILE" };
}

function answerFor(field, answers, saved, workCountries) {
  // The candidate's own answer to exactly this question comes first.
  const own = saved.get(questionKey(field.label));
  if (own) return { key: "SAVED", value: own, source: "SAVED" };
  const key = classify(field.label, field.kind);
  if (!key) return null;
  if (key === "SPONSORSHIP" || key === "WORK_AUTHORISATION") {
    const value = CHOICES.has(field.kind) || field.kind === "combobox" ? workAnswer(field.label, key, workCountries) : null;
    return value ? { key, value, source: "ANSWERS" } : null;
  }
  const answer = answers.get(key);
  return answer ? { key, value: answer.value, source: answer.source } : null;
}

/** Answers the candidate typed on the form that could be kept for next time. They choose; nothing is ticked for them. */
export function offerToSave(fields, data) {
  const saved = new Map(data.saved.map((entry) => [questionKey(entry.question), entry.answer]));
  const known = new Set(data.answers.map((answer) => answer.key));
  return fields.filter((field) => {
    const value = (field.value || "").trim();
    const key = questionKey(field.label);
    if (!value || !key || !CAN_SAVE.has(field.kind) || field.label.length > 300 || value.length > 3000) return false;
    if (isPrivate(field.label) || saved.get(key) === value) return false;
    const kind = classify(field.label, field.kind);
    // Work authorisation depends on the country asked about, so it is kept only in Settings.
    return kind === null || (!known.has(kind) && kind !== "SPONSORSHIP" && kind !== "WORK_AUTHORISATION");
  }).map((field) => ({ id: field.id, question: field.label, answer: field.value.trim() }));
}

/** LinkedIn is left out altogether: the extension doesn't even look at its pages when its icon is clicked there. */
export function leftAlone(address) {
  try { return /(?:^|\.)linkedin\.com$/.test(new URL(address).hostname); } catch { return true; }
}

/** Which application site an address belongs to, or null. Only these three are read. */
export function formSite(address) {
  let url;
  try { url = new URL(address); } catch { return null; }
  if (url.protocol !== "https:") return null;
  if (/^(?:job-)?boards(?:\.eu)?\.greenhouse\.io$/.test(url.hostname)) return "Greenhouse";
  if (/^jobs(?:\.eu)?\.lever\.co$/.test(url.hostname)) return "Lever";
  if (url.hostname === "jobs.ashbyhq.com") return "Ashby";
  return null;
}
