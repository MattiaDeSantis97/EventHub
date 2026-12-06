// Generated "poster" for an event. The backend stores no images, so the art is built from data:
// the category picks the hue, the event id picks the pattern. Same event = same picture every time.

const HUES = [32, 205, 345, 150, 265, 85, 5, 185];

function background(id: number, categoryId: number) {
  const hue = HUES[categoryId % HUES.length];
  const light = `oklch(0.66 0.13 ${hue})`;
  const dark = `oklch(0.3 0.07 ${hue})`;
  const shade = `linear-gradient(to top, oklch(0.16 0.03 ${hue} / 0.85), transparent 65%)`;
  const patterns = [
    `repeating-radial-gradient(circle at 85% 15%, ${light} 0 12px, ${dark} 12px 26px)`,
    `repeating-linear-gradient(125deg, ${light} 0 9px, ${dark} 9px 23px)`,
    `radial-gradient(${light} 28%, transparent 30%) 0 0 / 18px 18px, ${dark}`,
    `radial-gradient(circle at 70% 58%, ${light} 0 18%, transparent 18.5%), linear-gradient(180deg, ${dark} 0 58%, ${light} 58% 63%, ${dark} 63% 71%, ${light} 71% 74%, ${dark} 74%)`,
  ];
  return `${shade}, ${patterns[id % patterns.length]}`;
}

export function EventArt({
  id,
  categoryId,
  startAt,
  caption,
  className = "",
}: {
  id: number;
  categoryId: number;
  startAt?: string;
  caption?: string;
  className?: string;
}) {
  const d = startAt ? new Date(startAt) : null;
  return (
    <div
      aria-hidden
      className={`relative overflow-hidden text-white ${className}`}
      style={{ background: background(id, categoryId) }}
    >
      {d && (
        <div className="absolute bottom-3 left-4 leading-none">
          <span className="font-display text-5xl font-extrabold tracking-tight">{d.getDate()}</span>
          <span className="ml-2 text-sm font-semibold uppercase">
            {d.toLocaleDateString("en-GB", { month: "short" })} {d.getFullYear()}
          </span>
        </div>
      )}
      {caption && <span className="absolute right-4 bottom-3 text-xs font-medium opacity-90">{caption}</span>}
    </div>
  );
}
