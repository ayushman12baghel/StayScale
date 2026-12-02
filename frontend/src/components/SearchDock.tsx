"use client";

import { useState } from "react";
import { Search, Sparkles } from "lucide-react";
import { CitySummary } from "@/lib/types";
import { SearchBar } from "./SearchBar";
import { AiSearchBar } from "./AiSearchBar";

interface SearchDockProps {
  cities: CitySummary[];
  initialMode?: "standard" | "ai";
  initialCity?: string;
  initialQuery?: string;
  initialCheckIn: string;
  initialCheckOut: string;
  initialGuests?: number;
  initialRooms?: number;
  initialAiQuery?: string;
  compact?: boolean;
}

export function SearchDock({
  cities,
  initialMode = "standard",
  initialCity = "",
  initialQuery = "",
  initialCheckIn,
  initialCheckOut,
  initialGuests = 2,
  initialRooms = 1,
  initialAiQuery = "",
  compact = false,
}: SearchDockProps) {
  const [mode, setMode] = useState<"standard" | "ai">(initialMode);

  return (
    <div className="overflow-visible rounded-2xl border border-slate-200/90 bg-white shadow-xl shadow-slate-900/10">
      {/* Mode Switcher */}
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 px-4 pt-3 pb-2.5">
        <div className="inline-flex rounded-xl bg-slate-100 p-1">
          <button
            type="button"
            onClick={() => setMode("standard")}
            className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-bold transition ${
              mode === "standard"
                ? "bg-white text-slate-900 shadow-2xs"
                : "text-slate-600 hover:text-slate-900"
            }`}
          >
            <Search className="h-3.5 w-3.5 text-blue-600" />
            <span>Stays Search</span>
          </button>
          <button
            type="button"
            onClick={() => setMode("ai")}
            className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-bold transition ${
              mode === "ai"
                ? "bg-linear-to-r from-blue-600 to-indigo-600 text-white shadow-2xs"
                : "text-slate-600 hover:text-indigo-700"
            }`}
          >
            <Sparkles className="h-3.5 w-3.5" />
            <span>AI Trip Finder</span>
          </button>
        </div>

        <p className="hidden text-xs font-medium text-slate-500 sm:block">
          {mode === "ai"
            ? "Describe your trip naturally — destination, budget, stars & amenities"
            : "Search by destination, dates, guests & rooms"}
        </p>
      </div>

      {/* Active Search Body */}
      <div className={compact ? "p-3" : "p-4"}>
        {mode === "standard" ? (
          <SearchBar
            key={`sb-${initialCity}-${initialQuery}-${initialCheckIn}-${initialCheckOut}-${initialGuests}-${initialRooms}`}
            cities={cities}
            initialCity={initialCity}
            initialQuery={initialQuery}
            initialCheckIn={initialCheckIn}
            initialCheckOut={initialCheckOut}
            initialGuests={initialGuests}
            initialRooms={initialRooms}
            compact
            embedded
          />
        ) : (
          <AiSearchBar
            key={initialAiQuery || "idle"}
            initialQuery={initialAiQuery}
            embedded
          />
        )}
      </div>
    </div>
  );
}
