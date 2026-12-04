"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { Sparkles, Loader2, ArrowRight } from "lucide-react";

const SAMPLE_AI_PROMPTS = [
  "Goa stay for 2 people max 4000",
  "5-star Goa beachfront resort with pool under ₹12000",
  "Udaipur 3-star hotel with breakfast under 5000",
  "Jaipur heritage spa rating 9+ cheapest",
];

interface AiSearchBarProps {
  initialQuery?: string;
  compact?: boolean;
  embedded?: boolean;
  layout?: "bar" | "stack";
  onSubmitQuery?: (naturalQuery: string) => void;
}

export function AiSearchBar({
  initialQuery = "",
  compact = false,
  embedded = false,
  layout = "bar",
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

  const isStack = layout === "stack";

  return (
    <div
      className={
        embedded
          ? ""
          : `rounded-2xl border border-neutral-200 bg-white shadow-sm ${
              compact ? "p-3.5" : "p-4"
            }`
      }
    >
      <form
        onSubmit={handleSubmit}
        className={isStack ? "space-y-2.5" : "flex flex-col gap-2 sm:flex-row"}
      >
        <div className="relative flex-1">
          <Sparkles className="pointer-events-none absolute top-1/2 left-3.5 h-4 w-4 -translate-y-1/2 text-neutral-700" />
          <input
            type="text"
            value={aiQuery}
            onChange={(e) => setAiQuery(e.target.value)}
            maxLength={300}
            aria-label="Describe your ideal hotel stay in plain English"
            placeholder='Try "Goa 5-star beachfront resort with pool under ₹12,000"'
            className="w-full rounded-xl border border-transparent bg-neutral-100 py-2.5 pr-3 pl-10 text-sm text-neutral-950 placeholder:text-neutral-400 outline-none transition focus:border-black focus:bg-white"
          />
        </div>
        <button
          type="submit"
          disabled={!aiQuery.trim() || submitting}
          className={`inline-flex shrink-0 items-center justify-center gap-1.5 rounded-xl bg-black px-5 font-semibold text-white transition hover:bg-neutral-800 disabled:cursor-not-allowed disabled:opacity-40 ${
            isStack ? "w-full py-3 text-sm" : "py-2.5 text-sm"
          }`}
        >
          {submitting ? (
            <>
              <Loader2 className="h-4 w-4 animate-spin" />
              <span>Searching...</span>
            </>
          ) : (
            <>
              <span>Find stays</span>
              <ArrowRight className="h-4 w-4" />
            </>
          )}
        </button>
      </form>

      <div className="mt-3 flex flex-wrap items-center gap-1.5">
        <span className="text-[11px] font-medium text-neutral-400">Try:</span>
        {(isStack ? SAMPLE_AI_PROMPTS.slice(0, 3) : SAMPLE_AI_PROMPTS).map(
          (sample) => (
            <button
              key={sample}
              type="button"
              onClick={() => dispatchAiSearch(sample)}
              className="rounded-full bg-neutral-100 px-3 py-1 text-[11px] font-medium text-neutral-700 transition hover:bg-neutral-200 hover:text-black"
            >
              {sample}
            </button>
          )
        )}
      </div>
    </div>
  );
}
