"use client";

import Link from "next/link";
import {
  Activity,
  LogOut,
  User,
} from "lucide-react";
import { useAuth } from "@/lib/auth";

export function Navbar() {
  const { user, hydrated, openAuthModal, signOut, setIsLabOpen, lastTelemetry } =
    useAuth();

  return (
    <header className="sticky top-0 z-40 bg-black text-white">
      <div className="mx-auto flex h-16 max-w-7xl items-center justify-between gap-4 px-4 sm:px-6">
        <div className="flex items-center gap-8">
          <Link href="/" className="flex items-center gap-2 shrink-0">
            <span className="text-xl font-bold tracking-tight text-white">
              StayScale
            </span>
          </Link>

          <nav className="hidden sm:flex items-center gap-1 text-sm font-medium">
            <Link
              href="/search"
              className="rounded-full px-3.5 py-1.5 text-neutral-200 transition hover:bg-white/10 hover:text-white"
            >
              Stays
            </Link>
            <Link
              href="/bookings"
              className="rounded-full px-3.5 py-1.5 text-neutral-200 transition hover:bg-white/10 hover:text-white"
            >
              My Bookings
            </Link>
          </nav>
        </div>

        <div className="flex items-center gap-2 sm:gap-3 text-sm font-medium">
          <Link
            href="/bookings"
            className="sm:hidden rounded-full px-3 py-1.5 text-xs font-medium text-neutral-200 hover:bg-white/10 hover:text-white"
          >
            Bookings
          </Link>

          <button
            type="button"
            onClick={() => setIsLabOpen(true)}
            className="inline-flex items-center gap-1.5 rounded-full bg-neutral-900 px-3 py-1.5 text-xs font-medium text-neutral-200 ring-1 ring-white/15 transition hover:bg-neutral-800 hover:text-white"
          >
            <Activity className="h-3.5 w-3.5 text-emerald-400" />
            <span className="hidden xs:inline sm:inline">System Lab</span>
            {lastTelemetry && (
              <span
                className={`rounded-full px-1.5 py-0.2 text-[10px] font-semibold ${
                  lastTelemetry.cacheStatus === "HIT"
                    ? "bg-emerald-500/20 text-emerald-300"
                    : "bg-white/10 text-neutral-300"
                }`}
              >
                {lastTelemetry.cacheStatus}
              </span>
            )}
          </button>

          {hydrated && user ? (
            <div className="flex items-center gap-2 rounded-full bg-neutral-900 pl-3 pr-1.5 py-1 ring-1 ring-white/15">
              <User className="h-3.5 w-3.5 text-neutral-300 shrink-0" />
              <div className="hidden md:flex items-center gap-1.5 text-xs">
                <span className="font-medium text-white">{user.fullName}</span>
                <span className="text-neutral-500">·</span>
                <span className="text-[11px] text-neutral-400">
                  {user.experimentVariant === "TREATMENT" ? "B" : "A"}#{user.experimentBucket}
                </span>
              </div>
              <button
                type="button"
                onClick={signOut}
                title="Sign out"
                className="inline-flex items-center gap-1 rounded-full bg-white/10 px-2.5 py-1 text-[11px] font-medium text-neutral-200 transition hover:bg-white/20 hover:text-white"
              >
                <LogOut className="h-3 w-3" />
                <span className="hidden sm:inline">Sign out</span>
              </button>
            </div>
          ) : (
            <button
              type="button"
              onClick={() => openAuthModal("Sign in or choose a demo traveler to manage bookings.")}
              className="inline-flex items-center rounded-full bg-white px-4 py-1.5 text-xs font-semibold text-black transition hover:bg-neutral-200"
            >
              Sign in
            </button>
          )}
        </div>
      </div>
    </header>
  );
}
