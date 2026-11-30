"use client";
import { useEffect,useState } from "react";
import { getReadiness,type Readiness } from "@/lib/career-api";
import { Card,CardContent,CardDescription,CardHeader,CardTitle } from "@/components/ui/card";
export function ResumeReadiness(){const [data,setData]=useState<Readiness|null>(null);const [error,setError]=useState("");useEffect(()=>{getReadiness().then(setData).catch(e=>setError(e instanceof Error?e.message:"Checklist unavailable."));},[]);
 return <Card><CardHeader><CardTitle>Resume readiness checklist</CardTitle><CardDescription>{data?.explanation??(error||"Review confirmed resume details against a completeness checklist.")}</CardDescription></CardHeader>{data?<CardContent className="space-y-3"><p className="text-2xl font-semibold">{data.completenessPercent}% complete</p><ul className="grid gap-2 sm:grid-cols-2">{data.checks.map(item=><li key={item.name} className="rounded-lg border p-3"><p className="font-medium">{item.complete?"✓":"○"} {item.name} <span className="text-muted-foreground">({item.status})</span></p><p className="mt-1 text-sm text-muted-foreground">{item.guidance}</p></li>)}</ul></CardContent>:null}</Card>;
}
