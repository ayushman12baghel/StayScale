"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useState,
} from "react";
import {
  DemoAccount,
  SearchTelemetry,
  UserProfile,
} from "./types";
import {
  fetchCurrentUser,
  fetchDemoAccounts,
  loginUser,
  registerUser,
} from "./api";
import {
  clearStoredAuthSession,
  getStayScaleUserId,
  getStoredAuthSession,
  saveAuthSession,
  updateStoredUser,
} from "./user";

interface AuthContextValue {
  user: UserProfile | null;
  token: string | null;
  activeSubjectId: string;
  hydrated: boolean;
  demoAccounts: DemoAccount[];
  isAuthModalOpen: boolean;
  authPromptReason: string | null;
  isLabOpen: boolean;
  lastTelemetry: SearchTelemetry | null;
  openAuthModal: (reason?: string, onAuthenticated?: () => void) => void;
  closeAuthModal: () => void;
  setIsLabOpen: (open: boolean) => void;
  recordTelemetry: (telemetry: SearchTelemetry) => void;
  signIn: (email: string, password: string) => Promise<UserProfile>;
  signUp: (fullName: string, email: string, password: string) => Promise<UserProfile>;
  signOut: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<UserProfile | null>(null);
  const [token, setToken] = useState<string | null>(null);
  const [activeSubjectId, setActiveSubjectId] = useState<string>("guest-demo");
  const [hydrated, setHydrated] = useState(false);
  const [demoAccounts, setDemoAccounts] = useState<DemoAccount[]>([]);

  const [isAuthModalOpen, setIsAuthModalOpen] = useState(false);
  const [authPromptReason, setAuthPromptReason] = useState<string | null>(null);
  const [pendingCallback, setPendingCallback] = useState<(() => void) | null>(null);
  const [isLabOpen, setIsLabOpen] = useState(false);
  const [lastTelemetry, setLastTelemetry] = useState<SearchTelemetry | null>(null);

  useEffect(() => {
    const existing = getStoredAuthSession();
    const guestOrUserId = getStayScaleUserId();

    let active = true;
    fetchDemoAccounts()
      .then((list) => {
        if (active) setDemoAccounts(list);
      })
      .catch(() => {});

    if (existing) {
      fetchCurrentUser(existing.token)
        .then((freshUser) => {
          if (!active) return;
          updateStoredUser(freshUser);
          setToken(existing.token);
          setUser(freshUser);
          setActiveSubjectId(freshUser.id);
          setHydrated(true);
        })
        .catch(() => {
          if (!active) return;
          clearStoredAuthSession();
          setToken(null);
          setUser(null);
          setActiveSubjectId(getStayScaleUserId());
          setHydrated(true);
        });
    } else {
      Promise.resolve().then(() => {
        if (!active) return;
        setActiveSubjectId(guestOrUserId);
        setHydrated(true);
      });
    }

    return () => {
      active = false;
    };
  }, []);

  const openAuthModal = useCallback(
    (reason?: string, onAuthenticated?: () => void) => {
      setAuthPromptReason(reason || null);
      setPendingCallback(() => onAuthenticated || null);
      setIsAuthModalOpen(true);
    },
    []
  );

  const closeAuthModal = useCallback(() => {
    setIsAuthModalOpen(false);
    setAuthPromptReason(null);
    setPendingCallback(null);
  }, []);

  const finishAuthSuccess = useCallback(
    (savedToken: string, savedUser: UserProfile) => {
      setToken(savedToken);
      setUser(savedUser);
      setActiveSubjectId(savedUser.id);
      setIsAuthModalOpen(false);
      setAuthPromptReason(null);
      const cb = pendingCallback;
      setPendingCallback(null);
      if (cb) {
        cb();
      }
    },
    [pendingCallback]
  );

  const signIn = useCallback(
    async (email: string, password: string) => {
      const res = await loginUser({ email, password });
      const saved = saveAuthSession(res);
      finishAuthSuccess(saved.token, saved.user);
      return saved.user;
    },
    [finishAuthSuccess]
  );

  const signUp = useCallback(
    async (fullName: string, email: string, password: string) => {
      const res = await registerUser({ fullName, email, password });
      const saved = saveAuthSession(res);
      finishAuthSuccess(saved.token, saved.user);
      return saved.user;
    },
    [finishAuthSuccess]
  );

  const signOut = useCallback(() => {
    clearStoredAuthSession();
    setToken(null);
    setUser(null);
    setActiveSubjectId(getStayScaleUserId());
  }, []);

  const recordTelemetry = useCallback((telemetry: SearchTelemetry) => {
    setLastTelemetry(telemetry);
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        token,
        activeSubjectId,
        hydrated,
        demoAccounts,
        isAuthModalOpen,
        authPromptReason,
        isLabOpen,
        lastTelemetry,
        openAuthModal,
        closeAuthModal,
        setIsLabOpen,
        recordTelemetry,
        signIn,
        signUp,
        signOut,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error("useAuth must be used within AuthProvider");
  }
  return ctx;
}
