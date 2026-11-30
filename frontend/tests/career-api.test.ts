import assert from "node:assert/strict";
import test from "node:test";
import { clearCsrfTokenCache } from "../lib/auth-api.ts";
import { generateDraft, saveJob, searchJobs } from "../lib/career-api.ts";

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
    await generateDraft("job-1","EMAIL",true);
    const draftCall=calls.find(call=>call.url.endsWith("/outreach/drafts"));assert.ok(draftCall);
    assert.equal(JSON.parse(String(draftCall.init?.body)).consentToGemini,true);
    assert.equal(new Headers(draftCall.init?.headers).get("X-CSRF-TOKEN"),"csrf");
  } finally {globalThis.fetch=originalFetch;clearCsrfTokenCache();}
});
