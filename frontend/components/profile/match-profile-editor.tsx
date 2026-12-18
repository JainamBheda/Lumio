"use client";

import { useEffect, useMemo, useState, type FormEvent } from "react";
import { XIcon } from "lucide-react";

import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { ApiError } from "@/lib/api-client";
import {
  addEntries, cleanList, COMMON_TITLES, fieldMessages, formatMonths, getMatchProfile, LIMITS, monthsToYears, saveMatchProfile,
  SENIORITY_OPTIONS, seniorityLabel, toInput, WORK_MODE_OPTIONS, yearsToMonths,
  type MatchProfile, type MatchProfileInput, type Seniority, type WorkMode,
} from "@/lib/match-profile-api";

/** A list of short entries with a field to add more. Each entry has its own remove button. */
function ChipField({ id, label, hint, values, max, maxLength, suggestions, onChange, describe }: {
  id: string; label: string; hint: string; values: string[]; max: number; maxLength: number;
  suggestions?: readonly string[]; onChange: (values: string[]) => void; describe?: (value: string) => string | null;
}) {
  const [typed, setTyped] = useState("");
  const full = values.length >= max;
  function add() {
    if (!typed.trim()) return;
    onChange(addEntries(values, typed, max, maxLength));
    setTyped("");
  }
  return (
    <div className="space-y-2">
      <label htmlFor={id} className="text-sm font-medium">{label}</label>
      <p className="text-xs text-muted-foreground">{hint}</p>
      {values.length > 0 ? (
        <ul className="flex flex-wrap gap-1.5">
          {values.map((value) => {
            const detail = describe?.(value);
            return (
              <li key={value.toLowerCase()} className="inline-flex items-center gap-1 rounded-full border bg-muted/40 py-0.5 pr-1 pl-2.5 text-xs">
                <span>{value}</span>
                {detail ? <span className="text-muted-foreground">· {detail}</span> : null}
                <button type="button" onClick={() => onChange(values.filter((entry) => entry !== value))}
                  className="rounded-full p-0.5 text-muted-foreground hover:bg-muted hover:text-foreground" aria-label={`Remove ${value}`}>
                  <XIcon className="size-3" aria-hidden="true" />
                </button>
              </li>
            );
          })}
        </ul>
      ) : null}
      <div className="flex gap-2">
        <Input id={id} value={typed} maxLength={maxLength * 4} disabled={full} list={suggestions ? `${id}-options` : undefined}
          placeholder={full ? `Limit of ${max} reached` : "Type and press Enter; commas add several"}
          onChange={(event) => setTyped(event.target.value)}
          onKeyDown={(event) => { if (event.key === "Enter") { event.preventDefault(); add(); } }} />
        {suggestions ? (
          <datalist id={`${id}-options`}>
            {suggestions.filter((option) => !values.includes(option)).map((option) => <option key={option} value={option} />)}
          </datalist>
        ) : null}
        <Button type="button" variant="outline" size="sm" onClick={add} disabled={full || !typed.trim()}>Add</Button>
      </div>
    </div>
  );
}

/**
 * The details Lumio ranks jobs with: read from the confirmed resume, and editable here without changing the
 * resume itself. Only the candidate's changes are stored.
 */
export function MatchProfileEditor() {
  const [profile, setProfile] = useState<MatchProfile | null>(null);
  const [draft, setDraft] = useState<MatchProfileInput | null>(null);
  const [yearsText, setYearsText] = useState("");
  const [newResult, setNewResult] = useState("");
  const [loadError, setLoadError] = useState("");
  const [errors, setErrors] = useState<string[]>([]);
  const [saving, setSaving] = useState(false);
  const [savedAt, setSavedAt] = useState<number | null>(null);

  function accept(next: MatchProfile) {
    setProfile(next);
    setDraft(toInput(next));
    setYearsText(next.experience.edited ? monthsToYears(next.experience.months) : "");
  }

  useEffect(() => {
    let current = true;
    getMatchProfile()
      .then((loaded) => { if (current) accept(loaded); })
      .catch((problem: unknown) => {
        if (current) setLoadError(problem instanceof Error ? problem.message : "Your matching profile is unavailable.");
      });
    return () => { current = false; };
  }, []);

  const years = yearsToMonths(yearsText);
  const request = useMemo(() => draft ? { ...draft, experienceMonths: years.months } : null, [draft, years.months]);
  const dirty = profile !== null && request !== null && JSON.stringify(request) !== JSON.stringify(toInput(profile));

  if (loadError) {
    return <Card><CardContent className="py-6"><p role="alert" className="text-sm text-destructive">{loadError}</p></CardContent></Card>;
  }
  if (!profile || !draft || !request) {
    return <Card><CardContent className="py-6"><div className="h-40 animate-pulse rounded-lg bg-muted/60" aria-hidden="true" /></CardContent></Card>;
  }
  if (!profile.resumeConfirmed) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>Your matching profile</CardTitle>
          <CardDescription>
            Once you confirm the details read from your resume, they appear here. You can then correct anything
            Pentalamp uses to rank jobs for you.
          </CardDescription>
        </CardHeader>
      </Card>
    );
  }

  const skillMonths = new Map(profile.skills.map((skill) => [skill.name.toLowerCase(), skill]));
  const change = (patch: Partial<MatchProfileInput>) => { setDraft({ ...draft, ...patch }); setSavedAt(null); };
  const hidden = new Set(draft.hiddenAchievements);
  const extracted = profile.achievements.filter((item) => !item.added);
  const resumeExperience = profile.experience;

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!request || years.error) return;
    setSaving(true);
    setErrors([]);
    try {
      accept(await saveMatchProfile({ ...request, skills: cleanList(request.skills, LIMITS.skills, LIMITS.skillLength) }));
      setSavedAt(Date.now());
    } catch (problem) {
      const messages = problem instanceof ApiError ? fieldMessages(problem.fields) : [];
      setErrors(messages.length ? messages : [problem instanceof Error ? problem.message : "Your changes could not be saved."]);
    } finally {
      setSaving(false);
    }
  }

  return (
    <Card id="matching-profile" className="scroll-mt-20">
      <CardHeader>
        <CardTitle>Your matching profile</CardTitle>
        <CardDescription>
          Pentalamp ranks jobs with these details, read from the resume you confirmed. Correct anything that’s wrong;
          your resume itself isn’t changed.
        </CardDescription>
      </CardHeader>
      <CardContent>
        <form className="space-y-6" onSubmit={(event) => void submit(event)}>
          <ChipField id="match-titles" label="Job titles you want" hint="Matching also recognises common alternatives for these titles."
            values={draft.targetTitles} max={LIMITS.titles} maxLength={LIMITS.titleLength} suggestions={COMMON_TITLES}
            onChange={(targetTitles) => change({ targetTitles })} />

          <ChipField id="match-skills" label="Skills" hint="Time shown is from dated roles on your resume. Remove anything you don’t want to be matched on."
            values={draft.skills} max={LIMITS.skills} maxLength={LIMITS.skillLength}
            onChange={(skills) => change({ skills })}
            describe={(name) => {
              const skill = skillMonths.get(name.toLowerCase());
              if (!skill) return "added by you";
              if (skill.months) return formatMonths(skill.months);
              return skill.source === "CANDIDATE" ? "added by you" : null;
            }} />

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-2">
              <label htmlFor="match-years" className="text-sm font-medium">Years of experience</label>
              <p className="text-xs text-muted-foreground">
                From your resume: {formatMonths(resumeExperience.resumeMonths)}
                {resumeExperience.internshipMonths > 0 ? `, plus ${formatMonths(resumeExperience.internshipMonths)} of internships, counted separately` : ""}.
                {resumeExperience.undatedEntries > 0
                  ? ` ${resumeExperience.undatedEntries === 1 ? "One role has" : `${resumeExperience.undatedEntries} roles have`} no clear dates and ${resumeExperience.undatedEntries === 1 ? "isn’t" : "aren’t"} counted.`
                  : ""}
              </p>
              <div className="flex gap-2">
                <Input id="match-years" inputMode="decimal" value={yearsText} aria-invalid={years.error ? true : undefined}
                  aria-describedby={years.error ? "match-years-error" : undefined}
                  placeholder={resumeExperience.resumeMonths === null ? "Years, such as 1.5" : `${monthsToYears(resumeExperience.resumeMonths)} (from resume)`}
                  onChange={(event) => { setYearsText(event.target.value); setSavedAt(null); }} />
                {yearsText ? <Button type="button" variant="ghost" size="sm" onClick={() => setYearsText("")}>Use resume</Button> : null}
              </div>
              {years.error ? <p id="match-years-error" className="text-xs text-destructive">{years.error}</p> : null}
            </div>
            <div className="space-y-2">
              <label htmlFor="match-level" className="text-sm font-medium">Level</label>
              <p className="text-xs text-muted-foreground">Suggested from your years of experience unless you choose one.</p>
              <select id="match-level" className="h-8 w-full rounded-lg border border-input bg-card px-2.5 text-sm"
                value={draft.seniority ?? ""} onChange={(event) => change({ seniority: (event.target.value || null) as Seniority | null })}>
                <option value="">
                  {profile.seniorityEdited ? "Use the suggested level" : `Suggested: ${seniorityLabel(profile.seniority).replace(/ \(.*\)$/, "")}`}
                </option>
                {SENIORITY_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
              </select>
            </div>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <ChipField id="match-locations" label="Locations" hint="Cities you’d work in, or Remote. A preference, never a filter on whether you qualify."
              values={draft.locations} max={LIMITS.locations} maxLength={LIMITS.locationLength}
              onChange={(locations) => change({ locations })} />
            <fieldset className="space-y-2">
              <legend className="text-sm font-medium">Work modes</legend>
              <p className="text-xs text-muted-foreground">Also a preference only.</p>
              <div className="flex flex-wrap gap-4 pt-1">
                {WORK_MODE_OPTIONS.map((option) => (
                  <label key={option.value} className="flex items-center gap-2 text-sm">
                    <Checkbox checked={draft.workModes.includes(option.value)}
                      onCheckedChange={(checked) => change({
                        workModes: checked === true
                          ? WORK_MODE_OPTIONS.map((o) => o.value).filter((v) => v === option.value || draft.workModes.includes(v)) as WorkMode[]
                          : draft.workModes.filter((mode) => mode !== option.value),
                      })} />
                    {option.label}
                  </label>
                ))}
              </div>
            </fieldset>
          </div>

          <fieldset className="space-y-2">
            <legend className="text-sm font-medium">Results to mention in emails</legend>
            <p className="text-xs text-muted-foreground">
              Outreach emails only state results from this list. Lines with a number are the strongest evidence.
            </p>
            {extracted.length === 0 && draft.addedAchievements.length === 0 ? (
              <p className="text-sm text-muted-foreground">No results with a figure were found on your resume. Add one below.</p>
            ) : null}
            <ul className="space-y-2">
              {extracted.map((item) => (
                <li key={item.id} className="flex items-start gap-3 rounded-lg border p-3">
                  <Checkbox id={`ach-${item.id}`} className="mt-0.5" checked={!hidden.has(item.id)}
                    onCheckedChange={(checked) => change({
                      hiddenAchievements: checked === true
                        ? draft.hiddenAchievements.filter((id) => id !== item.id)
                        : [...draft.hiddenAchievements, item.id],
                    })} />
                  <label htmlFor={`ach-${item.id}`} className={hidden.has(item.id) ? "space-y-1 text-sm text-muted-foreground line-through" : "space-y-1 text-sm"}>
                    <span className="block">{item.text}</span>
                    <span className="block text-xs text-muted-foreground no-underline">
                      {item.origin}{item.metrics.length ? ` · ${item.metrics.join(", ")}` : ""}
                    </span>
                  </label>
                </li>
              ))}
              {draft.addedAchievements.map((text) => (
                <li key={text} className="flex items-start justify-between gap-3 rounded-lg border border-dashed p-3 text-sm">
                  <span>{text} <span className="text-xs text-muted-foreground">· added by you</span></span>
                  <button type="button" className="rounded-full p-0.5 text-muted-foreground hover:bg-muted hover:text-foreground"
                    aria-label={`Remove ${text}`} onClick={() => change({ addedAchievements: draft.addedAchievements.filter((line) => line !== text) })}>
                    <XIcon className="size-3.5" aria-hidden="true" />
                  </button>
                </li>
              ))}
            </ul>
            <div className="flex gap-2">
              <Input aria-label="Add a result" value={newResult} maxLength={LIMITS.achievementLength}
                disabled={draft.addedAchievements.length >= LIMITS.achievements}
                placeholder="Add a result, such as “Cut page load time by 30%”"
                onChange={(event) => setNewResult(event.target.value)}
                onKeyDown={(event) => {
                  if (event.key === "Enter") {
                    event.preventDefault();
                    if (newResult.trim()) { change({ addedAchievements: cleanList([...draft.addedAchievements, newResult], LIMITS.achievements, LIMITS.achievementLength) }); setNewResult(""); }
                  }
                }} />
              <Button type="button" variant="outline" size="sm" disabled={!newResult.trim() || draft.addedAchievements.length >= LIMITS.achievements}
                onClick={() => { change({ addedAchievements: cleanList([...draft.addedAchievements, newResult], LIMITS.achievements, LIMITS.achievementLength) }); setNewResult(""); }}>
                Add
              </Button>
            </div>
          </fieldset>

          {errors.length ? (
            <div role="alert" className="space-y-1 text-sm text-destructive">{errors.map((message) => <p key={message}>{message}</p>)}</div>
          ) : null}
          <div className="flex items-center gap-3">
            <Button type="submit" disabled={!dirty || saving || Boolean(years.error)}>{saving ? "Saving…" : "Save changes"}</Button>
            {dirty ? <Button type="button" variant="ghost" onClick={() => accept(profile)}>Discard</Button> : null}
            <p className="text-sm text-muted-foreground" aria-live="polite">{savedAt && !dirty ? "Saved. Job matches will use these details." : ""}</p>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
