"use client";

import { useEffect, useState } from "react";

import { StyleOptions } from "@/components/outreach/style-picker";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { getStyles, saveStyle, type EmailStyleId, type Styles } from "@/lib/outreach-api";

/** The style new emails start in. Each email can still be rewritten in another style. */
export function EmailStyleSettings() {
  const [loaded, setLoaded] = useState<Styles | null>(null);
  const [style, setStyle] = useState<EmailStyleId | null>(null);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState("");

  useEffect(() => {
    getStyles()
      .then((styles) => { setLoaded(styles); setStyle(styles.chosen ?? "GAP_PROOF"); })
      .catch((problem: unknown) => setMessage(problem instanceof Error ? problem.message : "Email styles are unavailable."));
  }, []);

  async function save() {
    if (!style) return;
    setSaving(true);
    try {
      const saved = await saveStyle(style);
      setLoaded(saved);
      setMessage("Saved.");
    } catch (problem) {
      setMessage(problem instanceof Error ? problem.message : "Your style could not be saved.");
    } finally {
      setSaving(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Email style</CardTitle>
        <CardDescription>How new outreach emails are written. You can rewrite any email in another style.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3 text-sm">
        {loaded ? <StyleOptions value={style} onChange={(next) => { setStyle(next); setMessage(""); }} styles={loaded.styles} name="settings-style" /> : (
          message ? null : <div className="space-y-2" aria-busy="true" aria-label="Loading styles"><Skeleton className="h-20 w-full" /><Skeleton className="h-20 w-full" /></div>
        )}
        {loaded ? (
          <Button size="sm" disabled={saving || !style || style === loaded.chosen} onClick={() => void save()}>{saving ? "Saving…" : "Save style"}</Button>
        ) : null}
        {message ? <p role="status" className="text-muted-foreground">{message}</p> : null}
      </CardContent>
    </Card>
  );
}
