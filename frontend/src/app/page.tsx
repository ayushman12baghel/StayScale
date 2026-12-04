import Link from "next/link";
import Image from "next/image";
import {
  MapPin,
  Star,
  Sparkles,
  ShieldCheck,
  Clock,
  ArrowRight,
  Terminal,
} from "lucide-react";
import {
  fetchCities,
  searchHotels,
  formatINR,
  getDefaultDates,
} from "@/lib/api";
import { CitySummary, HotelSearchItem } from "@/lib/types";
import { SearchDock } from "@/components/SearchDock";

export const dynamic = "force-dynamic";

export default async function HomePage() {
  const defaults = getDefaultDates();
  let cities: CitySummary[] = [];
  let featuredHotels: HotelSearchItem[] = [];
  let backendOffline = false;

  try {
    const [citiesData, searchData] = await Promise.all([
      fetchCities(),
      searchHotels({
        checkIn: defaults.checkIn,
        checkOut: defaults.checkOut,
        guests: 2,
        rooms: 1,
        sort: "rating_desc",
        size: 6,
      }),
    ]);
    cities = citiesData;
    featuredHotels = searchData.items;
  } catch {
    backendOffline = true;
  }

  return (
    <div className="bg-white">
      {/* Minimalist Split Hero */}
      <section className="border-b border-neutral-100 bg-white">
        <div className="mx-auto grid max-w-7xl grid-cols-1 items-center gap-10 px-4 py-10 sm:px-6 lg:grid-cols-12 lg:py-14">
          <div className="lg:col-span-6">
            <span className="inline-flex items-center gap-1.5 rounded-full bg-neutral-100 px-3 py-1 text-xs font-medium text-neutral-700">
              <Sparkles className="h-3.5 w-3.5 text-neutral-900" />
              <span>AI-powered hotel search · Asia &amp; India</span>
            </span>

            <h1 className="mt-4 text-4xl font-bold tracking-tight text-neutral-950 sm:text-5xl sm:leading-[1.08]">
              Go anywhere.
              <br />
              Stay better.
            </h1>

            <p className="mt-3 max-w-lg text-base text-neutral-500">
              Compare curated hotels with real-time availability or simply describe your
              trip in plain words.
            </p>

            <div className="mt-7">
              <SearchDock
                cities={cities}
                layout="stack"
                initialCheckIn={defaults.checkIn}
                initialCheckOut={defaults.checkOut}
              />
            </div>

            {cities.length > 0 && (
              <div className="mt-4 flex flex-wrap items-center gap-2 text-xs">
                <span className="font-medium text-neutral-400">Popular:</span>
                {cities.slice(0, 5).map((c) => (
                  <Link
                    key={c.city}
                    href={`/search?city=${encodeURIComponent(c.city)}&checkIn=${defaults.checkIn}&checkOut=${defaults.checkOut}&guests=2&rooms=1`}
                    className="rounded-full bg-neutral-100 px-3 py-1 font-medium text-neutral-700 transition hover:bg-neutral-200 hover:text-black"
                  >
                    {c.city}
                  </Link>
                ))}
              </div>
            )}
          </div>

          <div className="lg:col-span-6">
            <div className="relative aspect-[4/3] w-full overflow-hidden rounded-3xl bg-neutral-100">
              <Image
                src="/images/hotels/udaipur-lake.jpg"
                alt="Curated lakeside heritage stay"
                fill
                priority
                sizes="(max-width: 1024px) 100vw, 50vw"
                className="object-cover"
              />
              <div className="absolute inset-0 bg-linear-to-t from-black/35 via-transparent to-transparent" />
              <div className="absolute bottom-4 left-4 right-4 flex items-center justify-between rounded-2xl bg-white/95 px-4 py-3 backdrop-blur">
                <div>
                  <p className="text-xs font-semibold text-neutral-950">
                    100 curated properties across 8 cities
                  </p>
                  <p className="text-[11px] text-neutral-500">
                    Instant 10-minute checkout rate lock · Free cancellation options
                  </p>
                </div>
                <Link
                  href={`/search?checkIn=${defaults.checkIn}&checkOut=${defaults.checkOut}`}
                  className="shrink-0 rounded-full bg-black px-3.5 py-1.5 text-xs font-semibold text-white transition hover:bg-neutral-800"
                >
                  Explore
                </Link>
              </div>
            </div>
          </div>
        </div>
      </section>

      {/* Backend offline setup helper */}
      {backendOffline && (
        <section className="mx-auto mt-8 max-w-7xl px-4 sm:px-6">
          <div className="rounded-2xl border border-amber-300 bg-amber-50 p-5 text-amber-950">
            <div className="flex items-start gap-3">
              <Terminal className="mt-0.5 h-5 w-5 shrink-0 text-amber-700" />
              <div className="space-y-2 text-sm">
                <h2 className="font-bold">
                  Backend API is not running yet on localhost:8080
                </h2>
                <p className="text-amber-900">
                  Start PostgreSQL and the Spring Boot Core Service to populate stays:
                </p>
                <pre className="overflow-x-auto rounded-xl bg-neutral-950 p-3 text-xs text-neutral-100">
                  {`docker compose up -d\ncd backend\\core-service\n.\\mvnw.cmd spring-boot:run`}
                </pre>
              </div>
            </div>
          </div>
        </section>
      )}

      {/* Top Destinations */}
      <section className="mx-auto max-w-7xl px-4 py-12 sm:px-6">
        <div className="flex items-end justify-between">
          <div>
            <h2 className="text-2xl font-bold tracking-tight text-neutral-950">
              Top destinations
            </h2>
            <p className="mt-1 text-sm text-neutral-500">
              Handpicked coastal retreats, royal palaces, and business hubs.
            </p>
          </div>
          <Link
            href={`/search?checkIn=${defaults.checkIn}&checkOut=${defaults.checkOut}`}
            className="hidden sm:inline-flex items-center gap-1 text-sm font-semibold text-neutral-950 hover:underline"
          >
            <span>View all</span>
            <ArrowRight className="h-4 w-4" />
          </Link>
        </div>

        <div className="mt-6 grid grid-cols-1 gap-5 sm:grid-cols-2 lg:grid-cols-4">
          {(cities.length > 0 ? cities : FALLBACK_DESTINATIONS).map((dest) => (
            <Link
              key={dest.city}
              href={`/search?city=${encodeURIComponent(dest.city)}&checkIn=${defaults.checkIn}&checkOut=${defaults.checkOut}&guests=2&rooms=1`}
              className="group rounded-2xl transition"
            >
              <div className="relative h-44 w-full overflow-hidden rounded-2xl bg-neutral-100">
                <Image
                  src={dest.sampleImageUrl}
                  alt={dest.city}
                  fill
                  sizes="(max-width: 640px) 100vw, 25vw"
                  className="object-cover transition duration-500 group-hover:scale-105"
                />
              </div>
              <div className="mt-2.5 flex items-baseline justify-between">
                <div>
                  <h3 className="text-base font-semibold text-neutral-950 group-hover:underline">
                    {dest.city}
                  </h3>
                  <p className="text-xs text-neutral-500">
                    {dest.hotelCount} stays · {dest.country}
                  </p>
                </div>
                {dest.minNightlyPriceMinor > 0 && (
                  <span className="text-xs font-semibold tabular-nums text-neutral-900">
                    From {formatINR(dest.minNightlyPriceMinor)}
                  </span>
                )}
              </div>
            </Link>
          ))}
        </div>
      </section>

      {/* Featured High-Rated Stays */}
      {featuredHotels.length > 0 && (
        <section className="border-t border-neutral-100 bg-neutral-50 py-12">
          <div className="mx-auto max-w-7xl px-4 sm:px-6">
            <h2 className="text-2xl font-bold tracking-tight text-neutral-950">
              Highest-rated this week
            </h2>
            <p className="mt-1 text-sm text-neutral-500">
              Live nightly rates for {defaults.checkIn} to {defaults.checkOut}
            </p>

            <div className="mt-6 grid grid-cols-1 gap-5 sm:grid-cols-2 lg:grid-cols-3">
              {featuredHotels.map((hotel) => (
                <Link
                  key={hotel.id}
                  href={`/hotels/${hotel.id}?checkIn=${defaults.checkIn}&checkOut=${defaults.checkOut}&guests=2&rooms=1`}
                  className="group overflow-hidden rounded-2xl border border-neutral-200 bg-white transition hover:border-neutral-400"
                >
                  <div className="relative h-48 overflow-hidden bg-neutral-100">
                    <Image
                      src={hotel.imageUrl}
                      alt={hotel.name}
                      fill
                      sizes="(max-width: 640px) 100vw, 33vw"
                      className="object-cover transition duration-500 group-hover:scale-105"
                    />
                    <span className="absolute top-3 right-3 rounded-lg bg-black/90 px-2 py-1 text-xs font-bold text-white">
                      {hotel.guestScore.toFixed(1)}
                    </span>
                  </div>
                  <div className="p-4">
                    <div className="flex items-center gap-1 text-neutral-900">
                      {Array.from({ length: hotel.starRating }).map((_, idx) => (
                        <Star key={idx} className="h-3 w-3 fill-current" />
                      ))}
                      <span className="ml-1 text-[11px] font-medium text-neutral-500">
                        {hotel.propertyType}
                      </span>
                    </div>
                    <h3 className="mt-1 truncate text-base font-semibold text-neutral-950 group-hover:underline">
                      {hotel.name}
                    </h3>
                    <p className="mt-1 flex items-center gap-1 text-xs text-neutral-500">
                      <MapPin className="h-3.5 w-3.5 text-neutral-400" />
                      <span>
                        {hotel.neighborhood}, {hotel.city}
                      </span>
                    </p>
                    <div className="mt-3 flex items-baseline justify-between border-t border-neutral-100 pt-3">
                      <span className="text-xs text-neutral-500">
                        {hotel.minAvailableRooms} available
                      </span>
                      <span className="text-lg font-bold tabular-nums text-neutral-950">
                        {formatINR(hotel.startingNightlyPriceMinor)}
                        <span className="text-xs font-normal text-neutral-500">
                          /night
                        </span>
                      </span>
                    </div>
                  </div>
                </Link>
              ))}
            </div>
          </div>
        </section>
      )}

      {/* Minimalist Value Props */}
      <section className="mx-auto max-w-7xl px-4 py-12 sm:px-6">
        <div className="grid grid-cols-1 gap-6 md:grid-cols-3">
          <div className="rounded-2xl bg-neutral-50 p-6">
            <Sparkles className="h-5 w-5 text-neutral-950" />
            <h3 className="mt-3 text-sm font-semibold text-neutral-950">
              AI trip search
            </h3>
            <p className="mt-1 text-xs leading-relaxed text-neutral-500">
              Write what you want naturally — budget, stars, dates, and facilities — and
              refine filters with one tap.
            </p>
          </div>
          <div className="rounded-2xl bg-neutral-50 p-6">
            <Clock className="h-5 w-5 text-neutral-950" />
            <h3 className="mt-3 text-sm font-semibold text-neutral-950">
              10-minute checkout lock
            </h3>
            <p className="mt-1 text-xs leading-relaxed text-neutral-500">
              Hold your room inventory cleanly while checking out with transparent
              nightly rates and instant cancellation.
            </p>
          </div>
          <div className="rounded-2xl bg-neutral-50 p-6">
            <ShieldCheck className="h-5 w-5 text-neutral-950" />
            <h3 className="mt-3 text-sm font-semibold text-neutral-950">
              Verified live availability
            </h3>
            <p className="mt-1 text-xs leading-relaxed text-neutral-500">
              Every search verifies open rooms across every night in your range so
              listed stays are ready to book.
            </p>
          </div>
        </div>
      </section>
    </div>
  );
}

const FALLBACK_DESTINATIONS: CitySummary[] = [
  {
    city: "Goa",
    country: "India",
    hotelCount: 16,
    minNightlyPriceMinor: 340000,
    currency: "INR",
    sampleImageUrl: "/images/hotels/goa-resort.jpg",
    tagline: "Golden beaches, cliffside sunsets & boutique resorts",
    centerLat: 15.54,
    centerLng: 73.75,
  },
  {
    city: "Mumbai",
    country: "India",
    hotelCount: 14,
    minNightlyPriceMinor: 460000,
    currency: "INR",
    sampleImageUrl: "/images/hotels/mumbai-luxury.jpg",
    tagline: "Marine Drive skyline, Colaba heritage & coastal luxury",
    centerLat: 18.94,
    centerLng: 72.82,
  },
  {
    city: "Bengaluru",
    country: "India",
    hotelCount: 14,
    minNightlyPriceMinor: 310000,
    currency: "INR",
    sampleImageUrl: "/images/hotels/bengaluru-boutique.jpg",
    tagline: "Garden city retreats, design hotels & Indiranagar hubs",
    centerLat: 12.97,
    centerLng: 77.59,
  },
  {
    city: "Jaipur",
    country: "India",
    hotelCount: 12,
    minNightlyPriceMinor: 360000,
    currency: "INR",
    sampleImageUrl: "/images/hotels/jaipur-palace.jpg",
    tagline: "Pink sandstone palaces, courtyards & royal hospitality",
    centerLat: 26.91,
    centerLng: 75.78,
  },
  {
    city: "Udaipur",
    country: "India",
    hotelCount: 12,
    minNightlyPriceMinor: 390000,
    currency: "INR",
    sampleImageUrl: "/images/hotels/udaipur-lake.jpg",
    tagline: "Romantic lakefront havelis & Aravalli sunset views",
    centerLat: 24.57,
    centerLng: 73.68,
  },
  {
    city: "Manali",
    country: "India",
    hotelCount: 10,
    minNightlyPriceMinor: 280000,
    currency: "INR",
    sampleImageUrl: "/images/hotels/manali-chalet.jpg",
    tagline: "Pine-forested alpine chalets & Himalayan peak views",
    centerLat: 32.24,
    centerLng: 77.18,
  },
  {
    city: "Kochi",
    country: "India",
    hotelCount: 10,
    minNightlyPriceMinor: 320000,
    currency: "INR",
    sampleImageUrl: "/images/hotels/kerala-backwaters.jpg",
    tagline: "Backwater pool villas, lagoons & historic Fort Kochi",
    centerLat: 9.96,
    centerLng: 76.24,
  },
  {
    city: "Bangkok",
    country: "Thailand",
    hotelCount: 12,
    minNightlyPriceMinor: 420000,
    currency: "INR",
    sampleImageUrl: "/images/hotels/bangkok-riverside.jpg",
    tagline: "Chao Phraya sky pools, vibrant streets & luxury towers",
    centerLat: 13.72,
    centerLng: 100.51,
  },
];
