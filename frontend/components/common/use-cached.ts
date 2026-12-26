"use client";

import { useEffect, useState } from "react";

import { pageCache } from "@/lib/page-cache";

export type Loaded<T> = { data: T | null; error: string };

/**
 * One part of a page: the last copy at once when there is one, then a fresh copy each time the page is shown. A failed
 * reload keeps showing the copy there is. `load` must keep its identity between renders.
 */
export function useCached<T>(key: string, load: () => Promise<T>, unavailable: string): Loaded<T> {
  const [state, setState] = useState<Loaded<T>>(() => ({ data: pageCache.get<T>(key), error: "" }));
  useEffect(() => {
    let active = true;
    pageCache.load(key, load)
      .then((data) => { if (active) setState({ data, error: "" }); })
      .catch((problem: unknown) => {
        if (active) setState((current) => current.data ? current : { data: null, error: problem instanceof Error ? problem.message : unavailable });
      });
    return () => { active = false; };
  }, [key, load, unavailable]);
  return state;
}
