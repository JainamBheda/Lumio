import assert from "node:assert/strict";
import test from "node:test";

import { isAdminPath, resolveAdminAccess, visibleSections } from "../lib/admin-access.ts";
import { sharedSession, type Session } from "../lib/auth-api.ts";

const sections = [{ href: "/dashboard" }, { href: "/jobs" }, { href: "/admin" }] as const;

test("only a session the backend marks as admin is an administrator", async () => {
  assert.equal(await resolveAdminAccess(async () => ({ authenticated: true, email: "ops@example.com", admin: true })), "admin");
  assert.equal(await resolveAdminAccess(async () => ({ authenticated: true, email: "student@example.com", admin: false })), "denied");
  assert.equal(await resolveAdminAccess(async () => ({ authenticated: true, email: "student@example.com" })), "denied");
});

test("a failed session check never grants admin", async () => {
  assert.equal(await resolveAdminAccess(async () => { throw new Error("Sign in to continue."); }), "denied");
});

test("the admin section is listed only for administrators", () => {
  assert.deepEqual(visibleSections(sections, false).map((section) => section.href), ["/dashboard", "/jobs"]);
  assert.deepEqual(visibleSections(sections, true).map((section) => section.href), ["/dashboard", "/jobs", "/admin"]);
});

test("admin paths are recognised, including nested ones", () => {
  assert.ok(isAdminPath("/admin"));
  assert.ok(isAdminPath("/admin/sources"));
  assert.ok(!isAdminPath("/administrator"));
  assert.ok(!isAdminPath(null));
});

test("callers asking for the session together share one request, and later callers ask again", async () => {
  let loads = 0;
  let release: (session: Session) => void = () => undefined;
  const load = () => { loads += 1; return new Promise<Session>((resolve) => { release = resolve; }); };

  const first = sharedSession(load);
  const second = sharedSession(load);
  assert.equal(loads, 1);
  release({ authenticated: true, email: "first@example.com", admin: true });
  assert.equal((await first).email, "first@example.com");
  assert.equal((await second).email, "first@example.com");

  const later = sharedSession(load);
  assert.equal(loads, 2, "nothing is kept once the request settles");
  release({ authenticated: true, email: "second@example.com" });
  assert.equal((await later).admin, undefined);

  const failing = sharedSession(() => Promise.reject(new Error("Sign in to continue.")));
  await assert.rejects(failing, { message: "Sign in to continue." });
  const retried = sharedSession(async () => ({ authenticated: true, email: "third@example.com" }));
  assert.equal((await retried).email, "third@example.com", "a failure is not kept either");
});
