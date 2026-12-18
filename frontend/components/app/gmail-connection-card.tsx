"use client";

import { useEffect, useState } from "react";
import { MailCheckIcon, ShieldCheckIcon } from "lucide-react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { connectGmail, disconnectGmail, getGmail, gmailStateText, isGoogleConsentUrl, type GmailStatus } from "@/lib/gmail-api";

/**
 * Connects the candidate's Gmail so the emails they approve go out from their own inbox. Lumio asks only for
 * permission to send; it can't read, delete or change mail.
 */
export function GmailConnectionCard() {
  const [status, setStatus] = useState<GmailStatus | null>(null);
  const [error, setError] = useState("");
  const [pending, setPending] = useState(false);
  const [confirming, setConfirming] = useState(false);

  useEffect(() => {
    let live = true;
    getGmail().then((value) => { if (live) setStatus(value); })
      .catch((problem: unknown) => { if (live) setError(problem instanceof Error ? problem.message : "Couldn't check your Gmail connection."); });
    return () => { live = false; };
  }, []);

  async function connect() {
    setPending(true);
    setError("");
    try {
      const { url } = await connectGmail();
      if (!isGoogleConsentUrl(url)) throw new Error("Google's page couldn't be opened. Try again.");
      // Full-page navigation: Google sends the browser back to Lumio when you're done.
      window.location.assign(url);
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Google's page couldn't be opened. Try again.");
      setPending(false);
    }
  }

  async function disconnect() {
    setPending(true);
    setError("");
    try {
      setStatus(await disconnectGmail());
      setConfirming(false);
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Gmail couldn't be disconnected. Try again.");
    } finally {
      setPending(false);
    }
  }

  return (
    <Card id="inbox" className="scroll-mt-20">
      <CardHeader>
        <CardTitle>Connected inbox</CardTitle>
        <CardDescription>Send the emails you approve from your own Gmail, so replies come straight to you.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4 text-sm">
        {error ? (
          <Alert variant="destructive" aria-live="assertive">
            <AlertTitle>Something went wrong</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        ) : null}

        {!status ? (
          error ? null : (
            <div className="space-y-2" aria-busy="true" aria-label="Checking your Gmail connection">
              <Skeleton className="h-4 w-2/3" />
              <Skeleton className="h-8 w-36" />
            </div>
          )
        ) : (
          <>
            <p className="flex items-start gap-2">
              {status.connected ? <MailCheckIcon aria-hidden="true" className="mt-0.5 size-4 shrink-0 text-success" /> : null}
              <span>{gmailStateText(status)}</span>
            </p>
            {status.connected && status.connectedAt ? (
              <p className="text-xs text-muted-foreground">Connected on {new Date(status.connectedAt).toLocaleDateString()}.</p>
            ) : null}

            {status.available ? (
              <div className="rounded-lg border bg-muted/30 p-3 text-xs text-muted-foreground">
                <p className="flex items-center gap-1.5 font-medium text-foreground">
                  <ShieldCheckIcon aria-hidden="true" className="size-3.5" />What Pentalamp can do with your Gmail
                </p>
                <ul className="mt-1 list-disc space-y-0.5 pl-5">
                  <li>Send the emails you choose, only after you click Send, one at a time with a pause between each and a daily limit.</li>
                  <li>It can&apos;t read, search, delete or change any of your mail.</li>
                  <li>Disconnecting here, or deleting your account, removes the permission at Google too.</li>
                </ul>
              </div>
            ) : null}

            {status.available && !status.connected ? (
              <div className="space-y-2">
                <Button onClick={() => void connect()} disabled={pending}>
                  {pending ? "Opening Google…" : status.reconnect ? "Reconnect Gmail" : "Connect Gmail"}
                </Button>
                <p className="text-xs text-muted-foreground">
                  You&apos;ll leave Pentalamp to approve with Google. Google lists the permission as “Send email on your behalf”.
                </p>
              </div>
            ) : null}

            {status.connected ? (
              confirming ? (
                <div className="space-y-2 rounded-lg border p-3" role="group" aria-label="Disconnect Gmail">
                  <p>Disconnect {status.address}? Emails waiting to send stay in your queue until you connect again.</p>
                  <div className="flex gap-2">
                    <Button size="sm" variant="destructive" disabled={pending} onClick={() => void disconnect()}>
                      {pending ? "Disconnecting…" : "Disconnect"}
                    </Button>
                    <Button size="sm" variant="ghost" disabled={pending} onClick={() => setConfirming(false)}>Keep connected</Button>
                  </div>
                </div>
              ) : (
                <Button variant="outline" size="sm" onClick={() => setConfirming(true)}>Disconnect Gmail</Button>
              )
            ) : null}
          </>
        )}
      </CardContent>
    </Card>
  );
}
