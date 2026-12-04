"use client";

import { useState } from "react";

import { Button } from "@/components/ui/button";
import { reportJob } from "@/lib/career-api";

const REASONS: [string, string][] = [
  ["EXPIRED", "No longer open"],
  ["DUPLICATE", "Duplicate"],
  ["FRAUD", "Looks fraudulent"],
  ["INACCURATE", "Details are wrong"],
];

export function ReportListing({ jobId }: { jobId: string }) {
  const [reason, setReason] = useState("EXPIRED");
  const [message, setMessage] = useState("");

  async function send() {
    try {
      await reportJob(jobId, reason);
      setMessage("Thanks. An operator will check it.");
    } catch (problem) {
      setMessage(problem instanceof Error ? problem.message : "The report could not be sent.");
    }
  }

  return (
    <details className="text-sm">
      <summary className="cursor-pointer text-muted-foreground">Report this listing</summary>
      <div className="mt-2 flex flex-wrap items-center gap-2">
        <select aria-label="Reason for report" className="h-9 rounded-lg border border-input bg-background px-3" value={reason} onChange={(e) => setReason(e.target.value)}>
          {REASONS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
        <Button size="sm" variant="outline" onClick={() => void send()}>Send report</Button>
        {message ? <span role="status" className="text-muted-foreground">{message}</span> : null}
      </div>
    </details>
  );
}
