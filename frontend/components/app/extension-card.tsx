"use client";

import { useEffect, useRef, useState } from "react";
import { ShieldCheckIcon } from "lucide-react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { createExtensionKey, extensionStateText, getExtension, revokeExtensionKey, type ExtensionStatus } from "@/lib/extension-api";

const text = (problem: unknown) => problem instanceof Error ? problem.message : "That didn't work. Try again.";

/** Connects the browser extension that fills application forms. Nothing is shown while the extension is switched off. */
export function ExtensionCard() {
  const [status, setStatus] = useState<ExtensionStatus | null>(null);
  const [key, setKey] = useState("");
  const [copied, setCopied] = useState("");
  const [error, setError] = useState("");
  const [pending, setPending] = useState(false);
  const [confirming, setConfirming] = useState<"replace" | "remove" | null>(null);
  const card = useRef<HTMLDivElement>(null);

  useEffect(() => {
    let live = true;
    // A settings page without this card is better than an error about something most people don't use.
    getExtension().then((value) => { if (live) setStatus(value); }).catch(() => undefined);
    return () => { live = false; };
  }, []);

  const available = status?.available ?? false;
  useEffect(() => {
    // The extension links here, and the card arrives after the browser has looked for it.
    if (available && window.location.hash === "#extension") card.current?.scrollIntoView();
  }, [available]);

  async function run(work: () => Promise<void>) {
    setPending(true);
    setError("");
    try {
      await work();
      setConfirming(null);
    } catch (problem) {
      setError(text(problem));
    } finally {
      setPending(false);
    }
  }

  const create = () => run(async () => {
    const created = await createExtensionKey();
    setKey(created.key);
    setCopied("");
    setStatus(created.status);
  });
  const remove = () => run(async () => {
    setStatus(await revokeExtensionKey());
    setKey("");
  });

  async function copy() {
    try {
      await navigator.clipboard.writeText(key);
      setCopied("Copied. Paste it into the extension.");
    } catch {
      setCopied("Couldn't copy. Select the key and copy it yourself.");
    }
  }

  if (!status || !available) return null;

  return (
    <Card id="extension" ref={card} className="scroll-mt-20">
      <CardHeader>
        <CardTitle>Browser extension</CardTitle>
        <CardDescription>
          Fills application forms on Greenhouse, Lever and Ashby with your saved answers when you click its icon. You check
          the form and submit it yourself.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4 text-sm">
        {error ? (
          <Alert variant="destructive" aria-live="assertive">
            <AlertTitle>Something went wrong</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        ) : null}

        <p>{extensionStateText(status)}</p>

        {key ? (
          <div className="space-y-2 rounded-lg border p-3">
            <Label htmlFor="extension-key">Your connection key</Label>
            <div className="flex flex-col gap-2 sm:flex-row">
              <Input id="extension-key" readOnly value={key} onFocus={(event) => event.target.select()} className="font-mono text-xs" />
              <Button type="button" variant="outline" onClick={() => void copy()}>Copy key</Button>
            </div>
            <p className="text-xs text-muted-foreground">
              Click the Pentalamp icon in your browser and paste it there. It&apos;s shown only now. Keep it to yourself:
              whoever has it can read your form answers and your CV.
            </p>
            <p role="status" className="text-xs">{copied}</p>
          </div>
        ) : null}

        <div className="rounded-lg border bg-muted/30 p-3 text-xs text-muted-foreground">
          <p className="flex items-center gap-1.5 font-medium text-foreground">
            <ShieldCheckIcon aria-hidden="true" className="size-3.5" />What the extension does
          </p>
          <ul className="mt-1 list-disc space-y-0.5 pl-5">
            <li>It reads a page only when you click its icon there, and never runs on LinkedIn.</li>
            <li>It shows where each answer comes from, fills what you leave ticked, and never submits the form.</li>
            <li>Questions about gender, health, identity documents and consent are always left to you.</li>
            <li>Its key can&apos;t sign in to your account, read your emails or change your settings.</li>
          </ul>
        </div>

        {confirming ? (
          <div className="space-y-2 rounded-lg border p-3" role="group" aria-label={confirming === "replace" ? "Create a new key" : "Remove the key"}>
            <p>
              {confirming === "replace"
                ? "Create a new key? The one you use now stops working, and you'll need to paste the new one."
                : "Remove the key? The extension stops working until you connect it again."}
            </p>
            <div className="flex gap-2">
              <Button size="sm" variant={confirming === "remove" ? "destructive" : "default"} disabled={pending}
                onClick={() => void (confirming === "replace" ? create() : remove())}>
                {pending ? "Working…" : confirming === "replace" ? "Create new key" : "Remove key"}
              </Button>
              <Button size="sm" variant="ghost" disabled={pending} onClick={() => setConfirming(null)}>Keep it</Button>
            </div>
          </div>
        ) : (
          <div className="flex flex-wrap gap-2">
            {status.connected ? (
              <>
                <Button variant="outline" size="sm" onClick={() => setConfirming("replace")}>Create a new key</Button>
                <Button variant="outline" size="sm" onClick={() => setConfirming("remove")}>Remove key</Button>
              </>
            ) : (
              <Button onClick={() => void create()} disabled={pending}>{pending ? "Creating…" : "Create connection key"}</Button>
            )}
            {status.storeUrl ? (
              <Button asChild variant="outline" size={status.connected ? "sm" : "default"}>
                <a href={status.storeUrl} target="_blank" rel="noreferrer">Get the extension</a>
              </Button>
            ) : null}
          </div>
        )}
      </CardContent>
    </Card>
  );
}
