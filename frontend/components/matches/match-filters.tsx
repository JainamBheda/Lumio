"use client";

import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";
import {
  activeFilters, levelOptions, selectedLevel, type MatchFilters as Filters, type MatchSort, type MatchStatus, type MatchTab,
} from "@/lib/matches-api";

const selectClass = "h-9 w-full rounded-lg border border-input bg-background px-3 text-sm text-foreground";

function Select<T extends string>({ label, value, options, onChange }: {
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

export function MatchFilters({ tab, status, filters, sort, onChange, onSort, onClear }: {
  tab: MatchTab; status: MatchStatus | null; filters: Filters; sort: MatchSort;
  onChange: (filters: Filters) => void; onSort: (sort: MatchSort) => void; onClear: () => void;
}) {
  const set = <K extends keyof Filters>(key: K, value: Filters[K]) => onChange({ ...filters, [key]: value });
  const count = activeFilters(filters);
  return (
    <section aria-label="Filters" className="space-y-3">
      <div className="grid gap-3 sm:grid-cols-2">
        <Input aria-label="Role or job title" placeholder="Role, e.g. backend or data analyst" value={filters.role} maxLength={120}
          onChange={(event) => set("role", event.target.value)} />
        <Input aria-label="Location" placeholder="City or location" value={filters.location} maxLength={120}
          onChange={(event) => set("location", event.target.value)} />
      </div>
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-5">
        <Select label="Work mode" value={filters.workMode} onChange={(value) => set("workMode", value)}
          options={[["", "Any"], ["REMOTE", "Remote"], ["HYBRID", "Hybrid"], ["ONSITE", "On-site"]]} />
        <Select label="Posted" value={filters.posted} onChange={(value) => set("posted", value)}
          options={[["", "Any time"], ["1", "Past day"], ["7", "Past week"], ["30", "Past month"]]} />
        <Select label="Level" value={selectedLevel(filters.level, tab, status)} onChange={(value) => set("level", value)}
          options={levelOptions(tab, status)} />
        <Select label="Hiring email" value={filters.email} onChange={(value) => set("email", value)}
          options={[["", "Any"], ["WITH_EMAIL", "Has a hiring email"]]} />
        {tab === "MATCHES" ? (
          <Select label="Sort by" value={sort} onChange={onSort} options={[["BEST", "Best match"], ["RECENT", "Most recent"]]} />
        ) : null}
      </div>
      {count > 0 ? (
        <Button size="sm" variant="ghost" onClick={onClear}>Clear {count} {count === 1 ? "filter" : "filters"}</Button>
      ) : null}
    </section>
  );
}
