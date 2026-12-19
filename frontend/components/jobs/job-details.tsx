"use client";
import Link from "next/link"; import { useEffect,useState } from "react";
import { useRouter } from "next/navigation";
import { getJob,getJobAnalysis,companyContacts,submitFeedback,createApplication,saveJob,unsaveJob,type JobDetail,type JobAnalysis,type PublicContact, type Job, reportContact, type CompanyFacts, companySizeText, headquartersText, wikidataUrl } from "@/lib/career-api";
import { CompanyLogo } from "@/components/app/company-logo";
import { ReportListing } from "@/components/jobs/report-listing";
import { TailoredCvCard } from "@/components/jobs/tailored-cv-card";
import { attribution, freshness } from "@/lib/job-search";
import { eligibilityLabel, resultLabel, ruleLabel, scoreLabel } from "@/lib/match-labels";
import { PageHeader } from "@/components/common/page-header"; import { LoadingPanel } from "@/components/common/loading-panel"; import { ErrorState } from "@/components/common/error-state";
import { Button } from "@/components/ui/button"; import { Card,CardContent,CardHeader,CardTitle } from "@/components/ui/card";
export function JobDetails({id}:{id:string}){
 const [value,setValue]=useState<JobDetail|null>(null);const [error,setError]=useState("");const [pending,setPending]=useState(false);const [message,setMessage]=useState("");const router=useRouter();
 const [analysis,setAnalysis]=useState<JobAnalysis|null>(null);const [contacts,setContacts]=useState<PublicContact[]>([]);const [rating,setRating]=useState(5);
 useEffect(()=>{getJob(id).then(async job=>{setValue(job);const [facts,people]=await Promise.all([getJobAnalysis(id),companyContacts(job.job.company)]);setAnalysis(facts);setContacts(people);}).catch(e=>setError(e instanceof Error?e.message:"Couldn't load this job."));},[id]);
 async function toggle(){if(!value)return;setPending(true);try{if(value.job.saved)await unsaveJob(id);else await saveJob(id);setValue({...value,job:{...value.job,saved:!value.job.saved}});}catch(e){setError(e instanceof Error?e.message:"Couldn't save this job.");}finally{setPending(false);}}
 async function applyTrack(){setPending(true);try{await createApplication(id);setMessage("Application added to your tracker.");router.push("/applications");}catch(e){setMessage(e instanceof Error?e.message:"Couldn't add the application.");}finally{setPending(false);}}
 async function giveFeedback(){setPending(true);try{await submitFeedback({category:"MATCH_QUALITY",rating,jobId:id});setMessage("Thanks. Your feedback was recorded.");}catch(e){setMessage(e instanceof Error?e.message:"Couldn't save feedback.");}finally{setPending(false);}}
 if(error)return <ErrorState title="Job unavailable" description={error} retry={<Button asChild variant="outline"><Link href="/jobs">Back to jobs</Link></Button>}/>;
 if(!value)return <LoadingPanel/>;const job=value.job;
  return <div className="space-y-6"><PageHeader eyebrow={job.status==="CLOSED"?"Listing closed":"Job details"} title={job.title} description={`${job.company}${job.location?` · ${job.location}`:""}`} actions={<><Button variant="outline" disabled={pending||job.status==="CLOSED"} onClick={()=>void toggle()}>{job.saved?"Unsave":"Save job"}</Button><Button disabled={pending} onClick={()=>void applyTrack()}>Track application</Button></>}/>
 {message?<p role="status" className="text-sm text-muted-foreground">{message}</p>:null}<div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_18rem]"><div className="space-y-4"><Card><CardHeader><CardTitle>Role description</CardTitle></CardHeader><CardContent>{value.compensation?<p className="mb-3 text-sm font-medium">Pay stated by the employer: {value.compensation}</p>:null}<p className="whitespace-pre-wrap text-sm leading-7">{value.description||"The source did not provide a description."}</p></CardContent></Card><Card><CardHeader><CardTitle>Extracted requirements</CardTitle><p className="text-sm text-muted-foreground">Rule-based extraction · {analysis?.schemaVersion??"loading"}. Review the evidence before relying on a field.</p></CardHeader><CardContent className="space-y-3 text-sm">{analysis?.experience?<p>Experience: {analysis.experience.minimumYears} years{analysis.experience.maximumYears?` to ${analysis.experience.maximumYears} years`:" or more"} · evidence: “{analysis.experience.evidence}”</p>:<p>Experience requirement is not stated clearly.</p>}{analysis?.requiredSkills.length?<p>Required skills: {analysis.requiredSkills.map(f=>`${f.value} (${Math.round(f.confidence*100)}%)`).join(", ")}</p>:<p>No required skills were extracted.</p>}{analysis?.preferredSkills.length?<p>Preferred skills: {analysis.preferredSkills.map(f=>f.value).join(", ")}</p>:null}{analysis?.mentionedSkills.length?<p>Also mentioned: {analysis.mentionedSkills.map(f=>f.value).join(", ")}</p>:null}{analysis?.salary?<p>Salary found in listing: {analysis.salary.value} · “{analysis.salary.evidence}”</p>:<p>Salary is not stated.</p>}</CardContent></Card><TailoredCvCard jobId={id}/><Card><CardHeader><CardTitle>Public hiring contacts</CardTitle><p className="text-sm text-muted-foreground">Only verified, public records with source links appear here. Pentalamp does not guess contact details.</p></CardHeader><CardContent className="space-y-3">{contacts.length===0?<p className="text-sm text-muted-foreground">No verified public contacts are recorded for this company.</p>:contacts.map((contact,index)=><div key={`${contact.sourceUrl}-${index}`} className="rounded-lg border p-3 text-sm"><p className="font-medium">{contact.displayName||contact.role||"Public company contact"}</p>{contact.publicEmail?<p>{contact.publicEmail}</p>:null}{contact.publicProfileUrl?<a className="link-brand" href={contact.publicProfileUrl} target="_blank" rel="noreferrer">Public profile</a>:null}<p className="text-xs text-muted-foreground">Verified {new Date(contact.verifiedAt).toLocaleDateString()} · confidence {Math.round(contact.confidence*100)}%</p>{contact.evidenceNote?<p className="text-xs">{contact.evidenceNote}</p>:null}<a className="text-xs link-brand" href={contact.sourceUrl} target="_blank" rel="noreferrer">Evidence source</a><button type="button" className="ml-3 text-xs text-muted-foreground underline" onClick={()=>void reportContact(contact.id,"REMOVAL").then(()=>setMessage("Report sent. An operator will review this contact.")).catch(()=>setMessage("The report could not be sent."))}>Report or ask to remove</button></div>)}</CardContent></Card><Card><CardHeader><CardTitle>Was this match useful?</CardTitle><p className="text-sm text-muted-foreground">Your rating helps improve the match quality. It is private to Pentalamp’s beta metrics.</p></CardHeader><CardContent className="flex items-center gap-3"><select aria-label="Match quality rating" className="h-9 rounded-lg border border-input bg-card px-3" value={rating} onChange={e=>setRating(Number(e.target.value))}>{[1,2,3,4,5].map(n=><option key={n} value={n}>{n} of 5</option>)}</select><Button variant="outline" disabled={pending} onClick={()=>void giveFeedback()}>Send rating</Button></CardContent></Card></div><div className="space-y-4"><FitOverview job={job}/><EmployerCard job={job} facts={value.company??null}/><Card><CardHeader><CardTitle>Source and freshness</CardTitle></CardHeader><CardContent className="space-y-2 text-sm"><p>{job.source==="USER_SUBMITTED"?"Your own link":attribution(job).credit.replace(/^./,(c)=>c.toUpperCase())}{job.workMode==="UNKNOWN"?"":` · ${job.workMode.toLowerCase()}`}</p><p>{freshness(job).label}</p><a className="link-brand" href={attribution(job).href} target="_blank" rel="noreferrer">{attribution(job).linkLabel}</a><ReportListing jobId={job.id}/><p><a className="link-brand" href={job.applyUrl} target="_blank" rel="noreferrer">Open application page</a></p></CardContent></Card></div></div></div>;
}

/** The employer's own site, and headquarters and size only when Wikidata states them for that site. */
function EmployerCard({ job, facts }: { job: Job; facts: CompanyFacts | null }) {
  const headquarters = headquartersText(facts);
  const size = companySizeText(facts);
  return (
    <Card>
      <CardHeader>
        <div className="flex items-center gap-3">
          <CompanyLogo company={job.company} companyId={job.companyId} hasLogo={job.companyLogo} />
          <CardTitle>{job.company}</CardTitle>
        </div>
      </CardHeader>
      <CardContent className="space-y-2 text-sm">
        {facts?.website ? (
          <p><a className="link-brand" href={facts.website} target="_blank" rel="noreferrer">Employer website</a></p>
        ) : null}
        {headquarters ? <p>Headquarters: {headquarters}</p> : null}
        {size ? <p>Size: {size}</p> : null}
        {facts?.wikidataId && (headquarters || size) ? (
          <p className="text-xs text-muted-foreground">
            Headquarters and size from{" "}
            <a className="underline" href={wikidataUrl(facts.wikidataId)} target="_blank" rel="noreferrer">Wikidata</a>, matched by the employer&apos;s website.
          </p>
        ) : null}
        {!facts?.website && !headquarters && !size ? (
          <p className="text-muted-foreground">Pentalamp has no details about this employer yet.</p>
        ) : null}
      </CardContent>
    </Card>
  );
}

function FitOverview({ job }: { job: Job }) {
  return (
    <Card>
      <CardHeader><CardTitle>Fit overview</CardTitle></CardHeader>
      <CardContent className="space-y-4 text-sm">
        <div>
          <p className="font-medium">{eligibilityLabel(job.eligibility)}</p>
          <ul className="mt-2 space-y-2">
            {job.eligibilityChecks.map((check) => (
              <li key={check.rule}>
                <p>{ruleLabel(check.rule)}: {resultLabel(check.result, check.stated)}</p>
                <p className="text-muted-foreground">{check.reason}</p>
                {check.evidence ? <p className="text-xs text-muted-foreground">Listing says: “{check.evidence}”</p> : null}
              </li>
            ))}
          </ul>
        </div>
        <div className="border-t pt-3">
          <p className="font-medium">Your preferences</p>
          <ul className="mt-1">
            {job.preferenceChecks.map((item) => (
              <li key={item.preference}>{ruleLabel(item.preference)}: {resultLabel(item.result)}</li>
            ))}
          </ul>
          <p className="mt-1 text-xs text-muted-foreground">Preferences never affect eligibility.</p>
        </div>
        <div className="border-t pt-3">
          <p className="font-medium">{scoreLabel(job.compatibilityScore)}</p>
          <p className="text-muted-foreground">{job.compatibilityExplanation}</p>
          {job.compatibilityScore !== null ? (
            <ul className="mt-1">
              {job.scoreBreakdown.map((part) => <li key={part.name}>{part.name}: {part.percent}%</li>)}
            </ul>
          ) : null}
          {job.matchedSkills.length ? <p className="mt-2">Skills you have: {job.matchedSkills.join(", ")}</p> : null}
          {job.missingSkills.length ? <p>Not found in your resume: {job.missingSkills.join(", ")}</p> : null}
          {job.missingData.length ? (
            <details className="mt-2 text-xs text-muted-foreground">
              <summary className="cursor-pointer">What was left out</summary>
              <ul className="mt-1 space-y-1">{job.missingData.map((item) => <li key={item}>{item}</li>)}</ul>
            </details>
          ) : null}
        </div>
      </CardContent>
    </Card>
  );
}
