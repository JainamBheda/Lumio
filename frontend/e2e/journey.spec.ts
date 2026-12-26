import { expect, test, type Page } from "@playwright/test";

import { textPdf } from "./pdf";

const SHOTS = process.env.E2E_SCREENSHOT_DIR;
const password = "JourneyPass12345";

async function shot(page: Page, name: string) {
  if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage: true });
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
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Create account" }).click();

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
  await expect(page).toHaveURL(/\/jobs$/);
  await shot(page, "03-apply-jobs-new");

  // Resume
  await page.goto("/resume");
  await page.locator('input[type="file"]').setInputFiles({
    name: "resume.pdf",
    mimeType: "application/pdf",
    buffer: textPdf(["Journey Candidate", "Software Engineer", email, "Education", "B.Tech Example Institute 2022 2026", "Skills", "Java, SQL, Git, Javascript",
      "Projects", "Placement Portal", "- Responsible for building a REST API in Java for a placement portal"]),
  });
  const contact = page.getByRole("region", { name: "Contact", exact: true });
  await expect(contact).toContainText("Software Engineer");
  await expect(page.getByRole("img", { name: "Your uploaded resume, page 1 of 1" })).toBeVisible();
  await page.getByRole("button", { name: "Confirm details" }).click();
  await expect(page.getByText("Details confirmed.")).toBeVisible();

  // Correct one card: a value the server would refuse is named, then the right one is saved.
  await contact.getByRole("button", { name: "Edit contact" }).click();
  await contact.getByLabel("GitHub").fill("my page");
  await contact.getByRole("button", { name: "Save" }).click();
  await expect(contact.getByText("Enter a full web address")).toBeVisible();
  await contact.getByLabel("GitHub").fill("github.com/journey");
  await contact.getByRole("button", { name: "Save" }).click();
  await expect(contact.getByText("https://github.com/journey")).toBeVisible();

  // Enhance: accept one fix and skip the other.
  await page.getByRole("button", { name: "Enhance", exact: true }).click();
  await expect(page.getByText("Built a REST API in Java for a placement portal", { exact: true })).toBeVisible();
  await shot(page, "04-resume-enhance");
  await page.getByRole("dialog").getByRole("checkbox").last().click();
  await page.getByRole("button", { name: "Apply 1 change" }).click();
  await expect(page.getByRole("region", { name: "Projects" })).toContainText("Built a REST API in Java");
  await expect(page.getByRole("region", { name: "Skills", exact: true })).toContainText("Javascript");

  // Design and download.
  await expect(page.getByRole("img", { name: "Your designed resume, page 1 of 1" })).toBeVisible();
  await page.getByRole("button", { name: "Design", exact: true }).click();
  await page.getByRole("menuitemradio", { name: /Centered/ }).click();
  await expect(page.getByRole("img", { name: "Your designed resume, page 1 of 1" })).toBeVisible();
  await page.getByRole("button", { name: "Download", exact: true }).click();
  const saved = page.waitForEvent("download");
  await page.getByRole("menuitem", { name: "Designed PDF" }).click();
  expect((await saved).suggestedFilename()).toBe("Journey Candidate - CV.pdf");
  await expect(page.getByText("Structure and readability")).toBeVisible();
  await shot(page, "05-resume-readiness");

  // Jobs: import one, search, open, save, track
  await page.goto("/jobs/search");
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

  await page.goto("/settings#account");
  // While the page streams in, a hidden copy of its content exists for a moment outside the main area.
  await expect(page.locator("#main-content").getByText("Your data")).toBeVisible();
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
