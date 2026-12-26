"use client";

import { useId, useState, type ReactNode } from "react";
import { SlidersHorizontalIcon } from "lucide-react";

import { Button } from "@/components/ui/button";

const selectClass = "h-9 w-full rounded-lg border border-input bg-card px-3 text-sm text-foreground";

/** A labelled menu for one filter. */
export function FilterSelect<T extends string>({ label, value, options, onChange }: {
  label: string; value: T; options: [T, string][]; onChange: (value: T) => void;
}) {
  return (
    <label className="grid gap-1 text-xs text-muted-foreground">
      {label}
      <select className={selectClass} value={value} onChange={(event) => onChange(event.target.value as T)}>
        {options.map(([option, text]) => <option key={option} value={option}>{text}</option>)}
      </select>
    </label>
  );
}

/**
 * The search boxes, with every other filter folded behind one button that says how many are on. `children` are the
 * folded menus.
 */
export function FilterBar({ search, count, onClear, children }: { search: ReactNode; count: number; onClear: () => void; children: ReactNode }) {
  const [open, setOpen] = useState(false);
  const panel = useId();
  return (
    <section aria-label="Search and filters" className="space-y-3">
      <div className="flex flex-wrap items-center gap-2">
        <div className="grid min-w-0 flex-1 basis-72 gap-2 sm:grid-cols-2">{search}</div>
        <Button variant="outline" aria-expanded={open} aria-controls={panel} onClick={() => setOpen((value) => !value)}>
          <SlidersHorizontalIcon aria-hidden="true" />Filters
          {count > 0 ? <span className="rounded-full bg-foreground px-1.5 text-xs text-background tabular-nums">{count}<span className="sr-only"> on</span></span> : null}
        </Button>
        {count > 0 ? <Button variant="ghost" onClick={onClear}>Clear</Button> : null}
      </div>
      <div id={panel} hidden={!open} className="rounded-xl border bg-card p-3">
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-4">{children}</div>
      </div>
    </section>
  );
}
