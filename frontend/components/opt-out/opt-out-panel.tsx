"use client";

import { useEffect, useState, type FormEvent } from "react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Skeleton } from "@/components/ui/skeleton";
import { confirmOptOut, looksLikeEmail, optOutStatus, requestOptOutLink, type OptOutStatus } from "@/lib/contacts-api";

type Phase = "checking" | "ready" | "invalid" | "done" | "unavailable";

/** Confirms the opt-out a signed link asks for, or emails a link when there is none. */
export function OptOutPanel({ token }: { token: string }) {
  const [phase, setPhase] = useState<Phase>(token ? "checking" : "invalid");
  const [status, setStatus] = useState<OptOutStatus | null>(null);
  const [deleteData, setDeleteData] = useState(false);
  const [deleted, setDeleted] = useState<number | null>(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) return;
    let active = true;
    optOutStatus(token)
      .then((result) => {
        if (!active) return;
        setStatus(result);
        setPhase(result.valid ? "ready" : "invalid");
      })
      .catch(() => {
        if (active) setPhase("unavailable");
      });
    return () => {
      active = false;
    };
  }, [token]);

  async function confirm(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPending(true);
    setError("");
    // Once emails are stopped, the only thing left to ask for is deletion.
    const wantsDeletion = deleteData || Boolean(status?.suppressed);
    try {
      const result = await confirmOptOut(token, wantsDeletion);
      setDeleted(wantsDeletion ? result.deleted : null);
      setPhase("done");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "That didn't work. Try again.");
    } finally {
      setPending(false);
    }
  }

  if (phase === "checking") {
    return (
      <div role="status" aria-label="Checking the link" className="space-y-3 rounded-xl border p-6">
        <Skeleton className="h-5 w-2/3" />
        <Skeleton className="h-4 w-full" />
        <Skeleton className="h-9 w-32" />
      </div>
    );
  }

  if (phase === "done") {
    return (
      <Alert>
        <AlertTitle>Done. Pentalamp users can no longer email this address.</AlertTitle>
        <AlertDescription>
          {deleted === null
            ? "This applies to every candidate on Pentalamp, now and later."
            : `This applies to every candidate on Pentalamp. ${deleted === 1 ? "1 record" : `${deleted} records`} about this address were deleted.`}
        </AlertDescription>
      </Alert>
    );
  }

  if (phase === "ready" && status) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>{status.suppressed ? "Emails to this address are already stopped" : "Stop emails to this address"}</CardTitle>
          <CardDescription>
            {status.suppressed
              ? "You can still delete what Pentalamp holds about this address."
              : "No Pentalamp user will be able to email this address through Pentalamp again."}
          </CardDescription>
        </CardHeader>
        <CardContent>
          <form onSubmit={confirm} className="space-y-4">
            {status.suppressed ? null : (
              <label className="flex items-start gap-3 text-sm leading-6">
                <Checkbox className="mt-1" checked={deleteData} onCheckedChange={(value) => setDeleteData(value === true)} />
                <span>Also delete what Pentalamp holds about this address: the name, role and page where it was published.</span>
              </label>
            )}
            {error ? <p role="alert" className="text-sm text-destructive">{error}</p> : null}
            <Button type="submit" disabled={pending}>
              {pending ? "Saving…" : status.suppressed ? "Delete what Pentalamp holds" : "Stop emails"}
            </Button>
          </form>
        </CardContent>
      </Card>
    );
  }

  return (
    <div className="space-y-4">
      {phase === "unavailable" ? (
        <Alert variant="destructive">
          <AlertTitle>Pentalamp can&apos;t be reached right now</AlertTitle>
          <AlertDescription>Try the link again in a few minutes, or ask for a new one below.</AlertDescription>
        </Alert>
      ) : token ? (
        <Alert>
          <AlertTitle>This link isn&apos;t valid</AlertTitle>
          <AlertDescription>It may have been copied only in part. Ask for a new one below.</AlertDescription>
        </Alert>
      ) : null}
      <RequestLink />
    </div>
  );
}

function RequestLink() {
  const [email, setEmail] = useState("");
  const [sent, setSent] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!looksLikeEmail(email)) {
      setError("Enter a valid email address.");
      return;
    }
    setPending(true);
    setError("");
    try {
      await requestOptOutLink(email);
      setSent(true);
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "That didn't work. Try again.");
    } finally {
      setPending(false);
    }
  }

  if (sent) {
    return (
      <Alert>
        <AlertTitle>Check that inbox</AlertTitle>
        <AlertDescription>
          If the address can receive mail, a link is on its way. Open it to confirm. Nothing changes until you do.
        </AlertDescription>
      </Alert>
    );
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Get an opt-out link by email</CardTitle>
        <CardDescription>
          Every email sent through Pentalamp has a link at the bottom. If you don&apos;t have it, Pentalamp can send one to the
          address so only its owner can confirm.
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form onSubmit={submit} className="space-y-3" noValidate>
          <div className="space-y-2">
            <Label htmlFor="opt-out-email">Email address</Label>
            <Input id="opt-out-email" type="email" autoComplete="email" maxLength={254} value={email}
              onChange={(event) => setEmail(event.target.value)} aria-invalid={error ? true : undefined} />
          </div>
          {error ? <p role="alert" className="text-sm text-destructive">{error}</p> : null}
          <Button type="submit" disabled={pending}>{pending ? "Sending…" : "Email me a link"}</Button>
        </form>
      </CardContent>
    </Card>
  );
}
