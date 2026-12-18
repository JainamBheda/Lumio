"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";

import { ResumeAutofill } from "@/components/profile/resume-autofill";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { getCandidateProfile, ProfileApiError, saveCandidateProfile } from "@/lib/profile-api";
import type { ReviewData } from "@/lib/resume-extraction-api";
import { EMPTY_PROFILE, EMPLOYMENT_OPTIONS, EXPERIENCE_OPTIONS, ONBOARDING_STEPS, parseTargetRoles, profileCompleteness, profileFromResume, validateOnboardingStep, WORK_MODE_OPTIONS, type OnboardingProfile } from "@/lib/profile-onboarding";

export function CandidateProfileOnboarding() {
  const router = useRouter();
  const [profile, setProfile] = useState<OnboardingProfile>(EMPTY_PROFILE);
  const [step, setStep] = useState(0);
  const [loading, setLoading] = useState(true);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [rolesText, setRolesText] = useState("");
  const [importing, setImporting] = useState(false);

  useEffect(() => {
    let active = true;
    getCandidateProfile()
      .then((saved) => {
        if (!active) return;
        setProfile({
          fullName: saved.fullName ?? "",
          graduationYear: saved.graduationYear,
          degree: saved.degree ?? "",
          fieldOfStudy: saved.fieldOfStudy ?? "",
          institution: saved.institution ?? "",
          location: saved.location ?? "",
          targetRoles: saved.targetRoles,
          employmentTypes: saved.employmentTypes,
          experienceBand: saved.experienceBand ?? "",
          preferredWorkModes: saved.preferredWorkModes,
          savedStep: saved.savedStep,
        });
        setRolesText(saved.targetRoles.join(", "));
        setEditing(saved.complete);
        setStep(saved.complete ? 0 : saved.savedStep);
      })
      .catch((reason: unknown) => {
        if (active) setError(reason instanceof Error ? reason.message : "We couldn't load your saved progress.");
      })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, []);

  function change<K extends keyof OnboardingProfile>(key: K, value: OnboardingProfile[K]) {
    setProfile((current) => ({ ...current, [key]: value }));
    setFieldErrors((current) => ({ ...current, [key]: "" }));
  }

  function toggle(key: "employmentTypes" | "preferredWorkModes", value: string, checked: boolean) {
    const values = profile[key];
    change(key, checked ? [...values, value] : values.filter((item) => item !== value));
  }

  // The fields are disabled while a resume is read, so `profile` is still current here.
  function applyResume(review: ReviewData): string[] {
    const result = profileFromResume(profile, review);
    setProfile(result.profile);
    setRolesText(result.profile.targetRoles.join(", "));
    setFieldErrors({});
    return result.filled;
  }

  async function save(nextStep: number, finish = false) {
    setPending(true);
    setError(null);
    try {
      const saved = await saveCandidateProfile({ ...profile, savedStep: nextStep });
      window.dispatchEvent(new CustomEvent("lumio:profile-updated", { detail: { complete: saved.complete } }));
      if (finish && saved.complete) router.push("/jobs");
      else setStep(nextStep);
      setProfile((current) => ({ ...current, savedStep: nextStep }));
    } catch (reason: unknown) {
      if (reason instanceof ProfileApiError && Object.keys(reason.fieldErrors).length) {
        setFieldErrors((current) => ({ ...current, ...reason.fieldErrors }));
        setError("Some fields need attention. Review the highlighted fields and try again.");
      } else {
        setError(reason instanceof Error ? reason.message : "We couldn't save your progress.");
      }
      if (reason instanceof ProfileApiError && reason.status === 401) router.replace("/login");
    } finally {
      setPending(false);
    }
  }

  async function continueStep() {
    const errors = validateOnboardingStep(profile, step);
    setFieldErrors(errors);
    if (Object.keys(errors).length) return;
    if (step === ONBOARDING_STEPS.length - 1) {
      const requiredErrors = validateOnboardingStep(profile, 0);
      Object.assign(requiredErrors, validateOnboardingStep(profile, 1));
      setFieldErrors(requiredErrors);
      if (Object.keys(requiredErrors).length) {
        setStep(Object.keys(requiredErrors).some((key) => ["fullName", "graduationYear", "degree", "fieldOfStudy"].includes(key)) ? 0 : 1);
        return;
      }
      await save(step, true);
    } else {
      await save(step + 1);
    }
  }

  if (loading) return <Card aria-busy="true"><CardContent className="py-8 text-sm text-muted-foreground">Loading saved progress…</CardContent></Card>;

  const label = (id: string, text: string, optional = false) => (
    <Label htmlFor={id}>{text}{optional ? <span className="ml-1 text-muted-foreground">(optional)</span> : null}</Label>
  );
  const errorText = (name: string) => fieldErrors[name] ? <p className="text-xs text-destructive" role="alert">{fieldErrors[name]}</p> : null;
  const progress = profileCompleteness(profile);

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <header className="space-y-2">
        <p className="text-sm font-medium text-muted-foreground">{editing ? "Your profile" : "Candidate onboarding"}</p>
        <h1 className="font-heading text-2xl font-semibold">{editing ? "Edit your candidate profile" : "Build your candidate profile"}</h1>
        <p className="text-sm text-muted-foreground">Your profile helps organize relevant roles. You can update it later.</p>
      </header>

      <Card>
        <CardHeader className="gap-4">
          <div className="flex items-center justify-between gap-4">
            <div><CardTitle>{ONBOARDING_STEPS[step].title}</CardTitle><CardDescription>{ONBOARDING_STEPS[step].description}</CardDescription></div>
            <span className="text-sm text-muted-foreground">Step {step + 1} of {ONBOARDING_STEPS.length}</span>
          </div>
          <div className="space-y-2" aria-label={`Profile ${progress}% complete`}>
            <div className="h-2 overflow-hidden rounded-full bg-muted"><div className="h-full rounded-full bg-(image:--flame) transition-all" style={{ width: `${progress}%` }} /></div>
            <p className="text-xs text-muted-foreground">Profile completeness: {progress}%</p>
          </div>
          <ol className="grid grid-cols-3 gap-2" aria-label="Onboarding steps">
            {ONBOARDING_STEPS.map((item, index) => <li key={item.title} aria-current={step === index ? "step" : undefined} className={`rounded-lg border px-3 py-2 text-xs ${step === index ? "border-foreground bg-amber/25 font-medium" : "text-muted-foreground"}`}>{index + 1}. {item.title}</li>)}
          </ol>
        </CardHeader>
        <CardContent className="space-y-5">
          {error ? <Alert variant="destructive"><AlertTitle>{Object.keys(fieldErrors).length ? "Review your details" : "Unable to save"}</AlertTitle><AlertDescription>{error}</AlertDescription></Alert> : null}
          {step === 0 && !editing ? <ResumeAutofill onBusyChange={setImporting} onDetails={applyResume} /> : null}
          {step === 0 ? (
            <fieldset disabled={importing} className="grid min-w-0 gap-4 sm:grid-cols-2">
              <div className="space-y-1.5 sm:col-span-2">{label("fullName", "Name")}<Input id="fullName" autoComplete="name" value={profile.fullName} maxLength={120} onChange={(event) => change("fullName", event.target.value)} aria-invalid={Boolean(fieldErrors.fullName)} />{errorText("fullName")}</div>
              <div className="space-y-1.5">{label("graduationYear", "Graduation year")}<Input id="graduationYear" type="number" min={1950} max={2100} value={profile.graduationYear ?? ""} onChange={(event) => change("graduationYear", event.target.value ? Number(event.target.value) : null)} aria-invalid={Boolean(fieldErrors.graduationYear)} />{errorText("graduationYear")}</div>
              <div className="space-y-1.5">{label("degree", "Degree")}<Input id="degree" value={profile.degree} maxLength={120} placeholder="e.g. Bachelor of Science" onChange={(event) => change("degree", event.target.value)} aria-invalid={Boolean(fieldErrors.degree)} />{errorText("degree")}</div>
              <div className="space-y-1.5">{label("fieldOfStudy", "Field of study")}<Input id="fieldOfStudy" value={profile.fieldOfStudy} maxLength={120} placeholder="e.g. Computer Science" onChange={(event) => change("fieldOfStudy", event.target.value)} aria-invalid={Boolean(fieldErrors.fieldOfStudy)} />{errorText("fieldOfStudy")}</div>
              <div className="space-y-1.5">{label("institution", "Institution", true)}<Input id="institution" value={profile.institution ?? ""} maxLength={160} onChange={(event) => change("institution", event.target.value)} /></div>
              <div className="space-y-1.5 sm:col-span-2">{label("location", "Location", true)}<Input id="location" autoComplete="address-level2" value={profile.location ?? ""} maxLength={160} placeholder="City or region" onChange={(event) => change("location", event.target.value)} /></div>
            </fieldset>
          ) : null}
          {step === 1 ? (
            <div className="space-y-5">
              <div className="space-y-1.5">{label("targetRoles", "Target roles")}<Input id="targetRoles" maxLength={809} value={rolesText} placeholder="e.g. Software Engineer, Data Analyst" onChange={(event) => { setRolesText(event.target.value); change("targetRoles", parseTargetRoles(event.target.value)); }} aria-invalid={Boolean(fieldErrors.targetRoles)} /><p className="text-xs text-muted-foreground">Use the titles employers write, such as Software Engineer. Separate up to 10 with commas.</p>{errorText("targetRoles")}</div>
              <fieldset className="space-y-2"><legend className="text-sm font-medium">Employment types</legend><div className="grid gap-2 sm:grid-cols-2">{EMPLOYMENT_OPTIONS.map(([value, title]) => <label key={value} className="flex items-center gap-2 text-sm"><Checkbox checked={profile.employmentTypes.includes(value)} onCheckedChange={(checked) => toggle("employmentTypes", value, checked === true)} />{title}</label>)}</div>{errorText("employmentTypes")}</fieldset>
              <div className="space-y-1.5"><Label htmlFor="experienceBand">Experience band</Label><select id="experienceBand" className="h-9 w-full rounded-lg border border-input bg-card px-3 text-sm" value={profile.experienceBand} onChange={(event) => change("experienceBand", event.target.value)} aria-invalid={Boolean(fieldErrors.experienceBand)}><option value="">Choose a band</option>{EXPERIENCE_OPTIONS.map(([value, title]) => <option key={value} value={value}>{title}</option>)}</select>{errorText("experienceBand")}</div>
              <fieldset className="space-y-2"><legend className="text-sm font-medium">Preferred work modes</legend><div className="flex flex-wrap gap-4">{WORK_MODE_OPTIONS.map(([value, title]) => <label key={value} className="flex items-center gap-2 text-sm"><Checkbox checked={profile.preferredWorkModes.includes(value)} onCheckedChange={(checked) => toggle("preferredWorkModes", value, checked === true)} />{title}</label>)}</div>{errorText("preferredWorkModes")}</fieldset>
            </div>
          ) : null}
          {step === 2 ? (
            <dl className="grid gap-3 text-sm sm:grid-cols-2">
              {([["Name", profile.fullName], ["Graduation year", profile.graduationYear], ["Degree", profile.degree], ["Field of study", profile.fieldOfStudy], ["Institution", profile.institution || "Not provided"], ["Location", profile.location || "Not provided"], ["Target roles", profile.targetRoles.join(", ")], ["Employment types", profile.employmentTypes.join(", ")], ["Experience", EXPERIENCE_OPTIONS.find(([value]) => value === profile.experienceBand)?.[1]], ["Work modes", profile.preferredWorkModes.join(", ")]] as const).map(([title, value]) => <div key={title} className="rounded-lg border p-3"><dt className="text-xs text-muted-foreground">{title}</dt><dd className="mt-1 font-medium">{value || "Not provided"}</dd></div>)}
              <p className="text-xs text-muted-foreground sm:col-span-2">Only information you provide is saved. No demographic information is requested.</p>
            </dl>
          ) : null}
          <div className="flex flex-wrap items-center justify-between gap-3 border-t pt-4">
            <Button type="button" variant="outline" disabled={pending || importing || step === 0} onClick={() => setStep((current) => current - 1)}>Back</Button>
            <div className="flex gap-2"><Button type="button" variant="outline" disabled={pending || importing} onClick={() => void save(step)}>Save progress</Button><Button type="button" disabled={pending || importing} onClick={() => void continueStep()}>{pending ? "Saving…" : step === 2 ? (editing ? "Save changes" : "Finish profile") : "Continue"}</Button></div>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
