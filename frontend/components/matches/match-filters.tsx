"use client";

import { FilterBar, FilterSelect } from "@/components/common/filter-bar";
import { Input } from "@/components/ui/input";
import {
  activeFilters, levelOptions, selectedLevel, type MatchFilters as Filters, type MatchSort, type MatchStatus, type MatchTab,
} from "@/lib/matches-api";

export function MatchFilters({ tab, status, filters, sort, onChange, onSort, onClear }: {
  tab: MatchTab; status: MatchStatus | null; filters: Filters; sort: MatchSort;
  onChange: (filters: Filters) => void; onSort: (sort: MatchSort) => void; onClear: () => void;
}) {
  const set = <K extends keyof Filters>(key: K, value: Filters[K]) => onChange({ ...filters, [key]: value });
  return (
    <FilterBar count={activeFilters(filters)} onClear={onClear} search={<>
      <Input aria-label="Role or job title" placeholder="Role, e.g. backend" value={filters.role} maxLength={120}
        onChange={(event) => set("role", event.target.value)} />
      <Input aria-label="Location" placeholder="City or location" value={filters.location} maxLength={120}
        onChange={(event) => set("location", event.target.value)} />
    </>}>
      <FilterSelect label="Hiring email" value={filters.email} onChange={(value) => set("email", value)}
        options={[["", "Any"], ["WITH_EMAIL", "Has a hiring email"]]} />
      <FilterSelect label="Work mode" value={filters.workMode} onChange={(value) => set("workMode", value)}
        options={[["", "Any"], ["REMOTE", "Remote"], ["HYBRID", "Hybrid"], ["ONSITE", "On-site"]]} />
      <FilterSelect label="Posted" value={filters.posted} onChange={(value) => set("posted", value)}
        options={[["", "Any time"], ["1", "Past day"], ["7", "Past week"], ["30", "Past month"]]} />
      <FilterSelect label="Level" value={selectedLevel(filters.level, tab, status)} onChange={(value) => set("level", value)}
        options={levelOptions(tab, status)} />
      {tab === "MATCHES" ? (
        <FilterSelect label="Sort by" value={sort} onChange={onSort} options={[["BEST", "Best match"], ["RECENT", "Most recent"]]} />
      ) : null}
    </FilterBar>
  );
}
