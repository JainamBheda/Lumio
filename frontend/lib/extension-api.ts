import { api } from "./api-client.ts";

/**
 * The browser extension's connection. The key opens only the form helper, never the account, and is shown once.
 * `available` is false until the extension is switched on.
 */
export type ExtensionStatus = {
  available: boolean; storeUrl: string | null; connected: boolean; createdAt: string | null; lastUsedAt: string | null;
};

export const getExtension = () => api<ExtensionStatus>("/extension-key");
/** A key created before stops working. */
export const createExtensionKey = () => api<{ key: string; status: ExtensionStatus }>("/extension-key", { method: "POST" });
export const revokeExtensionKey = () => api<ExtensionStatus>("/extension-key", { method: "DELETE" });

/** The card's one-line state. Dates are shown as the reader's own; `format` is set by tests. */
export function extensionStateText(status: ExtensionStatus,
  format: (iso: string) => string = (iso) => new Date(iso).toLocaleDateString()): string {
  if (!status.connected || !status.createdAt) return "Not connected.";
  const used = status.lastUsedAt ? `last used on ${format(status.lastUsedAt)}` : "not used yet";
  return `Key created on ${format(status.createdAt)}, ${used}.`;
}
