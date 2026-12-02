import {
  AuthResponse,
  BookingResponse,
  CitySummary,
  DemoAccount,
  HoldResponse,
  HotelDetail,
  LabOverview,
  NaturalSearchResponse,
  PagedSearchResponse,
  Part4EventsTelemetry,
  SearchParamsInput,
  SearchTelemetry,
  UserProfile,
} from "./types";
import { getRequestIdentityHeaders } from "./user";

const API_BASE =
  process.env.NEXT_PUBLIC_API_BASE_URL?.replace(/\/$/, "") ||
  "http://localhost:8080";

export class ApiError extends Error {
  status: number;
  retryAfterSeconds: number | null;

  constructor(message: string, status: number, retryAfterSeconds: number | null = null) {
    super(message);
    this.status = status;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

// Backend stores all prices in integer paise (e.g. 340000 = ₹3,400) to avoid floating-point rounding drift.
export function formatINR(minorUnits: number): string {
  const major = Math.round(minorUnits / 100);
  return new Intl.NumberFormat("en-IN", {
    style: "currency",
    currency: "INR",
    maximumFractionDigits: 0,
  }).format(major);
}

/** Defaults searches to tomorrow -> +2 nights so inventory is always available out of the box. */
export function getDefaultDates(): { checkIn: string; checkOut: string } {
  const tomorrow = new Date();
  tomorrow.setDate(tomorrow.getDate() + 1);
  const checkout = new Date(tomorrow);
  checkout.setDate(checkout.getDate() + 2);
  return {
    checkIn: toIsoDate(tomorrow),
    checkOut: toIsoDate(checkout),
  };
}

export function toIsoDate(date: Date): string {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

export function scoreLabel(score: number): string {
  if (score >= 9.0) return "Exceptional";
  if (score >= 8.5) return "Excellent";
  if (score >= 8.0) return "Very Good";
  return "Good";
}

/** Extracts human-friendly RFC 7807 ProblemDetail messages returned by GlobalExceptionHandler. */
async function throwApiError(res: Response): Promise<never> {
  let msg = `Request failed (${res.status})`;
  let retryAfter: number | null = null;
  const retryHdr = res.headers.get("Retry-After");
  if (retryHdr && !Number.isNaN(Number(retryHdr))) {
    retryAfter = Number(retryHdr);
  }
  try {
    const body = await res.json();
    msg = body.detail || body.title || msg;
    if (retryAfter === null && typeof body.retryAfterSeconds === "number") {
      retryAfter = body.retryAfterSeconds;
    }
  } catch {
    // Keep HTTP status fallback
  }
  throw new ApiError(msg, res.status, retryAfter);
}

function buildSearchQueryString(params: SearchParamsInput): string {
  const qs = new URLSearchParams();
  if (params.city) qs.set("city", params.city);
  if (params.query) qs.set("query", params.query);
  if (params.checkIn) qs.set("checkIn", params.checkIn);
  if (params.checkOut) qs.set("checkOut", params.checkOut);
  if (params.guests) qs.set("guests", String(params.guests));
  if (params.rooms) qs.set("rooms", String(params.rooms));
  if (params.maxPrice) qs.set("maxPrice", String(params.maxPrice));
  if (params.minRating) qs.set("minRating", String(params.minRating));
  if (params.minStars) qs.set("minStars", String(params.minStars));
  if (params.amenities && params.amenities.length > 0) {
    qs.set("amenities", params.amenities.join(","));
  }
  if (params.sort) qs.set("sort", params.sort);
  if (params.page !== undefined) qs.set("page", String(params.page));
  if (params.size !== undefined) qs.set("size", String(params.size));
  return qs.toString();
}

export async function fetchCities(): Promise<CitySummary[]> {
  // cache: "no-store" ensures Next.js always reads live database counts instead of stale build snapshots.
  const res = await fetch(`${API_BASE}/api/v1/hotels/cities`, {
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function searchHotels(
  params: SearchParamsInput
): Promise<PagedSearchResponse> {
  const { data } = await searchHotelsWithTelemetry(params);
  return data;
}

function extractSearchTelemetry(
  res: Response,
  data: PagedSearchResponse
): SearchTelemetry {
  const limitRaw = res.headers.get("X-RateLimit-Limit");
  const remRaw = res.headers.get("X-RateLimit-Remaining");
  return {
    traceId: res.headers.get("X-Trace-Id"),
    cacheStatus:
      (res.headers.get("X-Cache-Status") as SearchTelemetry["cacheStatus"]) ||
      data.cacheStatus ||
      "MISS",
    cacheTtlSeconds: data.cacheTtlSeconds ?? 0,
    queryDurationMs: data.queryDurationMs,
    experimentVariant:
      (res.headers.get("X-Experiment-Variant") as SearchTelemetry["experimentVariant"]) ||
      data.experimentVariant ||
      "CONTROL",
    experimentBucket: Number(
      res.headers.get("X-Experiment-Bucket") ?? data.experimentBucket ?? 0
    ),
    rateLimitLimit: limitRaw !== null ? Number(limitRaw) : null,
    rateLimitRemaining: remRaw !== null ? Number(remRaw) : null,
    capturedAt: new Date().toISOString(),
  };
}

export async function searchHotelsWithTelemetry(
  params: SearchParamsInput
): Promise<{ data: PagedSearchResponse; telemetry: SearchTelemetry }> {
  const qs = buildSearchQueryString(params);
  const res = await fetch(`${API_BASE}/api/v1/hotels/search?${qs}`, {
    headers: getRequestIdentityHeaders(),
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);

  const data: PagedSearchResponse = await res.json();
  return { data, telemetry: extractSearchTelemetry(res, data) };
}

export async function searchHotelsNatural(
  query: string,
  page = 0,
  size = 10
): Promise<{ data: NaturalSearchResponse; telemetry: SearchTelemetry }> {
  const res = await fetch(`${API_BASE}/api/v1/hotels/search/natural`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      ...getRequestIdentityHeaders(),
    },
    body: JSON.stringify({ query, page, size }),
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);

  const data: NaturalSearchResponse = await res.json();
  return { data, telemetry: extractSearchTelemetry(res, data.results) };
}

export async function flushAiIntentCache(): Promise<{ flushedIntentKeys: number }> {
  const res = await fetch(`${API_BASE}/api/v1/lab/ai/cache/flush`, {
    method: "POST",
    headers: getRequestIdentityHeaders(),
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function fetchHotelDetail(
  id: string,
  checkIn?: string,
  checkOut?: string,
  guests = 2,
  rooms = 1
): Promise<HotelDetail> {
  const qs = new URLSearchParams();
  if (checkIn) qs.set("checkIn", checkIn);
  if (checkOut) qs.set("checkOut", checkOut);
  qs.set("guests", String(guests));
  qs.set("rooms", String(rooms));

  const res = await fetch(`${API_BASE}/api/v1/hotels/${id}?${qs.toString()}`, {
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function registerUser(payload: {
  fullName: string;
  email: string;
  password: string;
}): Promise<AuthResponse> {
  const res = await fetch(`${API_BASE}/api/v1/auth/register`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function loginUser(payload: {
  email: string;
  password: string;
}): Promise<AuthResponse> {
  const res = await fetch(`${API_BASE}/api/v1/auth/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function fetchCurrentUser(token: string): Promise<UserProfile> {
  const res = await fetch(`${API_BASE}/api/v1/auth/me`, {
    headers: { Authorization: `Bearer ${token}` },
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function fetchDemoAccounts(): Promise<DemoAccount[]> {
  const res = await fetch(`${API_BASE}/api/v1/auth/demo-accounts`, {
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function createHold(
  payload: {
    roomTypeId: string;
    checkIn: string;
    checkOut: string;
    rooms: number;
    guests: number;
  },
  idempotencyKey: string
): Promise<{ hold: HoldResponse; replayed: boolean; traceId: string | null }> {
  const res = await fetch(`${API_BASE}/api/v1/holds`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key": idempotencyKey,
      ...getRequestIdentityHeaders(),
    },
    body: JSON.stringify(payload),
  });
  if (!res.ok) await throwApiError(res);
  return {
    hold: await res.json(),
    replayed: res.headers.get("X-Idempotency-Replayed") === "true",
    traceId: res.headers.get("X-Trace-Id"),
  };
}

export async function fetchHold(holdId: string): Promise<HoldResponse> {
  const res = await fetch(`${API_BASE}/api/v1/holds/${holdId}`, {
    headers: getRequestIdentityHeaders(),
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function confirmBooking(
  payload: {
    holdId: string;
    guestName: string;
    guestEmail: string;
    paymentToken: string;
  },
  idempotencyKey: string
): Promise<{ booking: BookingResponse; replayed: boolean; traceId: string | null }> {
  const res = await fetch(`${API_BASE}/api/v1/bookings/confirm`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key": idempotencyKey,
      ...getRequestIdentityHeaders(),
    },
    body: JSON.stringify(payload),
  });
  if (!res.ok) await throwApiError(res);
  return {
    booking: await res.json(),
    replayed: res.headers.get("X-Idempotency-Replayed") === "true",
    traceId: res.headers.get("X-Trace-Id"),
  };
}

export async function cancelBooking(
  bookingId: string,
  idempotencyKey: string
): Promise<{ booking: BookingResponse; replayed: boolean; traceId: string | null }> {
  const res = await fetch(`${API_BASE}/api/v1/bookings/${bookingId}/cancel`, {
    method: "POST",
    headers: {
      "Idempotency-Key": idempotencyKey,
      ...getRequestIdentityHeaders(),
    },
  });
  if (!res.ok) await throwApiError(res);
  return {
    booking: await res.json(),
    replayed: res.headers.get("X-Idempotency-Replayed") === "true",
    traceId: res.headers.get("X-Trace-Id"),
  };
}

export async function fetchMyBookings(): Promise<BookingResponse[]> {
  const res = await fetch(`${API_BASE}/api/v1/bookings`, {
    headers: getRequestIdentityHeaders(),
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function fetchLabOverview(): Promise<LabOverview> {
  const res = await fetch(`${API_BASE}/api/v1/lab/overview`, {
    headers: getRequestIdentityHeaders(),
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function flushLabSearchCache(): Promise<{ flushedKeys: number }> {
  const res = await fetch(`${API_BASE}/api/v1/lab/cache/flush`, {
    method: "POST",
    headers: getRequestIdentityHeaders(),
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function fetchPart4Events(): Promise<Part4EventsTelemetry> {
  const res = await fetch(`${API_BASE}/api/v1/lab/events`, {
    headers: getRequestIdentityHeaders(),
    cache: "no-store",
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}

export async function triggerPoisonOutboxEvent(): Promise<{
  eventId: string;
  eventType: string;
  message: string;
}> {
  const res = await fetch(`${API_BASE}/api/v1/lab/outbox/poison`, {
    method: "POST",
    headers: getRequestIdentityHeaders(),
  });
  if (!res.ok) await throwApiError(res);
  return res.json();
}
