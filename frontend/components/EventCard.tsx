import Link from "next/link";
import { money } from "@/lib/format";
import type { EventItem } from "@/lib/types";
import { EventArt } from "./EventArt";

export function EventCard({ event, currency }: { event: EventItem; currency?: string }) {
  const left = event.ticketTypes.reduce((n, t) => n + t.quantityTotal - t.quantitySold, 0);
  const href = `/events/${event.id}${currency ? `?currency=${currency}` : ""}`;
  const subtitle = event.type === "CONCERT" ? event.artist : event.speakers;

  return (
    <Link
      href={href}
      className="group flex flex-col overflow-hidden rounded-lg border border-line bg-surface transition-[border-color,transform] duration-200 hover:-translate-y-0.5 hover:border-ink/30 motion-reduce:hover:translate-y-0"
    >
      <EventArt id={event.id} categoryId={event.category.id} startAt={event.startAt} className="aspect-[16/9]" />
      <div className="stub flex flex-1 flex-col gap-3 p-4">
        <div className="text-xs font-medium text-muted">
          {event.category.name} · {event.type === "CONCERT" ? "Concert" : "Conference"}
        </div>
        <div>
          <h3 className="font-display text-lg leading-snug font-bold text-balance group-hover:underline">{event.title}</h3>
          {subtitle && <p className="mt-0.5 line-clamp-1 text-sm text-muted">{subtitle}</p>}
        </div>
        <p className="text-sm">
          {event.venue.name}, {event.venue.city}
        </p>
        <div className="mt-auto flex items-end justify-between gap-2 pt-1">
          <div className="tabular">
            <span className="text-xs text-muted">from </span>
            <span className="font-semibold">{money(event.basePrice, event.currency)}</span>
            {event.convertedPrice && (
              <span className="block text-xs text-accent-ink">
                ≈ {money(event.convertedPrice.amount, event.convertedPrice.currency)}
              </span>
            )}
          </div>
          <span className={`text-xs font-semibold ${left === 0 ? "text-danger" : "text-muted"}`}>
            {left === 0 ? "Sold out" : `${left} left`}
          </span>
        </div>
      </div>
    </Link>
  );
}
