import assert from "node:assert/strict";
import test from "node:test";

import {
  downloadTailoredCv, missingText, previewTailoredCv, tailoredCvFilename, unchangedText, type TailoredCvPreview,
} from "../lib/tailored-cv-api.ts";

const preview = (more: Partial<TailoredCvPreview> = {}): TailoredCvPreview => ({
  confirmed: true, jobTitle: "Java Developer", company: "Acme", skillsKnown: true, sections: [],
  cv: { fullName: "Asha Rao", contact: [], matched: [], missing: [], changes: [] }, ...more,
});

test("the preview and the file are asked for with the session, for one listing", async () => {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      return String(input).includes("/file") ? new Response("pdf") : Response.json(preview());
    }) as typeof fetch;
    await previewTailoredCv("a/b");
    assert.equal(await (await downloadTailoredCv("a/b", "PDF")).text(), "pdf");
    assert.match(calls[0].url, /\/api\/v1\/resume\/me\/tailored\?jobId=a%2Fb$/);
    assert.match(calls[1].url, /\/api\/v1\/resume\/me\/tailored\/file\?jobId=a%2Fb&format=PDF$/);
    for (const call of calls) assert.equal(call.init?.credentials, "include");

    globalThis.fetch = (async () => Response.json({ detail: "Use the Word file." }, { status: 409 })) as typeof fetch;
    await assert.rejects(downloadTailoredCv("a", "PDF"), /Use the Word file/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("the file is named after the person, the role and the employer", () => {
  assert.equal(tailoredCvFilename(preview(), "PDF"), "Asha Rao - Java Developer - Acme.pdf");
  assert.equal(tailoredCvFilename(preview({ jobTitle: "SDE/Intern: \"2027\"", company: "आशा\\Labs" }), "DOCX"), "Asha Rao - SDE Intern 2027 - आशा Labs.docx");
  assert.equal(tailoredCvFilename(preview({ cv: null, jobTitle: "", company: "///" }), "PDF"), "CV.pdf");
});

test("an unchanged order is explained, and missing skills are never presented as added", () => {
  assert.match(unchangedText(preview()) ?? "", /already suits/);
  assert.match(unchangedText(preview({ skillsKnown: false })) ?? "", /no skills named/);
  assert.equal(unchangedText(preview({ cv: { ...preview().cv!, changes: ["x"] } })), null);
  assert.equal(missingText([]), null);
  assert.match(missingText(["Kafka"]) ?? "", /asks for Kafka\. Your confirmed CV doesn't mention it, so nothing was added\./);
  assert.match(missingText(Array.from({ length: 14 }, (_, n) => `s${n}`)) ?? "", /s11 and 2 more/);
});
