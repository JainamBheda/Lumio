import assert from "node:assert/strict";
import test from "node:test";

import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import {
  applyDelta, appliedJobs, attachCv, batchSummary, cancelSend, closeDraft, confidenceText, cvProblem, cvSummary, draftedEmail, emailOffer,
  failureText, filterCounts, filterFromParam, followUpDue, followUpsFirst, fullText, getDraftedJobs, getSendQueue, getStyles, inFilter, listDrafts, livePreview, mailtoLink, markBounced, markDraftSent,
  markReplied, mergeDrafts, openDraftStream, outreachHref, emailPreview, prepareDrafts, progressText, queueDrafts, queueText, removeDraft, resumeSending, retryDraft, rewriteDraft,
  rewriteLabel, saveDraftText, saveStyle, sendable, sendDrafts, sendSummary, SEND_SKIP_TEXT, setRecipient, SKIP_TEXT, SOURCE_TEXT,
  statusLabel, STYLE_COPY, STYLE_ORDER, upsertDraft, wordCount, writeFollowUp,
  type DraftedJob, type OutreachDraft, type SendQueue,
} from "../lib/outreach-api.ts";
import { beingWritten, createDraftStore, queuedDraft } from "../lib/outreach-store.ts";
import { groupProgress, groupText, nextTip, typedCount, TYPING_MS, WRITING_TIPS, writingSteps } from "../lib/writing-progress.ts";

function draft(overrides: Partial<OutreachDraft> = {}): OutreachDraft {
  return {
    id: "d1", jobId: "j1", jobTitle: "Backend Engineer", company: "Northwind Labs", draftType: "EMAIL", style: "GAP_PROOF",
    status: "READY", group: "READY", subject: "Java for your Backend Engineer role", content: "Hello Northwind Labs team,\n\nHi.",
    footer: "Sent through Lumio. To stop all email sent through Lumio, open https://lumio.example/opt-out?t=o1.a.b",
    recipient: { email: "careers@northwind.example", name: null, role: null, source: "COMPANY_SITE",
      sourceUrl: "https://northwind.example/careers", confidence: 0.8 },
    generator: "TEMPLATE", version: 1, createdAt: "2026-12-07T10:00:00Z", updatedAt: "2026-12-07T10:00:00Z", aiModel: "none",
    promptVersion: "outreach-style-v1", notice: null, errorCode: null, freeRewritesLeft: 3, readyAt: "2026-12-07T10:00:00Z",
    sentAt: null, sentVia: null, bouncedAt: null, attachCv: true, cvFilename: null, followUpTo: null, followUpNumber: null,
    followUpsSent: 0, followUpFrom: null, repliedAt: null, ...overrides,
  };
}

function queue(overrides: Partial<SendQueue> = {}): SendQueue {
  return {
    gmail: "CONNECTED", fromAddress: "asha@mail.example", queued: 0, sentToday: 0, dailyLimit: 20, paused: false,
    pauseCode: null, pauseText: null, nextAt: null, cv: { filename: "Asha Rao CV.pdf", tooLarge: false }, ...overrides,
  };
}

async function capture(run: () => Promise<unknown>) {
  const originalFetch = globalThis.fetch;
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      if (init?.method === "DELETE") return new Response(null, { status: 204 });
      return Response.json({});
    }) as typeof fetch;
    await run();
  } finally {
    globalThis.fetch = originalFetch;
  }
  return calls.filter((call) => !call.url.endsWith("/auth/csrf"));
}

test("every call that changes a draft sends the session and the CSRF token", async () => {
  const calls = await capture(async () => {
    await listDrafts();
    await getStyles();
    await queueDrafts(["j1", "j2"], "THREE_WINS", true, true);
    await saveDraftText("d/1", "Hello", "Subject");
    await setRecipient("d1", "  hiring@acme.example ", "  ");
    await rewriteDraft("d1", null, false, false);
    await retryDraft("d1");
    await markDraftSent("d1");
    await closeDraft("d1");
    await removeDraft("d1");
    await saveStyle("FOUR_LINES");
    await getDraftedJobs();
  });

  assert.match(calls[0].url, /\/api\/v1\/outreach\/drafts$/);
  assert.equal(new Headers(calls[0].init?.headers).get("X-CSRF-TOKEN"), null);
  assert.match(calls[1].url, /\/outreach\/style$/);
  assert.match(calls[2].url, /\/outreach\/batches$/);
  assert.equal(calls[2].init?.body, JSON.stringify({ jobIds: ["j1", "j2"], style: "THREE_WINS", useAi: true, consent: true }));
  assert.match(calls[3].url, /\/outreach\/drafts\/d%2F1$/);
  assert.equal(calls[3].init?.method, "PUT");
  assert.equal(calls[4].init?.body, JSON.stringify({ email: "hiring@acme.example", name: null }));
  assert.match(calls[4].url, /\/drafts\/d1\/recipient$/);
  assert.equal(calls[5].init?.body, JSON.stringify({ style: null, useAi: false, consent: false }));
  assert.match(calls[6].url, /\/retry$/);
  assert.match(calls[7].url, /\/sent$/);
  assert.match(calls[8].url, /\/close$/);
  assert.equal(calls[9].init?.method, "DELETE");
  assert.equal(calls[10].init?.body, JSON.stringify({ style: "FOUR_LINES" }));
  assert.match(calls[11].url, /\/api\/v1\/outreach\/drafted-jobs$/);
  assert.equal(new Headers(calls[11].init?.headers).get("X-CSRF-TOKEN"), null);
  assert.equal(calls[11].init?.credentials, "include");
  for (const call of calls.slice(2, 11)) {
    assert.equal(new Headers(call.init?.headers).get("X-CSRF-TOKEN"), "csrf");
    assert.equal(call.init?.credentials, "include");
  }
});

test("sending, cancelling, resuming and reporting a bounce send the session and the CSRF token", async () => {
  const calls = await capture(async () => {
    await getSendQueue();
    await sendDrafts(["d1", "d2"]);
    await resumeSending();
    await cancelSend("d/1");
    await markBounced("d1");
  });

  assert.match(calls[0].url, /\/api\/v1\/outreach\/sends$/);
  assert.equal(new Headers(calls[0].init?.headers).get("X-CSRF-TOKEN"), null);
  assert.equal(calls[1].init?.method, "POST");
  assert.equal(calls[1].init?.body, JSON.stringify({ draftIds: ["d1", "d2"] }));
  assert.match(calls[2].url, /\/outreach\/sends\/resume$/);
  assert.match(calls[3].url, /\/outreach\/drafts\/d%2F1\/cancel-send$/);
  assert.match(calls[4].url, /\/outreach\/drafts\/d1\/bounced$/);
  for (const call of calls.slice(1)) {
    assert.equal(new Headers(call.init?.headers).get("X-CSRF-TOKEN"), "csrf");
    assert.equal(call.init?.credentials, "include");
  }
});

test("the CV switch, a follow-up and an answer send the session and the CSRF token", async () => {
  const calls = await capture(async () => {
    await attachCv("d/1", false);
    await writeFollowUp("d1");
    await markReplied("d1", true);
  });

  assert.match(calls[0].url, /\/outreach\/drafts\/d%2F1\/cv$/);
  assert.equal(calls[0].init?.method, "PUT");
  assert.equal(calls[0].init?.body, JSON.stringify({ attach: false }));
  assert.match(calls[1].url, /\/outreach\/drafts\/d1\/follow-up$/);
  assert.equal(calls[1].init?.method, "POST");
  assert.match(calls[2].url, /\/outreach\/drafts\/d1\/reply$/);
  assert.equal(calls[2].init?.method, "PUT");
  assert.equal(calls[2].init?.body, JSON.stringify({ replied: true }));
  for (const call of calls) {
    assert.equal(new Headers(call.init?.headers).get("X-CSRF-TOKEN"), "csrf");
    assert.equal(call.init?.credentials, "include");
  }
});

test("an email set to carry the CV says what is in the way, and never goes without it unnoticed", () => {
  const cv = { filename: "Asha Rao CV.pdf", tooLarge: false };
  assert.equal(cvProblem({ attachCv: true }, cv), null);
  assert.equal(cvProblem({ attachCv: false }, null), null);
  assert.match(cvProblem({ attachCv: true }, null) ?? "", /no CV on file/);
  assert.match(cvProblem({ attachCv: true }, { ...cv, tooLarge: true }) ?? "", /over 2\.5 MB/);

  const on = { attachCv: true };
  const off = { attachCv: false };
  assert.equal(cvSummary([on], cv), "Your CV (Asha Rao CV.pdf) goes with this email.");
  assert.equal(cvSummary([on, on], cv), "Your CV (Asha Rao CV.pdf) goes with all 2.");
  assert.equal(cvSummary([on, off, on], cv), "Your CV (Asha Rao CV.pdf) goes with 2 of 3.");
  assert.equal(cvSummary([off], cv), "Your CV isn't attached to this email.");
  assert.equal(cvSummary([off, off], cv), "Your CV isn't attached to any of them.");
  assert.equal(cvSummary([on, on], null), "All 2 are set to carry your CV and will be held back: you have no CV on file.");
  assert.equal(cvSummary([on], { ...cv, tooLarge: true }), "This email is set to carry your CV and will be held back: the file is over 2.5 MB.");
});

test("a sent email is due a follow-up only after its wait, and due ones come first", () => {
  const now = new Date("2026-12-12T10:00:00Z");
  const waiting = draft({ id: "a", status: "SENT", group: "SENT", followUpFrom: "2026-12-12T10:00:01Z" });
  const due = draft({ id: "b", status: "SENT", group: "SENT", followUpFrom: "2026-12-12T09:59:59Z" });
  const none = draft({ id: "c", status: "SENT", group: "SENT" });
  assert.equal(followUpDue(waiting, now), false);
  assert.equal(followUpDue(due, now), true);
  assert.equal(followUpDue(none, now), false);
  assert.deepEqual(followUpsFirst([waiting, none, due], now).map((d) => d.id), ["b", "a", "c"]);
  assert.deepEqual(statusLabel({ status: "SENT", sentVia: "GMAIL", repliedAt: "2026-12-12T10:00:00Z" }), { text: "Answered", tone: "done" });
});

test("only ready styled emails with an address can be sent, and held-back ones say why", () => {
  const all = [draft(), draft({ id: "d2", recipient: null }), draft({ id: "d3", status: "NEEDS_USER", group: "NEEDS_YOU" }),
    draft({ id: "d4", style: null }), draft({ id: "d5", status: "SENDING", group: "IN_PROGRESS" })];
  assert.deepEqual(sendable(all).map((d) => d.id), ["d1"]);

  assert.equal(sendSummary({ queued: ["a", "b"], skipped: [] }), "Sending 2 emails from your Gmail, one at a time.");
  assert.equal(sendSummary({ queued: [], skipped: [{ draftId: "a", reason: "OPTED_OUT" }, { draftId: "b", reason: "RECIPIENT_LIMIT" },
    { draftId: "c", reason: "OPTED_OUT" }] }),
  "No emails were added to your send queue. 3 held back: 2 the address opted out, 1 the address has had enough email this week.");
  for (const text of Object.values(SEND_SKIP_TEXT)) assert.doesNotMatch(text, /verif/i);
});

test("the queue line says when the next email goes, or why sending stopped", () => {
  const now = new Date("2026-12-07T10:00:00");
  assert.equal(queueText(queue(), now), null);
  assert.equal(queueText(queue({ paused: true, pauseText: "Gmail asked Lumio to slow down." }), now), "Gmail asked Lumio to slow down.");
  assert.equal(queueText(queue({ queued: 1, nextAt: "2026-12-07T10:00:30" }), now), "1 email waiting to send. The next one goes out in a moment.");
  assert.match(queueText(queue({ queued: 2, nextAt: "2026-12-07T10:05:00" }), now) ?? "", /^2 emails waiting to send\. The next one goes out around /);
  assert.match(queueText(queue({ queued: 1, sentToday: 20, nextAt: "2026-12-08T09:00:00" }), now) ?? "",
    /You've reached 20 emails in 24 hours; the next one goes out tomorrow at /);
});

test("drafts fall into the six filters and count once each", () => {
  const all = [draft(), draft({ id: "d2", group: "NEEDS_YOU" }), draft({ id: "d3", group: "NEEDS_YOU" }),
    draft({ id: "d4", group: "IN_PROGRESS" }), draft({ id: "d5", group: "CLOSED" }), draft({ id: "d6", group: "SENT" })];

  assert.deepEqual(filterCounts(all), { ALL: 6, READY: 1, NEEDS_YOU: 2, IN_PROGRESS: 1, SENT: 1, CLOSED: 1 });
  assert.equal(all.filter((d) => inFilter(d, "NEEDS_YOU")).length, 2);
  assert.equal(all.filter((d) => inFilter(d, "ALL")).length, 6);
  assert.equal(filterFromParam("SENT"), "SENT");
  assert.equal(filterFromParam("CLOSED"), "CLOSED");
  assert.equal(filterFromParam("nonsense"), "ALL");
  assert.equal(filterFromParam(null), "ALL");
});

test("live changes replace older copies only and keep the newest first", () => {
  const older = draft({ id: "a", updatedAt: "2026-12-07T10:00:00Z" });
  const other = draft({ id: "b", updatedAt: "2026-12-07T10:05:00Z" });
  const newer = draft({ id: "a", status: "SENT", group: "CLOSED", updatedAt: "2026-12-07T10:10:00Z" });

  assert.deepEqual(upsertDraft([other, older], newer).map((d) => `${d.id}:${d.status}`), ["a:SENT", "b:READY"]);
  assert.equal(upsertDraft([newer, other], older)[0].status, "SENT");
  assert.equal(upsertDraft([], older).length, 1);
});

test("a loaded list keeps an email that changed over the live stream while it was on its way", () => {
  const finished = draft({ id: "a", status: "READY", updatedAt: "2026-12-07T10:00:02Z" });
  const stale = draft({ id: "a", status: "FINDING_CONTACT", group: "IN_PROGRESS", updatedAt: "2026-12-07T10:00:01Z" });
  const edited = draft({ id: "b", content: "New text", updatedAt: "2026-12-07T10:00:05Z" });

  const merged = mergeDrafts([finished, draft({ id: "b" }), draft({ id: "removed" })], [stale, edited]);

  assert.deepEqual(merged.map((d) => d.id), ["a", "b"]);
  assert.equal(merged[0].status, "READY");
  assert.equal(merged[1].content, "New text");
  assert.deepEqual(mergeDrafts([], [stale]), [stale]);
});

const inProgress = (id: string, overrides: Partial<OutreachDraft> = {}) =>
  draft({ id, status: "FINDING_CONTACT", group: "IN_PROGRESS", content: "", updatedAt: "2026-12-07T10:00:00Z", ...overrides });

test("an email queued on Apply Jobs is on Outreach at once and gives way to the server's copy", () => {
  const store = createDraftStore();
  let changes = 0;
  const stop = store.subscribe(() => { changes += 1; });
  const queued = queuedDraft("d9", { id: "j9", title: "Data Analyst", company: "Acme Retail" }, "FOUR_LINES");
  assert.equal(queued.style, "FOUR_LINES");

  store.queued([queued]);
  assert.equal(store.getSnapshot().loaded, false);
  assert.equal(store.getSnapshot().drafts[0].jobTitle, "Data Analyst");
  assert.equal(beingWritten(store.getSnapshot().drafts[0]), true);
  assert.equal(statusLabel(queued).text, statusLabel({ status: "QUEUED" }).text);

  // Whatever the browser's clock says, the server's copy is newer.
  store.load([inProgress("d9", { jobTitle: "Senior Data Analyst" }), draft({ id: "old" })]);
  assert.equal(store.getSnapshot().loaded, true);
  assert.deepEqual(store.getSnapshot().drafts.map((d) => d.id), ["d9", "old"]);
  assert.equal(store.getSnapshot().drafts[0].jobTitle, "Senior Data Analyst");
  assert.equal(changes, 2);

  stop();
  store.reset();
  assert.deepEqual(store.getSnapshot().drafts, []);
  assert.equal(store.getSnapshot().loaded, false);
  assert.equal(changes, 2);
});

test("only an email finished or rewritten while the candidate looks on is shown arriving, once", () => {
  const store = createDraftStore();
  store.load([inProgress("a"), draft({ id: "b", updatedAt: "2026-12-07T10:00:00Z" })]);
  assert.deepEqual(store.getSnapshot().arrived, {});

  store.put(draft({ id: "a", updatedAt: "2026-12-07T10:00:05Z" }));
  assert.deepEqual(store.getSnapshot().arrived, { a: "2026-12-07T10:00:05Z" });
  store.shown("a");
  assert.deepEqual(store.getSnapshot().arrived, {});

  // Saving an edit is not an arrival; a rewrite is, whichever of the stream and the response comes first.
  store.put(draft({ id: "b", content: "Edited", updatedAt: "2026-12-07T10:00:06Z" }));
  assert.deepEqual(store.getSnapshot().arrived, {});
  const finished = store.rewriting("b");
  store.put(draft({ id: "b", content: "Rewritten", updatedAt: "2026-12-07T10:00:07Z" }));
  store.put(draft({ id: "b", content: "Rewritten", updatedAt: "2026-12-07T10:00:07Z" }));
  finished();
  assert.deepEqual(store.getSnapshot().arrived, { b: "2026-12-07T10:00:07Z" });
  store.shown("b");
  store.put(draft({ id: "b", content: "Edited again", updatedAt: "2026-12-07T10:00:08Z" }));
  assert.deepEqual(store.getSnapshot().arrived, {});

  // An email that failed has no text to show.
  store.load([inProgress("c")]);
  store.put(draft({ id: "c", status: "FAILED", group: "NEEDS_YOU", content: "", updatedAt: "2026-12-07T10:00:09Z" }));
  assert.deepEqual(store.getSnapshot().arrived, {});
});

test("a group of emails is followed until it is finished, and the next group counts from zero", () => {
  const store = createDraftStore();
  const progress = () => groupProgress(store.getSnapshot().drafts, store.getSnapshot().watched);
  store.load([draft({ id: "old" }), inProgress("a"), inProgress("b", { status: "QUEUED" }), inProgress("c", { status: "QUEUED" })]);
  assert.deepEqual(progress(), { total: 3, done: 0, needYou: 0, percent: 0, current: "Backend Engineer at Northwind Labs" });
  assert.equal(groupText(progress()!), "Writing your emails: 0 of 3 done");
  store.unwatch();
  assert.equal(progress()?.total, 3);

  store.put(draft({ id: "a", updatedAt: "2026-12-07T10:00:05Z" }));
  store.put(draft({ id: "b", status: "NEEDS_USER", group: "NEEDS_YOU", updatedAt: "2026-12-07T10:00:06Z" }));
  assert.equal(groupText(progress()!), "Writing your emails: 2 of 3 done");
  assert.equal(progress()?.percent, 67);
  store.put(draft({ id: "c", updatedAt: "2026-12-07T10:00:07Z" }));
  assert.equal(groupText(progress()!), "3 emails finished: 2 ready, 1 needs you");
  assert.equal(groupText({ ...progress()!, needYou: 0 }), "All 3 emails are ready to read");

  // One more email on its own is not a group; waiting to be sent is not being written.
  store.put(inProgress("d", { updatedAt: "2026-12-07T10:01:00Z" }));
  assert.equal(progress(), null);
  store.put(draft({ id: "d", updatedAt: "2026-12-07T10:01:05Z" }));
  store.put(draft({ id: "a", status: "SENDING", group: "IN_PROGRESS", updatedAt: "2026-12-07T10:02:00Z" }));
  assert.deepEqual(store.getSnapshot().watched, ["d"]);
  store.unwatch();
  assert.deepEqual(store.getSnapshot().watched, []);
});

test("the steps shown are the ones really done, whichever comes first", () => {
  const states = (overrides: Partial<OutreachDraft>, live?: string) =>
    writingSteps({ status: "QUEUED", company: "Acme", content: "", ...overrides }, live).map((step) => step.state);

  assert.deepEqual(states({}), ["waiting", "waiting"]);
  assert.deepEqual(states({ status: "FINDING_CONTACT" }), ["waiting", "active"]);
  assert.deepEqual(states({ status: "FINDING_CONTACT", content: "Hello" }), ["done", "active"]);
  assert.deepEqual(states({ status: "DRAFTING" }), ["active", "done"]);
  assert.deepEqual(states({ status: "DRAFTING" }, "Subject: Hi"), ["active", "done"]);
  assert.match(writingSteps({ status: "FINDING_CONTACT", company: "Acme", content: "" })[1].label, /at Acme$/);
});

test("typing always moves on, never passes the end and never takes longer than its limit", () => {
  for (const total of [1, 40, 900, 8000]) {
    let shown = 0;
    let elapsed = 0;
    while (shown < total) {
      const next = typedCount(shown, total, 16);
      assert.ok(next > shown && next <= total);
      shown = next;
      elapsed += 16;
    }
    assert.ok(elapsed <= TYPING_MS + 16, `${total} characters took ${elapsed} ms`);
  }
  assert.equal(typedCount(50, 20, 16), 20);
  assert.equal(typedCount(0, 100, -5), 1);
  const seen = new Set<number>();
  for (let tip = 0; !seen.has(tip); tip = nextTip(tip)) seen.add(tip);
  assert.equal(seen.size, WRITING_TIPS.length);
});

test("preparing addresses sends the listings with the CSRF token and expects no answer", async () => {
  const calls: { url: string; init?: RequestInit }[] = [];
  const original = globalThis.fetch;
  globalThis.fetch = (async (url: string, init?: RequestInit) => {
    calls.push({ url: String(url), init });
    if (String(url).endsWith("/auth/csrf")) return Response.json({ token: "csrf-1", headerName: "X-CSRF-TOKEN", parameterName: "_csrf" });
    return new Response(null, { status: 202 });
  }) as typeof fetch;
  try {
    clearCsrfTokenCache();
    assert.equal(await prepareDrafts(["j1", "j2"]), undefined);
  } finally {
    globalThis.fetch = original;
    clearCsrfTokenCache();
  }
  const sent = calls.at(-1)!;
  assert.match(sent.url, /\/api\/v1\/outreach\/prepare$/);
  assert.equal(sent.init?.method, "POST");
  assert.equal(new Headers(sent.init?.headers).get("X-CSRF-TOKEN"), "csrf-1");
  assert.deepEqual(JSON.parse(String(sent.init?.body)), { jobIds: ["j1", "j2"] });
});

test("streamed text builds up per draft and starts again on a reset", () => {
  let live = applyDelta({}, { id: "d1", text: "Subject: Hi", reset: false });
  live = applyDelta(live, { id: "d1", text: "\n\nHello", reset: false });
  live = applyDelta(live, { id: "d2", text: "Other", reset: false });
  assert.equal(live.d1, "Subject: Hi\n\nHello");

  live = applyDelta(live, { id: "d1", text: "", reset: true });
  assert.deepEqual(live, { d2: "Other" });
});

test("progress, sources and confidence read in plain words and never call an address verified", () => {
  assert.equal(progressText({ status: "FINDING_CONTACT", company: "Acme" }), "Looking for a published hiring address at Acme…");
  assert.equal(progressText({ status: "DRAFTING", company: "Acme" }), "Writing your email…");
  assert.equal(progressText({ status: "READY", company: "Acme" }), "");
  assert.equal(confidenceText(0.8), "80% confidence (an estimate, not a check that it works)");
  assert.equal(confidenceText(null), null);
  for (const text of Object.values(SOURCE_TEXT)) assert.doesNotMatch(text, /verif/i);
});

test("the style catalogue is complete and in order", () => {
  assert.deepEqual(STYLE_ORDER, Object.keys(STYLE_COPY));
  assert.equal(STYLE_COPY.FOUR_LINES.label, "Four lines");
});

test("an open job offers Auto Apply, saying whether its address is known, and a job with an email opens it", () => {
  const open = { status: "ACTIVE", hasContact: true };
  const drafted = (status: DraftedJob["status"]): DraftedJob => ({ jobId: "j1", draftId: "d1", status });
  assert.deepEqual(emailOffer(open, undefined), { kind: "APPLY", contact: true });
  assert.deepEqual(emailOffer({ status: "ACTIVE", hasContact: false }, undefined), { kind: "APPLY", contact: false });
  assert.equal(emailOffer({ status: "CLOSED", hasContact: true }, undefined), null);
  for (const status of ["QUEUED", "READY", "NEEDS_USER", "SENT", "CLOSED"] as const) {
    assert.deepEqual(emailOffer({ status: "ACTIVE", hasContact: true }, drafted(status)), { kind: "OPEN", draftId: "d1" });
  }
  // A failed email can be drafted again while the listing is open; once it closes, the failed email opens.
  assert.deepEqual(emailOffer(open, drafted("FAILED")), { kind: "APPLY", contact: true });
  assert.deepEqual(emailOffer({ status: "CLOSED", hasContact: false }, drafted("FAILED")), { kind: "OPEN", draftId: "d1" });
  assert.equal(outreachHref("d 1/2"), "/outreach?draft=d%201%2F2");
});

test("jobs with an email in progress, ready or sent count as applied; failed ones don't", () => {
  const entries: DraftedJob[] = [
    { jobId: "j1", draftId: "d1", status: "READY" }, { jobId: "j2", draftId: "d2", status: "FAILED" },
    { jobId: "j3", draftId: "d3", status: "QUEUED" }, { jobId: "j4", draftId: "d4", status: "SENT" },
  ];
  assert.deepEqual([...appliedJobs(entries)], ["j1", "j3", "j4"]);
});

test("a batch from Apply Jobs is summed up with the reasons any were skipped", () => {
  assert.equal(batchSummary({ queued: [{ jobId: "j1", draftId: "d1" }], skipped: [] }), "Drafting 1 email.");
  assert.equal(batchSummary({
    queued: [{ jobId: "j1", draftId: "d1" }, { jobId: "j2", draftId: "d2" }],
    skipped: [{ jobId: "j3", reason: "NO_CREDITS" }, { jobId: "j4", reason: "NO_CREDITS" }, { jobId: "j5", reason: "UNAVAILABLE" }],
  }), "Drafting 2 emails. 3 skipped: no credits left; no longer available.");
  assert.equal(batchSummary({ queued: [], skipped: [{ jobId: "j1", reason: "ALREADY_DRAFTED" }] }),
    "No emails were queued. 1 skipped: already have an email.");
});

test("drafting one job leads to its email, new or existing, and says why when there is none", () => {
  assert.equal(draftedEmail({ queued: [{ jobId: "j1", draftId: "d1" }], skipped: [] }, "j1"), "d1");
  assert.equal(draftedEmail({ queued: [], skipped: [{ jobId: "j1", reason: "ALREADY_DRAFTED", draftId: "d0" }] }, "j1"), "d0");
  assert.throws(() => draftedEmail({ queued: [], skipped: [{ jobId: "j1", reason: "NO_CREDITS" }] }, "j1"),
    { message: SKIP_TEXT.NO_CREDITS });
  assert.throws(() => draftedEmail({ queued: [], skipped: [{ jobId: "j1", reason: "UNAVAILABLE" }] }, "j1"),
    { message: "This listing is no longer available." });
  assert.throws(() => draftedEmail({ queued: [], skipped: [{ jobId: "j1", reason: "ALREADY_DRAFTED", draftId: null }] }, "j1"),
    { message: SKIP_TEXT.ALREADY_DRAFTED });
  assert.throws(() => draftedEmail({ queued: [{ jobId: "other", draftId: "d2" }], skipped: [] }, "j1"),
    { message: "The email couldn't be queued." });
});

test("words are counted the way the server counts them", () => {
  assert.equal(wordCount("I'm a B.Tech student; I cut latency by 40% at Acme & Co."), 12);
  assert.equal(wordCount("- one\n- two"), 2);
  assert.equal(wordCount(""), 0);
});

test("the mail app link carries the subject, the text and Lumio's footer, and needs an address", () => {
  const link = mailtoLink(draft());
  assert.ok(link?.startsWith("mailto:careers@northwind.example?subject=Java%20for%20your%20Backend%20Engineer%20role&body="));
  const body = decodeURIComponent(link!.split("&body=")[1]);
  assert.equal(body, fullText(draft()));
  assert.match(body, /\n\n--\nSent through Lumio\. .*\/opt-out\?t=/);
  assert.equal(mailtoLink(draft({ recipient: null })), null);
  assert.equal(fullText(draft({ footer: null }), "Edited"), "Edited");
});

test("text shown while the model writes leaves out the greeting placeholder and splits off the subject", () => {
  assert.deepEqual(livePreview("Subject: Java for your role\n\n[[GREETING]]\n\nI'm Asha"),
    { subject: "Java for your role", body: "I'm Asha" });
  assert.deepEqual(livePreview("**Subject:** Hi**\n\nBody"), { subject: "Hi", body: "Body" });
  assert.deepEqual(livePreview("Subj"), { subject: null, body: "Subj" });
  assert.deepEqual(livePreview(""), { subject: null, body: "" });
});

test("states, failures and rewrite costs read plainly and always mention the credit", () => {
  assert.equal(statusLabel({ status: "NEEDS_USER" }).text, "Needs you");
  assert.equal(statusLabel({ status: "FINDING_CONTACT" }).tone, "progress");
  assert.equal(statusLabel({ status: "SENT" }).text, "Marked as sent");
  assert.equal(statusLabel({ status: "SENT", sentVia: "GMAIL" }).text, "Sent from Gmail");
  assert.deepEqual(statusLabel({ status: "SENT", sentVia: "GMAIL", bouncedAt: "2026-12-07T10:00:00Z" }), { text: "Bounced", tone: "failed" });
  assert.deepEqual(statusLabel({ status: "SENDING" }), { text: "Waiting to send", tone: "progress" });
  assert.equal(progressText({ status: "SENDING", company: "Acme" }), "Waiting to send from your Gmail…");
  for (const code of ["LISTING_GONE", "TIMED_OUT", "STALLED", null]) assert.match(failureText(code), /Your credit is back/);
  assert.equal(rewriteLabel({ freeRewritesLeft: 3 }), "Rewrite (3 free rewrites left)");
  assert.equal(rewriteLabel({ freeRewritesLeft: 1 }), "Rewrite (1 free rewrite left)");
  assert.equal(rewriteLabel({ freeRewritesLeft: 0 }), "Rewrite (1 credit)");
});

test("the live stream listens with credentials and passes on drafts, text and reconnects", () => {
  const listeners = new Map<string, (event: MessageEvent<string>) => void>();
  let url = "";
  let closed = false;
  const source = {
    onerror: null as ((event: Event) => void) | null,
    addEventListener(type: string, listener: (event: MessageEvent<string>) => void) { listeners.set(type, listener); },
    close() { closed = true; },
  };
  const drafts: OutreachDraft[] = [];
  const deltas: string[] = [];
  const queues: SendQueue[] = [];
  let opens = 0;
  let reconnects = 0;

  const stop = openDraftStream({
    onDraft: (d) => drafts.push(d),
    onDelta: (d) => deltas.push(d.text),
    onQueue: (q) => queues.push(q),
    onOpen: () => { opens += 1; },
    onReconnect: () => { reconnects += 1; },
  }, (address) => { url = address; return source; });

  assert.match(url, /\/api\/v1\/outreach\/stream$/);
  listeners.get("queue")?.({ data: JSON.stringify(queue({ queued: 2 })) } as MessageEvent<string>);
  assert.equal(queues[0]?.queued, 2);
  listeners.get("draft")?.({ data: JSON.stringify(draft()) } as MessageEvent<string>);
  listeners.get("delta")?.({ data: JSON.stringify({ id: "d1", text: "Hel", reset: false }) } as MessageEvent<string>);
  listeners.get("delta")?.({ data: "not json" } as MessageEvent<string>);
  listeners.get("open")?.({ data: "" } as MessageEvent<string>);
  source.onerror?.(new Event("error"));
  listeners.get("open")?.({ data: "" } as MessageEvent<string>);
  stop();

  assert.equal(drafts.length, 1);
  assert.deepEqual(deltas, ["Hel"]);
  assert.equal(opens, 1);
  assert.equal(reconnects, 1);
  assert.equal(closed, true);
});

test("a closed card previews the email without its greeting", () => {
  assert.equal(emailPreview("Hello Acme team,\n\nI'm Asha.\n\nI build APIs."), "I'm Asha. I build APIs.");
  assert.equal(emailPreview("Highlights first.\nThen more."), "Highlights first. Then more.");
  assert.equal(emailPreview(""), "");
  assert.equal(emailPreview("a ".repeat(400)).length, 240);
});
