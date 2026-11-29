"use client";

import { useCallback, useEffect, useState } from "react";
import {
  X,
  Activity,
  Database,
  Gauge,
  FlaskConical,
  RefreshCw,
  Trash2,
  Zap,
  CheckCircle2,
  AlertTriangle,
  ArrowRightLeft,
} from "lucide-react";
import { useAuth } from "@/lib/auth";
import {
  ApiError,
  fetchLabOverview,
  flushLabSearchCache,
  formatINR,
  getDefaultDates,
  searchHotelsWithTelemetry,
} from "@/lib/api";
import { LabOverview } from "@/lib/types";

export function SystemLabDrawer() {
  const {
    user,
    demoAccounts,
    isLabOpen,
    setIsLabOpen,
    lastTelemetry,
    recordTelemetry,
    signIn,
  } = useAuth();

  const [overview, setOverview] = useState<LabOverview | null>(null);
  const [refreshing, setRefreshing] = useState(false);
  const [labError, setLabError] = useState<string | null>(null);

  const [benchmarkResult, setBenchmarkResult] = useState<{
    missMs: number;
    hitMs: number;
    ttlSeconds: number;
  } | null>(null);
  const [benchmarkBusy, setBenchmarkBusy] = useState(false);

  const [burstResult, setBurstResult] = useState<{
    sent: number;
    allowed: number;
    throttled429: number;
    retryAfterSeconds: number | null;
  } | null>(null);
  const [burstBusy, setBurstBusy] = useState(false);

  const loadOverview = useCallback(async () => {
    setRefreshing(true);
    setLabError(null);
    try {
      const data = await fetchLabOverview();
      setOverview(data);
    } catch (err) {
      setLabError(err instanceof Error ? err.message : "Failed to fetch lab telemetry");
    } finally {
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    if (!isLabOpen) return;
    let active = true;
    fetchLabOverview()
      .then((data) => {
        if (active) {
          setOverview(data);
          setLabError(null);
        }
      })
      .catch((err: Error) => {
        if (active) setLabError(err.message);
      });
    return () => {
      active = false;
    };
  }, [isLabOpen, user?.id]);

  const handleFlushCache = async () => {
    setLabError(null);
    try {
      await flushLabSearchCache();
      setBenchmarkResult(null);
      await loadOverview();
    } catch (err) {
      setLabError(err instanceof Error ? err.message : "Flush failed");
    }
  };

  const handleRunCacheBenchmark = async () => {
    setBenchmarkBusy(true);
    setLabError(null);
    try {
      await flushLabSearchCache();
      const dates = getDefaultDates();
      const params = {
        city: "Goa",
        checkIn: dates.checkIn,
        checkOut: dates.checkOut,
        guests: 2,
        rooms: 1,
        sort: "recommended",
        page: 0,
        size: 10,
      };
      const cold = await searchHotelsWithTelemetry(params);
      const warm = await searchHotelsWithTelemetry(params);
      recordTelemetry(warm.telemetry);
      setBenchmarkResult({
        missMs: cold.telemetry.queryDurationMs,
        hitMs: warm.telemetry.queryDurationMs,
        ttlSeconds: warm.telemetry.cacheTtlSeconds,
      });
      await loadOverview();
    } catch (err) {
      setLabError(err instanceof Error ? err.message : "Cache benchmark failed");
    } finally {
      setBenchmarkBusy(false);
    }
  };

  const handleRunRateLimitBurst = async () => {
    setBurstBusy(true);
    setLabError(null);
    const dates = getDefaultDates();
    const params = {
      city: "Jaipur",
      checkIn: dates.checkIn,
      checkOut: dates.checkOut,
      guests: 2,
      rooms: 1,
      sort: "recommended",
      page: 0,
      size: 6,
    };

    let allowed = 0;
    let throttled = 0;
    let retryAfter: number | null = null;
    const totalRequests = 24;

    const outcomes = await Promise.allSettled(
      Array.from({ length: totalRequests }, () => searchHotelsWithTelemetry(params))
    );

    for (const outcome of outcomes) {
      if (outcome.status === "fulfilled") {
        allowed++;
        recordTelemetry(outcome.value.telemetry);
      } else {
        const err = outcome.reason;
        if (err instanceof ApiError && err.status === 429) {
          throttled++;
          if (err.retryAfterSeconds !== null) {
            retryAfter = err.retryAfterSeconds;
          }
        }
      }
    }

    setBurstResult({
      sent: totalRequests,
      allowed,
      throttled429: throttled,
      retryAfterSeconds: retryAfter,
    });
    setBurstBusy(false);
    await loadOverview();
  };

  const handleQuickSwitchDemo = async (email: string, pw: string) => {
    setLabError(null);
    try {
      await signIn(email, pw);
      await loadOverview();
    } catch (err) {
      setLabError(err instanceof Error ? err.message : "Failed to switch traveler");
    }
  };

  if (!isLabOpen) {
    return null;
  }

  return (
    <div
      className="fixed inset-0 z-50 flex justify-end bg-slate-900/45 backdrop-blur-xs"
      role="dialog"
      aria-modal="true"
      aria-label="StayScale System Lab Inspector"
    >
      <div className="flex h-full w-full max-w-xl flex-col bg-slate-50 shadow-2xl">
        {/* Header */}
        <div className="flex items-center justify-between border-b border-slate-200 bg-white px-5 py-4">
          <div className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-slate-900 text-white">
              <Activity className="h-4 w-4 text-emerald-400" />
            </div>
            <div>
              <h2 className="text-base font-extrabold text-slate-900">
                System Lab Inspector
              </h2>
              <p className="text-[11px] text-slate-500">
                Part 3 Live Telemetry · Cache-Aside, Token Bucket, JWT &amp; Murmur3 A/B
              </p>
            </div>
          </div>

          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={loadOverview}
              disabled={refreshing}
              className="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 text-xs font-semibold text-slate-700 hover:bg-slate-50"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${refreshing ? "animate-spin" : ""}`} />
              <span>Refresh</span>
            </button>
            <button
              type="button"
              onClick={() => setIsLabOpen(false)}
              aria-label="Close System Lab"
              className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </div>

        {/* Scrollable Content */}
        <div className="flex-1 overflow-y-auto p-5 space-y-4">
          {labError && (
            <div className="flex items-start gap-2 rounded-xl border border-rose-200 bg-rose-50 p-3 text-xs text-rose-900">
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-rose-600" />
              <span>{labError}</span>
            </div>
          )}

          {/* 1. Identity & Murmur3 A/B Experiment */}
          <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wide text-slate-700">
                <FlaskConical className="h-4 w-4 text-indigo-600" />
                <span>Identity &amp; Murmur3 A/B Ranking</span>
              </div>
              {overview && (
                <span
                  className={`rounded-full px-2.5 py-0.5 text-[11px] font-extrabold ${
                    overview.experiment.variant === "TREATMENT"
                      ? "bg-indigo-100 text-indigo-800"
                      : "bg-slate-200 text-slate-800"
                  }`}
                >
                  {overview.experiment.variant} · Bucket #{overview.experiment.bucket}
                </span>
              )}
            </div>

            {overview && (
              <div className="rounded-xl bg-slate-50 p-3 text-xs space-y-1">
                <div className="flex items-center justify-between">
                  <span className="text-slate-500">Auth State:</span>
                  <span className="font-bold text-slate-900">
                    {overview.authenticated
                      ? `${overview.userFullName} (${overview.userEmail})`
                      : "Guest Browsing (Anonymous Session)"}
                  </span>
                </div>
                <div className="flex items-center justify-between">
                  <span className="text-slate-500">Subject Key:</span>
                  <code className="rounded bg-white px-1.5 py-0.5 font-mono text-[11px] text-slate-800">
                    {overview.subjectKey}
                  </code>
                </div>
                <div className="flex items-center justify-between">
                  <span className="text-slate-500">Recommended Order:</span>
                  <span className="font-semibold text-indigo-700">
                    {overview.experiment.strategyDescription}
                  </span>
                </div>
              </div>
            )}

            {demoAccounts.length > 0 && (
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-flex items-center gap-1 text-[11px] font-semibold text-slate-500">
                  <ArrowRightLeft className="h-3 w-3" />
                  Switch Cohort:
                </span>
                {demoAccounts.map((acc) => (
                  <button
                    key={acc.userId}
                    type="button"
                    onClick={() => handleQuickSwitchDemo(acc.email, acc.demoPassword)}
                    className={`rounded-lg border px-2.5 py-1 text-[11px] font-bold transition ${
                      user?.id === acc.userId
                        ? "border-blue-600 bg-blue-50 text-blue-700"
                        : "border-slate-200 bg-white text-slate-700 hover:bg-slate-50"
                    }`}
                  >
                    {acc.fullName.split(" ")[0]} ({acc.experimentVariant})
                  </button>
                ))}
              </div>
            )}
          </div>

          {/* 2. Redis Search Cache-Aside & Benchmark */}
          <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wide text-slate-700">
                <Database className="h-4 w-4 text-emerald-600" />
                <span>Redis Search Cache-Aside (45–60s Jitter)</span>
              </div>
              {overview && (
                <span
                  className={`inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[11px] font-bold ${
                    overview.cache.redisConnected
                      ? "bg-emerald-100 text-emerald-800"
                      : "bg-amber-100 text-amber-800"
                  }`}
                >
                  {overview.cache.redisConnected
                    ? `Redis UP · ${overview.cache.pingLatencyMs}ms`
                    : "Redis OFFLINE (Postgres Fallback)"}
                </span>
              )}
            </div>

            {lastTelemetry && (
              <div className="grid grid-cols-3 gap-2 rounded-xl bg-slate-50 p-3 text-center text-xs">
                <div>
                  <p className="text-[10px] font-semibold uppercase text-slate-400">
                    Last Search
                  </p>
                  <p
                    className={`mt-0.5 font-extrabold ${
                      lastTelemetry.cacheStatus === "HIT"
                        ? "text-emerald-700"
                        : lastTelemetry.cacheStatus === "BYPASS"
                          ? "text-amber-700"
                          : "text-blue-700"
                    }`}
                  >
                    {lastTelemetry.cacheStatus}
                  </p>
                </div>
                <div>
                  <p className="text-[10px] font-semibold uppercase text-slate-400">
                    Latency
                  </p>
                  <p className="mt-0.5 font-extrabold text-slate-900">
                    {lastTelemetry.queryDurationMs} ms
                  </p>
                </div>
                <div>
                  <p className="text-[10px] font-semibold uppercase text-slate-400">
                    TTL Left
                  </p>
                  <p className="mt-0.5 font-extrabold text-slate-900">
                    {lastTelemetry.cacheTtlSeconds}s
                  </p>
                </div>
              </div>
            )}

            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                disabled={benchmarkBusy}
                onClick={handleRunCacheBenchmark}
                className="inline-flex items-center gap-1.5 rounded-xl bg-emerald-600 px-3 py-1.5 text-xs font-bold text-white hover:bg-emerald-700 disabled:opacity-60"
              >
                <Zap className="h-3.5 w-3.5" />
                <span>
                  {benchmarkBusy ? "Running..." : "Benchmark MISS -> HIT"}
                </span>
              </button>
              <button
                type="button"
                onClick={handleFlushCache}
                className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 py-1.5 text-xs font-bold text-slate-700 hover:bg-slate-50"
              >
                <Trash2 className="h-3.5 w-3.5 text-rose-500" />
                <span>Flush Cache ({overview?.cache.activeKeyCount ?? 0} keys)</span>
              </button>
            </div>

            {benchmarkResult && (
              <div className="flex items-center justify-between rounded-xl border border-emerald-200 bg-emerald-50 px-3 py-2 text-xs text-emerald-950">
                <span className="inline-flex items-center gap-1.5 font-bold">
                  <CheckCircle2 className="h-4 w-4 text-emerald-600" />
                  Cold MISS: {benchmarkResult.missMs}ms → Warm HIT: {benchmarkResult.hitMs}ms
                </span>
                <span className="font-mono text-[11px] font-semibold">
                  Jitter TTL: {benchmarkResult.ttlSeconds}s
                </span>
              </div>
            )}

            {overview && overview.cache.sampleKeys.length > 0 && (
              <div className="space-y-1">
                <p className="text-[11px] font-semibold text-slate-500">
                  Live Cached Keys:
                </p>
                <div className="max-h-28 space-y-1 overflow-y-auto rounded-xl border border-slate-100 bg-slate-50 p-2">
                  {overview.cache.sampleKeys.map((entry) => (
                    <div
                      key={entry.key}
                      className="flex items-center justify-between gap-2 text-[11px]"
                    >
                      <code className="truncate font-mono text-slate-700">
                        {entry.key}
                      </code>
                      <span className="shrink-0 rounded bg-white px-1.5 py-0.5 font-mono font-bold text-emerald-700">
                        {entry.ttlSeconds}s
                      </span>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>

          {/* 3. Token Bucket Rate Limiter (Redis Lua) */}
          <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wide text-slate-700">
                <Gauge className="h-4 w-4 text-amber-600" />
                <span>Token Bucket Rate Limiter (Redis Lua)</span>
              </div>
              {overview && (
                <span className="text-xs font-bold text-slate-700">
                  {overview.searchRateLimit.remaining} / {overview.searchRateLimit.limit} search tokens
                </span>
              )}
            </div>

            {overview && (
              <div className="h-2 w-full overflow-hidden rounded-full bg-slate-100">
                <div
                  className="h-full rounded-full bg-blue-600 transition-all"
                  style={{
                    width: `${Math.min(
                      100,
                      Math.round(
                        (overview.searchRateLimit.remaining /
                          Math.max(1, overview.searchRateLimit.limit)) *
                          100
                      )
                    )}%`,
                  }}
                />
              </div>
            )}

            <div className="flex flex-wrap items-center justify-between gap-2">
              <p className="text-[11px] text-slate-500">
                Refills {overview?.searchRateLimit.refillPerSec ?? 2}/sec · Returns HTTP 429 +{" "}
                <code className="rounded bg-slate-100 px-1">Retry-After</code> when empty
              </p>
              <button
                type="button"
                disabled={burstBusy}
                onClick={handleRunRateLimitBurst}
                className="inline-flex items-center gap-1.5 rounded-xl bg-amber-600 px-3 py-1.5 text-xs font-bold text-white hover:bg-amber-700 disabled:opacity-60"
              >
                <Zap className="h-3.5 w-3.5" />
                <span>{burstBusy ? "Sending 24 reqs..." : "Test 24-Req Burst"}</span>
              </button>
            </div>

            {burstResult && (
              <div className="rounded-xl border border-amber-200 bg-amber-50 p-3 text-xs text-amber-950">
                <span className="font-bold">Burst Result:</span> {burstResult.allowed} passed ·{" "}
                <span className="font-extrabold text-rose-700">
                  {burstResult.throttled429} blocked (HTTP 429)
                </span>
                {burstResult.retryAfterSeconds !== null && (
                  <span> · Retry-After: {burstResult.retryAfterSeconds}s</span>
                )}
              </div>
            )}
          </div>

          {/* 4. A/B Experiment Funnel Table */}
          {overview && (
            <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-2.5">
              <p className="text-xs font-extrabold uppercase tracking-wide text-slate-700">
                Live A/B Conversion Funnel ({overview.experiment.experimentId})
              </p>
              <div className="overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead>
                    <tr className="border-b border-slate-100 text-[11px] text-slate-400">
                      <th className="py-1.5 pr-2">Cohort</th>
                      <th className="py-1.5 px-2 text-right">Searches</th>
                      <th className="py-1.5 px-2 text-right">Holds</th>
                      <th className="py-1.5 px-2 text-right">Booked</th>
                      <th className="py-1.5 px-2 text-right">Conv %</th>
                      <th className="py-1.5 pl-2 text-right">Avg Spend</th>
                    </tr>
                  </thead>
                  <tbody>
                    {overview.abFunnel.map((row) => (
                      <tr key={row.variant} className="border-b border-slate-50 last:border-0">
                        <td className="py-2 pr-2">
                          <p className="font-bold text-slate-900">{row.variant}</p>
                          <p className="text-[10px] text-slate-500">{row.strategyLabel}</p>
                        </td>
                        <td className="py-2 px-2 text-right font-mono">{row.searches}</td>
                        <td className="py-2 px-2 text-right font-mono">{row.holds}</td>
                        <td className="py-2 px-2 text-right font-mono font-bold text-emerald-700">
                          {row.confirmedBookings}
                        </td>
                        <td className="py-2 px-2 text-right font-mono font-bold">
                          {row.conversionRatePct.toFixed(1)}%
                        </td>
                        <td className="py-2 pl-2 text-right font-mono">
                          {row.avgBookingValueMinor > 0
                            ? formatINR(row.avgBookingValueMinor)
                            : "—"}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
