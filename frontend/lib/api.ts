// One small fetch helper for the whole app.
// - adds "Authorization: Bearer <token>" when the user is logged in
// - turns the backend error JSON {timestamp,status,error,message,path,details?} into an ApiError
// - on 401 with a token: the token is expired or invalid, so it is cleared and the user goes to /login
// All URLs are relative (/api/..., /graphql): next.config.ts proxies them to the backend.

const TOKEN_KEY = "eventhub.token";

/*
 * Token storage: localStorage.
 * Tradeoff: any script running on the page can read localStorage, so an XSS bug could steal the token.
 * An httpOnly cookie set by the server is safer (JavaScript cannot read it), but it needs cookie handling
 * and CSRF protection on the backend. For a demo client of a stateless Bearer-token API, localStorage
 * keeps the code short and easy to follow.
 */
const listeners = new Set<() => void>();

export function getToken(): string | null {
  return typeof window === "undefined" ? null : localStorage.getItem(TOKEN_KEY);
}

export function setToken(token: string | null) {
  if (token) localStorage.setItem(TOKEN_KEY, token);
  else localStorage.removeItem(TOKEN_KEY);
  listeners.forEach((l) => l());
}

/** Lets React re-render when the token changes (used with useSyncExternalStore in auth.tsx). */
export function subscribeToken(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
    public details?: Record<string, string>,
  ) {
    super(message);
  }
}

/** Any thrown value -> ApiError, so components only handle one error type. */
export function toApiError(e: unknown): ApiError {
  if (e instanceof ApiError) return e;
  return new ApiError(0, "Cannot reach the server. Is the backend running on port 8080?");
}

type Options = {
  method?: string;
  body?: unknown; // sent as JSON
  form?: FormData; // sent as multipart (file upload)
};

async function request(path: string, opts: Options = {}): Promise<Response> {
  const token = getToken();
  const headers: Record<string, string> = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (opts.body !== undefined) headers["Content-Type"] = "application/json";

  const res = await fetch(path, {
    method: opts.method ?? "GET",
    headers,
    body: opts.form ?? (opts.body !== undefined ? JSON.stringify(opts.body) : undefined),
  });

  if (res.ok) return res;

  // Without a token a 401 is just an error (e.g. wrong password on login), not an expired session.
  if (res.status === 401 && token) {
    setToken(null);
    const back = window.location.pathname + window.location.search;
    // Full page load on purpose: every component starts again from a clean, logged-out state.
    // eslint-disable-next-line @next/next/no-location-assign-relative-destination -- plain module, no router here
    window.location.href = `/login?next=${encodeURIComponent(back)}`;
  }

  const err = await res.json().catch(() => null);
  throw new ApiError(res.status, err?.message ?? `Request failed (${res.status})`, err?.details);
}

/** JSON request. Returns undefined for 204 No Content. */
export async function api<T>(path: string, opts?: Options): Promise<T> {
  const res = await request(path, opts);
  return (res.status === 204 ? undefined : await res.json()) as T;
}

/** Binary request (profile image): returns the raw Blob. */
export async function apiBlob(path: string): Promise<Blob> {
  return (await request(path)).blob();
}

/** Builds "?a=1&b=2" skipping empty values. */
export function query(params: Record<string, string | number | boolean | undefined | null>) {
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== "" && v !== false) q.set(k, String(v));
  }
  const s = q.toString();
  return s ? `?${s}` : "";
}
