"use client";

// Discover: search form -> GET /api/events. Every filter lives in the URL query string,
// so a search can be shared, reloaded or reached with the back button.
import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { Suspense } from "react";
import { EventCard } from "@/components/EventCard";
import { Button, Empty, ErrorBox, inputClass, Pager, Skeleton } from "@/components/ui";
import { query } from "@/lib/api";
import { CURRENCIES, shortDate } from "@/lib/format";
import type { Category, EventItem, Page, TrendingEvent } from "@/lib/types";
import { useApi } from "@/lib/useApi";

const PAGE_SIZE = 12;
const SORTS = [
  { value: "startAt", label: "Date" },
  { value: "basePrice", label: "Price" },
  { value: "title", label: "Title" },
  { value: "createdAt", label: "Newest listed" },
];

// useSearchParams needs a Suspense boundary so the page can still be pre-rendered.
export default function DiscoverPage() {
  return (
    <Suspense>
      <Discover />
    </Suspense>
  );
}

function Discover() {
  const params = useSearchParams();
  const router = useRouter();
  const pathname = usePathname();
  const get = (k: string) => params.get(k) ?? "";

  const categories = useApi<Category[]>("/api/categories");
  const trending = useApi<TrendingEvent[]>("/api/events/trending?limit=8");

  // The URL holds plain dates (2027-01-31); the API wants ISO instants on the event start.
  const from = get("from");
  const to = get("to");
  const events = useApi<Page<EventItem>>(
    "/api/events" +
      query({
        page: get("page") || 0,
        size: PAGE_SIZE,
        sort: `${get("sort") || "startAt"},${get("dir") || "asc"}`,
        q: get("q"),
        city: get("city"),
        categoryId: get("categoryId"),
        type: get("type"),
        minPrice: get("minPrice"),
        maxPrice: get("maxPrice"),
        from: from && `${from}T00:00:00Z`,
        to: to && `${to}T23:59:59Z`,
        onlyAvailable: get("onlyAvailable") === "true",
        currency: get("currency"),
      }),
  );

  /** Replaces some URL params; any filter change goes back to page 0. */
  function update(changes: Record<string, string>) {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(changes)) {
      if (v) next.set(k, v);
      else next.delete(k);
    }
    if (!("page" in changes)) next.delete("page");
    router.push(`${pathname}?${next.toString()}`, { scroll: false });
  }

  function onSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const changes: Record<string, string> = {};
    for (const k of ["q", "city", "type", "minPrice", "maxPrice", "from", "to", "sort", "dir", "currency"]) {
      changes[k] = String(f.get(k) ?? "");
    }
    changes.onlyAvailable = f.get("onlyAvailable") ? "true" : "";
    update(changes);
  }

  // Selects and the toggle apply at once; text fields apply with Enter or the Search button.
  const submitNow = (e: React.ChangeEvent<HTMLSelectElement | HTMLInputElement>) => e.currentTarget.form?.requestSubmit();
  const page = events.data?.page;
  const currency = get("currency");

  return (
    <div className="space-y-10">
      <section className="max-w-3xl">
        <h1 className="font-display text-4xl leading-[1.05] font-extrabold tracking-tight text-balance sm:text-6xl">
          Concerts and conferences, with tickets still on sale.
        </h1>
        <p className="mt-4 max-w-[52ch] text-lg text-muted">
          Search the published events, check the weather for the day and book in a few clicks.
        </p>
      </section>

      <Trending items={trending.data} loading={trending.loading} />

      {/* key: when the URL changes (back button) the form shows the new values. */}
      <form key={params.toString()} onSubmit={onSubmit} className="rounded-lg border border-line bg-surface p-4" role="search">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-[2fr_1fr_1fr_auto]">
          <input name="q" defaultValue={get("q")} placeholder="Search title or description" aria-label="Search" className={inputClass} />
          <input name="city" defaultValue={get("city")} placeholder="City" aria-label="City" className={inputClass} />
          <select name="type" defaultValue={get("type")} onChange={submitNow} aria-label="Type" className={inputClass}>
            <option value="">All types</option>
            <option value="CONCERT">Concerts</option>
            <option value="CONFERENCE">Conferences</option>
          </select>
          <Button type="submit">Search</Button>
        </div>
        <details className="group mt-3" open={!!(get("minPrice") || get("maxPrice") || from || to)}>
          <summary className="cursor-pointer text-sm font-medium text-muted select-none hover:text-ink">More filters and sorting</summary>
          <div className="mt-3 grid grid-cols-2 gap-3 md:grid-cols-4 lg:grid-cols-8">
            <input name="minPrice" type="number" min="0" step="0.01" defaultValue={get("minPrice")} placeholder="Min price" aria-label="Min price" className={inputClass} />
            <input name="maxPrice" type="number" min="0" step="0.01" defaultValue={get("maxPrice")} placeholder="Max price" aria-label="Max price" className={inputClass} />
            <input name="from" type="date" defaultValue={from} aria-label="From date" className={`${inputClass} col-span-1 lg:col-span-1`} />
            <input name="to" type="date" defaultValue={to} aria-label="To date" className={inputClass} />
            <select name="sort" defaultValue={get("sort") || "startAt"} onChange={submitNow} aria-label="Sort by" className={inputClass}>
              {SORTS.map((s) => (
                <option key={s.value} value={s.value}>
                  Sort: {s.label}
                </option>
              ))}
            </select>
            <select name="dir" defaultValue={get("dir") || "asc"} onChange={submitNow} aria-label="Direction" className={inputClass}>
              <option value="asc">Ascending</option>
              <option value="desc">Descending</option>
            </select>
            <select name="currency" defaultValue={currency} onChange={submitNow} aria-label="Show prices in" className={inputClass}>
              <option value="">No conversion</option>
              {CURRENCIES.map((c) => (
                <option key={c} value={c}>
                  Prices in {c}
                </option>
              ))}
            </select>
            <label className="flex h-10 items-center gap-2 text-sm">
              <input type="checkbox" name="onlyAvailable" defaultChecked={get("onlyAvailable") === "true"} onChange={submitNow} className="size-4" />
              Only available
            </label>
          </div>
        </details>
      </form>

      <div className="flex flex-wrap gap-2" role="group" aria-label="Category">
        {[{ id: "", name: "All categories" }, ...(categories.data ?? [])].map((c) => {
          const active = get("categoryId") === String(c.id);
          return (
            <button
              key={c.id}
              type="button"
              aria-pressed={active}
              onClick={() => update({ categoryId: String(c.id) })}
              className={`h-9 cursor-pointer rounded-full border px-4 text-sm font-medium transition-colors ${
                active ? "border-ink bg-ink text-bg" : "border-line bg-surface hover:border-ink/40"
              }`}
            >
              {c.name}
            </button>
          );
        })}
      </div>

      <section aria-live="polite" aria-busy={events.loading}>
        <ErrorBox error={events.error} />
        {page && (
          <p className="mb-4 text-sm text-muted tabular">
            {page.totalElements} event{page.totalElements === 1 ? "" : "s"} found
          </p>
        )}
        {!events.data && events.loading ? (
          <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
            {Array.from({ length: 6 }, (_, i) => (
              <Skeleton key={i} className="h-80" />
            ))}
          </div>
        ) : events.data && events.data.content.length === 0 ? (
          <Empty title="No events match these filters">
            Try a wider date range, another city, or{" "}
            <Link href="/" className="font-medium text-ink underline">
              clear all filters
            </Link>
            .
          </Empty>
        ) : (
          <div className={`grid gap-5 transition-opacity sm:grid-cols-2 lg:grid-cols-3 ${events.loading ? "opacity-60" : ""}`}>
            {events.data?.content.map((ev) => (
              <EventCard key={ev.id} event={ev} currency={currency} />
            ))}
          </div>
        )}
        {page && <Pager page={page.number} totalPages={page.totalPages} onPage={(p) => update({ page: String(p) })} />}
      </section>
    </div>
  );
}

function Trending({ items, loading }: { items?: TrendingEvent[]; loading: boolean }) {
  if (!loading && (!items || items.length === 0)) return null;
  return (
    <section aria-labelledby="trending">
      <h2 id="trending" className="font-display mb-3 text-xl font-bold">
        Trending this month
      </h2>
      <ol className="flex snap-x gap-3 overflow-x-auto pb-2">
        {(items ?? Array.from({ length: 4 }, () => null)).map((t, i) => (
          <li key={t?.id ?? i} className="w-60 shrink-0 snap-start">
            {t ? (
              <Link href={`/events/${t.id}`} className="flex h-full gap-3 rounded-lg border border-line bg-surface p-3 hover:border-ink/30">
                <span className="font-display text-3xl leading-none font-extrabold text-accent-ink tabular">{i + 1}</span>
                <span className="min-w-0">
                  <span className="line-clamp-2 font-semibold leading-snug">{t.title}</span>
                  <span className="mt-1 block text-xs text-muted tabular">
                    {shortDate(t.startAt)} · {t.ticketsSold} sold
                  </span>
                </span>
              </Link>
            ) : (
              <Skeleton className="h-20" />
            )}
          </li>
        ))}
      </ol>
    </section>
  );
}
