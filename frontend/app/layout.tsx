import type { Metadata } from "next";
import { Bricolage_Grotesque, Geist, Geist_Mono } from "next/font/google";
import { Nav } from "@/components/Nav";
import { AuthProvider } from "@/lib/auth";
import "./globals.css";

// next/font downloads the fonts at build time and serves them from this app (no request to Google at runtime).
const display = Bricolage_Grotesque({ variable: "--font-display-face", subsets: ["latin"] });
const body = Geist({ variable: "--font-body", subsets: ["latin"] });
const code = Geist_Mono({ variable: "--font-code", subsets: ["latin"] });

export const metadata: Metadata = {
  title: "EventHub",
  description: "Demo client for the EventHub REST and GraphQL API",
};

// Server component: renders the shell. Pages are client components because they use the token in localStorage.
export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="en" className={`${display.variable} ${body.variable} ${code.variable}`}>
      <body className="flex min-h-dvh flex-col">
        <AuthProvider>
          <Nav />
          <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-10">{children}</main>
          <footer className="border-t border-line py-6 text-center text-xs text-muted">
            EventHub demo client. All data comes from the Spring Boot API.
          </footer>
        </AuthProvider>
      </body>
    </html>
  );
}
