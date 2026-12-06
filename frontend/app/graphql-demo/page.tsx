"use client";

// GraphQL showcase: POST /graphql with { query }. GraphQL answers 200 even on failure and puts the
// problems in errors[] (with extensions.classification), so both data and errors are shown.
import { useState } from "react";
import { Button, ErrorBox } from "@/components/ui";
import { api, ApiError, toApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { money, shortDate } from "@/lib/format";

const PRESETS = [
  {
    name: "Events",
    note: "Public. Event is an interface: inline fragments read the Concert or Conference fields.",
    query: `{
  events(filter: { onlyAvailable: true }, page: 0, size: 5, sortBy: START_AT, direction: ASC) {
    totalElements
    content {
      __typename
      id
      title
      startAt
      basePrice
      currency
      venue { name city }
      ... on Concert { artist genre }
      ... on Conference { speakers }
    }
  }
}`,
  },
  {
    name: "Category stats",
    note: "Public. Same numbers as GET /api/stats/categories.",
    query: `{
  categoryStats {
    name
    publishedEvents
    averageBasePrice
  }
}`,
  },
  {
    name: "My orders",
    note: "Needs login: the Bearer token is sent, otherwise the answer has an UNAUTHORIZED error.",
    query: `{
  myOrders(page: 0, size: 5) {
    totalElements
    content {
      id
      status
      total
      currency
      createdAt
      tickets { code eventTitle ticketTypeName }
    }
  }
}`,
  },
];

type GqlResult = {
  data?: Record<string, unknown> | null;
  errors?: { message: string; extensions?: { classification?: string } }[];
};

export default function GraphqlDemoPage() {
  const { token } = useAuth();
  const [preset, setPreset] = useState(0);
  const [queryText, setQueryText] = useState(PRESETS[0].query);
  const [result, setResult] = useState<GqlResult | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);

  async function run() {
    setBusy(true);
    setError(null);
    try {
      setResult(await api<GqlResult>("/graphql", { method: "POST", body: { query: queryText } }));
    } catch (e) {
      setError(toApiError(e)); // only for HTTP-level problems (e.g. backend down or malformed JSON)
      setResult(null);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-6">
      <header>
        <h1 className="font-display text-4xl font-extrabold tracking-tight sm:text-5xl">GraphQL</h1>
        <p className="mt-2 max-w-[60ch] text-muted">
          The same services as the REST API, behind one POST /graphql endpoint. Pick a query, edit it if you like, and run it.
        </p>
      </header>

      <div className="flex flex-wrap gap-2" role="group" aria-label="Prepared queries">
        {PRESETS.map((p, i) => (
          <button
            key={p.name}
            type="button"
            aria-pressed={preset === i}
            onClick={() => {
              setPreset(i);
              setQueryText(p.query);
              setResult(null);
            }}
            className={`h-9 cursor-pointer rounded-full border px-4 text-sm font-medium ${
              preset === i ? "border-ink bg-ink text-bg" : "border-line bg-surface hover:border-ink/40"
            }`}
          >
            {p.name}
          </button>
        ))}
      </div>
      <p className="text-sm text-muted">
        {PRESETS[preset].note}
        {preset === 2 && !token && <span className="font-semibold text-ink"> You are not logged in right now.</span>}
      </p>

      <div className="grid gap-6 lg:grid-cols-2">
        <div className="min-w-0 space-y-3">
          <label htmlFor="gql" className="text-sm font-medium">
            Query
          </label>
          <textarea
            id="gql"
            value={queryText}
            onChange={(e) => setQueryText(e.target.value)}
            spellCheck={false}
            rows={20}
            className="block w-full rounded-lg border border-line bg-sunken p-4 font-mono text-xs leading-relaxed text-ink focus:border-accent focus:outline-none"
          />
          <Button onClick={run} disabled={busy || !queryText.trim()}>
            {busy ? "Running…" : "Run query"}
          </Button>
          <ErrorBox error={error} />
        </div>

        <div className="min-w-0 space-y-3">
          <p className="text-sm font-medium">Raw JSON response</p>
          <pre className="h-[27rem] overflow-auto rounded-lg border border-line bg-sunken p-4 font-mono text-xs leading-relaxed">
            {result ? JSON.stringify(result, null, 2) : "Run a query to see the response."}
          </pre>
        </div>
      </div>

      {result && <Summary result={result} />}
    </div>
  );
}

/** Readable view of the three prepared queries. Custom queries only get the raw JSON. */
function Summary({ result }: { result: GqlResult }) {
  const d = result.data ?? {};
  type Ev = { __typename: string; id: string; title: string; startAt: string; basePrice: number; currency: string; venue?: { city: string }; artist?: string; speakers?: string };
  type Stat = { name: string; publishedEvents: number; averageBasePrice: number };
  type Ord = { id: string; status: string; total: number; currency: string; createdAt: string; tickets?: unknown[] };
  const events = (d.events as { content?: Ev[] } | undefined)?.content;
  const stats = d.categoryStats as Stat[] | undefined;
  const orders = (d.myOrders as { content?: Ord[] } | undefined)?.content;

  return (
    <section aria-label="Summary" className="rise rounded-lg border border-line bg-surface p-5">
      <h2 className="font-display mb-4 text-xl font-bold">Summary</h2>
      {result.errors?.map((e, i) => (
        <p key={i} role="alert" className="mb-2 text-sm">
          <span className="font-semibold text-danger">{e.extensions?.classification ?? "ERROR"}</span> {e.message}
        </p>
      ))}
      {events && (
        <ul className="divide-y divide-line text-sm">
          {events.map((e) => (
            <li key={e.id} className="flex flex-wrap items-baseline justify-between gap-2 py-2.5">
              <span>
                <span className="font-semibold">{e.title}</span>{" "}
                <span className="text-muted">
                  {e.__typename}: {e.artist ?? e.speakers ?? "no details"}
                </span>
              </span>
              <span className="tabular text-muted">
                {shortDate(e.startAt)}, {e.venue?.city}, {money(e.basePrice, e.currency)}
              </span>
            </li>
          ))}
        </ul>
      )}
      {stats && (
        <ul className="divide-y divide-line text-sm">
          {stats.map((s) => (
            <li key={s.name} className="flex justify-between gap-2 py-2.5">
              <span className="font-semibold">{s.name}</span>
              <span className="tabular text-muted">
                {s.publishedEvents} published, average {money(s.averageBasePrice, "EUR")}
              </span>
            </li>
          ))}
        </ul>
      )}
      {orders && (
        <ul className="divide-y divide-line text-sm">
          {orders.length === 0 && <li className="py-2.5 text-muted">No orders for this account.</li>}
          {orders.map((o) => (
            <li key={o.id} className="flex justify-between gap-2 py-2.5">
              <span className="font-semibold">
                Order #{o.id} ({o.status})
              </span>
              <span className="tabular text-muted">
                {o.tickets?.length ?? 0} tickets, {money(o.total, o.currency)}, {shortDate(o.createdAt)}
              </span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
