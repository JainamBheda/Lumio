import { cp, mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { chromium, expect, test, type BrowserContext, type Page } from "@playwright/test";

/**
 * Runs the real extension in a real browser against copies of the three application forms. Nothing here reaches the
 * internet or needs the stack: the sites and the API are answered by this file.
 */
const KEY = `plx_${"a".repeat(43)}`;
const GREENHOUSE = "https://job-boards.greenhouse.io/acme/jobs/4970739101";
const LEVER = "https://jobs.lever.co/acme/29f8892c-e0fe-4bb0-a1c1-5c19be4698e9/apply";
const ASHBY = "https://jobs.ashbyhq.com/acme/2bccaba8-4b24-48c1-8c4a-cd97854a5dcd/application";
const CV = "A small CV";

const answers = [
  ["FULL_NAME", "Asha Rao", "PROFILE"], ["FIRST_NAME", "Asha", "PROFILE"], ["LAST_NAME", "Rao", "PROFILE"], ["EMAIL", "asha@mail.example", "ACCOUNT"],
  ["PHONE", "+91 90000 00001", "ANSWERS"], ["LINKEDIN", "https://linkedin.com/in/asha", "CV"], ["LOCATION", "Pune", "PROFILE"],
  ["NOTICE_PERIOD", "30 days", "ANSWERS"], ["EXPECTED_PAY", "₹8 LPA", "ANSWERS"], ["RELOCATE", "Yes", "ANSWERS"], ["CURRENT_COMPANY", "Beta Labs", "CV"],
].map(([key, value, source]) => ({ key, value, source }));

type Call = { method: string; path: string; body: unknown; key: string | undefined };
let context: BrowserContext;
let folder: string;
let popupUrl: string;
let calls: Call[];
let job: { id: string; title: string; company: string; stage: string | null } | null;

test.beforeEach(async () => {
  calls = [];
  job = null;
  folder = await mkdtemp(join(tmpdir(), "pentalamp-extension-"));
  const extension = join(folder, "extension");
  await cp(join(__dirname, "../../extension/src"), extension, { recursive: true });
  // A click on the toolbar icon is what opens a page to the extension, and a test can't click it. The copy under test
  // is given the three sites instead; nothing else differs from the real one.
  const manifest = JSON.parse(await readFile(join(extension, "manifest.json"), "utf8"));
  manifest.host_permissions.push("https://job-boards.greenhouse.io/*", "https://jobs.lever.co/*", "https://jobs.ashbyhq.com/*");
  await writeFile(join(extension, "manifest.json"), JSON.stringify(manifest));

  context = await chromium.launchPersistentContext(join(folder, "profile"), {
    channel: "chromium", headless: true, viewport: { width: 400, height: 900 },
    args: [`--disable-extensions-except=${extension}`, `--load-extension=${extension}`],
  });
  await context.route("https://**/*", async (route) => {
    const site = { [GREENHOUSE]: "greenhouse", [LEVER]: "lever", [ASHBY]: "ashby" }[route.request().url()];
    return site ? route.fulfill({ contentType: "text/html", body: await readFile(join(__dirname, "fixtures", `${site}.html`), "utf8") }) : route.abort();
  });
  await context.route("http://localhost:8080/**", (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname.replace("/api/v1/extension", "");
    const body = request.postData() ? request.postDataJSON() : null;
    const key = request.headers().authorization?.replace("Bearer ", "");
    calls.push({ method: request.method(), path, body, key });
    if (key !== KEY) return route.fulfill({ status: 401, json: { detail: "Sign in." } });
    if (path === "/applied") job = { id: "j1", title: body.title, company: body.company, stage: "APPLIED" };
    const replies: Record<string, unknown> = {
      "/me": { account: "asha@mail.example" }, "/applied": job, "/answers": body,
      "/form": { account: "asha@mail.example", answers, workCountries: ["India"], saved: [], cv: { filename: "Asha CV.pdf", size: CV.length }, job,
        tailoredCv: job !== null },
      "/cv": { filename: new URL(request.url()).searchParams.has("jobId") ? "Asha CV for Acme.pdf" : "Asha CV.pdf", mimeType: "application/pdf", base64: Buffer.from(CV).toString("base64") },
    };
    return route.fulfill({ json: replies[path] });
  });
  popupUrl = await extensionPage("popup.html");
});

test.afterEach(async () => {
  await context?.close();
  await rm(folder, { recursive: true, force: true, maxRetries: 5 });
});

/** The extension has no background page to ask, so its address is read from the browser's own list. */
async function extensionPage(name: string): Promise<string> {
  const page = await context.newPage();
  await page.goto("chrome://extensions");
  const id = await page.evaluate(async () => {
    const api = (globalThis as unknown as { chrome: { developerPrivate: { getExtensionsInfo(): Promise<{ id: string; name: string }[]> } } }).chrome;
    return (await api.developerPrivate.getExtensionsInfo()).find((item) => item.name === "Pentalamp form helper")?.id;
  });
  await page.close();
  if (!id) throw new Error("The extension did not load.");
  return `chrome-extension://${id}/${name}`;
}

/** Opens the form, then the popup for it in a second tab, as if its icon had been clicked there. */
async function open(address: string, connected = true): Promise<{ form: Page; popup: Page }> {
  const form = await context.newPage();
  await form.goto(address);
  const popup = await context.newPage();
  await popup.addInitScript((match) => {
    const { tabs } = (globalThis as unknown as { chrome: { tabs: { query(filter: object): Promise<unknown> } } }).chrome;
    const query = tabs.query.bind(tabs);
    tabs.query = () => query({ url: match });
  }, `${new URL(address).origin}/*`);
  if (connected) {
    await popup.goto(popupUrl);
    await popup.evaluate((key) => (globalThis as unknown as { chrome: { storage: { local: { set(entry: object): Promise<void> } } } }).chrome.storage.local.set({ key }), KEY);
  }
  await popup.goto(popupUrl);
  return { form, popup };
}

const changes = (form: Page) => form.evaluate(() => (globalThis as unknown as { changes: Record<string, string> }).changes);
const submits = (form: Page) => form.evaluate(() => (globalThis as unknown as { submits: number }).submits);
const attached = (form: Page, selector: string) => form.locator(selector).evaluate(async (input: HTMLInputElement) => {
  const file = input.files?.[0];
  return file ? `${file.name} ${file.type} ${await file.text()}` : null;
});

test("connecting needs a key the account accepts, and the key can be taken away", async () => {
  const { popup } = await open(GREENHOUSE, false);
  await popup.getByLabel("Connection key").fill("hello");
  await popup.getByRole("button", { name: "Connect" }).click();
  await expect(popup.getByRole("alert")).toContainText("doesn't look like a connection key");
  expect(calls).toHaveLength(0);
  await popup.getByLabel("Connection key").fill(`plx_${"b".repeat(43)}`);
  await popup.getByRole("button", { name: "Connect" }).click();
  await expect(popup.getByRole("alert")).toContainText("didn't accept this key");
  await popup.getByLabel("Connection key").fill(KEY);
  await popup.getByRole("button", { name: "Connect" }).click();
  await expect(popup.getByRole("heading", { name: /Ready to fill/ })).toBeVisible();
  await popup.getByRole("button", { name: "Disconnect this browser" }).click();
  await popup.reload();
  await expect(popup.getByLabel("Connection key")).toBeVisible();
});

test("a Greenhouse form is filled the way React notices, and never sent", async () => {
  const { form, popup } = await open(GREENHOUSE);
  await expect(popup.getByRole("heading", { name: /Ready to fill/ })).toBeVisible();
  // The form's questions stay in the browser: the server is told only which page this is.
  expect(calls).toEqual([{ method: "POST", path: "/form", body: { pageUrl: GREENHOUSE }, key: KEY }]);
  expect(await changes(form)).toEqual({});
  await expect(popup.getByRole("heading", { name: "Already on the form (1)" })).toBeVisible();
  await expect(popup.getByRole("checkbox", { name: "Email" })).not.toBeChecked();
  await expect(popup.getByText("Yours to answer. Pentalamp never fills or keeps this kind of question.")).toHaveCount(2);
  await popup.screenshot({ path: test.info().outputPath("greenhouse-review.png"), fullPage: true });

  // What they change is what is filled, and what they untick is left out.
  await popup.getByLabel("Answer to First Name").fill("Asha Devi");
  await popup.getByRole("checkbox", { name: "LinkedIn Profile Link" }).uncheck();
  await popup.getByRole("button", { name: /^Fill \d+ answers$/ }).click();
  await expect(popup.getByText(/^Filled \d+ answers\.$/)).toBeVisible({ timeout: 60_000 });
  await popup.screenshot({ path: test.info().outputPath("greenhouse-filled.png"), fullPage: true });

  expect(await changes(form)).toEqual({
    first_name: "Asha Devi", last_name: "Rao", phone: "+91 90000 00001", "candidate-location": "Pune, Maharashtra, India",
    question_2: "30 days", question_3: "Yes", question_4: "No",
  });
  await expect(form.locator("#email")).toHaveValue("typed@example.com");
  await expect(form.locator("#gdpr")).not.toBeChecked();
  expect(await attached(form, "#resume")).toBe(`Asha CV.pdf application/pdf ${CV}`);
  // "₹8 LPA" is none of the form's ranges, so it is theirs to choose and nothing is left typed in the box.
  await expect(popup.getByText("None of the choices says the same. Choose this one on the form.")).toBeVisible();
  await expect(form.locator("#question_5")).toHaveValue("");
  await expect(popup.getByText("You left this one out.")).toHaveCount(1);
  expect(await submits(form)).toBe(0);
});

test("a Lever form is filled, what they type can be kept, and the application tracked once they say it's sent", async () => {
  const { form, popup } = await open(LEVER);
  await popup.getByRole("button", { name: /^Fill \d+ answers$/ }).click();
  await expect(popup.getByText(/^Filled \d+ answers\.$/)).toBeVisible({ timeout: 60_000 });
  await expect(form.locator("[name=name]")).toHaveValue("Asha Rao");
  await expect(form.locator("[name=email]")).toHaveValue("asha@mail.example");
  await expect(form.locator("[name=org]")).toHaveValue("Beta Labs");
  await expect(form.locator("[name='urls[LinkedIn]']")).toHaveValue("https://linkedin.com/in/asha");
  await expect(form.locator("[name=location]")).toHaveValue("Pune, Maharashtra, India");
  await expect(form.locator("#selected-location")).toHaveValue(/Pune/);
  await expect(form.locator("input[type=radio][value=Yes]")).toBeChecked();
  await expect(form.locator("select")).toHaveValue("30 days");
  expect(await attached(form, "#resume-upload-input")).toBe(`Asha CV.pdf application/pdf ${CV}`);
  await expect(form.locator("input[type=checkbox]:checked")).toHaveCount(0);
  expect(await submits(form)).toBe(0);
  expect(calls.map((call) => call.path)).not.toContain("/applied");

  await popup.getByRole("button", { name: "I submitted it: add to my tracker" }).click();
  await expect(popup.getByText("This job is already in your tracker as applied.")).toBeVisible();
  expect(calls.at(-1)).toMatchObject({ path: "/applied", body: { pageUrl: LEVER, title: "Data Analyst", company: "Acme" } });
});

test("an answer typed by hand is kept only when it is ticked, and never a personal one", async () => {
  const { form, popup } = await open(GREENHOUSE);
  await form.locator("#question_6").fill("I like your product");
  await popup.reload();
  const keep = popup.getByRole("checkbox", { name: "Why do you want to work here?" });
  await expect(keep).not.toBeChecked();
  await popup.getByRole("button", { name: "Save ticked answers" }).click();
  expect(calls.map((call) => call.path)).not.toContain("/answers");
  await keep.check();
  await popup.getByRole("button", { name: "Save ticked answers" }).click();
  await expect(popup.getByText("Saved 1 answer.")).toBeVisible();
  expect(calls.at(-1)).toMatchObject({ path: "/answers", body: { question: "Why do you want to work here?", answer: "I like your product" } });
});

test("for a job Pentalamp knows, the CV ordered for it can be attached instead", async () => {
  job = { id: "job-1", title: "Data Analyst", company: "Acme", stage: "SAVED" };
  const { form, popup } = await open(LEVER);
  const cv = popup.getByRole("combobox", { name: "CV for Resume/CV" });
  await expect(cv.locator("option:checked")).toHaveText("Asha CV.pdf");
  await expect(popup.getByRole("link", { name: "Read the CV ordered for this job" })).toHaveAttribute("href", /\/jobs\/job-1#tailored-cv$/);
  await cv.selectOption({ label: "Your confirmed CV, ordered for this job" });
  await popup.getByRole("button", { name: /^Fill \d+ answers$/ }).click();
  await expect(popup.getByText(/^Filled \d+ answers\.$/)).toBeVisible({ timeout: 60_000 });
  expect(await attached(form, "#resume-upload-input")).toBe(`Asha CV for Acme.pdf application/pdf ${CV}`);
  expect(await submits(form)).toBe(0);
});

test("an Ashby form with yes and no buttons is filled", async () => {
  const { form, popup } = await open(ASHBY);
  await popup.getByRole("button", { name: /^Fill \d+ answers$/ }).click();
  await expect(popup.getByText(/^Filled \d+ answers\.$/)).toBeVisible({ timeout: 60_000 });
  expect(await changes(form)).toEqual({
    _systemfield_name: "Asha Rao", _systemfield_email: "asha@mail.example", phone: "+91 90000 00001", relocate: "Yes", sponsor: "No",
    _systemfield_location: "Pune, Maharashtra, India",
  });
  expect(await attached(form, "#_systemfield_resume")).toBe(`Asha CV.pdf application/pdf ${CV}`);
  expect(await submits(form)).toBe(0);
});

test("other sites are told apart, and LinkedIn is not even looked at", async () => {
  /** Opens the popup as if that address were in front, and returns how often it ran code in a page. */
  const at = async (url: string) => {
    const page = await context.newPage();
    await page.addInitScript((address) => {
      const { tabs, scripting } = (globalThis as unknown as { chrome: { tabs: { query: unknown }; scripting: { executeScript: unknown } } }).chrome;
      const state = globalThis as unknown as { ran: number };
      state.ran = 0;
      tabs.query = async () => [{ id: 1, url: address }];
      scripting.executeScript = async () => {
        state.ran++;
        return [{ result: { found: false, embedded: "https://boards.greenhouse.io/embed/job_app?for=acme&token=1", job: { title: "", company: "" }, fields: [] } }];
      };
    }, url);
    await page.goto(popupUrl);
    await page.evaluate((key) => (globalThis as unknown as { chrome: { storage: { local: { set(entry: object): Promise<void> } } } }).chrome.storage.local.set({ key }), KEY);
    await page.goto(popupUrl);
    await expect(page.getByText("Edit your answers")).toBeVisible();
    return page;
  };
  const embedded = await at("https://careers.acme.example/jobs/1");
  await expect(embedded.getByRole("link", { name: "Open the application form" })).toHaveAttribute("href", /^https:\/\/boards\.greenhouse\.io\/embed/);

  const linkedIn = await at("https://www.linkedin.com/jobs/view/1");
  await expect(linkedIn.getByText(/Open an application form on Greenhouse, Lever or Ashby/)).toBeVisible();
  expect(await linkedIn.evaluate(() => (globalThis as unknown as { ran: number }).ran)).toBe(0);
  expect(calls).toHaveLength(0);
});
