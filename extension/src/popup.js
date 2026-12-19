import { APP_ORIGIN } from "./config.js";
import { call } from "./api.js";
import { chooseOption, formSite, leftAlone, offerToSave, plan } from "./match.js";

/**
 * The whole helper happens here, while the popup is open: it reads the form the candidate is looking at, shows what it
 * would fill and where each answer comes from, fills only what they leave ticked, and stops. They submit the form.
 */

const view = document.getElementById("view");
const KEY = /^plx_[A-Za-z0-9_-]{43}$/;
const SOURCES = {
  ANSWERS: "From your saved answers", SAVED: "You saved this answer", CV: "From your confirmed CV",
  PROFILE: "From your profile", ACCOUNT: "Your account's address", CV_FILE: "Your CV",
};

/** Builds elements with text only, so nothing read from a page can become markup. */
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [name, value] of Object.entries(props)) {
    if (value === undefined || value === null || value === false) continue;
    if (name in node && name !== "list") node[name] = value;
    else node.setAttribute(name, value === true ? "" : value);
  }
  node.append(...children.flat().filter((child) => child !== null && child !== undefined && child !== false));
  return node;
}

function show(...nodes) {
  view.replaceChildren(...nodes.filter(Boolean));
  window.scrollTo(0, 0);
}
const note = (text, kind = "muted") => el("p", { className: kind, role: kind === "error" ? "alert" : undefined }, text);
const link = (text, path) => el("a", { href: `${APP_ORIGIN}${path}`, target: "_blank", rel: "noreferrer" }, text);
const button = (text, onclick, props = {}) => el("button", { type: "button", onclick, ...props }, text);

async function start() {
  // Pages and the code this extension runs in them can't read the key.
  await chrome.storage.local.setAccessLevel?.({ accessLevel: "TRUSTED_CONTEXTS" });
  const { key } = await chrome.storage.local.get("key");
  if (!key) return connect();
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  const site = formSite(tab?.url ?? "");
  let form = { found: false, embedded: null, job: { title: "", company: "" }, fields: [] };
  try {
    if (tab?.id && !leftAlone(tab.url ?? "")) form = await inPage(tab.id, "read");
  } catch {
    // Browser pages and the Web Store can't be read.
  }
  if (!site) {
    return show(
      form.embedded
        ? el("div", {}, note("This form sits inside another site's page. Open it on its own to fill it."),
          el("p", {}, el("a", { href: form.embedded, target: "_blank", rel: "noreferrer" }, "Open the application form")))
        : note("Open an application form on Greenhouse, Lever or Ashby, then click the Pentalamp icon again."),
      footer());
  }
  let data;
  try {
    data = await call(key, "/form", { pageUrl: tab.url });
  } catch (problem) {
    if (problem.status === 401) {
      await chrome.storage.local.remove("key");
      return connect(problem.message);
    }
    return show(note(problem.message, "error"), button("Try again", () => void start()), footer());
  }
  document.getElementById("account").textContent = data.account;
  const context = { key, tab, site, data, form, results: new Map() };
  if (form.found && form.fields.length) return review(context);
  show(note("There's no application form on this page. If the job page has an Apply button, open that first."), tracker(context), footer());
}

async function inPage(tabId, name, ...args) {
  const target = { tabId };
  await chrome.scripting.executeScript({ target, files: ["page.js"] });
  const [{ result }] = await chrome.scripting.executeScript({
    target, args: [name, args], func: (method, values) => globalThis.__pentalampForm[method](...values),
  });
  return result;
}

function connect(message) {
  document.getElementById("account").textContent = "";
  const field = el("input", { type: "password", id: "key", autocomplete: "off", spellcheck: false, required: true, placeholder: "plx_…" });
  const problem = el("p", { className: "error", role: "alert" }, message ?? "");
  const submit = el("button", { type: "submit", className: "primary" }, "Connect");
  show(el("form", {
    onsubmit: async (event) => {
      event.preventDefault();
      const key = field.value.trim();
      if (!KEY.test(key)) {
        problem.textContent = "That doesn't look like a connection key. Copy it again from Pentalamp.";
        return;
      }
      submit.disabled = true;
      try {
        await call(key, "/me");
        await chrome.storage.local.set({ key });
        await start();
      } catch (failure) {
        problem.textContent = failure.status === 401 ? "Pentalamp didn't accept this key. Create a new one and paste it here." : failure.message;
        submit.disabled = false;
      }
    },
  },
  note("Connect this browser to your Pentalamp account."),
  el("p", { className: "muted" }, "Create a key under ", link("Settings, Browser extension", "/settings#extension"), " and paste it here."),
  el("label", { className: "stacked", htmlFor: "key" }, "Connection key", field), problem, submit));
  field.focus();
}

function review(context) {
  const rows = plan(context.form.fields, context.data);
  const pick = (...states) => rows.filter((row) => states.includes(row.state));
  const ready = pick("ready");
  const filled = pick("filled");
  const theirs = pick("open", "choose", "private");
  const chosen = new Map();

  const submit = button("", () => void fillChosen(context, rows, chosen, submit), { className: "primary" });
  const count = () => {
    const n = [...chosen.values()].filter((entry) => entry.box.checked).length;
    submit.textContent = n === 1 ? "Fill 1 answer" : `Fill ${n} answers`;
    submit.disabled = n === 0;
  };
  const item = (row, checked) => {
    const box = el("input", { type: "checkbox", checked, id: `use-${row.id}`, onchange: count });
    const fixed = ["file", "select", "radio", "yesno"].includes(row.kind);
    const file = row.files?.length > 1 ? el("select", { "aria-label": `CV for ${row.label}` },
      row.files.map((option, index) => el("option", { value: String(index) }, option.name))) : null;
    const input = fixed ? null : el(row.value.length > 60 ? "textarea" : "input", {
      value: row.value, rows: row.value.length > 60 ? 4 : undefined, type: row.value.length > 60 ? undefined : "text", "aria-label": `Answer to ${row.label}`,
    });
    chosen.set(row.id, { box, value: () => row.files ? row.files[Number(file?.value ?? 0)].jobId : input ? input.value.trim() : row.value });
    return el("li", {},
      el("label", { className: "question", htmlFor: box.id }, box, row.label),
      el("div", { className: "answer" },
        file ?? input ?? el("span", {}, row.value),
        row.files?.some((option) => option.jobId) ? el("p", { className: "small" },
          link("Read the CV ordered for this job", `/jobs/${encodeURIComponent(context.data.job.id)}#tailored-cv`), " before you use it.") : null,
        el("p", { className: "muted small" }, SOURCES[row.source] ?? "",
          row.state === "filled" ? `. The form now says “${shorten(row.current)}”` : "",
          row.kind === "file" ? ". The site may read the file as soon as it's attached" : "")));
  };

  show(
    el("section", {},
      el("h2", {}, ready.length ? `Ready to fill (${ready.length})` : "Nothing new to fill"),
      ready.length ? el("ul", {}, ready.map((row) => item(row, true))) : note("Pentalamp has no answer for the questions still empty on this form.")),
    filled.length ? el("section", {}, el("h2", {}, `Already on the form (${filled.length})`),
      note("Left as they are. Tick one to replace it.", "muted small"), el("ul", {}, filled.map((row) => item(row, false)))) : null,
    ready.length || filled.length ? el("div", { className: "actions" }, submit,
      note(`Pentalamp never submits the form. You check it and send it.${context.site === "Ashby" ? " Ashby may keep each answer as soon as it's filled in." : ""}`, "muted small")) : null,
    theirs.length ? el("section", {}, el("h2", {}, `For you to answer (${theirs.length})`),
      el("ul", {}, theirs.map((row) => forThem(context, row)))) : null,
    saving(context), tracker(context), footer());
  count();
}

const shorten = (text) => text.length > 60 ? `${text.slice(0, 60)}…` : text;

function forThem(context, row, reason) {
  const why = reason ?? row.note ?? (row.state === "private" ? "Yours to answer. Pentalamp never fills or keeps this kind of question."
    : row.state === "choose" ? `Your answer is “${shorten(row.value)}”. None of the choices says the same.`
      : row.state === "ready" ? "You left this one out."
      : row.current ? "You answered this." : row.required ? "Required. No saved answer." : "No saved answer.");
  return el("li", {}, el("div", { className: "row" }, el("span", {}, row.label || "Question without a label"),
    button("Show", () => void inPage(context.tab.id, "show", row.id), { className: "link", "aria-label": `Show “${row.label}” on the form` })),
  el("p", { className: "muted small" }, why));
}

async function fillChosen(context, rows, chosen, submit) {
  submit.disabled = true;
  const problems = [];
  let done = 0;
  const work = rows.filter((row) => chosen.get(row.id)?.box.checked);
  for (const [index, row] of work.entries()) {
    submit.textContent = `Filling ${index + 1} of ${work.length}…`;
    let result;
    try {
      result = await fillOne(context, row, chosen.get(row.id).value());
    } catch (problem) {
      result = { ok: false, reason: problem.status ? problem.message : "The form can't be reached any more. Reload the page and try again." };
    }
    if (result.ok) done++;
    if (!result.ok || result.reason) problems.push({ row, reason: result.reason });
  }
  context.form = await inPage(context.tab.id, "read").catch(() => context.form);
  const left = plan(context.form.fields, context.data).filter((row) => !row.current && row.kind !== "file" && !problems.some((entry) => entry.row.label === row.label));
  show(
    el("section", {}, note(done === 1 ? "Filled 1 answer." : `Filled ${done} answers.`, done ? "good" : "muted"),
      note("Read the form over, answer the rest, and submit it yourself.")),
    problems.length ? el("section", {}, el("h2", {}, "Check these on the form"), el("ul", {}, problems.map((entry) => forThem(context, match(context, entry.row), entry.reason)))) : null,
    left.length ? el("section", {}, el("h2", {}, `Still empty (${left.length})`), el("ul", {}, left.map((row) => forThem(context, row)))) : null,
    tracker(context), button("Read the form again", () => void start()), footer());
}

/** Reading the form again gives its questions new ids; the same question is found by its wording. */
const match = (context, row) => ({ ...row, id: context.form.fields.find((field) => field.label === row.label && field.kind === row.kind)?.id ?? row.id });

async function fillOne(context, row, value) {
  const tabId = context.tab.id;
  // For a file the value is the listing its CV was ordered for, or null for the uploaded one.
  if (row.kind === "file") return inPage(tabId, "attach", row.id, await call(context.key, value ? `/cv?jobId=${encodeURIComponent(value)}` : "/cv"));
  if (!value) return { ok: false, reason: "The answer was empty, so nothing was filled." };
  if (row.kind !== "combobox") return inPage(tabId, "fill", row.id, value);
  const options = await inPage(tabId, "suggestions", row.id, value);
  return inPage(tabId, "pick", row.id, chooseOption(options, value, row.answerKey));
}

/** Answers typed on the form by hand. Nothing is ticked: each one is kept only if the candidate asks. */
function saving(context) {
  const offers = offerToSave(context.form.fields, context.data);
  if (!offers.length) return null;
  const status = el("p", { role: "status", className: "muted small" });
  const boxes = offers.map((offer) => ({ offer, box: el("input", { type: "checkbox", id: `keep-${offer.id}` }) }));
  const save = button("Save ticked answers", async () => {
    const picked = boxes.filter((entry) => entry.box.checked && !entry.box.disabled);
    if (!picked.length) {
      status.textContent = "Tick the answers you want to keep.";
      return;
    }
    save.disabled = true;
    let kept = 0;
    let problem = "";
    for (const { offer, box } of picked) {
      try {
        await call(context.key, "/answers", { question: offer.question, answer: offer.answer });
        box.disabled = true;
        kept++;
      } catch (failure) {
        problem = ` ${failure.message}`;
      }
    }
    save.disabled = false;
    status.textContent = `${kept === 1 ? "Saved 1 answer." : `Saved ${kept} answers.`}${problem}`;
  });
  return el("section", {}, el("h2", {}, "Save for next time?"),
    note("Answers you typed here. Pentalamp keeps only the ones you tick.", "muted small"),
    el("ul", {}, boxes.map(({ offer, box }) => el("li", {}, el("label", { className: "question", htmlFor: box.id }, box, offer.question),
      el("p", { className: "answer muted" }, shorten(offer.answer))))),
    el("div", { className: "actions" }, save, status));
}

const APPLIED = new Set(["APPLIED", "ASSESSMENT", "INTERVIEW", "OFFER", "REJECTED", "WITHDRAWN", "CLOSED_NO_RESPONSE"]);

/** Records the application in the candidate's tracker, after they say they sent it. */
function tracker(context) {
  const known = context.data.job;
  if (known && APPLIED.has(known.stage)) {
    return el("section", {}, note("This job is already in your tracker as applied.", "good"), el("p", {}, link("Open your applications", "/applications")));
  }
  const title = el("input", { type: "text", id: "job-title", maxLength: 200, required: true, value: known?.title ?? context.form.job.title });
  const company = el("input", { type: "text", id: "job-company", maxLength: 180, required: true, value: known?.company ?? context.form.job.company });
  const status = el("p", { role: "status", className: "small" });
  const submit = el("button", { type: "submit" }, "I submitted it: add to my tracker");
  const section = el("section", {}, el("h2", {}, "Sent your application?"), el("form", {
    onsubmit: async (event) => {
      event.preventDefault();
      submit.disabled = true;
      try {
        context.data.job = await call(context.key, "/applied", { pageUrl: context.tab.url, title: title.value.trim(), company: company.value.trim() });
        section.replaceWith(tracker(context));
      } catch (failure) {
        status.className = "small error";
        status.textContent = failure.message;
        submit.disabled = false;
      }
    },
  }, known ? el("p", {}, `${known.title} at ${known.company}`) : [
    el("label", { className: "stacked", htmlFor: "job-title" }, "Job title", title),
    el("label", { className: "stacked", htmlFor: "job-company" }, "Company", company)], submit, status));
  return section;
}

function footer() {
  return el("footer", { className: "actions small" },
    link("Edit your answers", "/settings#application-answers"),
    button("Disconnect this browser", async () => {
      await chrome.storage.local.remove("key");
      connect("This browser no longer has your key. To end the key itself, remove it in Pentalamp's settings.");
    }, { className: "link" }));
}

start().catch(() => show(note("Something went wrong. Close this and click the icon again.", "error")));
