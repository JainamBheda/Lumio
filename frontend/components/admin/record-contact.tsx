"use client";

import { useState, type FormEvent } from "react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { createVerifiedContact } from "@/lib/career-api";

const blank = { company: "", displayName: "", role: "", publicEmail: "", publicProfileUrl: "", sourceUrl: "", evidenceNote: "", confidence: "0.8", verified: false };

/** Records a hiring contact an operator found published, with where it was published. */
export function RecordContact() {
  const [contact, setContact] = useState(blank);
  const [pending, setPending] = useState(false);
  const [message, setMessage] = useState("");
  const set = (changes: Partial<typeof blank>) => setContact((current) => ({ ...current, ...changes }));

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPending(true);
    setMessage("");
    try {
      await createVerifiedContact({
        ...contact, confidence: Number(contact.confidence), publicEmail: contact.publicEmail || undefined, displayName: contact.displayName || undefined,
        role: contact.role || undefined, publicProfileUrl: contact.publicProfileUrl || undefined,
      });
      setContact(blank);
      setMessage("Contact saved.");
    } catch (problem) {
      setMessage(problem instanceof Error ? problem.message : "The contact couldn't be saved.");
    } finally {
      setPending(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Add a hiring contact you found</CardTitle>
        <CardDescription>Only what a public page shows. Link that page as the source.</CardDescription>
      </CardHeader>
      <CardContent>
        <form onSubmit={save} className="grid gap-3 text-sm sm:grid-cols-2">
          <Input required maxLength={200} aria-label="Company" placeholder="Company name" value={contact.company} onChange={(e) => set({ company: e.target.value })} />
          <Input type="email" maxLength={254} aria-label="Public email" placeholder="Public email (optional)" value={contact.publicEmail} onChange={(e) => set({ publicEmail: e.target.value })} />
          <Input required type="url" maxLength={2048} aria-label="Evidence source URL" placeholder="Page that shows it" value={contact.sourceUrl} onChange={(e) => set({ sourceUrl: e.target.value })} />
          <Input required maxLength={500} aria-label="What the source shows" placeholder="What the page says, e.g. listed as recruiter" value={contact.evidenceNote} onChange={(e) => set({ evidenceNote: e.target.value })} />
          <Input maxLength={160} aria-label="Public contact name" placeholder="Their name (optional)" value={contact.displayName} onChange={(e) => set({ displayName: e.target.value })} />
          <Input maxLength={160} aria-label="Public role" placeholder="Their role (optional)" value={contact.role} onChange={(e) => set({ role: e.target.value })} />
          <Input type="url" maxLength={2048} aria-label="Public profile URL" placeholder="Public profile page (optional)" value={contact.publicProfileUrl} onChange={(e) => set({ publicProfileUrl: e.target.value })} />
          <label className="flex items-center gap-2">How sure are you, 0 to 1
            <Input className="w-24" type="number" min="0" max="1" step="0.01" value={contact.confidence} onChange={(e) => set({ confidence: e.target.value })} />
          </label>
          <label className="flex items-center gap-2 sm:col-span-2"><input type="checkbox" checked={contact.verified} onChange={(e) => set({ verified: e.target.checked })} />I read the linked page and these details match it.</label>
          <div className="flex items-center gap-3 sm:col-span-2">
            <Button type="submit" disabled={pending || !contact.verified}>{pending ? "Saving…" : "Save contact"}</Button>
            {message ? <p role="status" className="text-muted-foreground">{message}</p> : null}
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
