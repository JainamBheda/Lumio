import assert from "node:assert/strict";
import test from "node:test";
import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import { discoverBoards, generateDraft, saveJob, searchJobs } from "../lib/career-api.ts";

test("job search sends filters with session credentials and no cache", async () => {
  const originalFetch=globalThis.fetch;const calls:Array<{url:string;init?:RequestInit}> = [];
  try {
    globalThis.fetch=(async(input:URL|RequestInfo,init?:RequestInit)=>{calls.push({url:String(input),init});return Response.json([]);}) as typeof fetch;
    await searchJobs({query:"data analyst",location:"Pune",employmentType:"FULL_TIME",workMode:"REMOTE"});
    assert.match(calls[0].url,/\/api\/v1\/jobs\?/);assert.match(calls[0].url,/query=data\+analyst/);assert.match(calls[0].url,/workMode=REMOTE/);
    assert.equal(calls[0].init?.credentials,"include");assert.equal(calls[0].init?.cache,"no-store");
  } finally {globalThis.fetch=originalFetch;}
});

test("saved job writes and Gemini consent use the session CSRF contract",async()=>{
  const originalFetch=globalThis.fetch;const calls:Array<{url:string;init?:RequestInit}> = [];
  try {
    clearCsrfTokenCache();globalThis.fetch=(async(input:URL|RequestInfo,init?:RequestInit)=>{calls.push({url:String(input),init});if(String(input).endsWith("/auth/csrf"))return Response.json({token:"csrf"});if(init?.method==="PUT")return new Response(null,{status:204});return Response.json({id:"draft-1",jobId:"job-1",draftType:"EMAIL",content:"Editable message body.",createdAt:"",updatedAt:""});}) as typeof fetch;
    await saveJob("job-1");
    const saveCall=calls.find(call=>call.url.endsWith("/jobs/job-1/saved"));assert.ok(saveCall);assert.equal(saveCall.init?.method,"PUT");
    assert.equal(new Headers(saveCall.init?.headers).get("X-CSRF-TOKEN"),"csrf");
    await generateDraft("job-1","EMAIL",true,true);
    const draftCall=calls.find(call=>call.url.endsWith("/outreach/drafts"));assert.ok(draftCall);
    assert.equal(JSON.parse(String(draftCall.init?.body)).consent,true);
    assert.equal(new Headers(draftCall.init?.headers).get("X-CSRF-TOKEN"),"csrf");
  } finally {globalThis.fetch=originalFetch;clearCsrfTokenCache();}
});

test("board discovery posts the careers page with the CSRF token", async () => {
  const originalFetch = globalThis.fetch; const calls: Array<{ url: string; init?: RequestInit }> = [];
  try {
    clearCsrfTokenCache();
    globalThis.fetch = (async (input: URL | RequestInfo, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      if (String(input).endsWith("/auth/csrf")) return Response.json({ token: "csrf" });
      return Response.json({ pageUrl: "https://acme.example/careers", candidates: [{ provider: "LEVER", boardId: "acme", postings: 3, error: null }], note: null });
    }) as typeof fetch;
    const result = await discoverBoards("https://acme.example/careers");
    assert.equal(result.candidates[0].postings, 3);
    const call = calls.find((entry) => entry.url.endsWith("/admin/job-sources/discover"));
    assert.ok(call); assert.equal(call.init?.method, "POST");
    assert.equal(new Headers(call.init?.headers).get("X-CSRF-TOKEN"), "csrf");
    assert.deepEqual(JSON.parse(String(call.init?.body)), { careersUrl: "https://acme.example/careers" });
  } finally { globalThis.fetch = originalFetch; clearCsrfTokenCache(); }
});
