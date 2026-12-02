export interface CitySummary {
  city: string;
  country: string;
  hotelCount: number;
  minNightlyPriceMinor: number;
  currency: string;
  sampleImageUrl: string;
  tagline: string;
  centerLat: number;
  centerLng: number;
}

export interface HotelSearchItem {
  id: string;
  name: string;
  city: string;
  country: string;
  neighborhood: string;
  address: string;
  latitude: number;
  longitude: number;
  landmarkName: string;
  distanceToCenterKm: number;
  starRating: number;
  guestScore: number;
  reviewCount: number;
  propertyType: string;
  imageUrl: string;
  amenities: string[];
  startingNightlyPriceMinor: number;
  totalStayPriceMinor: number;
  currency: string;
  totalNights: number;
  minAvailableRooms: number;
  freeCancellationAvailable: boolean;
  breakfastIncludedAvailable: boolean;
}

export interface PagedSearchResponse {
  items: HotelSearchItem[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  city: string;
  checkIn: string;
  checkOut: string;
  totalNights: number;
  guests: number;
  rooms: number;
  queryDurationMs: number;
  cacheStatus: "HIT" | "MISS" | "BYPASS";
  cacheTtlSeconds: number;
  experimentVariant: "CONTROL" | "TREATMENT";
  experimentBucket: number;
}

export interface SearchTelemetry {
  traceId: string | null;
  cacheStatus: "HIT" | "MISS" | "BYPASS";
  cacheTtlSeconds: number;
  queryDurationMs: number;
  experimentVariant: "CONTROL" | "TREATMENT";
  experimentBucket: number;
  rateLimitLimit: number | null;
  rateLimitRemaining: number | null;
  capturedAt: string;
}

export interface PricingAdjustment {
  ruleCode: string;
  label: string;
  percentageDelta: number;
  amountDeltaMinor: number;
  explanation: string;
}

export interface NightlyPriceQuote {
  stayDate: string;
  baseNightlyMinor: number;
  dynamicNightlyMinor: number;
  availableRooms: number;
  adjustments: PricingAdjustment[];
}

export interface PriceQuoteResponse {
  baseNightlyMinor: number;
  averageDynamicNightlyMinor: number;
  totalBaseMinor: number;
  totalStayPriceMinor: number;
  currency: string;
  totalNights: number;
  rooms: number;
  ruleSummaries: PricingAdjustment[];
  nightlyBreakdown: NightlyPriceQuote[];
}

export interface RoomType {
  id: string;
  name: string;
  description: string;
  bedType: string;
  roomSizeSqm: number;
  maxGuests: number;
  nightlyPriceMinor: number;
  totalStayPriceMinor: number;
  currency: string;
  totalUnits: number;
  availableRooms: number;
  freeCancellation: boolean;
  breakfastIncluded: boolean;
  imageUrl: string;
  dynamicPricing?: PriceQuoteResponse;
}

export interface HotelDetail {
  id: string;
  name: string;
  city: string;
  country: string;
  neighborhood: string;
  address: string;
  latitude: number;
  longitude: number;
  landmarkName: string;
  distanceToCenterKm: number;
  starRating: number;
  guestScore: number;
  reviewCount: number;
  propertyType: string;
  description: string;
  imageUrl: string;
  galleryUrls: string[];
  amenities: string[];
  checkIn: string;
  checkOut: string;
  totalNights: number;
  guestsRequested: number;
  roomsRequested: number;
  roomTypes: RoomType[];
}

export interface HoldResponse {
  holdId: string;
  userId: string;
  hotelId: string;
  hotelName: string;
  hotelCity: string;
  hotelNeighborhood: string;
  hotelImageUrl: string;
  roomTypeId: string;
  roomName: string;
  roomImageUrl: string;
  checkIn: string;
  checkOut: string;
  totalNights: number;
  rooms: number;
  guests: number;
  expiresAt: string;
  ttlSeconds: number;
  pricing: PriceQuoteResponse;
}

export interface BookingResponse {
  id: string;
  userId: string;
  holdId: string;
  hotelId: string;
  hotelName: string;
  hotelCity: string;
  hotelNeighborhood: string;
  hotelImageUrl: string;
  roomTypeId: string;
  roomName: string;
  checkIn: string;
  checkOut: string;
  totalNights: number;
  roomsCount: number;
  guestsCount: number;
  nightlyBaseMinor: number;
  totalPriceMinor: number;
  currency: string;
  pricingBreakdown: PricingAdjustment[];
  status: "CONFIRMED" | "CANCELLED";
  guestName: string;
  guestEmail: string;
  paymentReference: string;
  experimentVariant: string;
  cancelledAt: string | null;
  createdAt: string;
  receiptStatus: string | null;
  receiptDispatchedAt: string | null;
}

export interface SearchParamsInput {
  city?: string;
  query?: string;
  checkIn?: string;
  checkOut?: string;
  guests?: number;
  rooms?: number;
  maxPrice?: number;
  minRating?: number;
  minStars?: number;
  amenities?: string[];
  sort?: string;
  page?: number;
  size?: number;
}

export interface UserProfile {
  id: string;
  email: string;
  fullName: string;
  role: string;
  experimentId: string;
  experimentVariant: "CONTROL" | "TREATMENT";
  experimentBucket: number;
  createdAt: string;
}

export interface AuthResponse {
  token: string;
  tokenType: string;
  expiresInSeconds: number;
  user: UserProfile;
}

export interface DemoAccount {
  userId: string;
  email: string;
  fullName: string;
  demoPassword: string;
  experimentVariant: "CONTROL" | "TREATMENT";
  experimentBucket: number;
  rankingStrategy: string;
}

export interface LabOverview {
  authenticated: boolean;
  userEmail: string | null;
  userFullName: string | null;
  subjectKey: string;
  experiment: {
    experimentId: string;
    variant: "CONTROL" | "TREATMENT";
    bucket: number;
    subjectKey: string;
    strategyDescription: string;
  };
  cache: {
    redisConnected: boolean;
    pingLatencyMs: number;
    activeKeyCount: number;
    ttlMinSeconds: number;
    ttlMaxSeconds: number;
    sampleKeys: Array<{ key: string; ttlSeconds: number }>;
  };
  searchRateLimit: {
    bucket: string;
    limit: number;
    remaining: number;
    refillPerSec: number;
    bypassed: boolean;
  };
  bookingRateLimit: {
    bucket: string;
    limit: number;
    remaining: number;
    refillPerSec: number;
    bypassed: boolean;
  };
  abFunnel: Array<{
    variant: "CONTROL" | "TREATMENT";
    strategyLabel: string;
    searches: number;
    holds: number;
    confirmedBookings: number;
    cancelledBookings: number;
    conversionRatePct: number;
    avgBookingValueMinor: number;
  }>;
  aiStatus?: AiDiagnostics;
}

export interface ParsedSearchFilters {
  city: string | null;
  query: string | null;
  checkIn: string;
  checkOut: string;
  guests: number;
  rooms: number;
  maxPriceMinor: number | null;
  minRating: number | null;
  minStars: number | null;
  amenities: string[];
  sort: string;
}

export interface NaturalSearchResponse {
  originalQuery: string;
  parsedFilters: ParsedSearchFilters;
  results: PagedSearchResponse;
  providerUsed: string;
  modelName: string;
  degradedMode: boolean;
  intentCacheHit: boolean;
  circuitBreakerState: string;
  parseLatencyMs: number;
  explanation: string;
}

export interface AiDiagnostics {
  configuredProvider: string;
  activeModel: string;
  llmBeanActive: boolean;
  circuitBreakerState: string;
  timeoutMs: number;
  activeIntentCacheKeys: number;
  totalQueries: number;
  intentCacheHits: number;
  llmSuccessCount: number;
  fallbackCount: number;
}

export interface Part4EventsTelemetry {
  outboxStats: {
    pendingCount: number;
    publishedCount: number;
    retryingCount: number;
  };
  consumerGroupProcessedCounts: Record<string, number>;
  recentOutbox: Array<{
    id: string;
    aggregateId: string;
    eventType: string;
    traceId: string | null;
    published: boolean;
    attempts: number;
    lastError: string | null;
    createdAt: string;
    publishedAt: string | null;
  }>;
  recentReceipts: Array<{
    id: string;
    bookingId: string;
    eventId: string;
    userId: string;
    recipientEmail: string;
    subject: string;
    receiptSummary: string;
    status: string;
    dispatchedAt: string;
  }>;
  recentDlt: Array<{
    id: string;
    topic: string;
    originalTopic: string | null;
    partitionId: number | null;
    offsetId: number | null;
    eventKey: string | null;
    eventType: string | null;
    errorMessage: string | null;
    receivedAt: string;
  }>;
}
