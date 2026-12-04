import { expect, test, type Page } from "@playwright/test";

import { textPdf } from "./pdf";

const MAILPIT = process.env.E2E_MAILPIT_URL ?? "http://localhost:8025";
const SHOTS = process.env.E2E_SCREENSHOT_DIR;
const password = "JourneyPass12345";

async function shot(page: Page, name: string) {
  if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage: true });
}

/** Reads the one-time token from the local mail catcher. */
async function verificationToken(page: Page, email: string): Promise<string> {
  let token = "";
  await expect.poll(async () => {
    const list = await (await page.request.get(`${MAILPIT}/api/v1/search?query=to:${encodeURIComponent(email)}`)).json();
    if (!list.messages?.length) return "";
    const message = await (await page.request.get(`${MAILPIT}/api/v1/message/${list.messages[0].ID}`)).json();
    token = /token=([\w-]+)/.exec(message.Text)?.[1] ?? "";
    return token;
  }).not.toBe("");
  return token;
}

async function noSidewaysScroll(page: Page, where: string) {
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
  expect(overflow, `${where} scrolls sideways`).toBeLessThanOrEqual(1);
}

test("a candidate can go from sign-up to a tracked application and a draft", async ({ page }) => {
  const email = `journey-${Date.now()}@example.com`;
  const problems: string[] = [];
  page.on("pageerror", (error) => problems.push(error.message));
  page.on("dialog", (dialog) => void dialog.accept());

  await page.goto("/");
  await shot(page, "01-landing");

  await page.goto("/register");
  await page.getByLabel("Email address").fill(email);
  await page.getByLabel("Password").fill(password);
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(page.getByText("check your inbox")).toBeVisible();

  const token = await verificationToken(page, email);
  await page.goto(`/verify-email?token=${token}`);
  await page.getByLabel("Password").fill(password);
  await page.getByRole("button", { name: "Verify email" }).click();
  await expect(page.getByText("Your email is verified")).toBeVisible();

  await page.goto("/login");
  await page.getByLabel("Email address").fill(email);
  await page.getByLabel("Password").fill(password);
  await page.getByRole("button", { name: "Sign in" }).click();

  // Onboarding
  await expect(page).toHaveURL(/onboarding/);
  await page.getByLabel("Name").fill("Journey Candidate");
  await page.getByLabel("Graduation year").fill("2026");
  await page.getByLabel("Degree").fill("B.Tech");
  await page.getByLabel("Field of study").fill("Computer Science");
  await shot(page, "02-onboarding");
  await page.getByRole("button", { name: "Continue" }).click();
  await page.getByLabel("Target roles").fill("Java Developer");
  await page.getByText("Full-time", { exact: true }).click();
  await page.getByLabel("Experience band").selectOption("ENTRY");
  await page.getByText("On-site", { exact: true }).click();
  await page.getByRole("button", { name: "Continue" }).click();
  await page.getByRole("button", { name: "Finish profile" }).click();
  await expect(page).toHaveURL(/dashboard/);
  await shot(page, "03-dashboard-new");

  // Resume
  await page.goto("/resume");
  await page.locator('input[type="file"]').setInputFiles({
    name: "resume.pdf",
    mimeType: "application/pdf",
    buffer: textPdf(["Journey Candidate", email, "Education", "B.Tech Example Institute 2022 2026", "Skills", "Java, SQL, Git",
      "Projects", "Placement Portal", "- Built a REST API in Java for a placement portal"]),
  });
  await page.getByRole("button", { name: "Upload resume" }).click();
  await page.getByRole("link", { name: "Review extracted details" }).click();
  await page.getByRole("button", { name: "Confirm reviewed details" }).click();
  await expect(page.getByText("Details confirmed").first()).toBeVisible();
  await shot(page, "04-resume-review");
  await page.goto("/resume");
  await expect(page.getByText("Structure and readability")).toBeVisible();
  await shot(page, "05-resume-readiness");

  // Jobs: import one, search, open, save, track
  await page.goto("/jobs");
  await page.getByText("Add a job you found elsewhere").click();
  await page.getByLabel("Public job listing URL").fill("https://careers.example/jobs/journey");
  await page.getByLabel("Job title").fill("Java Developer");
  await page.getByLabel("Company name").fill("Journey Labs");
  await page.getByLabel("Job location").fill("Pune");
  await page.getByLabel("Job description").fill("Freshers welcome. Java and SQL required. 2026 batch.");
  await page.getByRole("button", { name: "Add job" }).click();
  await page.getByLabel("Search roles, skills or companies").fill("java");
  await expect(page.getByRole("link", { name: "Java Developer" })).toBeVisible();
  await expect(page.getByText("1 job", { exact: true })).toBeVisible();
  await shot(page, "06-jobs");
  await page.getByRole("button", { name: "Save Java Developer" }).click();
  await page.getByRole("link", { name: "Java Developer" }).click();
  await expect(page.getByText("Fit overview")).toBeVisible();
  await shot(page, "07-job-detail");
  await page.getByRole("button", { name: "Track application" }).click();

  // Application stage
  await expect(page).toHaveURL(/applications/);
  await page.getByLabel("Stage for Java Developer").selectOption("APPLIED");
  await expect(page.getByRole("button", { name: "Undo last change" })).toBeVisible();
  await shot(page, "08-applications");

  // Draft (AI is off, so a template)
  await page.goto("/outreach");
  await page.getByLabel("Job").selectOption({ index: 1 });
  await page.getByRole("button", { name: "Create draft" }).click();
  await expect(page.getByLabel("Draft text")).toContainText("Journey Labs");
  await shot(page, "09-outreach");

  await page.goto("/settings");
  await expect(page.getByText("Your data")).toBeVisible();
  await shot(page, "10-settings");

  // Phone-width smoke test of the main screens.
  await page.setViewportSize({ width: 390, height: 844 });
  for (const path of ["/dashboard", "/jobs", "/applications", "/resume", "/outreach", "/settings"]) {
    await page.goto(path);
    await expect(page.locator("main h1").first()).toBeVisible();
    await page.waitForLoadState("networkidle");
    await shot(page, `mobile${path.replace("/", "-")}`);
    await noSidewaysScroll(page, path);
  }
  await page.setViewportSize({ width: 1280, height: 800 });

  await page.goto("/dashboard");
  await page.getByRole("button", { name: "Log out" }).click();
  await expect(page).toHaveURL(/login/);
  expect(problems).toEqual([]);
});
