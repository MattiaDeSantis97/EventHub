"use client";

// Create / edit an event (POST or PUT /api/events) and its ticket types
// (POST /api/events/{id}/ticket-types, PUT and DELETE /api/ticket-types/{id}).
import { useState } from "react";
import { api, ApiError, toApiError } from "@/lib/api";
import { toLocalInput } from "@/lib/format";
import type { Category, EventItem, EventType, Venue } from "@/lib/types";
import { Button, ErrorBox, Field, inputClass } from "./ui";

type TicketRow = { id?: number; name: string; price: string; quantityTotal: string; sold: number };

export function EventForm({
  initial,
  venues,
  categories,
  onDone,
  onCancel,
}: {
  initial?: EventItem;
  venues: Venue[];
  categories: Category[];
  onDone: () => void;
  onCancel: () => void;
}) {
  const [type, setType] = useState<EventType>(initial?.type ?? "CONCERT");
  const [rows, setRows] = useState<TicketRow[]>(
    initial?.ticketTypes.map((t) => ({
      id: t.id,
      name: t.name,
      price: String(t.price),
      quantityTotal: String(t.quantityTotal),
      sold: t.quantitySold,
    })) ?? [{ name: "Standard", price: "", quantityTotal: "100", sold: 0 }],
  );
  const [removed, setRemoved] = useState<number[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const err = (f: string) => error?.details?.[f];

  const setRow = (i: number, patch: Partial<TicketRow>) => setRows(rows.map((r, j) => (j === i ? { ...r, ...patch } : r)));

  async function onSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const text = (k: string) => (String(f.get(k) ?? "").trim() || null);
    // datetime-local is local time without zone; toISOString converts it to a UTC instant for the API.
    const instant = (k: string) => (text(k) ? new Date(text(k)!).toISOString() : null);
    const body = {
      type,
      title: text("title"),
      description: text("description"),
      startAt: instant("startAt"),
      endAt: instant("endAt"),
      basePrice: text("basePrice"),
      currency: text("currency"),
      venueId: text("venueId"),
      categoryId: text("categoryId"),
      artist: text("artist"),
      genre: text("genre"),
      speakers: text("speakers"),
      agenda: text("agenda"),
    };

    setBusy(true);
    setError(null);
    try {
      const saved = initial
        ? await api<EventItem>(`/api/events/${initial.id}`, { method: "PUT", body })
        : await api<EventItem>("/api/events", { method: "POST", body });

      // Then sync the ticket types one by one (each is its own REST resource).
      for (const id of removed) await api(`/api/ticket-types/${id}`, { method: "DELETE" });
      for (const r of rows) {
        const tt = { name: r.name, price: r.price, quantityTotal: r.quantityTotal };
        try {
          if (r.id) await api(`/api/ticket-types/${r.id}`, { method: "PUT", body: tt });
          else await api(`/api/events/${saved.id}/ticket-types`, { method: "POST", body: tt });
        } catch (e) {
          const ae = toApiError(e);
          const fields = ae.details ? `: ${Object.entries(ae.details).map(([k, v]) => `${k} ${v}`).join(", ")}` : "";
          throw new ApiError(ae.status, `Event saved, but ticket type "${r.name || "unnamed"}" failed. ${ae.message}${fields}`);
        }
      }
      onDone();
    } catch (e) {
      setError(toApiError(e));
      setBusy(false);
    }
  }

  return (
    <form onSubmit={onSubmit} noValidate className="space-y-6 rounded-lg border border-line bg-surface p-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="font-display text-2xl font-bold">{initial ? `Edit "${initial.title}"` : "New event"}</h2>
        {/* The type picks the subclass (Concert or Conference). It cannot change after creation. */}
        <div role="radiogroup" aria-label="Event type" className="inline-flex rounded-md border border-line p-0.5">
          {(["CONCERT", "CONFERENCE"] as const).map((t) => (
            <button
              key={t}
              type="button"
              role="radio"
              aria-checked={type === t}
              disabled={!!initial && initial.type !== t}
              onClick={() => setType(t)}
              className={`h-8 cursor-pointer rounded px-3 text-sm font-semibold disabled:cursor-not-allowed disabled:opacity-40 ${
                type === t ? "bg-ink text-bg" : "text-muted"
              }`}
            >
              {t === "CONCERT" ? "Concert" : "Conference"}
            </button>
          ))}
        </div>
      </div>

      <div className="grid gap-4 sm:grid-cols-2">
        <div className="sm:col-span-2">
          <Field label="Title" error={err("title")}>
            <input name="title" defaultValue={initial?.title} aria-invalid={!!err("title")} className={inputClass} />
          </Field>
        </div>
        <div className="sm:col-span-2">
          <Field label="Description" error={err("description")}>
            <textarea name="description" rows={3} defaultValue={initial?.description ?? ""} className={`${inputClass} h-auto py-2`} />
          </Field>
        </div>
        <Field label="Starts" error={err("startAt")}>
          <input name="startAt" type="datetime-local" defaultValue={initial && toLocalInput(initial.startAt)} aria-invalid={!!err("startAt")} className={inputClass} />
        </Field>
        <Field label="Ends" error={err("endAt") ?? err("endAfterStart")}>
          <input name="endAt" type="datetime-local" defaultValue={initial && toLocalInput(initial.endAt)} aria-invalid={!!(err("endAt") ?? err("endAfterStart"))} className={inputClass} />
        </Field>
        <Field label="Base price" error={err("basePrice")}>
          <input name="basePrice" type="number" min="0" step="0.01" defaultValue={initial?.basePrice} aria-invalid={!!err("basePrice")} className={inputClass} />
        </Field>
        <Field label="Currency" error={err("currency")}>
          <input name="currency" defaultValue={initial?.currency ?? "EUR"} maxLength={3} className={`${inputClass} uppercase`} />
        </Field>
        <Field label="Venue" error={err("venueId")}>
          <select name="venueId" defaultValue={initial?.venue.id ?? ""} aria-invalid={!!err("venueId")} className={inputClass}>
            <option value="">Choose a venue</option>
            {venues.map((v) => (
              <option key={v.id} value={v.id}>
                {v.name}, {v.city}
              </option>
            ))}
          </select>
        </Field>
        <Field label="Category" error={err("categoryId")}>
          <select name="categoryId" defaultValue={initial?.category.id ?? ""} aria-invalid={!!err("categoryId")} className={inputClass}>
            <option value="">Choose a category</option>
            {categories.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </select>
        </Field>

        {type === "CONCERT" ? (
          <>
            <Field label="Artist" error={err("artist") ?? err("artistGiven")}>
              <input name="artist" defaultValue={initial?.artist ?? ""} aria-invalid={!!(err("artist") ?? err("artistGiven"))} className={inputClass} />
            </Field>
            <Field label="Genre" error={err("genre")}>
              <input name="genre" defaultValue={initial?.genre ?? ""} className={inputClass} />
            </Field>
          </>
        ) : (
          <>
            <div className="sm:col-span-2">
              <Field label="Speakers" error={err("speakers")}>
                <input name="speakers" defaultValue={initial?.speakers ?? ""} className={inputClass} />
              </Field>
            </div>
            <div className="sm:col-span-2">
              <Field label="Agenda" error={err("agenda")}>
                <textarea name="agenda" rows={4} defaultValue={initial?.agenda ?? ""} className={`${inputClass} h-auto py-2`} />
              </Field>
            </div>
          </>
        )}
      </div>

      <fieldset className="space-y-3">
        <legend className="font-display mb-2 text-lg font-bold">Ticket types</legend>
        {rows.map((r, i) => (
          <div key={r.id ?? `new-${i}`} className="grid grid-cols-2 items-end gap-3 sm:grid-cols-[2fr_1fr_1fr_auto]">
            <Field label="Name">
              <input value={r.name} onChange={(e) => setRow(i, { name: e.target.value })} className={inputClass} />
            </Field>
            <Field label="Price">
              <input type="number" min="0" step="0.01" value={r.price} onChange={(e) => setRow(i, { price: e.target.value })} className={inputClass} />
            </Field>
            <Field label={r.sold ? `Quantity (${r.sold} sold)` : "Quantity"}>
              <input type="number" min="1" value={r.quantityTotal} onChange={(e) => setRow(i, { quantityTotal: e.target.value })} className={inputClass} />
            </Field>
            <Button
              type="button"
              variant="ghost"
              onClick={() => {
                if (r.id) setRemoved([...removed, r.id]);
                setRows(rows.filter((_, j) => j !== i));
              }}
            >
              Remove
            </Button>
          </div>
        ))}
        <Button type="button" variant="ghost" onClick={() => setRows([...rows, { name: "", price: "", quantityTotal: "50", sold: 0 }])}>
          Add ticket type
        </Button>
      </fieldset>

      <ErrorBox error={error} />
      <div className="flex gap-3">
        <Button type="submit" disabled={busy}>
          {busy ? "Saving…" : initial ? "Save event" : "Create draft"}
        </Button>
        <Button type="button" variant="ghost" onClick={onCancel}>
          Close
        </Button>
      </div>
    </form>
  );
}
