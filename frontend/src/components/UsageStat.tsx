import { useEffect, useState } from "react";
import { Activity } from "lucide-react";
import { EVENTS, USAGE_MIN_COUNT, analyticsEnabled, counterUrl, parseCount } from "../lib/analytics";
import { formatNumber } from "../lib/format";

/**
 * "1,240 plans analyzed on the public demo", from GoatCounter's public counter. Hidden when analytics is
 * off, while loading, on any error and below USAGE_MIN_COUNT, so it never shows a broken or tiny number.
 * GoatCounter caches counts for up to four hours, hence "so far" rather than anything that sounds live.
 */
export default function UsageStat({ className = "" }: { className?: string }) {
  const [count, setCount] = useState<number>();

  useEffect(() => {
    const url = counterUrl(EVENTS.planAnalyzed);
    if (!analyticsEnabled || !url) return;
    const controller = new AbortController();
    fetch(url, { signal: controller.signal })
      .then((r) => (r.ok ? r.json() : undefined))
      .then((body) => setCount(parseCount(body)))
      .catch(() => undefined);
    return () => controller.abort();
  }, []);

  if (count === undefined || count < USAGE_MIN_COUNT) return null;
  return (
    <p className={`inline-flex items-center gap-2 text-sm text-fg-3 ${className}`} data-testid="usage-stat">
      <Activity className="h-4 w-4 text-accent-text" aria-hidden="true" />
      <span>
        <span className="font-semibold text-fg">{formatNumber(count)}</span> plans analyzed on the public demo so far
      </span>
    </p>
  );
}
