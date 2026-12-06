"use client";

// POST /api/auth/login -> { accessToken }. The token is saved and the user goes back to ?next=.
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useState } from "react";
import { Button, ErrorBox, Field, inputClass } from "@/components/ui";
import { api, ApiError, toApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";

/** Only same-site paths, so ?next= cannot send the user to another website. */
function safeNext(next: string | null) {
  return next && next.startsWith("/") && !next.startsWith("//") ? next : "/";
}

export default function LoginPage() {
  return (
    <Suspense>
      <LoginForm />
    </Suspense>
  );
}

function LoginForm() {
  const { login } = useAuth();
  const router = useRouter();
  const params = useSearchParams();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);

  async function onSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setBusy(true);
    setError(null);
    try {
      const res = await api<{ accessToken: string }>("/api/auth/login", {
        method: "POST",
        body: { email: f.get("email"), password: f.get("password") },
      });
      login(res.accessToken);
      router.replace(safeNext(params.get("next")));
    } catch (err) {
      setError(toApiError(err));
      setBusy(false);
    }
  }

  return (
    <div className="mx-auto max-w-sm">
      <h1 className="font-display text-4xl font-extrabold tracking-tight">Log in</h1>
      <p className="mt-2 mb-8 text-muted">Use the account you registered with.</p>
      <form onSubmit={onSubmit} className="space-y-4" noValidate>
        <Field label="Email" error={error?.details?.email}>
          <input name="email" type="email" autoComplete="email" required className={inputClass} />
        </Field>
        <Field label="Password" error={error?.details?.password}>
          <input name="password" type="password" autoComplete="current-password" required className={inputClass} />
        </Field>
        <ErrorBox error={error} />
        <Button type="submit" disabled={busy} className="w-full">
          {busy ? "Logging in…" : "Log in"}
        </Button>
      </form>
      <p className="mt-6 text-sm text-muted">
        No account yet?{" "}
        <Link href="/register" className="font-semibold text-ink underline">
          Register
        </Link>
      </p>
    </div>
  );
}
