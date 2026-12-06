"use client";

// Profile: PUT /api/users/me, PUT /api/users/me/password, POST/DELETE /api/users/me/image.
import { useState } from "react";
import { Avatar } from "@/components/Avatar";
import { Badge, Button, ErrorBox, Field, inputClass, Notice, PageTitle, RequireRole } from "@/components/ui";
import { api, ApiError, toApiError } from "@/lib/api";
import { decodeJwt, useAuth } from "@/lib/auth";
import type { User } from "@/lib/types";

const MAX_BYTES = 2 * 1024 * 1024;
const TYPES = ["image/jpeg", "image/png", "image/webp"];

export default function ProfilePage() {
  return (
    <RequireRole>
      <PageTitle title="Profile" />
      <ProfileContent />
    </RequireRole>
  );
}

function ProfileContent() {
  const { user, token, refreshUser } = useAuth();
  if (!user) return null;
  const payload = token ? decodeJwt(token) : null;

  return (
    <div className="grid items-start gap-8 lg:grid-cols-[320px_1fr]">
      <div className="space-y-6">
        <ImageCard user={user} onChanged={refreshUser} />
        <section className="rounded-lg border border-line bg-surface p-5 text-sm">
          <h2 className="font-display mb-3 text-lg font-bold">Account</h2>
          <p className="break-all">{user.email}</p>
          <div className="mt-3 flex flex-wrap gap-2">
            {user.roles.map((r) => (
              <Badge key={r}>{r}</Badge>
            ))}
          </div>
          <h3 className="mt-5 mb-1 text-xs font-semibold text-muted">Token payload (decoded in the browser, display only)</h3>
          <pre className="overflow-x-auto rounded-md bg-sunken p-3 font-mono text-xs">{JSON.stringify(payload, null, 2)}</pre>
        </section>
      </div>
      <div className="space-y-8">
        <ProfileForm user={user} onSaved={refreshUser} />
        <PasswordForm />
      </div>
    </div>
  );
}

function ImageCard({ user, onChanged }: { user: User; onChanged: () => Promise<void> }) {
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<string | null>(null);
  const [version, setVersion] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);

  // Local preview: an object URL for the chosen file (the previous one is freed).
  function choose(f: File | null) {
    if (preview) URL.revokeObjectURL(preview);
    setFile(f);
    setPreview(f ? URL.createObjectURL(f) : null);
  }

  // Client-side warning only. The file is still sent, so the backend's 413/415 answer can be seen.
  const warning =
    file && !TYPES.includes(file.type)
      ? "This is not a JPEG, PNG or WEBP file: the server will refuse it."
      : file && file.size > MAX_BYTES
        ? "This file is larger than 2 MB: the server will refuse it."
        : undefined;

  async function run(action: () => Promise<unknown>) {
    setBusy(true);
    setError(null);
    try {
      await action();
      choose(null);
      setVersion((v) => v + 1);
      await onChanged();
    } catch (e) {
      setError(toApiError(e));
    } finally {
      setBusy(false);
    }
  }

  const upload = () => {
    const form = new FormData();
    form.append("file", file!);
    return run(() => api("/api/users/me/image", { method: "POST", form }));
  };

  return (
    <section className="rounded-lg border border-line bg-surface p-5">
      <h2 className="font-display mb-4 text-lg font-bold">Profile image</h2>
      <div className="flex items-center gap-4">
        {preview ? (
          // eslint-disable-next-line @next/next/no-img-element -- local preview from an object URL
          <img src={preview} alt="Preview of the new image" className="size-24 rounded-full object-cover" />
        ) : (
          <Avatar imageUrl={user.profileImageUrl} name={user.firstName} size={96} version={version} />
        )}
        <p className="text-xs text-muted">JPEG, PNG or WEBP, up to 2 MB. The server checks the real file type.</p>
      </div>
      <input
        key={version} // new input after each upload, so the old file name disappears
        type="file"
        accept="image/jpeg,image/png,image/webp"
        aria-label="Choose an image"
        onChange={(e) => choose(e.target.files?.[0] ?? null)}
        className="mt-4 block w-full text-sm file:mr-3 file:h-9 file:cursor-pointer file:rounded-md file:border file:border-line file:bg-sunken file:px-3 file:text-sm file:font-medium file:text-ink"
      />
      {warning && <p className="mt-2 text-xs text-warn">{warning}</p>}
      <div className="mt-4 flex flex-wrap gap-2">
        <Button disabled={!file || busy} onClick={upload}>
          {busy ? "Working…" : "Upload"}
        </Button>
        {user.profileImageUrl && (
          <Button variant="danger" disabled={busy} onClick={() => run(() => api("/api/users/me/image", { method: "DELETE" }))}>
            Remove image
          </Button>
        )}
      </div>
      <div className="mt-3">
        <ErrorBox error={error} />
      </div>
    </section>
  );
}

function ProfileForm({ user, onSaved }: { user: User; onSaved: () => Promise<void> }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const [saved, setSaved] = useState(false);
  const err = (f: string) => error?.details?.[f];

  async function onSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = Object.fromEntries(new FormData(e.currentTarget)) as Record<string, string>;
    // PUT replaces the whole profile: empty optional fields become null on the server.
    const body = Object.fromEntries(Object.entries(f).map(([k, v]) => [k, v === "" ? null : v]));
    setBusy(true);
    setError(null);
    setSaved(false);
    try {
      await api("/api/users/me", { method: "PUT", body });
      await onSaved();
      setSaved(true);
    } catch (err) {
      setError(toApiError(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4 rounded-lg border border-line bg-surface p-5 sm:grid-cols-2">
      <h2 className="font-display text-lg font-bold sm:col-span-2">Personal details</h2>
      <Field label="First name" error={err("firstName")}>
        <input name="firstName" defaultValue={user.firstName} aria-invalid={!!err("firstName")} className={inputClass} />
      </Field>
      <Field label="Last name" error={err("lastName")}>
        <input name="lastName" defaultValue={user.lastName} aria-invalid={!!err("lastName")} className={inputClass} />
      </Field>
      <Field label="Phone" error={err("phone")}>
        <input name="phone" type="tel" defaultValue={user.phone ?? ""} className={inputClass} />
      </Field>
      <Field label="Birth date" error={err("birthDate")}>
        <input name="birthDate" type="date" defaultValue={user.birthDate ?? ""} aria-invalid={!!err("birthDate")} className={inputClass} />
      </Field>
      <Field label="City" error={err("city")}>
        <input name="city" defaultValue={user.city ?? ""} className={inputClass} />
      </Field>
      <div className="sm:col-span-2">
        <Field label="Bio" error={err("bio")}>
          <textarea name="bio" rows={3} defaultValue={user.bio ?? ""} className={`${inputClass} h-auto py-2`} />
        </Field>
      </div>
      <div className="space-y-3 sm:col-span-2">
        <ErrorBox error={error} />
        {saved && <Notice>Profile saved.</Notice>}
        <Button type="submit" disabled={busy}>
          {busy ? "Saving…" : "Save changes"}
        </Button>
      </div>
    </form>
  );
}

function PasswordForm() {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const [done, setDone] = useState(false);

  async function onSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = new FormData(form);
    setBusy(true);
    setError(null);
    setDone(false);
    try {
      await api("/api/users/me/password", {
        method: "PUT",
        body: { currentPassword: f.get("currentPassword"), newPassword: f.get("newPassword") },
      });
      form.reset();
      setDone(true);
    } catch (err) {
      setError(toApiError(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4 rounded-lg border border-line bg-surface p-5 sm:grid-cols-2">
      <h2 className="font-display text-lg font-bold sm:col-span-2">Change password</h2>
      <Field label="Current password" error={error?.details?.currentPassword}>
        <input name="currentPassword" type="password" autoComplete="current-password" className={inputClass} />
      </Field>
      <Field label="New password" error={error?.details?.newPassword} hint="8 to 72 characters, a letter and a digit.">
        <input name="newPassword" type="password" autoComplete="new-password" className={inputClass} />
      </Field>
      <div className="space-y-3 sm:col-span-2">
        <ErrorBox error={error} />
        {done && <Notice>Password changed.</Notice>}
        <Button type="submit" disabled={busy}>
          {busy ? "Saving…" : "Change password"}
        </Button>
      </div>
    </form>
  );
}
