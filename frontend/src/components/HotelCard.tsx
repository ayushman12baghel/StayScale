import Link from "next/link";
import Image from "next/image";
import {
  MapPin,
  Star,
  CheckCircle2,
  Coffee,
  AlertCircle,
  ArrowRight,
  Sparkles,
} from "lucide-react";
import { HotelSearchItem } from "@/lib/types";
import { formatINR, scoreLabel } from "@/lib/api";

interface HotelCardProps {
  hotel: HotelSearchItem;
  checkIn: string;
  checkOut: string;
  guests: number;
  rooms: number;
}

const CITY_PHOTO_POOLS: Record<string, string[]> = {
  Goa: [
    "/images/hotels/goa-resort.jpg",
    "/images/rooms/deluxe-ocean.jpg",
    "/images/rooms/pool-villa.jpg",
    "/images/hotels/kerala-backwaters.jpg",
  ],
  Kochi: [
    "/images/hotels/kerala-backwaters.jpg",
    "/images/rooms/pool-villa.jpg",
    "/images/rooms/deluxe-ocean.jpg",
    "/images/hotels/goa-resort.jpg",
  ],
  Jaipur: [
    "/images/hotels/jaipur-palace.jpg",
    "/images/rooms/heritage-suite.jpg",
    "/images/hotels/udaipur-lake.jpg",
  ],
  Udaipur: [
    "/images/hotels/udaipur-lake.jpg",
    "/images/rooms/heritage-suite.jpg",
    "/images/hotels/jaipur-palace.jpg",
  ],
  Manali: [
    "/images/hotels/manali-chalet.jpg",
    "/images/rooms/heritage-suite.jpg",
    "/images/rooms/pool-villa.jpg",
  ],
  Mumbai: [
    "/images/hotels/mumbai-luxury.jpg",
    "/images/rooms/executive-city.jpg",
    "/images/rooms/deluxe-ocean.jpg",
  ],
  Bengaluru: [
    "/images/hotels/bengaluru-boutique.jpg",
    "/images/rooms/executive-city.jpg",
    "/images/rooms/pool-villa.jpg",
  ],
  Bangkok: [
    "/images/hotels/bangkok-riverside.jpg",
    "/images/rooms/executive-city.jpg",
    "/images/rooms/pool-villa.jpg",
  ],
};

function resolveCardImage(hotel: HotelSearchItem): string {
  const pool = CITY_PHOTO_POOLS[hotel.city];
  if (!pool || pool.length === 0) return hotel.imageUrl;
  let hash = 0;
  for (let i = 0; i < hotel.id.length; i++) {
    hash = (hash * 31 + hotel.id.charCodeAt(i)) >>> 0;
  }
  return pool[hash % pool.length] || hotel.imageUrl;
}

export function HotelCard({
  hotel,
  checkIn,
  checkOut,
  guests,
  rooms,
}: HotelCardProps) {
  const detailHref = `/hotels/${hotel.id}?checkIn=${checkIn}&checkOut=${checkOut}&guests=${guests}&rooms=${rooms}`;
  const coverSrc = resolveCardImage(hotel);
  const visibleAmenities = hotel.amenities.slice(0, 4);
  const extraAmenitiesCount = Math.max(0, hotel.amenities.length - 4);

  return (
    <article className="group flex flex-col overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-xs transition hover:border-blue-300 hover:shadow-lg sm:flex-row">
      {/* Photo */}
      <Link
        href={detailHref}
        className="relative h-52 w-full shrink-0 overflow-hidden bg-slate-100 sm:h-auto sm:w-68"
      >
        <Image
          src={coverSrc}
          alt={hotel.name}
          fill
          sizes="(max-width: 640px) 100vw, 272px"
          className="object-cover transition duration-500 group-hover:scale-105"
        />
        <span className="absolute top-3 left-3 rounded-full bg-white/90 px-2.5 py-0.5 text-[11px] font-bold text-slate-900 shadow-xs backdrop-blur">
          {hotel.propertyType}
        </span>
        {hotel.guestScore >= 8.9 && (
          <span className="absolute top-3 right-3 inline-flex items-center gap-1 rounded-full bg-emerald-600/95 px-2.5 py-0.5 text-[11px] font-bold text-white shadow-xs">
            <Sparkles className="h-3 w-3" />
            Top Pick
          </span>
        )}
        {hotel.minAvailableRooms <= 3 && (
          <span className="absolute bottom-3 left-3 inline-flex items-center gap-1 rounded-full bg-rose-600 px-2.5 py-0.5 text-[11px] font-bold text-white shadow">
            <AlertCircle className="h-3 w-3" />
            Only {hotel.minAvailableRooms}{" "}
            {hotel.minAvailableRooms === 1 ? "room" : "rooms"} left
          </span>
        )}
      </Link>

      {/* Details */}
      <div className="flex flex-1 flex-col justify-between p-4 sm:p-5">
        <div className="flex flex-col gap-4 lg:flex-row lg:justify-between">
          <div className="min-w-0 flex-1">
            <div className="flex items-center gap-1 text-amber-400">
              {Array.from({ length: hotel.starRating }).map((_, idx) => (
                <Star key={idx} className="h-3.5 w-3.5 fill-current" />
              ))}
              <span className="ml-1.5 text-xs font-medium text-slate-500">
                {hotel.starRating}-Star Hotel
              </span>
            </div>

            <Link href={detailHref}>
              <h3 className="mt-1 text-lg font-extrabold tracking-tight text-slate-900 transition-colors group-hover:text-blue-600">
                {hotel.name}
              </h3>
            </Link>

            <p className="mt-1 flex flex-wrap items-center gap-1 text-xs text-slate-600">
              <MapPin className="h-3.5 w-3.5 shrink-0 text-blue-600" />
              <span className="font-semibold text-slate-800">
                {hotel.neighborhood}, {hotel.city}
              </span>
              <span className="text-slate-300">·</span>
              <span className="text-slate-500">
                {hotel.distanceToCenterKm} km from {hotel.landmarkName}
              </span>
            </p>

            {/* Amenities */}
            <div className="mt-3 flex flex-wrap gap-1.5">
              {visibleAmenities.map((amenity) => (
                <span
                  key={amenity}
                  className="rounded-md border border-slate-200/80 bg-slate-50 px-2 py-0.5 text-[11px] font-medium text-slate-700"
                >
                  {amenity}
                </span>
              ))}
              {extraAmenitiesCount > 0 && (
                <span className="rounded-md bg-slate-100 px-2 py-0.5 text-[11px] font-semibold text-slate-500">
                  +{extraAmenitiesCount} more
                </span>
              )}
            </div>

            {/* Perks */}
            <div className="mt-3.5 flex flex-wrap items-center gap-3 text-xs">
              {hotel.freeCancellationAvailable && (
                <span className="inline-flex items-center gap-1 font-semibold text-emerald-700">
                  <CheckCircle2 className="h-3.5 w-3.5" />
                  Free cancellation
                </span>
              )}
              {hotel.breakfastIncludedAvailable && (
                <span className="inline-flex items-center gap-1 font-semibold text-amber-700">
                  <Coffee className="h-3.5 w-3.5" />
                  Breakfast available
                </span>
              )}
            </div>
          </div>

          {/* Right column: Rating & Price */}
          <div className="flex shrink-0 flex-row items-end justify-between border-t border-slate-100 pt-3 lg:w-52 lg:flex-col lg:border-t-0 lg:border-l lg:pt-0 lg:pl-5">
            <div className="flex items-center gap-2 lg:text-right">
              <div>
                <p className="text-xs font-extrabold text-slate-900">
                  {scoreLabel(hotel.guestScore)}
                </p>
                <p className="text-[11px] text-slate-500">
                  {hotel.reviewCount.toLocaleString()} reviews
                </p>
              </div>
              <div className="flex h-9 w-9 items-center justify-center rounded-lg rounded-bl-none bg-blue-700 text-sm font-extrabold text-white shadow-2xs">
                {hotel.guestScore.toFixed(1)}
              </div>
            </div>

            <div className="text-right lg:mt-4">
              <p className="text-[11px] font-medium text-slate-500">
                1 night, taxes incl.
              </p>
              <p className="mt-0.5 text-2xl font-extrabold tracking-tight tabular-nums text-rose-600">
                {formatINR(hotel.startingNightlyPriceMinor)}
              </p>
              <p className="text-xs font-semibold text-slate-700">
                Total {formatINR(hotel.totalStayPriceMinor)}{" "}
                <span className="font-normal text-slate-500">
                  · {hotel.totalNights}{" "}
                  {hotel.totalNights === 1 ? "night" : "nights"}
                </span>
              </p>

              <Link
                href={detailHref}
                className="mt-3 inline-flex w-full items-center justify-center gap-1.5 rounded-xl bg-blue-600 px-4 py-2 text-xs font-bold text-white shadow-xs transition hover:bg-blue-700"
              >
                <span>See Rooms</span>
                <ArrowRight className="h-3.5 w-3.5" />
              </Link>
            </div>
          </div>
        </div>
      </div>
    </article>
  );
}
