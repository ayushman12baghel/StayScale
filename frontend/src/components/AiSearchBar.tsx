"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { Sparkles, Loader2, ArrowRight } from "lucide-react";

const SAMPLE_AI_PROMPTS = [
  "Goa stay for 2 people max 4000",
  "5-star Goa beachfront resort with pool under ₹12000",
  "Jaipur heritage palace with spa rating 9+ cheapest",
  "Udaipur lake view stay with breakfast for 2",
];

interface AiSearchBarProps {
  initialQuery?: string;
  compact?: boolean;
  embedded?: boolean;
  onSubmitQuery?: (naturalQuery: string) => void;
}

export function AiSearchBar({
  initialQuery = "",
  compact = false,
  embedded = false,
  onSubmitQuery,
}: AiSearchBarProps) {
  const router = useRouter();
  const [aiQuery, setAiQuery] = useState(initialQuery);
  const [submitting, setSubmitting] = useState(false);

  const dispatchAiSearch = (rawQuery: string) => {
    const trimmed = rawQuery.trim();
    if (!trimmed) return;
    setAiQuery(trimmed);

    if (onSubmitQuery) {
      onSubmitQuery(trimmed);
      return;
    }

    setSubmitting(true);
    const qs = new URLSearchParams();
    qs.set("aiQuery", trimmed);
    qs.set("aiNonce", String(Date.now()));
    router.push(`/search?${qs.toString()}`);
    setTimeout(() => setSubmitting(false), 400);
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    dispatchAiSearch(aiQuery);
  };

  return (
    <div
      className={
        embedded
          ? ""
          : `rounded-2xl border border-slate-200 bg-white shadow-sm ${
              compact ? "p-3.5" : "p-4"
            }`
      }
    >
      <form onSubmit={handleSubmit} className="flex flex-col gap-2 sm:flex-row">
        <div className="relative flex-1">
          <Sparkles className="pointer-events-none absolute top-1/2 left-3.5 h-4 w-4 -translate-y-1/2 text-indigo-600" />
          <input
            type="text"
            value={aiQuery}
            onChange={(e) => setAiQuery(e.target.value)}
            maxLength={300}
            aria-label="Describe your ideal hotel stay in plain English"
            placeholder='Try: "Beachfront 5-star Goa resort with pool under ₹12,000 for 3 guests"'
            className="w-full rounded-xl border border-slate-200 bg-slate-50 py-2.5 pr-3 pl-10 text-sm text-slate-900 placeholder:text-slate-400 outline-none transition focus:border-blue-500 focus:bg-white"
          />
        </div>
        <button
          type="submit"
          disabled={!aiQuery.trim() || submitting}
          className="inline-flex shrink-0 items-center justify-center gap-1.5 rounded-xl bg-linear-to-r from-blue-600 to-indigo-600 px-5 py-2.5 text-sm font-bold text-white shadow-sm transition hover:from-blue-700 hover:to-indigo-700 disabled:cursor-not-allowed disabled:opacity-50"
        >
          {submitting ? (
            <>
              <Loader2 className="h-4 w-4 animate-spin" />
              <span>Searching...</span>
            </>
          ) : (
            <>
              <span>Find Stays</span>
              <ArrowRight className="h-4 w-4" />
            </>
          )}
        </button>
      </form>

      <div className="mt-2.5 flex flex-wrap items-center gap-1.5">
        <span className="text-[11px] font-semibold text-slate-400">Popular:</span>
        {SAMPLE_AI_PROMPTS.map((sample) => (
          <button
            key={sample}
            type="button"
            onClick={() => dispatchAiSearch(sample)}
            className="rounded-full border border-slate-200 bg-slate-50 px-2.5 py-1 text-[11px] font-medium text-slate-700 transition hover:border-indigo-200 hover:bg-indigo-50 hover:text-indigo-700"
          >
            {sample}
          </button>
        ))}
      </div>
    </div>
  );
}
