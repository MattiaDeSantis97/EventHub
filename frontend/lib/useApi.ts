"use client";

import { useEffect, useState } from "react";
import { api, ApiError, toApiError } from "./api";

/**
 * Loads JSON from a GET endpoint. path = null means "do not load yet" (e.g. waiting for login).
 * The previous data stays visible while a new page/filter loads, so the layout does not jump.
 */
export function useApi<T>(path: string | null) {
  const [version, setVersion] = useState(0);
  const key = path === null ? null : `${path}#${version}`;
  const [result, setResult] = useState<{ key: string | null; data?: T; error?: ApiError }>({ key: null });

  useEffect(() => {
    if (path === null) return;
    let alive = true; // ignore answers that arrive after the path changed
    api<T>(path).then(
      (data) => alive && setResult({ key, data }),
      (e) => alive && setResult((r) => ({ key, data: r.data, error: toApiError(e) })),
    );
    return () => {
      alive = false;
    };
  }, [path, key]);

  const current = result.key === key;
  return {
    data: result.data,
    error: current ? result.error : undefined,
    loading: key !== null && !current,
    reload: () => setVersion((v) => v + 1),
  };
}
