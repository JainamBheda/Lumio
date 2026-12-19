"use client";

import { useState } from "react";
import Link from "next/link";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { stopJobAlerts } from "@/lib/job-alerts-api";

/** Stops job alerts for whoever holds the link from an email. Opening the page alone changes nothing. */
export function StopAlertsPanel({ token }: { token: string }) {
  const [phase, setPhase] = useState<"ready" | "done" | "invalid">(token ? "ready" : "invalid");
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");

  async function stop() {
    setPending(true);
    setError("");
    try {
      setPhase(await stopJobAlerts(token) ? "done" : "invalid");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "That didn't work. Try again.");
    } finally {
      setPending(false);
    }
  }

  if (phase === "done") {
    return (
      <Alert role="status">
        <AlertTitle>Done. You won&apos;t get job alerts any more.</AlertTitle>
        <AlertDescription>
          You can turn them on again in <Link href="/settings#job-alerts" className="underline underline-offset-4">Settings</Link>.
        </AlertDescription>
      </Alert>
    );
  }

  if (phase === "invalid") {
    return (
      <Alert>
        <AlertTitle>This link isn&apos;t valid</AlertTitle>
        <AlertDescription>
          It may have been copied only in part. You can also turn alerts off
          in <Link href="/settings#job-alerts" className="underline underline-offset-4">Settings</Link>.
        </AlertDescription>
      </Alert>
    );
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Stop job alerts?</CardTitle>
        <CardDescription>Pentalamp will stop emailing you new matches. Your account and saved jobs stay as they are.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {error ? <p role="alert" className="text-sm text-destructive">{error}</p> : null}
        <Button type="button" disabled={pending} onClick={() => void stop()}>{pending ? "Stopping…" : "Stop job alerts"}</Button>
      </CardContent>
    </Card>
  );
}
