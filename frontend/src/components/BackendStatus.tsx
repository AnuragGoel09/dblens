import { useHealth } from "../api/health";

/** Small indicator showing whether the API and its database are reachable. */
export default function BackendStatus() {
  const { data, isPending, isError } = useHealth();

  let label: string;
  let dot: string;
  if (isPending) {
    label = "Checking backend…";
    dot = "bg-slate-500";
  } else if (isError) {
    label = "Backend unreachable";
    dot = "bg-rose-500";
  } else if (data.status === "UP") {
    label = `Backend online · v${data.version}`;
    dot = "bg-emerald-400";
  } else {
    label = "Backend degraded (database down)";
    dot = "bg-amber-400";
  }

  return (
    <div
      role="status"
      className="flex items-center gap-2 rounded-xl border border-white/8 bg-white/[0.03] px-3 py-2 text-xs text-slate-400"
    >
      <span className={`h-2 w-2 shrink-0 rounded-full ${dot}`} aria-hidden="true" />
      <span>{label}</span>
    </div>
  );
}
