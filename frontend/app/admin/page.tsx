"use client";

// Admin area (ADMIN). Backend: /api/admin/users, PUT /api/admin/users/{id}/roles,
// /api/admin/stats/top-organizers, /api/admin/stats/sales-by-month, /api/stats/categories.
import { useState } from "react";
import { BarChartCard } from "@/components/BarChartCard";
import { Button, ErrorBox, inputClass, PageTitle, Pager, RequireRole, Skeleton } from "@/components/ui";
import { api, ApiError, toApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { money } from "@/lib/format";
import type { CategoryStat, MonthSales, OrganizerRevenue, Page, Role, User } from "@/lib/types";
import { useApi } from "@/lib/useApi";

const ROLES: Role[] = ["USER", "ORGANIZER", "ADMIN"];

export default function AdminPage() {
  return (
    <RequireRole roles={["ADMIN"]}>
      <PageTitle title="Admin">Users and roles, plus platform-wide sales numbers.</PageTitle>
      <div className="space-y-12">
        <Users />
        <Stats />
      </div>
    </RequireRole>
  );
}

function Users() {
  const [page, setPage] = useState(0);
  const users = useApi<Page<User>>(`/api/admin/users?size=20&page=${page}`);
  return (
    <section aria-labelledby="users">
      <h2 id="users" className="font-display mb-4 text-2xl font-bold">
        Users{users.data ? ` (${users.data.page.totalElements})` : ""}
      </h2>
      <ErrorBox error={users.error} />
      {!users.data ? (
        <Skeleton className="h-64" />
      ) : (
        <div className="overflow-x-auto rounded-lg border border-line bg-surface">
          <table className="w-full min-w-[680px] text-left text-sm">
            <thead className="border-b border-line text-xs text-muted">
              <tr>
                <th className="px-4 py-3 font-semibold">User</th>
                <th className="px-4 py-3 font-semibold">Roles</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {users.data.content.map((u) => (
                <UserRow key={u.id} user={u} />
              ))}
            </tbody>
          </table>
        </div>
      )}
      {users.data && <Pager page={page} totalPages={users.data.page.totalPages} onPage={setPage} />}
    </section>
  );
}

function UserRow({ user }: { user: User }) {
  const { user: me, refreshUser } = useAuth();
  const [roles, setRoles] = useState<Role[]>(user.roles);
  const [saved, setSaved] = useState<Role[]>(user.roles);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const changed = roles.length !== saved.length || roles.some((r) => !saved.includes(r));

  async function save() {
    setBusy(true);
    setError(null);
    try {
      const updated = await api<User>(`/api/admin/users/${user.id}/roles`, { method: "PUT", body: { roles } });
      setRoles(updated.roles);
      setSaved(updated.roles);
      if (me?.id === user.id) await refreshUser(); // own roles changed: update the nav
    } catch (e) {
      setError(toApiError(e)); // 409 when an admin removes their own ADMIN role
    } finally {
      setBusy(false);
    }
  }

  return (
    <tr className="align-top">
      <td className="px-4 py-3">
        <p className="font-semibold">
          {user.firstName} {user.lastName}
          {me?.id === user.id && <span className="ml-2 text-xs font-normal text-muted">(you)</span>}
        </p>
        <p className="text-xs break-all text-muted">{user.email}</p>
      </td>
      <td className="px-4 py-3">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
          {ROLES.map((r) => (
            <label key={r} className="flex items-center gap-1.5">
              <input
                type="checkbox"
                className="size-4"
                checked={roles.includes(r)}
                onChange={(e) => setRoles(e.target.checked ? [...roles, r] : roles.filter((x) => x !== r))}
              />
              {r}
            </label>
          ))}
          <Button variant="ghost" className="h-8 px-3 text-xs" disabled={!changed || busy || roles.length === 0} onClick={save}>
            {busy ? "Saving…" : "Save roles"}
          </Button>
        </div>
        {error && (
          <div className="mt-2">
            <ErrorBox error={error} />
          </div>
        )}
      </td>
    </tr>
  );
}

function Stats() {
  const thisYear = new Date().getFullYear();
  const [year, setYear] = useState(thisYear);
  const months = useApi<MonthSales[]>(`/api/admin/stats/sales-by-month?year=${year}`);
  const top = useApi<OrganizerRevenue[]>("/api/admin/stats/top-organizers?limit=5");
  const cats = useApi<CategoryStat[]>("/api/stats/categories");

  return (
    <section aria-labelledby="platform" className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="platform" className="font-display text-2xl font-bold">
          Platform statistics
        </h2>
        <select value={year} onChange={(e) => setYear(Number(e.target.value))} aria-label="Year" className={`${inputClass} w-auto!`}>
          {[thisYear + 1, thisYear, thisYear - 1, thisYear - 2].map((y) => (
            <option key={y} value={y}>
              Sales in {y}
            </option>
          ))}
        </select>
      </div>

      <ErrorBox error={months.error} />
      {/* The backend always returns 12 rows, empty months included (generate_series). */}
      {months.data ? (
        <BarChartCard
          title={`Revenue by month, ${year}`}
          data={months.data.map((m) => ({ month: m.month.slice(5), revenue: Number(m.revenue) }))}
          xKey="month"
          yKey="revenue"
          format={(v) => money(v, "EUR")}
        />
      ) : (
        <Skeleton className="h-80" />
      )}

      <div className="grid items-start gap-6 lg:grid-cols-2">
        <div className="rounded-lg border border-line bg-surface p-5">
          <h3 className="font-display mb-3 text-lg font-bold">Top organizers by revenue</h3>
          <ErrorBox error={top.error} />
          {top.data?.length === 0 && <p className="text-sm text-muted">No sales yet.</p>}
          <ol className="divide-y divide-line text-sm">
            {top.data?.map((o, i) => (
              <li key={o.organizerId} className="flex items-center justify-between gap-3 py-2.5">
                <span>
                  <span className="mr-3 font-display font-bold text-accent-ink tabular">{i + 1}</span>
                  {o.firstName} {o.lastName}
                </span>
                <span className="text-right tabular">
                  {money(Number(o.revenue), "EUR")}
                  <span className="block text-xs text-muted">{o.ticketsSold} tickets</span>
                </span>
              </li>
            ))}
          </ol>
        </div>

        <div className="rounded-lg border border-line bg-surface p-5">
          <h3 className="font-display mb-3 text-lg font-bold">Categories</h3>
          <ErrorBox error={cats.error} />
          <table className="w-full text-left text-sm">
            <thead className="text-xs text-muted">
              <tr>
                <th className="py-2 font-semibold">Category</th>
                <th className="py-2 text-right font-semibold">Published</th>
                <th className="py-2 text-right font-semibold">Avg. base price</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {cats.data?.map((c) => (
                <tr key={c.categoryId}>
                  <td className="py-2.5">{c.name}</td>
                  <td className="py-2.5 text-right tabular">{c.publishedEvents}</td>
                  <td className="py-2.5 text-right tabular">{money(Number(c.averageBasePrice), "EUR")}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </section>
  );
}
