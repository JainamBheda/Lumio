"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { ALERT_CHOICES, alertStateText, chooseJobAlerts, getJobAlerts, type AlertFrequency, type JobAlertSettings } from "@/lib/job-alerts-api";

/** New matches by email. Nothing is shown while alerts are switched off for this server. */
export function JobAlertsCard() {
  const [settings, setSettings] = useState<JobAlertSettings | null>(null);
  const [choice, setChoice] = useState<AlertFrequency | null>(null);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const card = useRef<HTMLDivElement>(null);

  useEffect(() => {
    let live = true;
    getJobAlerts().then((value) => { if (live) setSettings(value); }).catch(() => undefined);
    return () => { live = false; };
  }, []);

  const available = settings?.available ?? false;
  useEffect(() => {
    // Every alert links here, and the card arrives after the browser has looked for it.
    if (available && window.location.hash === "#job-alerts") card.current?.scrollIntoView();
  }, [available]);

  async function save(frequency: AlertFrequency) {
    setSaving(true);
    setError("");
    setMessage("");
    try {
      setSettings(await chooseJobAlerts(frequency));
      setChoice(null);
      setMessage("Saved.");
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : "Your choice could not be saved.");
    } finally {
      setSaving(false);
    }
  }

  if (!settings || !available) return null;
  const shown = choice ?? settings.frequency;

  return (
    <Card id="job-alerts" ref={card} className="scroll-mt-20">
      <CardHeader>
        <CardTitle>Job alerts by email</CardTitle>
        <CardDescription>
          New Strong and Good matches, up to ten at a time, sent to the address you sign in with. No job is sent twice, and
          every email has a link to stop.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3 text-sm">
        <fieldset className="space-y-2">
          <legend className="sr-only">How often</legend>
          {ALERT_CHOICES.map(([value, label]) => (
            <label key={value} className="flex items-center gap-2">
              <input type="radio" name="job-alerts" value={value} checked={shown === value}
                disabled={value !== "OFF" && !settings.addressProven} onChange={() => { setChoice(value); setMessage(""); }} />
              {label}
            </label>
          ))}
        </fieldset>
        {settings.addressProven ? null : (
          <p>
            Confirm your email address first: link Google below, or{" "}
            <Link href="/forgot-password" className="underline underline-offset-4">set a new password by email</Link>.
          </p>
        )}
        {settings.hasSkills ? null : (
          <p>
            Alerts come from your matches.{" "}
            <Link href="/resume" className="underline underline-offset-4">Confirm the skills in your CV</Link> so there are some.
          </p>
        )}
        <Button size="sm" disabled={saving || shown === settings.frequency} onClick={() => void save(shown)}>
          {saving ? "Saving…" : "Save"}
        </Button>
        {settings.frequency === "OFF" ? null : <p className="text-muted-foreground">{alertStateText(settings)}</p>}
        {error ? <p role="alert" className="text-destructive">{error}</p> : null}
        <p role="status" className="text-muted-foreground">{message}</p>
      </CardContent>
    </Card>
  );
}
