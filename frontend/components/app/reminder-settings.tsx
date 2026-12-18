"use client";

import { useEffect, useState } from "react";

import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { reminderPreferences, saveReminderPreferences } from "@/lib/career-api";

export function ReminderSettings() {
  const [enabled, setEnabled] = useState<boolean | null>(null);
  const [message, setMessage] = useState("");

  useEffect(() => {
    reminderPreferences().then((p) => setEnabled(p.inAppEnabled)).catch(() => setMessage("Preferences are unavailable."));
  }, []);

  async function change(next: boolean) {
    try {
      setEnabled((await saveReminderPreferences(next)).inAppEnabled);
      setMessage("Saved.");
    } catch (problem) {
      setMessage(problem instanceof Error ? problem.message : "Your preference could not be saved.");
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Reminder notifications</CardTitle>
        <CardDescription>Shown inside Pentalamp when a reminder is due. Pentalamp does not email reminders.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-2 text-sm">
        <label className="flex items-center gap-2">
          <input type="checkbox" checked={enabled ?? false} disabled={enabled === null} onChange={(e) => void change(e.target.checked)} />
          Notify me in Pentalamp
        </label>
        {message ? <p role="status" className="text-muted-foreground">{message}</p> : null}
      </CardContent>
    </Card>
  );
}
