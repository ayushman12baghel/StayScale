"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import Image from "next/image";
import {
  CalendarCheck2,
  MapPin,
  XCircle,
  CheckCircle2,
  Compass,
  Loader2,
  AlertCircle,
  ShieldCheck,
  MailCheck,
  RefreshCw,
} from "lucide-react";
import { fetchMyBookings, cancelBooking, formatINR } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { newIdempotencyKey } from "@/lib/user";
import { AuthFormCard } from "@/components/AuthFormCard";
import { BookingResponse } from "@/lib/types";

export default function MyBookingsPage() {
  const { user, hydrated } = useAuth();
  const [fetchState, setFetchState] = useState<{
    loadedUserId: string;
    bookings: BookingResponse[];
    error: string | null;
  }>({ loadedUserId: "", bookings: [], error: null });
  const [actionError, setActionError] = useState<string | null>(null);
  const [cancellingId, setCancellingId] = useState<string | null>(null);
  const [refreshTick, setRefreshTick] = useState(0);

  const loading = Boolean(user) && fetchState.loadedUserId !== `${user?.id}|${refreshTick}`;
  const bookings = user ? fetchState.bookings : [];
  const error = actionError || fetchState.error;

  useEffect(() => {
    if (!hydrated || !user) return;
    let active = true;
    const key = `${user.id}|${refreshTick}`;
    fetchMyBookings()
      .then((list) => {
        if (active) {
          setFetchState({ loadedUserId: key, bookings: list, error: null });
        }
      })
      .catch((err: Error) => {
        if (active) {
          setFetchState({ loadedUserId: key, bookings: [], error: err.message });
        }
      });
    return () => {
      active = false;
    };
  }, [hydrated, user, refreshTick]);

  const handleCancel = async (bookingId: string) => {
    if (!user) return;
    setCancellingId(bookingId);
    setActionError(null);
    try {
      const { booking: updated } = await cancelBooking(
        bookingId,
        newIdempotencyKey("cancel")
      );
      setFetchState((prev) => ({
        ...prev,
        bookings: prev.bookings.map((b) => (b.id === updated.id ? updated : b)),
      }));
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to cancel booking");
    } finally {
      setCancellingId(null);
    }
  };

  if (hydrated && !user) {
    return (
      <div className="mx-auto max-w-md px-4 py-12 sm:px-6">
        <div className="rounded-2xl border border-neutral-200 bg-white p-6 shadow-xs sm:p-8">
          <div className="mb-4 flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-black text-white">
              <ShieldCheck className="h-5 w-5" />
            </div>
            <div>
              <h1 className="text-lg font-bold text-neutral-950">
                Sign in to view bookings
              </h1>
              <p className="text-xs text-neutral-500">
                Reservations are scoped to your signed-in account.
              </p>
            </div>
          </div>
          <AuthFormCard />
        </div>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:px-6">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-neutral-200 pb-5">
        <div>
          <div className="flex items-center gap-2 text-neutral-950">
            <CalendarCheck2 className="h-5 w-5" />
            <h1 className="text-2xl font-bold tracking-tight text-neutral-950">
              My Bookings
            </h1>
          </div>
          {user && (
            <p className="mt-1 text-xs text-neutral-500">
              Signed in as <span className="font-semibold text-neutral-800">{user.fullName}</span> (
              <code className="rounded bg-neutral-100 px-1.5 py-0.5">{user.email}</code>)
            </p>
          )}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => setRefreshTick((t) => t + 1)}
            className="inline-flex items-center gap-1.5 rounded-full border border-neutral-200 bg-white px-4 py-2 text-xs font-semibold text-neutral-800 transition hover:border-black"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            <span>Refresh</span>
          </button>
          <Link
            href="/search"
            className="inline-flex items-center gap-1.5 rounded-full bg-black px-4 py-2 text-xs font-semibold text-white transition hover:bg-neutral-800"
          >
            <Compass className="h-4 w-4" />
            <span>Explore stays</span>
          </Link>
        </div>
      </div>

      {error && (
        <div className="mt-4 flex items-center gap-2 rounded-xl border border-rose-200 bg-rose-50 p-4 text-xs text-rose-900">
          <AlertCircle className="h-4 w-4 shrink-0 text-rose-600" />
          <span>{error}</span>
        </div>
      )}

      {!hydrated || loading ? (
        <div className="mt-6 space-y-4">
          <div className="h-40 animate-pulse rounded-2xl bg-neutral-100" />
          <div className="h-40 animate-pulse rounded-2xl bg-neutral-100" />
        </div>
      ) : bookings.length === 0 ? (
        <div className="mt-8 rounded-2xl border border-neutral-200 bg-white p-10 text-center">
          <p className="text-base font-semibold text-neutral-950">
            No bookings yet for {user?.fullName}
          </p>
          <p className="mt-1 text-xs text-neutral-500">
            Reserve a stay to see your reservations and receipts here.
          </p>
          <Link
            href="/search"
            className="mt-4 inline-flex items-center gap-1.5 rounded-full bg-black px-5 py-2 text-xs font-semibold text-white hover:bg-neutral-800"
          >
            Explore stays
          </Link>
        </div>
      ) : (
        <div className="mt-6 space-y-4">
          {bookings.map((b) => {
            const isConfirmed = b.status === "CONFIRMED";
            const isCancelling = cancellingId === b.id;

            return (
              <div
                key={b.id}
                className="flex flex-col overflow-hidden rounded-2xl border border-neutral-200 bg-white transition hover:border-neutral-400 sm:flex-row"
              >
                <div className="relative h-44 w-full shrink-0 bg-neutral-100 sm:h-auto sm:w-52">
                  <Image
                    src={b.hotelImageUrl}
                    alt={b.hotelName}
                    fill
                    sizes="208px"
                    className="object-cover"
                  />
                </div>

                <div className="flex flex-1 flex-col justify-between p-5">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <div className="flex flex-wrap items-center gap-2">
                        <span
                          className={`inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                            isConfirmed
                              ? "bg-emerald-50 text-emerald-700"
                              : "bg-neutral-100 text-neutral-600"
                          }`}
                        >
                          {isConfirmed ? (
                            <CheckCircle2 className="h-3 w-3" />
                          ) : (
                            <XCircle className="h-3 w-3" />
                          )}
                          {b.status}
                        </span>
                        <span className="font-mono text-[11px] text-neutral-400">
                          {b.id.slice(0, 8)}
                        </span>
                        <span
                          className={`inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[10px] font-medium ${
                            b.receiptStatus
                              ? "bg-neutral-100 text-neutral-700"
                              : "bg-amber-50 text-amber-800"
                          }`}
                        >
                          <MailCheck className="h-3 w-3" />
                          {b.receiptStatus === "DISPATCHED"
                            ? "Receipt sent"
                            : b.receiptStatus === "CANCELLED_NOTIFIED"
                              ? "Cancellation sent"
                              : "Receipt queued"}
                        </span>
                      </div>

                      <Link href={`/hotels/${b.hotelId}?checkIn=${b.checkIn}&checkOut=${b.checkOut}`}>
                        <h2 className="mt-2 text-lg font-bold tracking-tight text-neutral-950 hover:underline">
                          {b.hotelName}
                        </h2>
                      </Link>
                      <p className="flex items-center gap-1 text-xs text-neutral-500">
                        <MapPin className="h-3.5 w-3.5 text-neutral-400" />
                        <span>
                          {b.hotelNeighborhood}, {b.hotelCity}
                        </span>
                      </p>
                      <p className="mt-2 text-xs font-medium text-neutral-800">
                        {b.roomName} · {b.roomsCount} room(s) · {b.guestsCount} guest(s)
                      </p>
                      <p className="text-xs text-neutral-500">
                        {b.checkIn} to {b.checkOut} ({b.totalNights} nights)
                      </p>

                      {b.pricingBreakdown.length > 0 && (
                        <div className="mt-2 flex flex-wrap gap-1.5">
                          {b.pricingBreakdown.map((rule) => (
                            <span
                              key={rule.ruleCode}
                              className="rounded-full bg-neutral-100 px-2.5 py-0.5 text-[10px] font-medium text-neutral-600"
                            >
                              {rule.label}
                            </span>
                          ))}
                        </div>
                      )}
                    </div>

                    <div className="flex flex-col items-end justify-between text-right">
                      <div>
                        <p className="text-[11px] text-neutral-400">{b.paymentReference}</p>
                        <p className="text-xl font-bold tabular-nums text-neutral-950">
                          {formatINR(b.totalPriceMinor)}
                        </p>
                      </div>

                      {isConfirmed ? (
                        <button
                          type="button"
                          disabled={cancellingId !== null}
                          onClick={() => handleCancel(b.id)}
                          className="mt-4 inline-flex items-center gap-1.5 rounded-full border border-neutral-200 bg-white px-4 py-1.5 text-xs font-semibold text-neutral-900 transition hover:border-rose-600 hover:bg-rose-50 hover:text-rose-700 disabled:opacity-50"
                        >
                          {isCancelling ? (
                            <>
                              <Loader2 className="h-3.5 w-3.5 animate-spin" />
                              <span>Cancelling...</span>
                            </>
                          ) : (
                            <>
                              <XCircle className="h-3.5 w-3.5" />
                              <span>Cancel reservation</span>
                            </>
                          )}
                        </button>
                      ) : (
                        <p className="mt-4 text-[11px] font-medium text-neutral-400">
                          Inventory restored
                        </p>
                      )}
                    </div>
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
