/** The address people write to about their data, or null while none is set (or it isn't an address). */
export function contactEmail(value: string | undefined): string | null {
  const email = value?.trim() ?? "";
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) ? email : null;
}

/** Who runs Pentalamp, as named on the privacy and terms pages. */
export const legal = {
  name: "PentaLamp",
  updated: "20 December 2026",
  contactEmail: contactEmail(process.env.NEXT_PUBLIC_CONTACT_EMAIL),
} as const;
