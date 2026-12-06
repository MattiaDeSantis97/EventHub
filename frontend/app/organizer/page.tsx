"use client";

// Organizer area (ORGANIZER or ADMIN). Backend: /api/events/mine, /api/events (write), /publish, /cancel,
// /api/organizer/stats, /api/events/{id}/stats, /api/venues.
import Link from "next/link";
import { useState } from "react";
import { BarChartCard } from "@/components/BarChartCard";
import { EventForm } from "@/components/EventForm";
import { Badge, Button, Empty, ErrorBox, Field, inputClass, Kpi, Notice, PageTitle, RequireRole, Skeleton } from "@/components/ui";
import { api, ApiError, toApiError } from "@/lib/api";
import { money, shortDate } from "@/lib/format";
import type { Category, EventItem, EventStats, OrganizerStats, Page, Venue } from "@/lib/types";
import { useApi } from "@/lib/useApi";

export default function OrganizerPage() {
  return (
    <RequireRole roles={["ORGANIZER", "ADMIN"]}>
      <PageTitle title="Organizer">Your events, sales and venues. Events start as drafts and are visible to everyone once published.</PageTitle>
      <Organizer />
    </RequireRole>
  );
}

function Organizer() {
  const events = useApi<Page<EventItem>>("/api/events/mine?size=50&sort=startAt,desc");
  const stats = useApi<OrganizerStats>("/api/organizer/stats");
  const venues = useApi<Page<Venue>>("/api/venues?size=50");
  const categories = useApi<Category[]>("/api/categories");
  // null = form closed, "new" = create, otherwise the event being edited
  const [editing, setEditing] = useState<EventItem | "new" | null>(null);
  const [statsFor, setStatsFor] = useState<EventItem | null>(null);
  const [rowError, setRowError] = useState<{ id: number; err: ApiError } | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);

  const reloadAll = () => {
    events.reload();
    stats.reload();
  };

  async function action(ev: EventItem, path: string, method: string, confirmText?: string) {
    if (confirmText && !window.confirm(confirmText)) return;
    setBusyId(ev.id);
    setRowError(null);
    try {
      await api(path, { method });
      reloadAll();
    } catch (e) {
      setRowError({ id: ev.id, err: toApiError(e) }); // 409 = not allowed in the current status
    } finally {
      setBusyId(null);
    }
  }

  const s = stats.data;
  return (
    <div className="space-y-12">
      <section aria-labelledby="sales" className="space-y-4">
        <h2 id="sales" className="sr-only">
          Sales
        </h2>
        <ErrorBox error={stats.error} />
        <div className="grid gap-4 sm:grid-cols-3">
          {s ? (
            <>
              <Kpi label="Events" value={s.eventsCount} />
              <Kpi label="Tickets sold" value={s.ticketsSold} />
              <Kpi label="Revenue (paid orders)" value={money(s.revenue, "EUR")} />
            </>
          ) : (
            [0, 1, 2].map((i) => <Skeleton key={i} className="h-24" />)
          )}
        </div>
        {s && (
          <BarChartCard
            title="Revenue per event"
            data={s.events.map((e) => ({ title: e.title, revenue: Number(e.revenue) }))}
            xKey="title"
            yKey="revenue"
            format={(v) => money(v, "EUR")}
          />
        )}
      </section>

      <section aria-labelledby="my-events" className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 id="my-events" className="font-display text-2xl font-bold">
            My events
          </h2>
          <Button onClick={() => setEditing("new")} disabled={editing === "new"}>
            New event
          </Button>
        </div>

        {editing && venues.data && categories.data && (
          <EventForm
            key={editing === "new" ? "new" : editing.id}
            initial={editing === "new" ? undefined : editing}
            venues={venues.data.content}
            categories={categories.data}
            onCancel={() => setEditing(null)}
            onDone={() => {
              setEditing(null);
              reloadAll();
            }}
          />
        )}

        <ErrorBox error={events.error} />
        {!events.data ? (
          <Skeleton className="h-48" />
        ) : events.data.content.length === 0 ? (
          <Empty title="No events yet">Create a draft, add ticket types, then publish it.</Empty>
        ) : (
          <div className="overflow-x-auto rounded-lg border border-line bg-surface">
            <table className="w-full min-w-[720px] text-left text-sm">
              <thead className="border-b border-line text-xs text-muted">
                <tr>
                  <th className="px-4 py-3 font-semibold">Event</th>
                  <th className="px-4 py-3 font-semibold">Date</th>
                  <th className="px-4 py-3 font-semibold">Status</th>
                  <th className="px-4 py-3 text-right font-semibold">Sold</th>
                  <th className="px-4 py-3 text-right font-semibold">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-line">
                {events.data.content.map((ev) => {
                  const sold = ev.ticketTypes.reduce((n, t) => n + t.quantitySold, 0);
                  const total = ev.ticketTypes.reduce((n, t) => n + t.quantityTotal, 0);
                  const busy = busyId === ev.id;
                  return (
                    <tr key={ev.id} className="align-top">
                      <td className="px-4 py-3">
                        <Link href={`/events/${ev.id}`} className="font-semibold hover:underline">
                          {ev.title}
                        </Link>
                        <p className="text-xs text-muted">
                          {ev.type === "CONCERT" ? "Concert" : "Conference"}, {ev.venue.city}
                        </p>
                        {rowError?.id === ev.id && (
                          <div className="mt-2">
                            <ErrorBox error={rowError.err} />
                          </div>
                        )}
                      </td>
                      <td className="px-4 py-3 whitespace-nowrap tabular">{shortDate(ev.startAt)}</td>
                      <td className="px-4 py-3">
                        <Badge>{ev.status}</Badge>
                      </td>
                      <td className="px-4 py-3 text-right tabular">
                        {sold} / {total}
                      </td>
                      <td className="px-4 py-3">
                        <div className="flex flex-wrap justify-end gap-1.5">
                          <SmallButton onClick={() => setStatsFor(ev)}>Stats</SmallButton>
                          <SmallButton onClick={() => setEditing(ev)}>Edit</SmallButton>
                          {ev.status === "DRAFT" && (
                            <SmallButton disabled={busy} onClick={() => action(ev, `/api/events/${ev.id}/publish`, "POST")}>
                              Publish
                            </SmallButton>
                          )}
                          {ev.status === "PUBLISHED" && (
                            <SmallButton
                              disabled={busy}
                              danger
                              onClick={() => action(ev, `/api/events/${ev.id}/cancel`, "POST", `Cancel "${ev.title}"? Buyers keep their orders.`)}
                            >
                              Cancel
                            </SmallButton>
                          )}
                          {/* Always shown, so the backend's 409 for non-draft events can be demonstrated. */}
                          <SmallButton disabled={busy} danger onClick={() => action(ev, `/api/events/${ev.id}`, "DELETE", `Delete "${ev.title}"? Only drafts can be deleted.`)}>
                            Delete
                          </SmallButton>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
        {statsFor && <EventStatsPanel ev={statsFor} onClose={() => setStatsFor(null)} />}
      </section>

      <VenueForm onCreated={venues.reload} />
    </div>
  );
}

function SmallButton({ danger, ...props }: React.ButtonHTMLAttributes<HTMLButtonElement> & { danger?: boolean }) {
  return (
    <button
      {...props}
      className={`h-8 cursor-pointer rounded-md border border-line px-2.5 text-xs font-semibold hover:bg-sunken disabled:opacity-50 ${
        danger ? "text-danger" : ""
      }`}
    />
  );
}

function EventStatsPanel({ ev, onClose }: { ev: EventItem; onClose: () => void }) {
  const stats = useApi<EventStats>(`/api/events/${ev.id}/stats`);
  const s = stats.data;
  return (
    <section aria-label={`Statistics for ${ev.title}`} className="rise space-y-4 rounded-lg border border-line bg-surface p-5">
      <div className="flex items-center justify-between gap-3">
        <h3 className="font-display text-xl font-bold">{ev.title}</h3>
        <Button variant="ghost" onClick={onClose}>
          Close
        </Button>
      </div>
      <ErrorBox error={stats.error} />
      {!s ? (
        <Skeleton className="h-24" />
      ) : (
        <>
          <div className="grid gap-3 sm:grid-cols-4">
            <Kpi label="Tickets sold" value={s.ticketsSold} />
            <Kpi label="Revenue" value={money(s.revenue, ev.currency)} />
            <Kpi label="Orders" value={s.ordersCount} />
            <Kpi label="Rating" value={s.averageRating != null ? `${s.averageRating} (${s.reviewCount})` : "None"} />
          </div>
          <ul className="space-y-3">
            {s.ticketTypes.map((t) => (
              <li key={t.id} className="text-sm">
                <div className="mb-1 flex justify-between">
                  <span className="font-medium">{t.name}</span>
                  <span className="tabular text-muted">
                    {t.sold} / {t.total} ({t.sellThroughPercent}%)
                  </span>
                </div>
                <div className="h-2 overflow-hidden rounded-full bg-sunken">
                  <div className="h-full rounded-full bg-accent" style={{ width: `${Math.min(100, t.sellThroughPercent)}%` }} />
                </div>
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

function VenueForm({ onCreated }: { onCreated: () => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const [created, setCreated] = useState<Venue | null>(null);
  const err = (f: string) => error?.details?.[f];

  async function onSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = Object.fromEntries(new FormData(form)) as Record<string, string>;
    setBusy(true);
    setError(null);
    setCreated(null);
    try {
      // No coordinates sent: the backend geocodes the address with Nominatim.
      const v = await api<Venue>("/api/venues", {
        method: "POST",
        body: { name: f.name, address: f.address, city: f.city, country: f.country, capacity: f.capacity || null },
      });
      setCreated(v);
      form.reset();
      onCreated();
    } catch (e) {
      setError(toApiError(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-labelledby="venue" className="grid items-start gap-6 lg:grid-cols-[1fr_340px]">
      <form onSubmit={onSubmit} noValidate className="grid gap-4 rounded-lg border border-line bg-surface p-5 sm:grid-cols-2">
        <h2 id="venue" className="font-display text-2xl font-bold sm:col-span-2">
          New venue
        </h2>
        <Field label="Name" error={err("name")}>
          <input name="name" aria-invalid={!!err("name")} className={inputClass} />
        </Field>
        <Field label="Capacity (optional)" error={err("capacity")}>
          <input name="capacity" type="number" min="1" className={inputClass} />
        </Field>
        <div className="sm:col-span-2">
          <Field label="Street address" error={err("address")}>
            <input name="address" placeholder="e.g. Piazza Bra 1" aria-invalid={!!err("address")} className={inputClass} />
          </Field>
        </div>
        <Field label="City" error={err("city")}>
          <input name="city" aria-invalid={!!err("city")} className={inputClass} />
        </Field>
        <Field label="Country" error={err("country")}>
          <input name="country" defaultValue="Italy" aria-invalid={!!err("country")} className={inputClass} />
        </Field>
        <div className="space-y-3 sm:col-span-2">
          <ErrorBox error={error} />
          <Button type="submit" disabled={busy}>
            {busy ? "Saving and geocoding…" : "Create venue"}
          </Button>
        </div>
      </form>
      <div className="rounded-lg border border-dashed border-line p-5 text-sm">
        <h3 className="font-display mb-2 text-lg font-bold">Geocoding result</h3>
        {created ? (
          created.latitude != null ? (
            <Notice>
              {created.name} saved at{" "}
              <a
                className="font-semibold underline"
                target="_blank"
                rel="noreferrer"
                href={`https://www.openstreetmap.org/?mlat=${created.latitude}&mlon=${created.longitude}#map=16/${created.latitude}/${created.longitude}`}
              >
                {created.latitude.toFixed(5)}, {created.longitude?.toFixed(5)}
              </a>
            </Notice>
          ) : (
            <p className="text-muted">{created.name} saved without coordinates: the address was not found or the geocoder was unavailable.</p>
          )
        ) : (
          <p className="text-muted">The backend looks the address up on OpenStreetMap (Nominatim) and stores the coordinates it finds.</p>
        )}
      </div>
    </section>
  );
}
