"use client";

// POST /api/auth/register (201), then log in with the same credentials.
// Validation happens on the server: field errors come back in error.details and appear under each field.
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { Button, ErrorBox, Field, inputClass } from "@/components/ui";
import { api, ApiError, toApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";

export default function RegisterPage() {
  const { login } = useAuth();
  const router = useRouter();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const err = (field: string) => error?.details?.[field];

  async function onSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = Object.fromEntries(new FormData(e.currentTarget)) as Record<string, string>;
    // Empty optional fields are sent as null, not "".
    const body = Object.fromEntries(Object.entries(f).map(([k, v]) => [k, v === "" ? null : v]));
    setBusy(true);
    setError(null);
    try {
      await api("/api/auth/register", { method: "POST", body });
      const res = await api<{ accessToken: string }>("/api/auth/login", {
        method: "POST",
        body: { email: f.email, password: f.password },
      });
      login(res.accessToken);
      router.replace("/");
    } catch (e) {
      setError(toApiError(e));
      setBusy(false);
    }
  }

  return (
    <div className="mx-auto max-w-xl">
      <h1 className="font-display text-4xl font-extrabold tracking-tight">Create an account</h1>
      <p className="mt-2 mb-8 text-muted">New accounts get the USER role. An admin can make you an organizer.</p>
      {/* noValidate: let the backend validate, so its messages are shown. */}
      <form onSubmit={onSubmit} noValidate className="grid gap-4 sm:grid-cols-2">
        <Field label="First name" error={err("firstName")}>
          <input name="firstName" autoComplete="given-name" aria-invalid={!!err("firstName")} className={inputClass} />
        </Field>
        <Field label="Last name" error={err("lastName")}>
          <input name="lastName" autoComplete="family-name" aria-invalid={!!err("lastName")} className={inputClass} />
        </Field>
        <div className="sm:col-span-2">
          <Field label="Email" error={err("email")}>
            <input name="email" type="email" autoComplete="email" aria-invalid={!!err("email")} className={inputClass} />
          </Field>
        </div>
        <div className="sm:col-span-2">
          <Field label="Password" error={err("password")} hint="8 to 72 characters, at least one letter and one digit.">
            <input name="password" type="password" autoComplete="new-password" aria-invalid={!!err("password")} className={inputClass} />
          </Field>
        </div>
        <Field label="City (optional)" error={err("city")}>
          <input name="city" autoComplete="address-level2" className={inputClass} />
        </Field>
        <Field label="Birth date (optional)" error={err("birthDate")}>
          <input name="birthDate" type="date" aria-invalid={!!err("birthDate")} className={inputClass} />
        </Field>
        <div className="space-y-4 sm:col-span-2">
          <ErrorBox error={error} />
          <Button type="submit" disabled={busy} className="w-full">
            {busy ? "Creating account…" : "Create account"}
          </Button>
        </div>
      </form>
      <p className="mt-6 text-sm text-muted">
        Already registered?{" "}
        <Link href="/login" className="font-semibold text-ink underline">
          Log in
        </Link>
      </p>
    </div>
  );
}
