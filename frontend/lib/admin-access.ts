import type { Session } from "./auth-api.ts";

/** "checking" until the session answers; anything but a confirmed administrator is "denied". */
export type AdminAccess = "checking" | "admin" | "denied";

export const ADMIN_HREF = "/admin";

/**
 * Asks the backend whether the signed-in account is an administrator. Failures (signed out, network,
 * server error) count as denied, so the admin section never appears by accident. This only decides what
 * to show: every admin API is enforced by the backend.
 */
export async function resolveAdminAccess(loadSession: () => Promise<Session>): Promise<"admin" | "denied"> {
  try {
    return (await loadSession()).admin === true ? "admin" : "denied";
  } catch {
    return "denied";
  }
}

/** Navigation entries the account may see: the admin section only for administrators. */
export function visibleSections<T extends { href: string }>(sections: readonly T[], admin: boolean): T[] {
  return sections.filter((section) => section.href !== ADMIN_HREF || admin);
}

export function isAdminPath(pathname: string | null): boolean {
  return pathname === ADMIN_HREF || pathname?.startsWith(`${ADMIN_HREF}/`) === true;
}
