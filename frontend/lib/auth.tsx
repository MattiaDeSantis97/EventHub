"use client";

// Tiny auth context: the token (from localStorage, see api.ts) and the current user from GET /api/users/me.
import { createContext, useContext, useEffect, useState, useSyncExternalStore } from "react";
import { api, getToken, setToken, subscribeToken } from "./api";
import type { Role, User } from "./types";

type AuthState = {
  token: string | null;
  user: User | null; // authoritative data, from the backend
  ready: boolean; // false until we know whether someone is logged in (avoids flashing guards)
  login: (token: string) => void;
  logout: () => void;
  refreshUser: () => Promise<void>;
  hasRole: (...roles: Role[]) => boolean;
};

const AuthContext = createContext<AuthState | null>(null);

const noop = () => () => {};

/** GET /api/users/me, remembering which token the answer belongs to (user null if the call failed). */
function fetchMe(token: string) {
  return api<User>("/api/users/me").then(
    (user) => ({ token, user }),
    () => ({ token, user: null }),
  );
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  // On the server there is no localStorage, so the token is null there and read on the client.
  const token = useSyncExternalStore(subscribeToken, getToken, () => null);
  const hydrated = useSyncExternalStore(noop, () => true, () => false);
  // The /me result is stored with the token it belongs to, so a stale user is never shown.
  const [me, setMe] = useState<{ token: string; user: User | null } | null>(null);

  useEffect(() => {
    if (token) fetchMe(token).then(setMe);
  }, [token]);

  const user = token && me?.token === token ? me.user : null;
  const ready = hydrated && (!token || me?.token === token);

  const value: AuthState = {
    token,
    user,
    ready,
    login: (t) => setToken(t),
    logout: () => setToken(null),
    refreshUser: async () => {
      if (token) setMe(await fetchMe(token));
    },
    hasRole: (...roles) => !!user && user.roles.some((r) => roles.includes(r)),
  };

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used inside AuthProvider");
  return ctx;
}

/**
 * Reads the JWT payload (sub = email, roles, exp) for DISPLAY only.
 * The signature is not checked here (the secret is on the server), so this data is never trusted
 * for security: the backend checks the token on every request and the UI uses /api/users/me.
 */
export function decodeJwt(token: string): { sub?: string; roles?: string[]; exp?: number } | null {
  try {
    const part = token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    return JSON.parse(atob(part));
  } catch {
    return null;
  }
}
