"use client";

import { useEffect, useState } from "react";
import { apiBlob } from "@/lib/api";

/**
 * Profile image. GET /api/users/{id}/image needs the Bearer token, and an <img src> cannot send headers,
 * so the image is fetched as a Blob with the token and shown through a temporary object URL.
 * `version` changes after an upload/delete to force a reload.
 */
export function Avatar({
  imageUrl,
  name,
  size = 32,
  version = 0,
}: {
  imageUrl: string | null;
  name: string;
  size?: number;
  version?: number;
}) {
  const [src, setSrc] = useState<{ key: string; url: string } | null>(null);
  const key = `${imageUrl}#${version}`;

  useEffect(() => {
    if (!imageUrl) return;
    let url = "";
    let alive = true;
    apiBlob(imageUrl)
      .then((blob) => {
        url = URL.createObjectURL(blob);
        if (alive) setSrc({ key, url });
      })
      .catch(() => {});
    return () => {
      alive = false;
      if (url) URL.revokeObjectURL(url); // free the memory of the old image
    };
  }, [imageUrl, key]);

  const style = { width: size, height: size };
  if (imageUrl && src?.key === key) {
    // eslint-disable-next-line @next/next/no-img-element -- object URL, next/image cannot optimise it
    return <img src={src.url} alt="" style={style} className="shrink-0 rounded-full object-cover" />;
  }
  return (
    <span
      aria-hidden
      style={{ ...style, fontSize: size * 0.4 }}
      className="inline-flex shrink-0 items-center justify-center rounded-full bg-sunken font-semibold text-muted"
    >
      {name.trim().charAt(0).toUpperCase() || "?"}
    </span>
  );
}
