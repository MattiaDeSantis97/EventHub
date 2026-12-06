"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { decodeJwt, useAuth } from "@/lib/auth";
import { Avatar } from "./Avatar";

export function Nav() {
  const { ready, token, user, hasRole, logout } = useAuth();
  const pathname = usePathname();
  const router = useRouter();

  // Links depend on the roles from /api/users/me (not from the token).
  const links = [
    { href: "/", label: "Discover", show: true },
    { href: "/tickets", label: "My tickets", show: !!user },
    { href: "/organizer", label: "Organizer", show: hasRole("ORGANIZER", "ADMIN") },
    { href: "/admin", label: "Admin", show: hasRole("ADMIN") },
    { href: "/graphql-demo", label: "GraphQL", show: true },
  ].filter((l) => l.show);

  // While /me is loading, the email from the token payload is good enough to show.
  const label = user ? `${user.firstName} ${user.lastName}` : token ? (decodeJwt(token)?.sub ?? "") : "";

  return (
    <header className="sticky top-0 z-20 border-b border-line bg-bg/90 backdrop-blur supports-[not(backdrop-filter:blur(0))]:bg-bg">
      <div className="mx-auto flex h-16 max-w-6xl items-center gap-6 px-4">
        <Link href="/" className="font-display text-xl font-extrabold tracking-tight">
          Event<span className="text-accent-ink">Hub</span>
        </Link>

        <nav aria-label="Main" className="hidden gap-1 md:flex">
          {links.map((l) => (
            <NavLink key={l.href} {...l} active={pathname === l.href} />
          ))}
        </nav>

        {/* Fixed min-width so the bar does not jump when the user loads. */}
        <div className="ml-auto flex min-w-36 items-center justify-end gap-3 text-sm">
          {!ready ? null : token ? (
            <>
              <Link href="/profile" className="flex items-center gap-2 rounded-md px-1 py-1 hover:bg-sunken">
                <Avatar imageUrl={user?.profileImageUrl ?? null} name={label} />
                <span className="hidden max-w-40 truncate font-medium sm:block">{label}</span>
              </Link>
              <button
                onClick={() => {
                  logout();
                  router.push("/");
                }}
                className="cursor-pointer rounded-md px-2 py-1 text-muted hover:text-ink"
              >
                Log out
              </button>
            </>
          ) : (
            <>
              <Link href="/login" className="rounded-md px-2 py-1 font-medium hover:bg-sunken">
                Log in
              </Link>
              <Link href="/register" className="rounded-md bg-ink px-3 py-1.5 font-semibold text-bg hover:bg-ink/85">
                Register
              </Link>
            </>
          )}
        </div>
      </div>

      {/* Small screens: links in a scrollable row under the bar. */}
      <nav aria-label="Main mobile" className="flex gap-1 overflow-x-auto border-t border-line px-2 py-1.5 md:hidden">
        {links.map((l) => (
          <NavLink key={l.href} {...l} active={pathname === l.href} />
        ))}
      </nav>
    </header>
  );
}

function NavLink({ href, label, active }: { href: string; label: string; active: boolean }) {
  return (
    <Link
      href={href}
      aria-current={active ? "page" : undefined}
      className={`shrink-0 rounded-md px-3 py-1.5 text-sm font-medium transition-colors ${
        active ? "bg-sunken text-ink" : "text-muted hover:text-ink"
      }`}
    >
      {label}
    </Link>
  );
}
