"use client";

import { useEffect, useState, type FormEvent } from "react";

import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import {
  ANSWER_FIELDS, answerProblems, cleanDetails, deleteAnswer, getApplicationAnswers, parseCountries, saveAnswer,
  saveAnswerDetails, type AnswerDetails, type ApplicationAnswers, type SavedAnswer,
} from "@/lib/application-answers-api";

const text = (problem: unknown, fallback: string) => problem instanceof Error ? problem.message : fallback;

/** The answers application forms keep asking for. The candidate types them, and nothing is sent to anyone from here. */
export function ApplicationAnswersCard() {
  const [answers, setAnswers] = useState<ApplicationAnswers | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    let live = true;
    getApplicationAnswers().then((value) => { if (live) setAnswers(value); })
      .catch((problem: unknown) => { if (live) setError(text(problem, "Your answers are unavailable.")); });
    return () => { live = false; };
  }, []);

  return (
    <Card id="application-answers" className="scroll-mt-20">
      <CardHeader>
        <CardTitle>Application answers</CardTitle>
        <CardDescription>
          What application forms ask every time. Keep your answers here so you don&apos;t type them again. Every field is
          optional, and Pentalamp never shares them with an employer by itself.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-6 text-sm">
        {error ? (
          <Alert variant="destructive" aria-live="assertive">
            <AlertTitle>Something went wrong</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        ) : null}
        {answers ? (
          <>
            <DetailsForm answers={answers} onSaved={setAnswers} />
            <SavedAnswers saved={answers.saved} max={answers.maxSaved} onChange={(saved) => setAnswers({ ...answers, saved })} />
          </>
        ) : error ? null : (
          <div className="grid gap-4 sm:grid-cols-2" aria-busy="true" aria-label="Loading your answers">
            {[1, 2, 3, 4].map((n) => <Skeleton key={n} className="h-14 w-full" />)}
          </div>
        )}
      </CardContent>
    </Card>
  );
}

function DetailsForm({ answers, onSaved }: { answers: ApplicationAnswers; onSaved: (answers: ApplicationAnswers) => void }) {
  const [details, setDetails] = useState<AnswerDetails>(answers.details);
  const [countries, setCountries] = useState(answers.details.workCountries.join(", "));
  const [showProblems, setShowProblems] = useState(false);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState("");
  const [failed, setFailed] = useState(false);

  const current = cleanDetails({ ...details, workCountries: parseCountries(countries) });
  const changed = JSON.stringify(current) !== JSON.stringify(cleanDetails(answers.details));
  const problems = showProblems ? answerProblems(current) : {};

  function change(next: Partial<AnswerDetails>) {
    setDetails({ ...details, ...next });
    setMessage("");
  }

  async function save(event: FormEvent) {
    event.preventDefault();
    const found = answerProblems(current);
    setShowProblems(true);
    if (Object.keys(found).length) {
      document.getElementById(`answer-${Object.keys(found)[0]}`)?.focus();
      return;
    }
    setSaving(true);
    try {
      const saved = await saveAnswerDetails(current);
      setDetails(saved.details);
      setCountries(saved.details.workCountries.join(", "));
      onSaved(saved);
      setFailed(false);
      setMessage("Saved.");
    } catch (problem) {
      setFailed(true);
      setMessage(text(problem, "Your answers could not be saved."));
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={save} noValidate className="space-y-4">
      <div className="grid gap-4 sm:grid-cols-2">
        {ANSWER_FIELDS.map((field) => {
          const offer = field.key in answers.fromCv ? answers.fromCv[field.key as keyof typeof answers.fromCv] : null;
          const id = `answer-${field.key}`;
          const problem = problems[field.key];
          return (
            <div key={field.key} className="space-y-1.5">
              <Label htmlFor={id}>{field.label}</Label>
              <Input id={id} type={field.type} inputMode={field.type === "text" ? undefined : field.type} maxLength={field.max}
                autoComplete={field.autoComplete ?? "off"} placeholder={field.placeholder} value={details[field.key] ?? ""}
                onChange={(event) => change({ [field.key]: event.target.value })}
                aria-invalid={problem ? true : undefined} aria-describedby={problem || field.hint ? `${id}-note` : undefined} />
              {problem ? <p id={`${id}-note`} role="alert" className="text-xs text-destructive">{problem}</p>
                : field.hint ? <p id={`${id}-note`} className="text-xs text-muted-foreground">{field.hint}</p> : null}
              {offer && !details[field.key]?.trim() ? (
                <button type="button" className="link-brand block max-w-full truncate text-left text-xs" onClick={() => change({ [field.key]: offer })}>
                  Use {offer} from your CV
                </button>
              ) : null}
            </div>
          );
        })}
        <div className="space-y-1.5">
          <Label htmlFor="answer-countries">Countries you can work in without sponsorship</Label>
          <Input id="answer-countries" value={countries} maxLength={400} placeholder="India"
            onChange={(event) => { setCountries(event.target.value); setMessage(""); }} aria-describedby="answer-countries-note" />
          <p id="answer-countries-note" className="text-xs text-muted-foreground">Separate several with commas.</p>
        </div>
      </div>
      <fieldset className="space-y-1.5">
        <legend className="font-medium">Willing to relocate</legend>
        <div className="flex flex-wrap gap-4">
          {([["Yes", true], ["No", false], ["Decide each time", null]] as const).map(([label, value]) => (
            <label key={label} className="flex items-center gap-2">
              <input type="radio" name="answer-relocate" checked={details.willingToRelocate === value}
                onChange={() => change({ willingToRelocate: value })} />
              {label}
            </label>
          ))}
        </div>
      </fieldset>
      <div className="flex flex-wrap items-center gap-3">
        <Button type="submit" size="sm" disabled={saving || !changed}>{saving ? "Saving…" : "Save answers"}</Button>
        {message ? <p role="status" className={failed ? "text-destructive" : "text-muted-foreground"}>{message}</p> : null}
      </div>
    </form>
  );
}

function SavedAnswers({ saved, max, onChange }: { saved: SavedAnswer[]; max: number; onChange: (saved: SavedAnswer[]) => void }) {
  const [editing, setEditing] = useState<{ question: string; answer: string; known: boolean } | null>(null);
  const [pending, setPending] = useState(false);
  const [problem, setProblem] = useState("");

  async function save(event: FormEvent) {
    event.preventDefault();
    if (!editing || !editing.question.trim() || !editing.answer.trim()) return;
    setPending(true);
    setProblem("");
    try {
      const result = await saveAnswer(editing.question.trim(), editing.answer.trim());
      onChange([result, ...saved.filter((entry) => entry.id !== result.id)]);
      setEditing(null);
    } catch (failure) {
      setProblem(text(failure, "That answer could not be saved."));
    } finally {
      setPending(false);
    }
  }

  async function remove(entry: SavedAnswer) {
    setPending(true);
    setProblem("");
    try {
      await deleteAnswer(entry.id);
      onChange(saved.filter((other) => other.id !== entry.id));
    } catch (failure) {
      setProblem(text(failure, "That answer could not be deleted."));
    } finally {
      setPending(false);
    }
  }

  return (
    <section className="space-y-3 border-t pt-4" aria-label="Answers to other questions">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h3 className="font-medium">Other questions</h3>
          <p className="text-xs text-muted-foreground">
            Pentalamp doesn&apos;t keep answers about gender, caste, religion, health, identity documents or consent.
          </p>
        </div>
        {editing ? null : (
          <Button type="button" variant="outline" size="sm" disabled={saved.length >= max}
            onClick={() => { setProblem(""); setEditing({ question: "", answer: "", known: false }); }}>Add an answer</Button>
        )}
      </div>
      {editing ? (
        <form onSubmit={save} className="space-y-3 rounded-lg border p-3">
          <div className="space-y-1.5">
            <Label htmlFor="saved-question">Question</Label>
            <Input id="saved-question" autoFocus={!editing.known} required maxLength={300} readOnly={editing.known} value={editing.question}
              placeholder="How did you hear about us?" onChange={(event) => setEditing({ ...editing, question: event.target.value })} />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="saved-answer">Your answer</Label>
            <Textarea id="saved-answer" autoFocus={editing.known} required rows={3} maxLength={3000} value={editing.answer}
              onChange={(event) => setEditing({ ...editing, answer: event.target.value })} />
          </div>
          <div className="flex gap-2">
            <Button type="submit" size="sm" disabled={pending || !editing.question.trim() || !editing.answer.trim()}>{pending ? "Saving…" : "Save answer"}</Button>
            <Button type="button" size="sm" variant="ghost" disabled={pending} onClick={() => { setEditing(null); setProblem(""); }}>Cancel</Button>
          </div>
        </form>
      ) : null}
      {problem ? <p role="alert" className="text-destructive">{problem}</p> : null}
      {saved.length ? (
        <ul className="divide-y rounded-lg border">
          {saved.map((entry) => (
            <li key={entry.id} className="flex flex-wrap items-start justify-between gap-2 p-3">
              <div className="min-w-0 flex-1 basis-56">
                <p className="font-medium break-words">{entry.question}</p>
                <p className="mt-0.5 line-clamp-3 break-words whitespace-pre-wrap text-muted-foreground">{entry.answer}</p>
              </div>
              <div className="flex gap-1">
                <Button type="button" variant="ghost" size="sm" disabled={pending} aria-label={`Edit the answer to ${entry.question}`}
                  onClick={() => { setProblem(""); setEditing({ question: entry.question, answer: entry.answer, known: true }); }}>Edit</Button>
                <Button type="button" variant="ghost" size="sm" disabled={pending} aria-label={`Delete the answer to ${entry.question}`}
                  onClick={() => void remove(entry)}>Delete</Button>
              </div>
            </li>
          ))}
        </ul>
      ) : editing ? null : <p className="text-muted-foreground">No other answers saved yet.</p>}
    </section>
  );
}
