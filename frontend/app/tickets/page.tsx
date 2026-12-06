"use client";

// My orders (GET /api/orders/mine) and my tickets (GET /api/tickets/mine). Cancel = POST /api/orders/{id}/cancel.
import Link from "next/link";
import { useState } from "react";
import { Badge, Button, Empty, ErrorBox, PageTitle, Pager, RequireRole, Skeleton } from "@/components/ui";
import { api, ApiError, toApiError } from "@/lib/api";
import { dateTime, money, shortDate } from "@/lib/format";
import type { Order, Page, Ticket } from "@/lib/types";
import { useApi } from "@/lib/useApi";

export default function TicketsPage() {
  return (
    <RequireRole>
      <PageTitle title="My tickets">Orders can be cancelled until 24 hours before the event. Tickets then go back on sale.</PageTitle>
      <div className="grid items-start gap-10 lg:grid-cols-[1fr_360px]">
        <Orders />
        <TicketList />
      </div>
    </RequireRole>
  );
}

function Orders() {
  const [page, setPage] = useState(0);
  const orders = useApi<Page<Order>>(`/api/orders/mine?size=10&page=${page}`);
  const [busyId, setBusyId] = useState<number | null>(null);
  const [error, setError] = useState<{ id: number; err: ApiError } | null>(null);

  async function cancel(o: Order) {
    if (!window.confirm(`Cancel order #${o.id}? All ${o.tickets.length} tickets in it will be released.`)) return;
    setBusyId(o.id);
    setError(null);
    try {
      await api(`/api/orders/${o.id}/cancel`, { method: "POST" });
      orders.reload();
    } catch (e) {
      setError({ id: o.id, err: toApiError(e) }); // e.g. 409 when the event is less than 24 h away
    } finally {
      setBusyId(null);
    }
  }

  return (
    <section aria-labelledby="orders">
      <h2 id="orders" className="font-display mb-4 text-2xl font-bold">
        Orders
      </h2>
      <ErrorBox error={orders.error} />
      {!orders.data ? (
        <Skeleton className="h-48" />
      ) : orders.data.content.length === 0 ? (
        <Empty title="No orders yet">
          Pick an event on{" "}
          <Link href="/" className="font-medium text-ink underline">
            Discover
          </Link>{" "}
          and your tickets will show up here.
        </Empty>
      ) : (
        <ul className="space-y-5">
          {orders.data.content.map((o) => (
            <li key={o.id} className="rise overflow-hidden rounded-lg border border-line bg-surface">
              <div className="flex flex-wrap items-center justify-between gap-3 p-4">
                <div>
                  <p className="font-display text-lg font-bold">Order #{o.id}</p>
                  <p className="text-xs text-muted">{dateTime(o.createdAt)}</p>
                </div>
                <div className="flex items-center gap-3">
                  <span className="font-semibold tabular">{money(o.total, o.currency)}</span>
                  <Badge>{o.status}</Badge>
                </div>
              </div>
              <ul className="stub divide-y divide-line">
                {o.tickets.map((t) => (
                  <li key={t.id} className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 px-4 py-3 text-sm">
                    <Link href={`/events/${t.eventId}`} className="font-medium hover:underline">
                      {t.eventTitle}
                    </Link>
                    <span className="text-muted">
                      {t.ticketTypeName}, {shortDate(t.eventStartAt)}
                    </span>
                    <code className="w-full truncate font-mono text-xs text-muted">{t.code}</code>
                  </li>
                ))}
              </ul>
              {o.status === "PAID" && (
                <div className="space-y-3 border-t border-line p-4">
                  <Button variant="danger" disabled={busyId === o.id} onClick={() => cancel(o)}>
                    {busyId === o.id ? "Cancelling…" : "Cancel order"}
                  </Button>
                  {error?.id === o.id && (
                    <ErrorBox
                      error={error.err}
                      hint={error.err.status === 409 ? "Too late to cancel: the 24 hour window before the event has closed." : undefined}
                    />
                  )}
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      {orders.data && <Pager page={page} totalPages={orders.data.page.totalPages} onPage={setPage} />}
    </section>
  );
}

function TicketList() {
  const tickets = useApi<Page<Ticket>>("/api/tickets/mine?size=50");
  return (
    <section aria-labelledby="all-tickets" className="rounded-lg border border-line bg-surface p-4">
      <h2 id="all-tickets" className="font-display mb-3 text-lg font-bold">
        All tickets{tickets.data ? ` (${tickets.data.page.totalElements})` : ""}
      </h2>
      <ErrorBox error={tickets.error} />
      {!tickets.data ? (
        <Skeleton className="h-32" />
      ) : tickets.data.content.length === 0 ? (
        <p className="text-sm text-muted">No tickets yet.</p>
      ) : (
        <ul className="divide-y divide-line text-sm">
          {tickets.data.content.map((t) => (
            <li key={t.id} className="flex items-center justify-between gap-3 py-2.5">
              <span className="min-w-0">
                <span className="block truncate font-medium">{t.eventTitle}</span>
                <span className="text-xs text-muted">
                  {t.ticketTypeName} · {t.holderName}
                </span>
              </span>
              <Badge>{t.orderStatus}</Badge>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
