"use client";

import Link from "next/link";
import {
  Building2,
  Compass,
  CalendarCheck2,
  Activity,
  LogIn,
  LogOut,
  UserCircle2,
} from "lucide-react";
import { useAuth } from "@/lib/auth";

export function Navbar() {
  const { user, hydrated, openAuthModal, signOut, setIsLabOpen, lastTelemetry } =
    useAuth();

  return (
    <header className="sticky top-0 z-40 border-b border-slate-200 bg-white/95 backdrop-blur">
      <div className="mx-auto flex h-16 max-w-7xl items-center justify-between gap-2 px-4 sm:px-6">
        <Link href="/" className="flex items-center gap-2.5 shrink-0">
          <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-blue-600 text-white shadow-sm">
            <Building2 className="h-5 w-5" />
          </div>
          <div>
            <div className="flex items-center gap-1.5">
              <span className="text-lg font-extrabold tracking-tight text-slate-900">
                StayScale
              </span>
              <span className="flex items-center gap-0.5" aria-hidden="true">
                <span className="h-1.5 w-1.5 rounded-full bg-rose-500" />
                <span className="h-1.5 w-1.5 rounded-full bg-amber-400" />
                <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
                <span className="h-1.5 w-1.5 rounded-full bg-blue-500" />
              </span>
            </div>
            <p className="text-[11px] font-medium text-slate-500 leading-none">
              Curated Stays &amp; Resorts
            </p>
          </div>
        </Link>

        <nav className="flex items-center gap-1.5 sm:gap-3 text-sm font-medium">
          <Link
            href="/search"
            className="flex items-center gap-1.5 rounded-lg px-2.5 py-2 text-slate-700 hover:bg-slate-100 hover:text-blue-600 transition-colors"
          >
            <Compass className="h-4 w-4" />
            <span className="hidden sm:inline">Explore Stays</span>
          </Link>

          <Link
            href="/bookings"
            className="flex items-center gap-1.5 rounded-lg px-2.5 py-2 text-slate-700 hover:bg-slate-100 hover:text-blue-600 transition-colors"
          >
            <CalendarCheck2 className="h-4 w-4 text-blue-600" />
            <span className="hidden sm:inline">My Bookings</span>
          </Link>

          <button
            type="button"
            onClick={() => setIsLabOpen(true)}
            className="inline-flex items-center gap-1.5 rounded-full border border-slate-200 bg-slate-900 px-3 py-1.5 text-xs font-bold text-white shadow-xs transition hover:bg-slate-800"
          >
            <Activity className="h-3.5 w-3.5 text-emerald-400" />
            <span>System Lab</span>
            {lastTelemetry && (
              <span
                className={`hidden md:inline rounded-full px-1.5 py-0.2 text-[10px] font-extrabold ${
                  lastTelemetry.cacheStatus === "HIT"
                    ? "bg-emerald-500/20 text-emerald-300"
                    : "bg-blue-500/25 text-blue-200"
                }`}
              >
                {lastTelemetry.cacheStatus}
              </span>
            )}
          </button>

          {hydrated && user ? (
            <div className="flex items-center gap-1.5 rounded-xl border border-blue-200 bg-blue-50/70 pl-2.5 pr-1.5 py-1">
              <UserCircle2 className="h-4 w-4 text-blue-600 shrink-0" />
              <div className="hidden md:block leading-tight">
                <p className="text-xs font-bold text-slate-900">{user.fullName}</p>
                <p className="text-[10px] font-semibold text-indigo-700">
                  {user.experimentVariant} #{user.experimentBucket}
                </p>
              </div>
              <button
                type="button"
                onClick={signOut}
                title="Sign out"
                className="ml-1 inline-flex items-center gap-1 rounded-lg bg-white px-2 py-1 text-[11px] font-bold text-slate-600 shadow-2xs hover:bg-rose-50 hover:text-rose-700"
              >
                <LogOut className="h-3 w-3" />
                <span className="hidden sm:inline">Sign Out</span>
              </button>
            </div>
          ) : (
            <button
              type="button"
              onClick={() => openAuthModal("Sign in or pick a Demo account to book stays & track My Bookings.")}
              className="inline-flex items-center gap-1.5 rounded-xl bg-blue-600 px-3 py-1.5 text-xs font-bold text-white shadow-xs transition hover:bg-blue-700"
            >
              <LogIn className="h-3.5 w-3.5" />
              <span>Sign In</span>
            </button>
          )}
        </nav>
      </div>
    </header>
  );
}
