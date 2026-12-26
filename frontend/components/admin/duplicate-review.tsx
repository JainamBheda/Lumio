"use client";

import { useState } from "react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { approveListing, type ReviewListing } from "@/lib/career-api";

/** Listings held back because they look like one Lumio already has. */
export function DuplicateReview({ listings, onApproved }: { listings: ReviewListing[] | null; onApproved: (id: string) => void }) {
  const [pending, setPending] = useState("");
  const [error, setError] = useState("");

  async function approve(id: string) {
    setPending(id);
    setError("");
    try {
      await approveListing(id);
      onApproved(id);
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "The listing couldn't be approved.");
    } finally {
      setPending("");
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Possible duplicates</CardTitle>
        <CardDescription>Hidden from candidates until you confirm each one is a separate opening.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3 text-sm">
        {error ? <p role="alert" className="text-destructive">{error}</p> : null}
        {!listings ? <p className="text-muted-foreground">Loading…</p> : listings.length === 0 ? <p className="text-muted-foreground">Nothing is waiting.</p> : (
          <ul className="divide-y rounded-lg border">
            {listings.map((item) => (
              <li key={item.id} className="flex flex-wrap items-center justify-between gap-3 p-3">
                <div>
                  <p className="font-medium">{item.title} · {item.company}</p>
                  <p className="text-muted-foreground">{item.location || "Location not stated"} · <a className="link-brand" href={item.sourceUrl} target="_blank" rel="noreferrer">Original listing</a></p>
                </div>
                <Button size="sm" variant="outline" disabled={pending === item.id} onClick={() => void approve(item.id)}>Show to candidates</Button>
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  );
}
