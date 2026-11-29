"use client";

import { useState } from "react";
import { Loader2, LogIn, UserPlus, Sparkles, AlertCircle } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { DemoAccount } from "@/lib/types";

interface AuthFormCardProps {
  reason?: string | null;
  onSuccess?: () => void;
  compact?: boolean;
}

/**
 * Shared Sign-In / Create Account + 1-Click Demo Quick-Login form used by both
 * the protected-action AuthModal and the standalone /login page.
 */
export function AuthFormCard({ reason, onSuccess, compact = false }: AuthFormCardProps) {
  const { signIn, signUp, demoAccounts } = useAuth();
  const [mode, setMode] = useState<"login" | "register">("login");
  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [demoLoadingId, setDemoLoadingId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      if (mode === "login") {
        await signIn(email, password);
      } else {
        await signUp(fullName, email, password);
      }
      onSuccess?.();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Authentication failed");
    } finally {
      setSubmitting(false);
    }
  };

  const handleDemoLogin = async (demo: DemoAccount) => {
    setError(null);
    setDemoLoadingId(demo.userId);
    try {
      await signIn(demo.email, demo.demoPassword);
      onSuccess?.();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Demo login failed");
    } finally {
      setDemoLoadingId(null);
    }
  };

  return (
    <div className={compact ? "space-y-4" : "space-y-5"}>
      {reason && (
        <div className="rounded-xl border border-blue-200 bg-blue-50 px-3.5 py-2.5 text-xs font-medium text-blue-900">
          {reason}
        </div>
      )}

      {/* Mode Switcher */}
      <div className="grid grid-cols-2 rounded-xl bg-slate-100 p-1 text-xs font-bold">
        <button
          type="button"
          onClick={() => {
            setMode("login");
            setError(null);
          }}
          className={`flex items-center justify-center gap-1.5 rounded-lg py-2 transition ${
            mode === "login"
              ? "bg-white text-slate-900 shadow-xs"
              : "text-slate-600 hover:text-slate-900"
          }`}
        >
          <LogIn className="h-3.5 w-3.5" />
          <span>Sign In</span>
        </button>
        <button
          type="button"
          onClick={() => {
            setMode("register");
            setError(null);
          }}
          className={`flex items-center justify-center gap-1.5 rounded-lg py-2 transition ${
            mode === "register"
              ? "bg-white text-slate-900 shadow-xs"
              : "text-slate-600 hover:text-slate-900"
          }`}
        >
          <UserPlus className="h-3.5 w-3.5" />
          <span>Create Account</span>
        </button>
      </div>

      {error && (
        <div className="flex items-start gap-2 rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-900">
          <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-rose-600" />
          <span>{error}</span>
        </div>
      )}

      <form onSubmit={handleSubmit} className="space-y-3">
        {mode === "register" && (
          <div>
            <label className="mb-1 block text-xs font-semibold text-slate-700">
              Full Name
            </label>
            <input
              type="text"
              required
              minLength={2}
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
              placeholder="e.g. Rohan Sharma"
              className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100"
            />
          </div>
        )}

        <div>
          <label className="mb-1 block text-xs font-semibold text-slate-700">
            Email Address
          </label>
          <input
            type="email"
            required
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            placeholder="you@example.com"
            className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100"
          />
        </div>

        <div>
          <label className="mb-1 block text-xs font-semibold text-slate-700">
            Password
          </label>
          <input
            type="password"
            required
            minLength={6}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            placeholder="At least 6 characters"
            className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-100"
          />
        </div>

        <button
          type="submit"
          disabled={submitting || demoLoadingId !== null}
          className="inline-flex w-full items-center justify-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-bold text-white shadow-xs transition hover:bg-blue-700 disabled:opacity-60"
        >
          {submitting && <Loader2 className="h-4 w-4 animate-spin" />}
          <span>{mode === "login" ? "Sign In with Email" : "Create StayScale Account"}</span>
        </button>
      </form>

      {demoAccounts.length > 0 && (
        <div className="border-t border-slate-100 pt-4">
          <div className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wide text-slate-500">
            <Sparkles className="h-3.5 w-3.5 text-amber-500" />
            <span>1-Click Demo Travelers (Test A/B &amp; Multi-User Holds)</span>
          </div>
          <div className="mt-2.5 grid grid-cols-1 gap-2 sm:grid-cols-2">
            {demoAccounts.map((demo) => {
              const isControl = demo.experimentVariant === "CONTROL";
              const busy = demoLoadingId === demo.userId;
              return (
                <button
                  key={demo.userId}
                  type="button"
                  disabled={submitting || demoLoadingId !== null}
                  onClick={() => handleDemoLogin(demo)}
                  className="flex flex-col items-start rounded-xl border border-slate-200 bg-slate-50/80 p-3 text-left transition hover:border-blue-400 hover:bg-blue-50/60 disabled:opacity-60"
                >
                  <div className="flex w-full items-center justify-between gap-2">
                    <span className="text-xs font-extrabold text-slate-900">
                      {demo.fullName}
                    </span>
                    <span
                      className={`rounded-full px-2 py-0.5 text-[10px] font-extrabold ${
                        isControl
                          ? "bg-slate-200 text-slate-800"
                          : "bg-indigo-100 text-indigo-800"
                      }`}
                    >
                      {demo.experimentVariant} #{demo.experimentBucket}
                    </span>
                  </div>
                  <span className="mt-0.5 text-[11px] text-slate-500">
                    {demo.email}
                  </span>
                  <span className="mt-1.5 inline-flex items-center gap-1 text-[11px] font-semibold text-blue-700">
                    {busy ? (
                      <>
                        <Loader2 className="h-3 w-3 animate-spin" />
                        <span>Signing in...</span>
                      </>
                    ) : (
                      <span>{demo.rankingStrategy}</span>
                    )}
                  </span>
                </button>
              );
            })}
          </div>
        </div>
      )}
    </div>
  );
}
