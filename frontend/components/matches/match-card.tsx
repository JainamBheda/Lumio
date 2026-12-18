"use client";

import Link from "next/link";
import { BookmarkIcon, CheckIcon, EyeIcon, EyeOffIcon, ExternalLinkIcon, MailIcon, SendIcon } from "lucide-react";

import { CompanyLogo } from "@/components/app/company-logo";
import { Button } from "@/components/ui/button";
import { attribution, freshness } from "@/lib/job-search";
import { eligibilityLabel } from "@/lib/match-labels";
import {
  labelText, metaLine, postedAgo, signalTone, skillChips, type MatchCard as Card, type MatchChange, type Tone,
} from "@/lib/matches-api";
import { outreachHref, type EmailOffer } from "@/lib/outreach-api";
import { cn } from "@/lib/utils";

const SCORE_STYLES: Record<string, string> = {
  STRONG: "text-pumpkin",
  GOOD: "text-amber",
  FAIR: "text-salmon",
  NONE: "text-muted-foreground",
};
const DOTS: Record<Tone, string> = {
  good: "bg-pumpkin",
  partial: "bg-amber",
  weak: "bg-salmon",
  unknown: "bg-muted-foreground/40",
};

const RING = 2 * Math.PI * 20;

/** The fit estimate as a ring that fills with the score, its number inside and its label below. */
function ScoreRing({ score, label }: { score: number | null; label: Card["label"] }) {
  return (
    <div className="flex w-20 shrink-0 flex-col items-center gap-1 text-center sm:w-24">
      <div className="relative size-14">
        <svg viewBox="0 0 48 48" className={cn("size-full -rotate-90", SCORE_STYLES[label ?? "NONE"])} aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="5">
          <circle cx="24" cy="24" r="20" className="stroke-foreground/10" />
          {score ? <circle cx="24" cy="24" r="20" strokeLinecap="round" strokeDasharray={RING} strokeDashoffset={RING * (1 - score / 100)} /> : null}
        </svg>
        <span className="absolute inset-0 flex items-center justify-center text-sm font-semibold tabular-nums">{score === null ? "–" : `${score}%`}</span>
      </div>
      <span className="text-[11px] leading-tight font-medium">{score === null ? "Not enough data" : labelText(label)}</span>
    </div>
  );
}

function Signal({ name, fit, detail }: { name: string; fit: string; detail: string }) {
  return (
    <li className="flex items-start gap-2 text-sm">
      <span className={cn("mt-1.5 size-2 shrink-0 rounded-full", DOTS[signalTone(fit)])} aria-hidden="true" />
      <span><span className="font-medium">{name}:</span> <span className="text-muted-foreground">{detail}</span></span>
    </li>
  );
}

export function MatchCard({ card, email, onAutoApply, onChange, pending }: {
  card: Card; email: EmailOffer; pending: boolean; onAutoApply: () => void; onChange: (change: MatchChange) => void;
}) {
  const chips = skillChips(card.matchedSkills, card.missingSkills);
  const state = freshness(card);
  const credit = attribution(card);
  const posted = postedAgo(card.postedAt);
  const notEligible = card.eligibility === "NOT_ELIGIBLE";

  return (
    <article className="lift rounded-xl border bg-card p-4 sm:p-5" aria-labelledby={`match-${card.id}`}>
      <div className="flex gap-3 sm:gap-4">
        <CompanyLogo company={card.company} companyId={card.companyId} hasLogo={card.companyLogo} />
        <div className="min-w-0 flex-1 space-y-1">
          <h2 id={`match-${card.id}`} className="font-semibold leading-snug">
            <Link className="decoration-pumpkin decoration-2 underline-offset-4 hover:underline" href={`/jobs/${card.id}`}>{card.title}</Link>
          </h2>
          <p className="text-sm">{card.company}</p>
          <p className="text-xs text-muted-foreground">{[metaLine(card), posted].filter(Boolean).join(" · ")}</p>
        </div>
        <ScoreRing score={card.score} label={card.label} />
      </div>

      <ul className="mt-4 space-y-1.5" aria-label="Why this matches">
        <Signal name="Title" fit={card.signals.title.fit} detail={card.signals.title.detail} />
        <Signal name="Experience" fit={card.signals.experience.fit} detail={card.signals.experience.detail} />
        <Signal name="Skills" fit={card.signals.skills.fit} detail={card.signals.skills.detail} />
      </ul>

      {chips.shown.length > 0 ? (
        <ul className="mt-3 flex flex-wrap gap-1.5" aria-label="Skills the listing names">
          {chips.shown.map((chip) => (
            <li key={chip.name} className={cn("inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-xs",
              chip.held ? "border-amber bg-amber/20" : "border-dashed text-muted-foreground")}>
              {chip.held ? <CheckIcon className="size-3" aria-hidden="true" /> : null}
              {chip.name}<span className="sr-only">{chip.held ? " (on your CV)" : " (not on your CV)"}</span>
            </li>
          ))}
          {chips.more > 0 ? <li className="px-1 py-0.5 text-xs text-muted-foreground">+{chips.more} more</li> : null}
        </ul>
      ) : null}

      {notEligible && card.explanation ? (
        <p className="mt-3 rounded-md bg-amber/20 px-3 py-2 text-xs">
          {eligibilityLabel(card.eligibility)}: {card.explanation}
        </p>
      ) : null}

      <div className="mt-4 flex flex-wrap items-center justify-between gap-3 border-t pt-3">
        <p className={cn("text-xs", state.reliable ? "text-muted-foreground" : "text-warning")}>
          {state.label} · {credit.credit} · <a className="underline" href={credit.href} target="_blank" rel="noreferrer">{credit.linkLabel}</a>
        </p>
        <div className="flex flex-wrap gap-2">
          {card.hidden ? (
            <Button size="sm" variant="outline" disabled={pending} onClick={() => onChange("unhide")} aria-label={`Show ${card.title} in Matches again`}>
              <EyeIcon aria-hidden="true" />Unhide
            </Button>
          ) : (
            <Button size="sm" variant="ghost" disabled={pending} onClick={() => onChange("hide")} aria-label={`Hide ${card.title}`}>
              <EyeOffIcon aria-hidden="true" />Hide
            </Button>
          )}
          <Button size="sm" variant={card.saved ? "secondary" : "outline"} disabled={pending || (card.status !== "ACTIVE" && !card.saved)}
            onClick={() => onChange(card.saved ? "unsave" : "save")} aria-pressed={card.saved}
            aria-label={`${card.saved ? "Remove saved" : "Save"} ${card.title}`}>
            <BookmarkIcon aria-hidden="true" className={card.saved ? "animate-pop fill-primary text-primary" : undefined} />{card.saved ? "Saved" : "Save"}
          </Button>
          {email?.kind === "OPEN" ? (
            <Button size="sm" variant="outline" asChild>
              <Link href={outreachHref(email.draftId)} aria-label={`Open the email for ${card.title} at ${card.company}`}>
                <MailIcon aria-hidden="true" />Open email
              </Link>
            </Button>
          ) : null}
          {card.status === "ACTIVE" ? (
            <Button size="sm" variant="outline" asChild>
              <a href={card.applyUrl} target="_blank" rel="noreferrer">Apply on site<ExternalLinkIcon aria-hidden="true" /></a>
            </Button>
          ) : null}
          {email?.kind === "APPLY" ? (
            <Button size="sm" className="max-sm:h-10 max-sm:w-full" disabled={pending} onClick={onAutoApply}
              aria-label={`Auto Apply to ${card.title} at ${card.company}: draft the email and open it in Outreach`}>
              <SendIcon aria-hidden="true" />Auto Apply
            </Button>
          ) : null}
        </div>
      </div>
    </article>
  );
}

export function MatchCardSkeleton() {
  return (
    <div className="rounded-xl border bg-card p-5" aria-hidden="true">
      <div className="flex gap-4">
        <div className="size-11 animate-pulse rounded-lg bg-muted" />
        <div className="flex-1 space-y-2">
          <div className="h-4 w-2/3 animate-pulse rounded bg-muted" />
          <div className="h-3 w-1/3 animate-pulse rounded bg-muted" />
          <div className="h-3 w-1/2 animate-pulse rounded bg-muted" />
        </div>
        <div className="mx-3 size-14 animate-pulse rounded-full bg-muted" />
      </div>
      <div className="mt-4 space-y-2">
        <div className="h-3 w-3/4 animate-pulse rounded bg-muted" />
        <div className="h-3 w-2/3 animate-pulse rounded bg-muted" />
        <div className="h-3 w-1/2 animate-pulse rounded bg-muted" />
      </div>
    </div>
  );
}
