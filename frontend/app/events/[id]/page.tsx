"use client";

// Event detail: GET /api/events/{id}, /weather, /reviews; buying = POST /api/orders; reviewing = POST /reviews.
import Link from "next/link";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { Suspense, useState } from "react";
import { EventArt } from "@/components/EventArt";
import { Badge, Button, Empty, ErrorBox, Field, inputClass, Notice, Skeleton } from "@/components/ui";
import { api, ApiError, query, toApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { CURRENCIES, dateTime, money, shortDate } from "@/lib/format";
import type { EventItem, Order, Page, Review, Weather } from "@/lib/types";
import { useApi } from "@/lib/useApi";

export default function EventPage() {
  return (
    <Suspense>
      <EventDetail />
    </Suspense>
  );
}

function EventDetail() {
  const { id } = useParams<{ id: string }>();
  const params = useSearchParams();
  const router = useRouter();
  const currency = params.get("currency") ?? "";
  const event = useApi<EventItem>(`/api/events/${id}${query({ currency })}`);

  if (event.error && !event.data) {
    return (
      <Empty title={event.error.status === 404 ? "Event not found" : "Could not load this event"}>
        {event.error.message}{" "}
        <Link href="/" className="font-medium text-ink underline">
          Back to Discover
        </Link>
      </Empty>
    );
  }
  const ev = event.data;
  if (!ev) {
    return (
      <div className="grid gap-8 lg:grid-cols-[1fr_380px]">
        <Skeleton className="h-96" />
        <Skeleton className="h-96" />
      </div>
    );
  }

  const osm =
    ev.venue.latitude != null && ev.venue.longitude != null
      ? `https://www.openstreetmap.org/?mlat=${ev.venue.latitude}&mlon=${ev.venue.longitude}#map=16/${ev.venue.latitude}/${ev.venue.longitude}`
      : null;

  return (
    <div className="space-y-12">
      <Link href="/" className="inline-block text-sm text-muted hover:text-ink">
        Back to all events
      </Link>

      <div className="grid items-start gap-8 lg:grid-cols-[1fr_380px]">
        <article className="min-w-0 space-y-8">
          <EventArt id={ev.id} categoryId={ev.category.id} startAt={ev.startAt} caption={ev.category.name} className="aspect-[21/9] rounded-lg" />
          <header>
            <div className="mb-3 flex flex-wrap items-center gap-2">
              <Badge tone="type">{ev.type === "CONCERT" ? "Concert" : "Conference"}</Badge>
              {ev.status !== "PUBLISHED" && <Badge>{ev.status}</Badge>}
            </div>
            <h1 className="font-display text-4xl leading-tight font-extrabold tracking-tight text-balance sm:text-5xl">{ev.title}</h1>
            <p className="mt-3 text-muted">
              {dateTime(ev.startAt)} until {dateTime(ev.endAt)}
            </p>
          </header>

          <dl className="grid gap-x-8 gap-y-5 sm:grid-cols-2">
            <Info label="Venue">
              {ev.venue.name}
              <br />
              <span className="text-muted">
                {ev.venue.address}, {ev.venue.city}, {ev.venue.country}
              </span>
              <br />
              {osm ? (
                <a href={osm} target="_blank" rel="noreferrer" className="text-sm font-medium text-accent-ink underline">
                  {ev.venue.latitude?.toFixed(4)}, {ev.venue.longitude?.toFixed(4)} on OpenStreetMap
                </a>
              ) : (
                <span className="text-sm text-muted">No coordinates for this venue</span>
              )}
            </Info>
            <Info label="Organizer">
              {ev.organizer.firstName} {ev.organizer.lastName}
            </Info>
            {ev.type === "CONCERT" ? (
              <>
                <Info label="Artist">{ev.artist}</Info>
                <Info label="Genre">{ev.genre ?? "Not specified"}</Info>
              </>
            ) : (
              <Info label="Speakers">{ev.speakers ?? "To be announced"}</Info>
            )}
          </dl>

          {ev.description && <p className="max-w-[68ch] leading-relaxed whitespace-pre-line">{ev.description}</p>}
          {ev.agenda && (
            <section>
              <h2 className="font-display mb-2 text-xl font-bold">Agenda</h2>
              <p className="max-w-[68ch] leading-relaxed whitespace-pre-line text-muted">{ev.agenda}</p>
            </section>
          )}

          <WeatherPanel eventId={ev.id} />
        </article>

        <aside className="lg:sticky lg:top-24">
          <Checkout
            ev={ev}
            currency={currency}
            onCurrency={(c) => router.replace(`/events/${id}${query({ currency: c })}`, { scroll: false })}
            onBought={event.reload}
          />
        </aside>
      </div>

      <Reviews ev={ev} onChanged={event.reload} />
    </div>
  );
}

function Info({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div>
      <dt className="text-xs font-semibold text-muted">{label}</dt>
      <dd className="mt-1">{children}</dd>
    </div>
  );
}

function WeatherPanel({ eventId }: { eventId: number }) {
  const w = useApi<Weather>(`/api/events/${eventId}/weather`);
  const data = w.data;
  return (
    <section className="rounded-lg border border-line bg-surface p-5" aria-live="polite">
      <div className="flex items-center justify-between gap-3">
        <h2 className="font-display text-xl font-bold">Weather on the day</h2>
        {data?.available && (
          <Badge tone={data.outdoorRisk ? "CANCELLED" : "PUBLISHED"}>{data.outdoorRisk ? "Outdoor risk" : "Low rain risk"}</Badge>
        )}
      </div>
      {w.loading ? (
        <Skeleton className="mt-4 h-16" />
      ) : w.error ? (
        <p className="mt-3 text-sm text-muted">
          {w.error.status === 503
            ? "The weather service is not reachable right now. Try again in a minute."
            : w.error.message}
        </p>
      ) : data && !data.available ? (
        <p className="mt-3 text-sm text-muted">No forecast yet: {data.reason}</p>
      ) : data ? (
        <div className="mt-4 flex flex-wrap items-end gap-x-10 gap-y-3">
          <div>
            <p className="font-display text-4xl font-bold tabular">
              {Math.round(data.tempMax ?? 0)}°<span className="text-muted text-2xl"> / {Math.round(data.tempMin ?? 0)}°</span>
            </p>
            <p className="text-sm text-muted">{data.weatherDescription}</p>
          </div>
          <p className="text-sm">
            Rain probability <span className="font-semibold tabular">{data.precipitationProbability ?? 0}%</span>
          </p>
          <p className="text-xs text-muted">
            {data.date && shortDate(data.date)} · source {data.source}
          </p>
        </div>
      ) : null}
    </section>
  );
}

function Checkout({
  ev,
  currency,
  onCurrency,
  onBought,
}: {
  ev: EventItem;
  currency: string;
  onCurrency: (c: string) => void;
  onBought: () => void;
}) {
  const { token } = useAuth();
  const router = useRouter();
  const [qty, setQty] = useState<Record<number, number>>({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const [order, setOrder] = useState<Order | null>(null);

  const items = ev.ticketTypes.filter((t) => (qty[t.id] ?? 0) > 0).map((t) => ({ ticketTypeId: t.id, quantity: qty[t.id] }));
  const total = ev.ticketTypes.reduce((s, t) => s + t.price * (qty[t.id] ?? 0), 0);
  const convertedTotal = ev.ticketTypes.reduce((s, t) => s + (t.convertedPrice?.amount ?? 0) * (qty[t.id] ?? 0), 0);
  const target = ev.ticketTypes[0]?.convertedPrice?.currency;

  async function buy() {
    if (!token) {
      // Not logged in: go to login and come back here afterwards.
      router.push(`/login?next=${encodeURIComponent(window.location.pathname + window.location.search)}`);
      return;
    }
    setBusy(true);
    setError(null);
    try {
      setOrder(await api<Order>("/api/orders", { method: "POST", body: { items } }));
      setQty({});
      onBought(); // reload the event so availability is up to date
    } catch (e) {
      setError(toApiError(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="overflow-hidden rounded-lg border border-line bg-surface">
      <div className="flex items-center justify-between gap-3 p-5">
        <h2 className="font-display text-xl font-bold">Tickets</h2>
        <select value={currency} onChange={(e) => onCurrency(e.target.value)} aria-label="Show prices in" className={`${inputClass} w-auto!`}>
          <option value="">{ev.currency} only</option>
          {CURRENCIES.filter((c) => c !== ev.currency).map((c) => (
            <option key={c} value={c}>
              Also in {c}
            </option>
          ))}
        </select>
      </div>

      {ev.ticketTypes.length === 0 ? (
        <p className="px-5 pb-5 text-sm text-muted">No ticket types yet.</p>
      ) : (
        <ul className="space-y-4 px-5 pb-5">
          {ev.ticketTypes.map((t) => {
            const left = t.quantityTotal - t.quantitySold;
            return (
              <li key={t.id} className="flex items-center justify-between gap-3">
                <div className="min-w-0">
                  <p className="font-semibold">{t.name}</p>
                  <p className="text-sm tabular">
                    {money(t.price, ev.currency)}
                    {t.convertedPrice && (
                      <span className="block text-accent-ink">≈ {money(t.convertedPrice.amount, t.convertedPrice.currency)}</span>
                    )}
                  </p>
                  <p className={`text-xs tabular ${left === 0 ? "text-danger" : "text-muted"}`}>
                    {left === 0 ? "Sold out" : `${left} of ${t.quantityTotal} left`}
                  </p>
                </div>
                <select
                  aria-label={`Quantity for ${t.name}`}
                  value={qty[t.id] ?? 0}
                  disabled={left === 0 || ev.status !== "PUBLISHED"}
                  onChange={(e) => setQty({ ...qty, [t.id]: Number(e.target.value) })}
                  className={`${inputClass} w-20! shrink-0`}
                >
                  {Array.from({ length: Math.min(10, left) + 1 }, (_, n) => (
                    <option key={n} value={n}>
                      {n}
                    </option>
                  ))}
                </select>
              </li>
            );
          })}
        </ul>
      )}

      <div className="stub space-y-3 bg-sunken/60 p-5">
        <div className="flex items-baseline justify-between">
          <span className="text-sm text-muted">Total</span>
          <span className="text-right tabular">
            <span className="font-display text-2xl font-bold">{money(total, ev.currency)}</span>
            {target && convertedTotal > 0 && <span className="block text-sm text-accent-ink">≈ {money(convertedTotal, target)}</span>}
          </span>
        </div>
        <Button className="w-full" variant="accent" disabled={busy || (!!token && items.length === 0)} onClick={buy}>
          {busy ? "Booking…" : token ? "Buy tickets" : "Log in to buy"}
        </Button>
        <p className="text-xs text-muted">Payment is simulated: the order is paid as soon as it is created.</p>
        <ErrorBox error={error} />
        {order && (
          <Notice>
            Order #{order.id} paid, {order.tickets.length} ticket{order.tickets.length === 1 ? "" : "s"}.{" "}
            <Link href="/tickets" className="font-semibold underline">
              See my tickets
            </Link>
          </Notice>
        )}
      </div>
    </div>
  );
}

function Reviews({ ev, onChanged }: { ev: EventItem; onChanged: () => void }) {
  const { token } = useAuth();
  const reviews = useApi<Page<Review>>(`/api/events/${ev.id}/reviews?size=20`);
  const [rating, setRating] = useState(5);
  const [comment, setComment] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await api(`/api/events/${ev.id}/reviews`, { method: "POST", body: { rating, comment: comment || null } });
      setComment("");
      reviews.reload();
      onChanged(); // average rating changed
    } catch (err) {
      setError(toApiError(err));
    } finally {
      setBusy(false);
    }
  }

  // Friendly explanation next to the backend message for the two business rules.
  const hint =
    error?.status === 403
      ? "Only people with a paid ticket for this event can review it."
      : error?.status === 409
        ? "Reviews open after the event has ended, and each person can review an event once."
        : undefined;

  return (
    <section aria-labelledby="reviews" className="grid gap-8 lg:grid-cols-[1fr_380px]">
      <div>
        <div className="mb-5 flex items-baseline gap-4">
          <h2 id="reviews" className="font-display text-2xl font-bold">
            Reviews
          </h2>
          <span className="text-muted tabular">
            {ev.averageRating != null ? `${ev.averageRating} / 5 average from ${ev.reviewCount}` : "No reviews yet"}
          </span>
        </div>
        <ErrorBox error={reviews.error} />
        {reviews.data && reviews.data.content.length === 0 && (
          <Empty title="Nobody has reviewed this event yet">Reviews appear here after the event, written by ticket holders.</Empty>
        )}
        <ul className="divide-y divide-line">
          {reviews.data?.content.map((r) => (
            <li key={r.id} className="py-4">
              <div className="flex items-baseline justify-between gap-3">
                <span className="font-semibold">{r.reviewer}</span>
                <span className="text-xs text-muted">{shortDate(r.createdAt)}</span>
              </div>
              <p className="text-sm font-semibold text-accent-ink tabular">Rated {r.rating}/5</p>
              {r.comment && <p className="mt-1 max-w-[68ch] text-sm leading-relaxed">{r.comment}</p>}
            </li>
          ))}
        </ul>
      </div>

      {token ? (
        <form onSubmit={submit} className="h-fit space-y-4 rounded-lg border border-line bg-surface p-5">
          <h3 className="font-display text-lg font-bold">Write a review</h3>
          <fieldset>
            <legend className="mb-1.5 text-sm font-medium">Rating</legend>
            <div className="flex gap-1">
              {[1, 2, 3, 4, 5].map((n) => (
                <button
                  key={n}
                  type="button"
                  aria-pressed={rating === n}
                  aria-label={`${n} out of 5`}
                  onClick={() => setRating(n)}
                  className={`size-10 cursor-pointer rounded-md border text-sm font-semibold tabular ${
                    n <= rating ? "border-accent bg-accent text-on-accent" : "border-line bg-surface text-muted"
                  }`}
                >
                  {n}
                </button>
              ))}
            </div>
          </fieldset>
          <Field label="Comment (optional)" error={error?.details?.comment}>
            <textarea value={comment} onChange={(e) => setComment(e.target.value)} maxLength={1000} rows={4} className={`${inputClass} h-auto py-2`} />
          </Field>
          <Button type="submit" disabled={busy} className="w-full">
            {busy ? "Sending…" : "Publish review"}
          </Button>
          <ErrorBox error={error} hint={hint} />
        </form>
      ) : (
        <p className="h-fit rounded-lg border border-dashed border-line p-5 text-sm text-muted">
          <Link href={`/login?next=/events/${ev.id}`} className="font-semibold text-ink underline">
            Log in
          </Link>{" "}
          to review an event you attended.
        </p>
      )}
    </section>
  );
}
