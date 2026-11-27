import assert from "node:assert/strict";
import test from "node:test";

import {
  DOCX_MIME_TYPE,
  formatFileSize,
  PDF_MIME_TYPE,
  validateResumeFile,
} from "../lib/resume-upload.ts";

test("accepts PDF and DOCX with matching file names and MIME types", () => {
  assert.equal(validateResumeFile({ name: "resume.pdf", type: PDF_MIME_TYPE, size: 100 }), undefined);
  assert.equal(validateResumeFile({ name: "resume.DOCX", type: DOCX_MIME_TYPE, size: 100 }), undefined);
});

test("rejects empty files, oversized files, unsupported extensions, and mismatched MIME types", () => {
  assert.match(validateResumeFile({ name: "resume.pdf", type: PDF_MIME_TYPE, size: 0 }) ?? "", /empty/);
  assert.match(validateResumeFile({ name: "resume.pdf", type: PDF_MIME_TYPE, size: 11 }, 10) ?? "", /smaller than/);
  assert.match(validateResumeFile({ name: "resume.doc", type: "application/msword", size: 100 }) ?? "", /PDF or DOCX/);
  assert.match(validateResumeFile({ name: "resume.pdf", type: DOCX_MIME_TYPE, size: 100 }) ?? "", /matching/);
});

test("formats the displayed size without rounding small files to zero", () => {
  assert.equal(formatFileSize(10), "10 B");
  assert.equal(formatFileSize(1024), "1 KB");
  assert.equal(formatFileSize(10 * 1024 * 1024), "10 MB");
});
