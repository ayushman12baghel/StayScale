import type { Metadata } from "next";
import { Geist, Geist_Mono } from "next/font/google";
import "./globals.css";
import { Navbar } from "@/components/Navbar";
import { AuthProvider } from "@/lib/auth";
import { AuthModal } from "@/components/AuthModal";
import { SystemLabDrawer } from "@/components/SystemLabDrawer";

const geistSans = Geist({
  variable: "--font-geist-sans",
  subsets: ["latin"],
});

const geistMono = Geist_Mono({
  variable: "--font-geist-mono",
  subsets: ["latin"],
});

export const metadata: Metadata = {
  title: "StayScale — Hotels, Resorts & Stays",
  description:
    "Curated hotel search and instant booking platform powered by PostgreSQL, Redis, Spring Boot, Spring AI, and Next.js.",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html
      lang="en"
      className={`${geistSans.variable} ${geistMono.variable} h-full antialiased`}
    >
      <body className="min-h-full flex flex-col bg-white text-neutral-950">
        <AuthProvider>
          <Navbar />
          <main className="flex-1">{children}</main>
          <AuthModal />
          <SystemLabDrawer />
          <footer className="border-t border-neutral-200 bg-neutral-50 py-8 text-xs text-neutral-500">
            <div className="mx-auto flex max-w-7xl flex-col items-center justify-between gap-2 px-4 sm:flex-row sm:px-6">
              <p>
                <span className="font-semibold text-neutral-900">StayScale</span> · Curated
                stays &amp; instant reservations across Asia
              </p>
              <p className="text-neutral-400">
                Natural-language AI Search · Instant checkout holds · Verified pricing
              </p>
            </div>
          </footer>
        </AuthProvider>
      </body>
    </html>
  );
}
