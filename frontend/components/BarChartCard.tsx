"use client";

// One bar chart used by the organizer and admin pages (recharts). Colours come from the CSS variables.
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";

export function BarChartCard({
  title,
  data,
  xKey,
  yKey,
  format = (v) => String(v),
}: {
  title: string;
  data: Record<string, string | number>[];
  xKey: string;
  yKey: string;
  format?: (v: number) => string;
}) {
  return (
    <figure className="rounded-lg border border-line bg-surface p-5">
      <figcaption className="font-display mb-4 text-lg font-bold">{title}</figcaption>
      {data.length === 0 ? (
        <p className="py-16 text-center text-sm text-muted">Nothing to chart yet.</p>
      ) : (
        // Fixed height: the chart never changes the page layout when it renders.
        <div className="h-64">
          <ResponsiveContainer width="100%" height="100%">
            <BarChart data={data} margin={{ top: 4, right: 4, left: 4, bottom: 4 }}>
              <CartesianGrid vertical={false} stroke="var(--line)" />
              <XAxis
                dataKey={xKey}
                tick={{ fill: "var(--muted)", fontSize: 12 }}
                tickLine={false}
                axisLine={{ stroke: "var(--line)" }}
                tickFormatter={(v: string) => (v.length > 14 ? `${v.slice(0, 13)}…` : v)}
              />
              <YAxis tick={{ fill: "var(--muted)", fontSize: 12 }} tickLine={false} axisLine={false} width={64} tickFormatter={(v: number) => format(v)} />
              <Tooltip
                cursor={{ fill: "var(--sunken)" }}
                formatter={(v) => format(Number(v))}
                contentStyle={{ background: "var(--surface)", border: "1px solid var(--line)", borderRadius: 6, color: "var(--ink)" }}
              />
              <Bar dataKey={yKey} fill="var(--accent)" radius={[4, 4, 0, 0]} maxBarSize={48} isAnimationActive={false} />
            </BarChart>
          </ResponsiveContainer>
        </div>
      )}
    </figure>
  );
}
