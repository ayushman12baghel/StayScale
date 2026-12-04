"use client";

import { useState } from "react";
import { Search, Sparkles } from "lucide-react";
import { CitySummary } from "@/lib/types";
import { SearchBar } from "./SearchBar";
import { AiSearchBar } from "./AiSearchBar";

interface SearchDockProps {
  cities: CitySummary[];
  initialMode?: "standard" | "ai";
  layout?: "bar" | "stack";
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
  layout = "bar",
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
    <div className="overflow-visible rounded-2xl border border-neutral-200 bg-white shadow-sm">
      {/* Minimalist Mode Switcher */}
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-neutral-100 px-4 py-2.5">
        <div className="inline-flex rounded-full bg-neutral-100 p-1">
          <button
            type="button"
            onClick={() => setMode("standard")}
            className={`inline-flex items-center gap-1.5 rounded-full px-3.5 py-1 text-xs font-semibold transition ${
              mode === "standard"
                ? "bg-black text-white shadow-2xs"
                : "text-neutral-600 hover:text-neutral-950"
            }`}
          >
            <Search className="h-3.5 w-3.5" />
            <span>Stays</span>
          </button>
          <button
            type="button"
            onClick={() => setMode("ai")}
            className={`inline-flex items-center gap-1.5 rounded-full px-3.5 py-1 text-xs font-semibold transition ${
              mode === "ai"
                ? "bg-black text-white shadow-2xs"
                : "text-neutral-600 hover:text-neutral-950"
            }`}
          >
            <Sparkles className="h-3.5 w-3.5" />
            <span>AI Search</span>
          </button>
        </div>

        <p className="hidden text-[11px] font-medium text-neutral-400 sm:block">
          {mode === "ai"
            ? "Natural language · City, budget, stars & facilities"
            : "Pick destination, dates & rooms"}
        </p>
      </div>

      {/* Active Search Form */}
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
            layout={layout}
          />
        ) : (
          <AiSearchBar
            key={initialAiQuery || "idle"}
            initialQuery={initialAiQuery}
            embedded
            layout={layout}
          />
        )}
      </div>
    </div>
  );
}
