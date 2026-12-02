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
  Send,
  MailCheck,
  Skull,
  Bot,
  Cpu,
} from "lucide-react";
import { useAuth } from "@/lib/auth";
import {
  ApiError,
  fetchLabOverview,
  fetchPart4Events,
  flushAiIntentCache,
  flushLabSearchCache,
  formatINR,
  getDefaultDates,
  searchHotelsNatural,
  searchHotelsWithTelemetry,
  triggerPoisonOutboxEvent,
} from "@/lib/api";
import { LabOverview, NaturalSearchResponse, Part4EventsTelemetry } from "@/lib/types";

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

  const [activeTab, setActiveTab] = useState<"part3" | "part4" | "part5">("part3");
  const [overview, setOverview] = useState<LabOverview | null>(null);
  const [part4, setPart4] = useState<Part4EventsTelemetry | null>(null);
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

  const [poisonStatus, setPoisonStatus] = useState<string | null>(null);
  const [poisonBusy, setPoisonBusy] = useState(false);

  const [aiProbeResult, setAiProbeResult] = useState<NaturalSearchResponse | null>(null);
  const [aiProbeBusy, setAiProbeBusy] = useState(false);

  const loadAll = useCallback(async () => {
    setRefreshing(true);
    setLabError(null);
    try {
      const [ov, p4] = await Promise.all([fetchLabOverview(), fetchPart4Events()]);
      setOverview(ov);
      setPart4(p4);
    } catch (err) {
      setLabError(err instanceof Error ? err.message : "Failed to fetch lab telemetry");
    } finally {
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    if (!isLabOpen) return;
    let active = true;
    Promise.all([fetchLabOverview(), fetchPart4Events()])
      .then(([ov, p4]) => {
        if (active) {
          setOverview(ov);
          setPart4(p4);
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
      await loadAll();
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
      await loadAll();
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
    await loadAll();
  };

  const handleTriggerPoison = async () => {
    setPoisonBusy(true);
    setPoisonStatus(null);
    setLabError(null);
    try {
      const res = await triggerPoisonOutboxEvent();
      setPoisonStatus(res.message);
      await loadAll();
    } catch (err) {
      setLabError(err instanceof Error ? err.message : "Failed to queue poison event");
    } finally {
      setPoisonBusy(false);
    }
  };

  const handleQuickSwitchDemo = async (email: string, pw: string) => {
    setLabError(null);
    try {
      await signIn(email, pw);
      await loadAll();
    } catch (err) {
      setLabError(err instanceof Error ? err.message : "Failed to switch traveler");
    }
  };

  const handleFlushAiCache = async () => {
    setLabError(null);
    try {
      await flushAiIntentCache();
      await loadAll();
    } catch (err) {
      setLabError(err instanceof Error ? err.message : "AI intent cache flush failed");
    }
  };

  const handleRunAiProbe = async () => {
    setAiProbeBusy(true);
    setLabError(null);
    try {
      const { data, telemetry } = await searchHotelsNatural(
        "Beachfront 5-star Goa resort with pool under 12000 for 2 guests"
      );
      setAiProbeResult(data);
      recordTelemetry(telemetry);
      await loadAll();
    } catch (err) {
      setLabError(err instanceof Error ? err.message : "AI probe failed");
    } finally {
      setAiProbeBusy(false);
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
        <div className="border-b border-slate-200 bg-white px-5 pt-4 pb-3">
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2.5">
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-slate-900 text-white">
                <Activity className="h-4 w-4 text-emerald-400" />
              </div>
              <div>
                <h2 className="text-base font-extrabold text-slate-900">
                  System Lab Inspector
                </h2>
                <p className="text-[11px] text-slate-500">
                  Parts 3–5 Telemetry · Cache, A/B, Kafka &amp; Hybrid AI
                </p>
              </div>
            </div>

            <div className="flex items-center gap-1.5">
              <button
                type="button"
                onClick={loadAll}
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

          <div className="mt-3 grid grid-cols-3 rounded-xl bg-slate-100 p-1 text-xs font-bold">
            <button
              type="button"
              onClick={() => setActiveTab("part3")}
              className={`rounded-lg py-1.5 transition ${
                activeTab === "part3"
                  ? "bg-white text-slate-900 shadow-2xs"
                  : "text-slate-600 hover:text-slate-900"
              }`}
            >
              Part 3 · Cache &amp; A/B
            </button>
            <button
              type="button"
              onClick={() => setActiveTab("part4")}
              className={`rounded-lg py-1.5 transition ${
                activeTab === "part4"
                  ? "bg-white text-slate-900 shadow-2xs"
                  : "text-slate-600 hover:text-slate-900"
              }`}
            >
              Part 4 · Kafka &amp; DLT
            </button>
            <button
              type="button"
              onClick={() => setActiveTab("part5")}
              className={`rounded-lg py-1.5 transition ${
                activeTab === "part5"
                  ? "bg-white text-indigo-700 shadow-2xs"
                  : "text-slate-600 hover:text-slate-900"
              }`}
            >
              Part 5 · Hybrid AI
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

          {activeTab === "part3" ? (
            <>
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
            </>
          ) : activeTab === "part4" ? (
            <>
              {/* Part 4 Tab: Outbox + Kafka 3 Groups + Receipts + DLT */}
              <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-3">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wide text-slate-700">
                    <Send className="h-4 w-4 text-blue-600" />
                    <span>Transactional Outbox &amp; Relay</span>
                  </div>
                  {part4 && (
                    <span className="rounded-full bg-slate-100 px-2.5 py-0.5 text-[11px] font-bold text-slate-700">
                      Topic: stayscale.booking.events
                    </span>
                  )}
                </div>

                {part4 && (
                  <div className="grid grid-cols-3 gap-2 rounded-xl bg-slate-50 p-3 text-center text-xs">
                    <div>
                      <p className="text-[10px] font-semibold uppercase text-slate-400">
                        Pending Queue
                      </p>
                      <p className="mt-0.5 font-extrabold text-amber-700">
                        {part4.outboxStats.pendingCount}
                      </p>
                    </div>
                    <div>
                      <p className="text-[10px] font-semibold uppercase text-slate-400">
                        Published
                      </p>
                      <p className="mt-0.5 font-extrabold text-emerald-700">
                        {part4.outboxStats.publishedCount}
                      </p>
                    </div>
                    <div>
                      <p className="text-[10px] font-semibold uppercase text-slate-400">
                        DLT Failures
                      </p>
                      <p className="mt-0.5 font-extrabold text-rose-700">
                        {part4.recentDlt.length}
                      </p>
                    </div>
                  </div>
                )}

                {part4 && (
                  <div className="flex flex-wrap gap-1.5">
                    {Object.entries(part4.consumerGroupProcessedCounts).map(([grp, count]) => (
                      <span
                        key={grp}
                        className="rounded-lg bg-blue-50 px-2 py-1 text-[11px] font-semibold text-blue-800"
                      >
                        {grp}: <strong>{count}</strong>
                      </span>
                    ))}
                  </div>
                )}

                <div className="flex flex-wrap items-center justify-between gap-2 border-t border-slate-100 pt-3">
                  <p className="text-[11px] text-slate-500">
                    Test exponential retries (1s → 4s → 16s) into{" "}
                    <code className="rounded bg-slate-100 px-1">.dlt</code>
                  </p>
                  <button
                    type="button"
                    disabled={poisonBusy}
                    onClick={handleTriggerPoison}
                    className="inline-flex items-center gap-1.5 rounded-xl bg-rose-600 px-3 py-1.5 text-xs font-bold text-white hover:bg-rose-700 disabled:opacity-60"
                  >
                    <Skull className="h-3.5 w-3.5" />
                    <span>{poisonBusy ? "Queueing..." : "Trigger Poison Message"}</span>
                  </button>
                </div>

                {poisonStatus && (
                  <div className="rounded-xl border border-amber-200 bg-amber-50 p-2.5 text-xs text-amber-950">
                    {poisonStatus} Click <strong>Refresh</strong> after ~22s to view it in DLT below.
                  </div>
                )}
              </div>

              {/* Recent Async Receipts */}
              <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-2.5">
                <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wide text-slate-700">
                  <MailCheck className="h-4 w-4 text-emerald-600" />
                  <span>Async Worker Receipts (booking_receipts)</span>
                </div>
                {!part4 || part4.recentReceipts.length === 0 ? (
                  <p className="text-xs text-slate-500">
                    Confirm or cancel a booking to see async receipts written by{" "}
                    <code className="rounded bg-slate-100 px-1">worker-service</code>.
                  </p>
                ) : (
                  <div className="space-y-2 max-h-44 overflow-y-auto">
                    {part4.recentReceipts.map((r) => (
                      <div key={r.id} className="rounded-xl bg-slate-50 p-2.5 text-xs">
                        <div className="flex items-center justify-between gap-2">
                          <span className="font-bold text-slate-900">{r.subject}</span>
                          <span className="rounded bg-emerald-100 px-1.5 py-0.5 text-[10px] font-bold text-emerald-800">
                            {r.status}
                          </span>
                        </div>
                        <p className="mt-0.5 text-[11px] text-slate-600">{r.receiptSummary}</p>
                        <p className="mt-0.5 text-[10px] text-slate-400">
                          To {r.recipientEmail} · {new Date(r.dispatchedAt).toLocaleTimeString()}
                        </p>
                      </div>
                    ))}
                  </div>
                )}
              </div>

              {/* Recent Outbox Rows */}
              {part4 && part4.recentOutbox.length > 0 && (
                <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-2">
                  <p className="text-xs font-extrabold uppercase tracking-wide text-slate-700">
                    Recent Outbox Events
                  </p>
                  <div className="space-y-1.5 max-h-40 overflow-y-auto">
                    {part4.recentOutbox.map((ev) => (
                      <div
                        key={ev.id}
                        className="flex items-center justify-between gap-2 rounded-lg bg-slate-50 px-2.5 py-1.5 text-[11px]"
                      >
                        <span className="font-bold text-slate-800">{ev.eventType}</span>
                        <span
                          className={`rounded px-1.5 py-0.5 font-bold ${
                            ev.published
                              ? "bg-emerald-100 text-emerald-800"
                              : "bg-amber-100 text-amber-800"
                          }`}
                        >
                          {ev.published ? "PUBLISHED" : `PENDING (try #${ev.attempts})`}
                        </span>
                      </div>
                    ))}
                  </div>
                </div>
              )}

              {/* Dead Letter Topic Log */}
              <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-2">
                <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wide text-rose-700">
                  <Skull className="h-4 w-4" />
                  <span>Dead-Letter Topic (stayscale.booking.events.dlt)</span>
                </div>
                {!part4 || part4.recentDlt.length === 0 ? (
                  <p className="text-xs text-slate-500">
                    No poison events in DLT yet.
                  </p>
                ) : (
                  <div className="space-y-2 max-h-40 overflow-y-auto">
                    {part4.recentDlt.map((d) => (
                      <div key={d.id} className="rounded-xl border border-rose-200 bg-rose-50 p-2.5 text-xs">
                        <div className="flex items-center justify-between font-bold text-rose-900">
                          <span>{d.eventType}</span>
                          <span className="font-mono text-[10px]">
                            p{d.partitionId ?? 0}@{d.offsetId ?? 0}
                          </span>
                        </div>
                        <p className="mt-0.5 text-[11px] text-rose-800 line-clamp-2">
                          {d.errorMessage}
                        </p>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            </>
          ) : (
            <>
              {/* Part 5 Tab: Hybrid AI Search + Spring AI @Tool + Resilience4j CircuitBreaker */}
              <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-3">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wide text-slate-700">
                    <Bot className="h-4 w-4 text-indigo-600" />
                    <span>Hybrid AI Search Engine</span>
                  </div>
                  {overview?.aiStatus && (
                    <span
                      className={`rounded-full px-2.5 py-0.5 text-[11px] font-bold ${
                        overview.aiStatus.circuitBreakerState === "CLOSED"
                          ? "bg-emerald-50 text-emerald-700"
                          : "bg-amber-50 text-amber-800"
                      }`}
                    >
                      CB: {overview.aiStatus.circuitBreakerState}
                    </span>
                  )}
                </div>

                {overview?.aiStatus ? (
                  <>
                    <div className="grid grid-cols-2 gap-2 text-xs">
                      <div className="rounded-xl bg-slate-50 p-2.5">
                        <p className="text-[10px] font-semibold uppercase text-slate-400">
                          Configured Provider
                        </p>
                        <p className="mt-0.5 font-extrabold text-slate-900">
                          {overview.aiStatus.configuredProvider} ·{" "}
                          <span className="font-mono text-indigo-700">
                            {overview.aiStatus.activeModel}
                          </span>
                        </p>
                      </div>
                      <div className="rounded-xl bg-slate-50 p-2.5">
                        <p className="text-[10px] font-semibold uppercase text-slate-400">
                          LLM Bean &amp; Ceiling
                        </p>
                        <p className="mt-0.5 font-extrabold text-slate-900">
                          {overview.aiStatus.llmBeanActive ? "Bean Ready" : "Offline / Fallback"} ·{" "}
                          {overview.aiStatus.timeoutMs}ms
                        </p>
                      </div>
                    </div>

                    <div className="grid grid-cols-4 gap-2 rounded-xl bg-indigo-50/70 p-3 text-center text-xs">
                      <div>
                        <p className="text-[10px] font-semibold uppercase text-slate-500">
                          Total
                        </p>
                        <p className="mt-0.5 font-extrabold text-slate-900">
                          {overview.aiStatus.totalQueries}
                        </p>
                      </div>
                      <div>
                        <p className="text-[10px] font-semibold uppercase text-slate-500">
                          Intent Hits
                        </p>
                        <p className="mt-0.5 font-extrabold text-indigo-700">
                          {overview.aiStatus.intentCacheHits}
                        </p>
                      </div>
                      <div>
                        <p className="text-[10px] font-semibold uppercase text-slate-500">
                          @Tool LLM
                        </p>
                        <p className="mt-0.5 font-extrabold text-emerald-700">
                          {overview.aiStatus.llmSuccessCount}
                        </p>
                      </div>
                      <div>
                        <p className="text-[10px] font-semibold uppercase text-slate-500">
                          Fallbacks
                        </p>
                        <p className="mt-0.5 font-extrabold text-amber-700">
                          {overview.aiStatus.fallbackCount}
                        </p>
                      </div>
                    </div>

                    <div className="flex flex-wrap items-center justify-between gap-2 border-t border-slate-100 pt-3">
                      <span className="text-[11px] font-semibold text-slate-600">
                        Redis AI Intent Keys:{" "}
                        <strong className="font-mono text-indigo-700">
                          {overview.aiStatus.activeIntentCacheKeys}
                        </strong>
                      </span>
                      <div className="flex items-center gap-2">
                        <button
                          type="button"
                          onClick={handleFlushAiCache}
                          className="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-2.5 py-1.5 text-xs font-bold text-slate-700 hover:bg-slate-100"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                          <span>Flush AI Cache</span>
                        </button>
                        <button
                          type="button"
                          disabled={aiProbeBusy}
                          onClick={handleRunAiProbe}
                          className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-3 py-1.5 text-xs font-bold text-white hover:bg-indigo-700 disabled:opacity-60"
                        >
                          <Cpu className="h-3.5 w-3.5" />
                          <span>
                            {aiProbeBusy ? "Running..." : "Test Natural Query"}
                          </span>
                        </button>
                      </div>
                    </div>
                  </>
                ) : (
                  <p className="text-xs text-slate-500">
                    Click Refresh to load Part 5 AI diagnostics from{" "}
                    <code className="rounded bg-slate-100 px-1">/api/v1/lab/overview</code>.
                  </p>
                )}
              </div>

              {aiProbeResult && (
                <div className="rounded-2xl border border-indigo-200 bg-white p-4 shadow-xs space-y-2 text-xs">
                  <div className="flex items-center justify-between">
                    <span className="font-extrabold text-slate-900">
                      Live Parse Telemetry
                    </span>
                    <span
                      className={`rounded-full px-2 py-0.5 text-[11px] font-bold ${
                        aiProbeResult.intentCacheHit
                          ? "bg-indigo-100 text-indigo-800"
                          : !aiProbeResult.degradedMode
                            ? "bg-emerald-100 text-emerald-800"
                            : "bg-amber-100 text-amber-800"
                      }`}
                    >
                      {aiProbeResult.providerUsed} · {aiProbeResult.parseLatencyMs}ms
                      {aiProbeResult.degradedMode ? " (degradedMode)" : ""}
                    </span>
                  </div>
                  <p className="text-slate-600">{aiProbeResult.explanation}</p>
                  <pre className="max-h-44 overflow-auto rounded-xl bg-slate-900 p-2.5 font-mono text-[11px] text-sky-200">
                    {JSON.stringify(aiProbeResult.parsedFilters, null, 2)}
                  </pre>
                </div>
              )}

              <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-xs space-y-1.5 text-xs text-slate-600">
                <p className="font-bold text-slate-800">Architecture Guarantees</p>
                <ul className="list-disc pl-4 space-y-1 text-[11px]">
                  <li>
                    Spring AI <code className="rounded bg-slate-100 px-1">@Tool</code>{" "}
                    (<code className="rounded bg-slate-100 px-1">applyHotelSearchFilters</code>)
                    maps English queries to validated{" "}
                    <code className="rounded bg-slate-100 px-1">ParsedSearchFilters</code>.
                  </li>
                  <li>
                    Resilience4j <code className="rounded bg-slate-100 px-1">TimeLimiter</code>{" "}
                    (4.0s) + <code className="rounded bg-slate-100 px-1">CircuitBreaker</code>{" "}
                    degrade gracefully to <code className="rounded bg-slate-100 px-1">DeterministicFallbackParser</code>{" "}
                    whenever Ollama / Gemini is unavailable or slow.
                  </li>
                  <li>
                    Normalized intent keys cache parsed filters in Redis (`stayscale:ai:intent:*`)
                    to skip redundant LLM calls on repeated phrasing.
                  </li>
                </ul>
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
