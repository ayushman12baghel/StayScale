import { AuthResponse, UserProfile } from "./types";

/**
 * Client-side traveler identity, JWT session storage & idempotency helpers.
 * Authenticated users carry a Bearer JWT across requests; guests retain a stable
 * X-User-Id in localStorage for consistent Murmur3 A/B ranking while browsing.
 */
const USER_STORAGE_KEY = "stayscale_user_id";
const AUTH_SESSION_KEY = "stayscale_auth_session";

export interface StoredAuthSession {
  token: string;
  user: UserProfile;
}

export function getStoredAuthSession(): StoredAuthSession | null {
  if (typeof window === "undefined") {
    return null;
  }
  try {
    const raw = window.localStorage.getItem(AUTH_SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as StoredAuthSession;
    if (!parsed?.token || !parsed?.user?.id) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

export function saveAuthSession(auth: AuthResponse): StoredAuthSession {
  const session: StoredAuthSession = { token: auth.token, user: auth.user };
  if (typeof window !== "undefined") {
    window.localStorage.setItem(AUTH_SESSION_KEY, JSON.stringify(session));
  }
  return session;
}

export function updateStoredUser(user: UserProfile): void {
  const existing = getStoredAuthSession();
  if (existing && typeof window !== "undefined") {
    window.localStorage.setItem(
      AUTH_SESSION_KEY,
      JSON.stringify({ token: existing.token, user })
    );
  }
}

export function clearStoredAuthSession(): void {
  if (typeof window !== "undefined") {
    window.localStorage.removeItem(AUTH_SESSION_KEY);
  }
}

export function getStayScaleUserId(): string {
  const session = getStoredAuthSession();
  if (session?.user?.id) {
    return session.user.id;
  }
  if (typeof window === "undefined") {
    return "guest-demo";
  }
  let existing = window.localStorage.getItem(USER_STORAGE_KEY);
  if (!existing) {
    const suffix =
      typeof crypto !== "undefined" && "randomUUID" in crypto
        ? crypto.randomUUID().slice(0, 8)
        : Math.random().toString(36).slice(2, 10);
    existing = `usr_${suffix}`;
    window.localStorage.setItem(USER_STORAGE_KEY, existing);
  }
  return existing;
}

export function getRequestIdentityHeaders(): Record<string, string> {
  const session = getStoredAuthSession();
  const headers: Record<string, string> = {
    "X-User-Id": getStayScaleUserId(),
  };
  if (session?.token) {
    headers["Authorization"] = `Bearer ${session.token}`;
  }
  return headers;
}

/** Generates a fresh UUID-backed Idempotency-Key for a new checkout or cancel action. */
export function newIdempotencyKey(prefix: string): string {
  const token =
    typeof crypto !== "undefined" && "randomUUID" in crypto
      ? crypto.randomUUID()
      : `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
  return `${prefix}-${token}`;
}
