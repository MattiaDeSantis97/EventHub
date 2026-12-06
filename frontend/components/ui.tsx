"use client";

// Small hand-written UI primitives shared by every page.
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import type { ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Role } from "@/lib/types";

const base =
  "inline-flex items-center justify-center gap-2 rounded-md px-4 h-10 text-sm font-semibold whitespace-nowrap " +
  "transition-[background-color,color,transform] duration-150 active:translate-y-px disabled:opacity-50 disabled:pointer-events-none cursor-pointer";

const variants = {
  primary: "bg-ink text-bg hover:bg-ink/85",
  accent: "bg-accent text-on-accent hover:brightness-105",
  ghost: "border border-line bg-surface text-ink hover:bg-sunken",
  danger: "border border-line bg-surface text-danger hover:bg-danger-bg",
};

export function Button({
  variant = "primary",
  className = "",
  ...props
}: React.ButtonHTMLAttributes<HTMLButtonElement> & { variant?: keyof typeof variants }) {
  return <button className={`${base} ${variants[variant]} ${className}`} {...props} />;
}

export function ButtonLink({
  href,
  variant = "primary",
  children,
}: {
  href: string;
  variant?: keyof typeof variants;
  children: React.ReactNode;
}) {
  return (
    <Link href={href} className={`${base} ${variants[variant]}`}>
      {children}
    </Link>
  );
}

export const inputClass =
  "w-full h-10 rounded-md border border-line bg-surface px-3 text-sm text-ink placeholder:text-muted " +
  "focus:border-accent focus:outline-none focus-visible:outline-2 focus-visible:outline-accent aria-[invalid=true]:border-danger";

/** Label above, control in the middle, field error from the API below. */
export function Field({
  label,
  error,
  hint,
  children,
}: {
  label: string;
  error?: string;
  hint?: string;
  children: React.ReactNode;
}) {
  return (
    <label className="flex flex-col gap-1.5 text-sm">
      <span className="font-medium">{label}</span>
      {children}
      {error ? (
        <span className="text-danger text-xs">{error}</span>
      ) : hint ? (
        <span className="text-muted text-xs">{hint}</span>
      ) : null}
    </label>
  );
}

/** Shows an ApiError message (and optional friendly hint). role=alert so screen readers announce it. */
export function ErrorBox({ error, hint }: { error?: ApiError | null; hint?: string }) {
  if (!error) return null;
  return (
    <div role="alert" className="rounded-md border border-danger/40 bg-danger-bg px-4 py-3 text-sm text-ink">
      <span className="font-semibold text-danger">{error.status ? `Error ${error.status}` : "Error"}</span>{" "}
      {error.message}
      {hint && <p className="mt-1 text-muted">{hint}</p>}
    </div>
  );
}

export function Notice({ children }: { children: React.ReactNode }) {
  return (
    <div role="status" className="rounded-md border border-ok/40 px-4 py-3 text-sm">
      {children}
    </div>
  );
}

const badgeTone: Record<string, string> = {
  PUBLISHED: "text-ok border-ok/40",
  PAID: "text-ok border-ok/40",
  DRAFT: "text-warn border-warn/40",
  PENDING: "text-warn border-warn/40",
  CANCELLED: "text-danger border-danger/40",
};

export function Badge({ children, tone }: { children: React.ReactNode; tone?: string }) {
  const cls = badgeTone[tone ?? String(children)] ?? "text-muted border-line";
  return (
    <span className={`inline-flex h-6 shrink-0 items-center whitespace-nowrap rounded-full border px-2.5 text-xs font-semibold tracking-wide ${cls}`}>
      {children}
    </span>
  );
}

export function Kpi({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div className="rounded-lg border border-line bg-surface px-5 py-4">
      <p className="text-sm text-muted">{label}</p>
      <p className="font-display mt-1 text-3xl font-bold tabular">{value}</p>
    </div>
  );
}

export function Skeleton({ className = "" }: { className?: string }) {
  return <div aria-hidden className={`skeleton ${className}`} />;
}

export function Empty({ title, children }: { title: string; children?: React.ReactNode }) {
  return (
    <div className="rounded-lg border border-dashed border-line px-6 py-12 text-center">
      <p className="font-display text-xl font-bold">{title}</p>
      {children && <div className="mx-auto mt-2 max-w-md text-sm text-muted">{children}</div>}
    </div>
  );
}

export function PageTitle({ title, children }: { title: string; children?: React.ReactNode }) {
  return (
    <header className="mb-8">
      <h1 className="font-display text-4xl font-extrabold tracking-tight text-balance sm:text-5xl">{title}</h1>
      {children && <p className="mt-2 max-w-[60ch] text-muted">{children}</p>}
    </header>
  );
}

/** Previous / next for a Spring page (page numbers start at 0). */
export function Pager({
  page,
  totalPages,
  onPage,
}: {
  page: number;
  totalPages: number;
  onPage: (p: number) => void;
}) {
  if (totalPages <= 1) return null;
  return (
    <nav aria-label="Pagination" className="mt-8 flex items-center justify-center gap-3 text-sm">
      <Button variant="ghost" disabled={page === 0} onClick={() => onPage(page - 1)}>
        Previous
      </Button>
      <span className="tabular text-muted">
        Page {page + 1} of {totalPages}
      </span>
      <Button variant="ghost" disabled={page + 1 >= totalPages} onClick={() => onPage(page + 1)}>
        Next
      </Button>
    </nav>
  );
}

/**
 * UI guard: sends anonymous users to /login and hides the page from users without the role.
 * It is only for a nicer UX: the backend still answers 401/403 if someone calls the API directly.
 */
export function RequireRole({ roles, children }: { roles?: Role[]; children: React.ReactNode }) {
  const { ready, user, token, hasRole } = useAuth();
  const router = useRouter();

  useEffect(() => {
    if (ready && !token) {
      router.replace(`/login?next=${encodeURIComponent(window.location.pathname)}`);
    }
  }, [ready, token, router]);

  if (ready && token && !user) {
    return <Empty title="Could not load your account">Check that the backend is running, then reload.</Empty>;
  }
  if (!ready || !user) {
    return (
      <div className="space-y-4">
        <Skeleton className="h-12 w-72" />
        <Skeleton className="h-64 w-full" />
      </div>
    );
  }
  if (roles && !hasRole(...roles)) {
    return (
      <Empty title="Not for your role">
        This page needs the role {roles.join(" or ")}. An admin can change roles from the Admin page.
      </Empty>
    );
  }
  return <>{children}</>;
}
