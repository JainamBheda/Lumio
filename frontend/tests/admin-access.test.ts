import assert from "node:assert/strict";
import test from "node:test";

import { isAdminPath, resolveAdminAccess, visibleSections } from "../lib/admin-access.ts";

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
