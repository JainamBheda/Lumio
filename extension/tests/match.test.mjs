import assert from "node:assert/strict";
import { test } from "node:test";

import { chooseOption, classify, formSite, isPrivate, leftAlone, offerToSave, plan, questionKey, workAnswer } from "../src/match.js";

const field = (label, kind = "text", more = {}) => ({ id: label, label, kind, required: false, options: [], value: "", ...more });
const data = (more = {}) => ({
  answers: [
    { key: "PHONE", value: "+91 90000 00001", source: "ANSWERS" }, { key: "EMAIL", value: "asha@example.com", source: "ACCOUNT" },
    { key: "NOTICE_PERIOD", value: "30 days", source: "ANSWERS" }, { key: "RELOCATE", value: "Yes", source: "ANSWERS" },
    { key: "EXPERIENCE_YEARS", value: "1.5", source: "CV" },
  ],
  workCountries: ["India"], saved: [], cv: null, job: null, ...more,
});

test("the same question on two forms has one key, as on the server", () => {
  assert.equal(questionKey("How did you hear about us? *"), "how did you hear about us");
  assert.equal(questionKey("  how did you hear about us (required)"), "how did you hear about us");
  assert.equal(questionKey("Years of C++ experience"), "years of c++ experience");
  assert.equal(questionKey(null), "");
});

test("personal and consent questions are never filled or kept", () => {
  // The same examples as the server's FormQuestionTest: the two lists must agree.
  for (const question of ["What is your gender?", "Race / Ethnicity", "Do you have a disability?", "Are you a protected veteran?",
    "Date of Birth", "Aadhaar number", "PAN number", "Passport No.", "I agree to the privacy policy", "Caste category",
    "Have you ever been convicted of a crime?", "What is your age?"]) {
    assert.ok(isPrivate(question), question);
    assert.equal(classify(question, "text"), null, question);
    const typed = field(question, "text", { value: "something" });
    assert.equal(plan([typed], data({ saved: [{ question, answer: "x" }] }))[0].state, "private", question);
    assert.deepEqual(offerToSave([typed], data()), [], question);
  }
  for (const question of ["Why do you want to join our company?", "Which programming language do you use most?",
    "What is your notice period in terms of days?", "Are you able to manage several tasks?"]) assert.ok(!isPrivate(question), question);
});

test("common wordings are recognised", () => {
  const expected = {
    "Full name ✱": "FULL_NAME", "Name": "FULL_NAME", "First Name *": "FIRST_NAME", "Last Name": "LAST_NAME", "Surname": "LAST_NAME",
    "Email": "EMAIL", "E-mail address": "EMAIL", "Phone": "PHONE", "Mobile number": "PHONE", "Contact no.": "PHONE",
    "LinkedIn Profile": "LINKEDIN", "LinkedIn URL": "LINKEDIN", "Please share your LinkedIn profile link": "LINKEDIN",
    "GitHub": "GITHUB", "Link to your Github profile": "GITHUB", "Portfolio URL": "PORTFOLIO", "Website": "PORTFOLIO",
    "Other website": "PORTFOLIO", "Portfolio or website": "PORTFOLIO",
    "What is your notice period?": "NOTICE_PERIOD", "How soon can you join?": "NOTICE_PERIOD",
    "Expected CTC": "EXPECTED_PAY", "What are your salary expectations?": "EXPECTED_PAY", "Current CTC (in LPA)": "CURRENT_PAY",
    "Are you willing to relocate to Bengaluru?": "RELOCATE", "Current location": "LOCATION", "Location (City)": "LOCATION",
    "Current company": "CURRENT_COMPANY", "University": "INSTITUTION", "Degree": "DEGREE", "Year of passing": "GRADUATION_YEAR",
    "Total years of experience": "EXPERIENCE_YEARS",
  };
  for (const [label, key] of Object.entries(expected)) assert.equal(classify(label, "text"), key, label);
});

test("a question that only mentions a word is left for the candidate", () => {
  for (const label of ["Have you used LinkedIn Recruiter before?", "How did you hear about us (LinkedIn, referral, other)?",
    "Describe your best GitHub project", "Name of your reference", "Company name of your referrer", "Why this location?",
    "How many years of Java experience do you have?", "What does your portfolio say about you?", "Emergency contact name", ""]) {
    assert.equal(classify(label, "text"), null, label);
  }
});

test("needing sponsorship and being allowed to work without it are opposite questions", () => {
  const answer = (label) => {
    const key = classify(label, "radio");
    return key && workAnswer(label, key, ["India"]);
  };
  assert.equal(answer("Will you now or in the future require visa sponsorship to work in India?"), "No");
  assert.equal(answer("Do you need sponsorship to work in India?"), "No");
  assert.equal(answer("Are you legally authorized to work in India?"), "Yes");
  assert.equal(answer("Are you authorised to work in India without sponsorship?"), "Yes");
  assert.equal(answer("Can you work in India without requiring visa sponsorship?"), "Yes");
  // Not listed, no country named, or worded so that yes and no could mean either: the candidate answers.
  for (const label of ["Are you authorized to work in the United States?", "Do you require sponsorship?", "Are you authorized to work?",
    "Are you authorized to work in India or do you require sponsorship?", "Are you not authorized to work in India?",
    "What type of work permit do you have for India?", "Does this role in India sponsor visas?"]) {
    assert.equal(answer(label), null, label);
  }
  assert.equal(workAnswer("Are you authorized to work in the USA?", "WORK_AUTHORISATION", ["United States"]), "Yes");
  assert.equal(workAnswer("Are you authorized to work with us?", "WORK_AUTHORISATION", ["United States"]), null);
});

test("a choice is picked only when it says the same", () => {
  assert.equal(chooseOption(["Yes", "No"], "yes"), "Yes");
  assert.equal(chooseOption(["Yes, immediately", "No"], "Yes"), "Yes, immediately");
  assert.equal(chooseOption(["Yes, with help", "Yes, without help", "No"], "Yes"), null);
  assert.equal(chooseOption(["15 days", "30 days", "60 days"], "30 days"), "30 days");
  assert.equal(chooseOption(["Less than 30 days", "More than 30 days"], "30 days"), null);
  assert.equal(chooseOption(["Pune, Maharashtra, India", "Puneeth, India"], "Pune", "LOCATION"), "Pune, Maharashtra, India");
  assert.equal(chooseOption(["Pune, Maharashtra, India", "Pune, Chile"], "Pune", "LOCATION"), null);
  assert.equal(chooseOption(["Not applicable"], "No"), null);
  assert.equal(chooseOption([], ""), null);
});

test("the plan fills what is empty, leaves what is there, and says why for the rest", () => {
  const rows = plan([
    field("Phone", "tel"), field("Email", "email", { value: "old@example.com" }), field("Email address", "email", { value: "ASHA@example.com" }),
    field("Notice period", "select", { options: ["Immediate", "More than a month"] }), field("Earliest start date", "date"),
    field("Why us?", "textarea", { required: true }), field("I agree to the terms", "checkbox"),
    field("Are you willing to relocate?", "radio", { options: ["Yes", "No"] }), field("Years of experience", "number"),
    field("Are you authorized to work in India?", "text"),
  ], data());
  assert.deepEqual(rows.map((row) => row.state), ["ready", "filled", "same", "choose", "open", "open", "private", "ready", "ready", "open"]);
  assert.equal(rows[0].value, "+91 90000 00001");
  assert.equal(rows[0].source, "ANSWERS");
  assert.equal(rows[7].value, "Yes");
});

test("the candidate's own answer to the same question wins, and only for that question", () => {
  const saved = [{ question: "What is your notice period?", answer: "I can join in two weeks" }];
  const rows = plan([field("What is your notice period? *"), field("Notice period")], data({ saved }));
  assert.equal(rows[0].value, "I can join in two weeks");
  assert.equal(rows[0].source, "SAVED");
  assert.equal(rows[1].value, "30 days");
});

test("the CV goes only to a question that asks for one", () => {
  const cv = { filename: "Asha.pdf", size: 10 };
  const states = (label, more) => plan([field(label, "file", more)], data({ cv }))[0].state;
  assert.equal(states("Resume/CV"), "ready");
  assert.equal(states("Resume", { value: "other.pdf" }), "filled");
  assert.equal(states("Cover Letter"), "open");
  assert.equal(states("Resume and cover letter"), "open");
  assert.equal(states("Photo"), "open");
  assert.equal(plan([field("Resume", "file")], data())[0].state, "open");
  // The uploaded file is the default; the one ordered for the job is offered only for a listing Pentalamp knows.
  const job = { id: "j1", title: "T", company: "C", stage: null };
  const files = (more) => plan([field("Resume", "file")], data(more))[0].files?.map((file) => file.jobId);
  assert.deepEqual(files({ cv, job, tailoredCv: true }), [null, "j1"]);
  assert.deepEqual(files({ cv, job, tailoredCv: false }), [null]);
  assert.deepEqual(files({ cv, job: null, tailoredCv: true }), [null]);
  assert.deepEqual(files({ cv: null, job, tailoredCv: true }), ["j1"]);
});

test("only new answers the candidate typed are offered for keeping", () => {
  const typed = (label, value, kind) => field(label, kind, { value });
  const offers = offerToSave([
    typed("Why us?", " I like it "), typed("Phone", "+91 1"), typed("Expected CTC", "8 LPA"), typed("Empty", ""),
    typed("Will you require sponsorship to work in India?", "No", "radio"), typed("Resume", "a.pdf", "file"), typed("Known", "same"),
  ], data({ saved: [{ question: "Known", answer: "same" }] }));
  assert.deepEqual(offers.map((offer) => [offer.question, offer.answer]), [["Why us?", "I like it"], ["Expected CTC", "8 LPA"]]);
});

test("LinkedIn pages are never looked at", () => {
  for (const address of ["https://www.linkedin.com/jobs/view/1", "https://linkedin.com/", "https://in.linkedin.com/in/x", "not an address", ""]) {
    assert.ok(leftAlone(address), address);
  }
  assert.ok(!leftAlone("https://careers.acme.example/jobs/1"));
  assert.ok(!leftAlone("https://notlinkedin.com/"));
});

test("only the three application sites are read, over https", () => {
  assert.equal(formSite("https://job-boards.greenhouse.io/acme/jobs/1"), "Greenhouse");
  assert.equal(formSite("https://job-boards.eu.greenhouse.io/acme/jobs/1"), "Greenhouse");
  assert.equal(formSite("https://jobs.lever.co/acme/1/apply"), "Lever");
  assert.equal(formSite("https://jobs.ashbyhq.com/acme/1/application"), "Ashby");
  for (const address of ["https://www.linkedin.com/jobs", "http://jobs.lever.co/acme/1", "https://jobs.lever.co.evil.example/", "chrome://settings", ""]) {
    assert.equal(formSite(address), null, address);
  }
});
