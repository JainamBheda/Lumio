"use client";

import { useState, type FormEvent } from "react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { deleteAccount, exportAccount } from "@/lib/career-api";

export function AccountData() {
  const [confirmation, setConfirmation] = useState("");
  const [message, setMessage] = useState("");
  const [pending, setPending] = useState(false);

  async function download() {
    try {
      const url = URL.createObjectURL(new Blob([JSON.stringify(await exportAccount(), null, 2)], { type: "application/json" }));
      const anchor = document.createElement("a");
      anchor.href = url;
      anchor.download = "pentalamp-data.json";
      anchor.click();
      setTimeout(() => URL.revokeObjectURL(url), 30_000);
      setMessage("Your data was downloaded. The resume file itself is on the Resume page.");
    } catch (problem) {
      setMessage(problem instanceof Error ? problem.message : "The export could not be created.");
    }
  }

  async function remove(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!window.confirm("Delete your account and all your data? This cannot be undone.")) return;
    setPending(true);
    try {
      await deleteAccount(confirmation);
      // A full page load clears the deleted account's data kept by client navigation.
      window.location.replace("/register");
    } catch (problem) {
      setMessage(problem instanceof Error ? problem.message : "The account could not be deleted.");
      setPending(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Your data</CardTitle>
        <CardDescription>Download a copy of what Pentalamp holds about you, or delete your account.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-4 text-sm">
        <Button variant="outline" onClick={() => void download()}>Download my data</Button>
        <details>
          <summary className="cursor-pointer font-medium text-destructive">Delete my account</summary>
          <form onSubmit={remove} className="mt-2 flex flex-wrap items-end gap-2">
            <label className="grid gap-1">
              Your password (or your email address if you sign in only with Google or LinkedIn)
              <Input type="password" required maxLength={254} autoComplete="current-password" value={confirmation} onChange={(e) => setConfirmation(e.target.value)} />
            </label>
            <Button type="submit" variant="destructive" disabled={pending}>Delete account</Button>
          </form>
        </details>
        {message ? <p role="status" className="text-muted-foreground">{message}</p> : null}
      </CardContent>
    </Card>
  );
}
