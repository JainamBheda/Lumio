"use client";

import { useEffect, useState, useSyncExternalStore, type ReactNode } from "react";

import { cn } from "@/lib/utils";

export type Section = {
  id: string;
  label: string;
  /** How many things in it wait for the person; shown when above zero. */
  count?: number;
  /** Ids of cards inside, so a link to `#id` opens the section that holds it. */
  anchors?: string[];
  content: ReactNode;
};

const subscribe = (notify: () => void) => {
  window.addEventListener("hashchange", notify);
  window.addEventListener("popstate", notify);
  return () => {
    window.removeEventListener("hashchange", notify);
    window.removeEventListener("popstate", notify);
  };
};
const readHash = () => window.location.hash.slice(1);

/** Opens a section from elsewhere on the page. */
export function openSection(id: string) {
  window.history.replaceState(window.history.state, "", `#${id}`);
  window.dispatchEvent(new Event("hashchange"));
}

/**
 * A long page as a few sections, one shown at a time. The address's `#` names the section, or a card inside it. A section
 * loads when it is first opened and keeps what was typed in it afterwards.
 */
export function SectionTabs({ label, sections }: { label: string; sections: Section[] }) {
  const hash = useSyncExternalStore(subscribe, readHash, () => "");
  const active = (sections.find((section) => section.id === hash || section.anchors?.includes(hash)) ?? sections[0]).id;
  const [opened, setOpened] = useState([active]);
  if (!opened.includes(active)) setOpened([...opened, active]);

  // The card a link points at isn't on the page until its section opens, so the browser can't scroll to it.
  const anchor = hash && hash !== active ? hash : "";
  useEffect(() => {
    if (anchor) document.getElementById(anchor)?.scrollIntoView({ block: "start" });
  }, [anchor]);

  return (
    <div className="space-y-5">
      <div role="group" aria-label={label} className="flex gap-1 overflow-x-auto border-b">
        {sections.map((section) => (
          <button key={section.id} type="button" aria-pressed={section.id === active} onClick={() => openSection(section.id)}
            className={cn("-mb-px flex shrink-0 items-center gap-2 border-b-2 px-3 py-2 text-sm transition-colors",
              section.id === active ? "border-brand font-medium text-foreground" : "border-transparent text-muted-foreground hover:text-foreground")}>
            {section.label}
            {section.count ? <span className="rounded-full bg-foreground px-1.5 text-xs text-background tabular-nums">{section.count}</span> : null}
          </button>
        ))}
      </div>
      {sections.filter((section) => section.id === active || opened.includes(section.id)).map((section) => (
        <section key={section.id} aria-label={section.label} hidden={section.id !== active} className="space-y-5">{section.content}</section>
      ))}
    </div>
  );
}
