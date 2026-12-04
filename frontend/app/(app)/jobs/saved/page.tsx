"use client";
import { freshness } from "@/lib/job-search";
import Link from "next/link"; import { useEffect,useState } from "react";
import { savedJobs,unsaveJob,type Job } from "@/lib/career-api";
import { PageHeader } from "@/components/common/page-header"; import { LoadingPanel } from "@/components/common/loading-panel"; import { ErrorState } from "@/components/common/error-state";
import { Button } from "@/components/ui/button"; import { Card,CardContent,CardDescription,CardHeader,CardTitle } from "@/components/ui/card";
export default function SavedJobsPage(){const [items,setItems]=useState<Job[]>([]);const [loading,setLoading]=useState(true);const [error,setError]=useState("");
 useEffect(()=>{const timer=setTimeout(()=>{savedJobs().then(setItems).catch(e=>setError(e instanceof Error?e.message:"Couldn't load saved jobs.")).finally(()=>setLoading(false));},0);return()=>clearTimeout(timer);},[]);
 async function remove(job:Job){try{await unsaveJob(job.id);setItems(curr=>curr.filter(i=>i.id!==job.id));}catch(e){setError(e instanceof Error?e.message:"Couldn't remove saved job.");}}
 return <div className="space-y-6"><PageHeader eyebrow="Your shortlist" title="Saved jobs" description="Roles you saved for later. Open the original listing to confirm details before applying." actions={<Button asChild variant="outline"><Link href="/jobs">Browse jobs</Link></Button>}/>{error?<ErrorState title="Saved jobs could not be loaded" description={error}/>:null}{loading?<LoadingPanel/>:items.length===0?<Card><CardHeader><CardTitle>No saved jobs</CardTitle><CardDescription>Save a role from job discovery and it will appear here.</CardDescription></CardHeader></Card>:<section className="grid gap-4">{items.map(job=><Card key={job.id}><CardHeader><CardTitle><Link className="hover:underline" href={`/jobs/${job.id}`}>{job.title}</Link></CardTitle><CardDescription>{job.company}{job.location?` · ${job.location}`:""} · {job.source}</CardDescription></CardHeader><CardContent className="flex flex-wrap items-center gap-3 text-sm"><span>{freshness(job).label}</span><Button variant="outline" onClick={()=>void remove(job)}>Remove</Button></CardContent></Card>)}</section>}</div>;
}
