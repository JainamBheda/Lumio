/** Shows an instant in a named time zone, with the zone, so it cannot be misread. */
export function formatInZone(value: string, timeZone: string): string {
  const date = new Date(value);
  const options: Intl.DateTimeFormatOptions = { dateStyle: "medium", timeStyle: "short" };
  try {
    return `${new Intl.DateTimeFormat("en-IN", { ...options, timeZone }).format(date)} (${timeZone})`;
  } catch {
    return `${new Intl.DateTimeFormat("en-IN", { ...options, timeZone: "UTC" }).format(date)} (UTC)`;
  }
}

/** Converts a datetime-local value, which is in the browser's zone, to an instant. */
export function localInputToIso(value: string): string | null {
  const date = new Date(value);
  return value && !Number.isNaN(date.getTime()) ? date.toISOString() : null;
}

/** The browser-zone value for a datetime-local input. */
export function toLocalInput(date: Date): string {
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}
