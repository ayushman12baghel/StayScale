"use client";

import { X, ShieldCheck } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { AuthFormCard } from "./AuthFormCard";

export function AuthModal() {
  const { isAuthModalOpen, authPromptReason, closeAuthModal } = useAuth();

  if (!isAuthModalOpen) {
    return null;
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4 backdrop-blur-xs"
      role="dialog"
      aria-modal="true"
      aria-label="Sign in to StayScale"
    >
      <div className="w-full max-w-md overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-2xl">
        <div className="flex items-center justify-between border-b border-slate-100 px-6 py-4">
          <div className="flex items-center gap-2">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-blue-600 text-white">
              <ShieldCheck className="h-4 w-4" />
            </div>
            <div>
              <h2 className="text-base font-extrabold text-slate-900">
                StayScale Account
              </h2>
              <p className="text-[11px] text-slate-500">
                JWT session syncs My Bookings &amp; A/B cohort
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={closeAuthModal}
            aria-label="Close sign in dialog"
            className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="p-6">
          <AuthFormCard reason={authPromptReason} />
        </div>
      </div>
    </div>
  );
}
