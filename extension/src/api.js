import { API_ORIGIN } from "./config.js";

export class ApiError extends Error {
  constructor(message, status) {
    super(message);
    this.status = status;
  }
}

/** Calls Pentalamp with the connection key. No cookies are sent: the key is the only credential. */
export async function call(key, path, body) {
  let response;
  try {
    response = await fetch(`${API_ORIGIN}/api/v1/extension${path}`, {
      method: body === undefined ? "GET" : "POST",
      headers: { Authorization: `Bearer ${key}`, ...(body === undefined ? {} : { "Content-Type": "application/json" }) },
      body: body === undefined ? undefined : JSON.stringify(body),
      credentials: "omit",
      cache: "no-store",
    });
  } catch {
    throw new ApiError("Pentalamp can't be reached. Check your connection and try again.", 0);
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => ({}));
    throw new ApiError(response.status === 401 ? "This connection has ended. Create a new key in Pentalamp and paste it here."
      : problem.detail ?? "That didn't work. Try again.", response.status);
  }
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}
