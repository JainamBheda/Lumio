/**
 * The last copy of what pages loaded, so going back to one shows it at once while a fresh copy loads behind it. Kept in
 * this tab's memory only: never in browser storage, gone on reload, and forgotten when an account signs in.
 */
const LIMIT = 60;

type Entry = { value: unknown; at: number };

export function createPageCache(now: () => number = Date.now, limit = LIMIT) {
  const entries = new Map<string, Entry>();
  // Bumped by clear(), so an answer asked for by an earlier account is never kept.
  let generation = 0;

  function remember<T>(key: string, value: T) {
    entries.delete(key);
    entries.set(key, { value, at: now() });
    while (entries.size > limit) entries.delete(entries.keys().next().value as string);
  }

  return {
    get: <T>(key: string): T | null => (entries.get(key)?.value as T | undefined) ?? null,
    /** How old the copy is, in milliseconds; Infinity when there is none. */
    age: (key: string) => { const entry = entries.get(key); return entry ? now() - entry.at : Infinity; },
    remember,
    /** Loads a fresh copy and keeps it, unless the cache was cleared meanwhile. */
    async load<T>(key: string, fetcher: () => Promise<T>): Promise<T> {
      const started = generation;
      const value = await fetcher();
      if (started === generation) remember(key, value);
      return value;
    },
    /** Drops the copies whose key starts with `prefix`. */
    forget(prefix: string) {
      for (const key of [...entries.keys()]) if (key.startsWith(prefix)) entries.delete(key);
    },
    /** Whether an account has used this tab since the page loaded. */
    used: () => entries.size > 0,
    clear() {
      generation += 1;
      entries.clear();
    },
  };
}

export const pageCache = createPageCache();
