import { api } from "./api-client.ts";

/**
 * The candidate's connected Gmail. Lumio asks Google only for permission to send email; it can't read, delete or
 * change mail. `reconnect` means Google stopped accepting the connection and it must be made again.
 */
export type GmailStatus = {
  available: boolean; connected: boolean; reconnect: boolean; address: string | null; connectedAt: string | null;
};

export const getGmail = () => api<GmailStatus>("/gmail");
/** Returns Google's consent page; the browser goes there with a full-page navigation. */
export const connectGmail = () => api<{ url: string }>("/gmail/connect", { method: "POST" });
export const disconnectGmail = () => api<GmailStatus>("/gmail", { method: "DELETE" });

/** Only Google's own consent page is followed, never another address. */
export function isGoogleConsentUrl(url: string, allowed = "https://accounts.google.com"): boolean {
  try {
    const parsed = new URL(url);
    return `${parsed.protocol}//${parsed.host}` === allowed;
  } catch {
    return false;
  }
}

export type GmailNotice = { tone: "success" | "error"; title: string; text: string };

/** What happened when the candidate came back from Google, from `?gmail=` on the settings page. */
export function gmailNotice(value: string | string[] | null | undefined): GmailNotice | null {
  const result = Array.isArray(value) ? value[0] : value;
  switch (result) {
    case "connected":
      return { tone: "success", title: "Gmail connected", text: "Emails you choose to send now go out from your own inbox." };
    case "denied":
      return { tone: "error", title: "Gmail not connected", text: "You didn't give permission, so nothing changed." };
    case "missing-scope":
      return { tone: "error", title: "Gmail not connected",
        text: "Pentalamp needs the permission to send email. Connect again and leave “Send email on your behalf” ticked." };
    case "extra-scope":
      return { tone: "error", title: "Gmail not connected",
        text: "Google granted more than Pentalamp asked for, so Pentalamp turned the connection down. Connect again." };
    case "expired":
      return { tone: "error", title: "Gmail not connected",
        text: "That connection attempt expired or came from another session. Start again from this page." };
    case "unavailable":
      return { tone: "error", title: "Gmail not connected", text: "Sending from Gmail isn't switched on yet." };
    case "failed":
      return { tone: "error", title: "Gmail not connected", text: "Google didn't confirm the connection. Try again in a moment." };
    default:
      return null;
  }
}

/** The settings card's one-line state. */
export function gmailStateText(status: GmailStatus): string {
  if (!status.available) return "Sending from Gmail isn't switched on yet. You can still copy emails or open them in your mail app.";
  if (status.connected && status.address) return `Connected as ${status.address}. Emails go out only when you click Send.`;
  if (status.reconnect) {
    return `Google stopped accepting the connection${status.address ? ` for ${status.address}` : ""}. Reconnect to keep sending.`;
  }
  return "Not connected. Connect Gmail to send the emails you approve from your own inbox.";
}
