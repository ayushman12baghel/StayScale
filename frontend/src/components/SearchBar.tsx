"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { MapPin, Calendar, Users, Search, Minus, Plus } from "lucide-react";
import { CitySummary } from "@/lib/types";
import { getDefaultDates } from "@/lib/api";

interface SearchBarProps {
  cities: CitySummary[];
  initialCity?: string;
  initialQuery?: string;
  initialCheckIn?: string;
  initialCheckOut?: string;
  initialGuests?: number;
  initialRooms?: number;
  compact?: boolean;
  embedded?: boolean;
  layout?: "bar" | "stack";
}

export function SearchBar({
  cities,
  initialCity = "",
  initialQuery = "",
  initialCheckIn,
  initialCheckOut,
  initialGuests = 2,
  initialRooms = 1,
  compact = false,
  embedded = false,
  layout = "bar",
}: SearchBarProps) {
  const router = useRouter();
  const defaults = getDefaultDates();

  const [city, setCity] = useState(initialCity);
  const [query, setQuery] = useState(initialQuery);
  const [checkIn, setCheckIn] = useState(initialCheckIn || defaults.checkIn);
  const [checkOut, setCheckOut] = useState(initialCheckOut || defaults.checkOut);
  const [guests, setGuests] = useState(initialGuests);
  const [rooms, setRooms] = useState(initialRooms);
  const [guestOpen, setGuestOpen] = useState(false);

  const nights = (() => {
    const d1 = new Date(checkIn);
    const d2 = new Date(checkOut);
    const diff = Math.round((d2.getTime() - d1.getTime()) / (1000 * 60 * 60 * 24));
    return Number.isFinite(diff) && diff > 0 ? diff : 0;
  })();

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    setGuestOpen(false);
    const qs = new URLSearchParams();
    if (city.trim()) qs.set("city", city.trim());
    if (query.trim()) qs.set("query", query.trim());
    if (checkIn) qs.set("checkIn", checkIn);
    if (checkOut) qs.set("checkOut", checkOut);
    qs.set("guests", String(guests));
    qs.set("rooms", String(rooms));
    router.push(`/search?${qs.toString()}`);
  };

  const isStack = layout === "stack";

  return (
    <form
      onSubmit={handleSubmit}
      className={
        embedded
          ? ""
          : `rounded-2xl border border-neutral-200 bg-white shadow-sm ${
              compact ? "p-3" : "p-4 sm:p-5"
            }`
      }
    >
      <div
        className={
          isStack
            ? "grid grid-cols-1 gap-2.5 sm:grid-cols-2"
            : "grid grid-cols-1 gap-2.5 md:grid-cols-12 md:items-end"
        }
      >
        {/* Destination */}
        <div className={isStack ? "" : "md:col-span-3"}>
          <label className="mb-1 block text-[11px] font-medium text-neutral-500">
            Destination
          </label>
          <div className="relative flex items-center">
            <MapPin className="pointer-events-none absolute left-3 h-4 w-4 text-neutral-500" />
            <select
              value={city}
              onChange={(e) => setCity(e.target.value)}
              className="w-full appearance-none rounded-xl border border-transparent bg-neutral-100 py-2.5 pr-8 pl-9 text-sm font-medium text-neutral-950 outline-none transition focus:border-black focus:bg-white"
            >
              <option value="">All destinations (100)</option>
              {cities.map((c) => (
                <option key={c.city} value={c.city}>
                  {c.city}, {c.country} ({c.hotelCount})
                </option>
              ))}
            </select>
          </div>
        </div>

        {/* Property / Area keyword */}
        <div className={isStack ? "" : "md:col-span-2"}>
          <label className="mb-1 block text-[11px] font-medium text-neutral-500">
            Area or hotel
          </label>
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Calangute, Lake..."
            className="w-full rounded-xl border border-transparent bg-neutral-100 px-3 py-2.5 text-sm text-neutral-950 placeholder:text-neutral-400 outline-none transition focus:border-black focus:bg-white"
          />
        </div>

        {/* Check-in */}
        <div className={isStack ? "" : "md:col-span-2"}>
          <label className="mb-1 block text-[11px] font-medium text-neutral-500">
            Check-in
          </label>
          <div className="relative flex items-center">
            <Calendar className="pointer-events-none absolute left-3 h-4 w-4 text-neutral-500" />
            <input
              type="date"
              value={checkIn}
              onChange={(e) => {
                const nextIn = e.target.value;
                setCheckIn(nextIn);
                if (nextIn >= checkOut) {
                  const d = new Date(nextIn);
                  d.setDate(d.getDate() + 1);
                  setCheckOut(d.toISOString().slice(0, 10));
                }
              }}
              className="w-full rounded-xl border border-transparent bg-neutral-100 py-2.5 pr-2 pl-9 text-sm font-medium text-neutral-950 outline-none transition focus:border-black focus:bg-white"
              required
            />
          </div>
        </div>

        {/* Check-out */}
        <div className={isStack ? "" : "md:col-span-2"}>
          <div className="mb-1 flex items-center justify-between">
            <label className="text-[11px] font-medium text-neutral-500">
              Check-out
            </label>
            {nights > 0 && (
              <span className="text-[11px] font-semibold text-neutral-700">
                {nights}n
              </span>
            )}
          </div>
          <div className="relative flex items-center">
            <Calendar className="pointer-events-none absolute left-3 h-4 w-4 text-neutral-500" />
            <input
              type="date"
              value={checkOut}
              min={checkIn}
              onChange={(e) => setCheckOut(e.target.value)}
              className="w-full rounded-xl border border-transparent bg-neutral-100 py-2.5 pr-2 pl-9 text-sm font-medium text-neutral-950 outline-none transition focus:border-black focus:bg-white"
              required
            />
          </div>
        </div>

        {/* Guests & Rooms */}
        <div className={`relative ${isStack ? "sm:col-span-2" : "md:col-span-2"}`}>
          <label className="mb-1 block text-[11px] font-medium text-neutral-500">
            Guests &amp; rooms
          </label>
          <button
            type="button"
            onClick={() => setGuestOpen((o) => !o)}
            className="flex w-full items-center gap-2 rounded-xl border border-transparent bg-neutral-100 px-3 py-2.5 text-left text-sm font-medium text-neutral-950 transition hover:bg-neutral-200/70"
          >
            <Users className="h-4 w-4 shrink-0 text-neutral-500" />
            <span className="truncate">
              {guests} {guests === 1 ? "guest" : "guests"}, {rooms}{" "}
              {rooms === 1 ? "room" : "rooms"}
            </span>
          </button>

          {guestOpen && (
            <div className="absolute right-0 z-50 mt-2 w-64 rounded-2xl border border-neutral-200 bg-white p-4 shadow-xl">
              <div className="flex items-center justify-between py-2">
                <div>
                  <p className="text-sm font-semibold text-neutral-950">Guests</p>
                  <p className="text-xs text-neutral-500">Max 16 guests</p>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => setGuests((g) => Math.max(1, g - 1))}
                    className="flex h-7 w-7 items-center justify-center rounded-full border border-neutral-300 text-neutral-800 hover:bg-neutral-100"
                  >
                    <Minus className="h-3.5 w-3.5" />
                  </button>
                  <span className="w-5 text-center text-sm font-semibold">{guests}</span>
                  <button
                    type="button"
                    onClick={() => setGuests((g) => Math.min(16, g + 1))}
                    className="flex h-7 w-7 items-center justify-center rounded-full border border-neutral-300 text-neutral-800 hover:bg-neutral-100"
                  >
                    <Plus className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>

              <div className="mt-2 flex items-center justify-between border-t border-neutral-100 pt-3">
                <div>
                  <p className="text-sm font-semibold text-neutral-950">Rooms</p>
                  <p className="text-xs text-neutral-500">Up to 8 rooms</p>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => setRooms((r) => Math.max(1, r - 1))}
                    className="flex h-7 w-7 items-center justify-center rounded-full border border-neutral-300 text-neutral-800 hover:bg-neutral-100"
                  >
                    <Minus className="h-3.5 w-3.5" />
                  </button>
                  <span className="w-5 text-center text-sm font-semibold">{rooms}</span>
                  <button
                    type="button"
                    onClick={() => setRooms((r) => Math.min(8, r + 1))}
                    className="flex h-7 w-7 items-center justify-center rounded-full border border-neutral-300 text-neutral-800 hover:bg-neutral-100"
                  >
                    <Plus className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>

              <button
                type="button"
                onClick={() => setGuestOpen(false)}
                className="mt-3 w-full rounded-xl bg-black py-2 text-xs font-semibold text-white hover:bg-neutral-800"
              >
                Done
              </button>
            </div>
          )}
        </div>

        {/* Submit */}
        <div className={isStack ? "sm:col-span-2 pt-1" : "md:col-span-1"}>
          <button
            type="submit"
            aria-label="Search stays"
            className={`flex w-full items-center justify-center gap-2 rounded-xl bg-black font-semibold text-white transition hover:bg-neutral-800 active:scale-[0.99] ${
              isStack ? "py-3 text-sm" : "px-4 py-2.5 text-sm"
            }`}
          >
            <Search className="h-4 w-4" />
            <span className={isStack ? "" : "md:hidden"}>See prices</span>
          </button>
        </div>
      </div>
    </form>
  );
}
