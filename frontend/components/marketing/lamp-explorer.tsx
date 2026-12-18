"use client";

import Link from "next/link";
import { useState } from "react";
import { ArrowRightIcon } from "lucide-react";

import { cn } from "@/lib/utils";

/**
 * The five panels of the logo, clockwise from the top left, in logo picture coordinates (percent). `out` is how far a
 * panel moves away from the light when it is chosen.
 */
const PANELS = [
  { clip: "50.9% 44.9%, 12% 32%, 23% 3%, 50.8% 3%", out: ["-1.2%", "-1.8%"] },
  { clip: "50.9% 44.9%, 50.9% 6%, 81% 6%, 92% 32%", out: ["1.4%", "-1.6%"] },
  { clip: "50.9% 44.9%, 90% 32.5%, 101% 64%, 76.5% 81%", out: ["2%", ".6%"] },
  { clip: "50.9% 44.9%, 76% 77.5%, 48% 99%, 24% 80.5%", out: ["0%", "2.2%"] },
  { clip: "50.9% 44.9%, 26% 78.5%, 0% 58%, 10.5% 32%", out: ["-2%", ".6%"] },
] as const;

const STEPS = [
  { title: "Add your CV", text: "Upload it once, then check every detail Pentalamp read before it is used.", href: "/resume", action: "Add your CV" },
  { title: "See what fits", text: "Jobs are ranked against your confirmed CV and the titles you want, with the reason for each.", href: "/jobs", action: "See your matches" },
  { title: "Draft the email", text: "Auto Apply writes to the hiring address an employer has published. Addresses are never guessed.", href: "/jobs", action: "Pick a job" },
  { title: "You click Send", text: "Read it, edit it, then send it from your own Gmail or mail app. Nothing goes out without you.", href: "/outreach", action: "Open Outreach" },
  { title: "Track applications", text: "Move each application through its stages and set follow-up reminders.", href: "/applications", action: "Open your tracker" },
] as const;

/**
 * The logo as a map of the product: choosing a step lights its panel, and choosing a panel opens its step. `children`
 * is the headline shown beside the lamp.
 */
export function LampExplorer({ children }: { children: React.ReactNode }) {
  const [active, setActive] = useState(0);

  return (
    <div className="grid items-center gap-x-12 gap-y-10 md:grid-cols-[minmax(0,1.35fr)_minmax(0,1fr)]">
      {children}
      {/* The list does the same with buttons, so the picture stays out of the keyboard and screen reader order. */}
      <div aria-hidden="true" className="lamp-glow relative mx-auto aspect-square w-full max-w-60 md:max-w-sm">
        <svg viewBox="0 0 680 680" className="absolute inset-0 size-full">
          <polygon fill="#fff" points="88,214 163,26 338,26 352,50 540,50 610,212 596,234 667,425 522,530 500,520 325,650 178,543 180,518 13,389 69,224" />
        </svg>
        <div className="lamp-unlit" />
        {PANELS.map((panel, index) => (
          <div key={STEPS[index].title} className="lamp-panel" onClick={() => setActive(index)} data-lit={index <= active}
            data-active={index === active}
            style={{ clipPath: `polygon(${panel.clip})`, "--out-x": panel.out[0], "--out-y": panel.out[1] } as React.CSSProperties} />
        ))}
      </div>

      <ol id="how-it-works" aria-label="How it works" className="grid scroll-mt-6 items-start gap-2 md:col-span-2 lg:grid-cols-5">
        {STEPS.map((step, index) => {
          const open = index === active;
          return (
            <li key={step.title} className={cn("rounded-xl border transition-colors",
              open ? "border-brand/60 bg-background/90" : "border-border bg-background/80 hover:border-foreground/40")}>
              <h2>
                <button type="button" aria-expanded={open} aria-controls={`lamp-step-${index}`} onClick={() => setActive(index)}
                  className="flex w-full items-center gap-3 rounded-xl px-4 py-3 text-left font-medium">
                  <span className={cn("flex size-7 shrink-0 items-center justify-center rounded-full border text-xs font-semibold tabular-nums transition-colors",
                    index <= active ? "border-transparent bg-brand text-brand-foreground" : "bg-background/60 text-foreground")}>
                    {index + 1}
                  </span>
                  {step.title}
                </button>
              </h2>
              <div id={`lamp-step-${index}`} hidden={!open} className="space-y-2 pr-4 pb-4 pl-14 text-sm leading-6 lg:pl-4">
                <p className="text-foreground/85">{step.text}</p>
                <Link href={step.href} className="inline-flex items-center gap-1 font-medium text-brand underline-offset-4 hover:underline">
                  {step.action}<ArrowRightIcon className="size-4" aria-hidden="true" />
                </Link>
              </div>
            </li>
          );
        })}
      </ol>
    </div>
  );
}
