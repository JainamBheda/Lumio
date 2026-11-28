import assert from "node:assert/strict";
import test from "node:test";

import {
  INITIAL_RESUME_MANAGER_STATE,
  resumeManagerReducer,
} from "../lib/resume-manager-state.ts";
import type { ResumeMetadata } from "../lib/resume-api.ts";

const resume: ResumeMetadata = {
  id: "resume-id",
  originalFilename: "resume.pdf",
  fileExtension: "pdf",
  mimeType: "application/pdf",
  fileSize: 1024,
  uploadStatus: "AVAILABLE",
  storageProvider: "local",
  malwareScanStatus: "NOT_CONFIGURED",
  extractionStatus: "COMPLETED",
  createdAt: "2026-11-27T00:00:00Z",
  updatedAt: "2026-11-27T00:00:00Z",
};

test("loading resolves to a resume or an explicit empty state", () => {
  const loaded = resumeManagerReducer(INITIAL_RESUME_MANAGER_STATE, { type: "loaded", resume });
  assert.equal(loaded.loading, false);
  assert.equal(loaded.resume?.id, resume.id);
  const empty = resumeManagerReducer(INITIAL_RESUME_MANAGER_STATE, { type: "loaded", resume: null });
  assert.equal(empty.loading, false);
  assert.equal(empty.resume, null);
});

test("upload progress clamps to a valid range and errors preserve retry context", () => {
  const started = resumeManagerReducer(INITIAL_RESUME_MANAGER_STATE, { type: "upload-started" });
  assert.equal(started.uploading, true);
  assert.equal(resumeManagerReducer(started, { type: "upload-progress", progress: 130 }).progress, 100);
  const failed = resumeManagerReducer(started, { type: "upload-failed", error: "Please retry." });
  assert.equal(failed.uploading, false);
  assert.equal(failed.error, "Please retry.");
  const retried = resumeManagerReducer(failed, { type: "upload-started" });
  assert.equal(retried.error, null);
  assert.equal(retried.progress, 0);
  const complete = resumeManagerReducer(retried, { type: "upload-complete", resume });
  assert.equal(complete.resume?.id, resume.id);
  assert.equal(complete.progress, 100);
});

test("delete confirmation can be cancelled and success returns to the empty view", () => {
  const saved = resumeManagerReducer(INITIAL_RESUME_MANAGER_STATE, { type: "loaded", resume });
  const prompted = resumeManagerReducer(saved, { type: "delete-prompt", open: true });
  assert.equal(prompted.confirmDelete, true);
  const cancelled = resumeManagerReducer(prompted, { type: "delete-prompt", open: false });
  assert.equal(cancelled.confirmDelete, false);
  const deleted = resumeManagerReducer(prompted, { type: "delete-complete" });
  assert.equal(deleted.resume, null);
  assert.equal(deleted.confirmDelete, false);
});
