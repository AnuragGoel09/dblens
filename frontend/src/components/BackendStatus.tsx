import { useHealth } from "../api/health";

/** Small indicator showing whether the API and its database are reachable. */
export default function BackendStatus() {
  const { data, isPending, isError } = useHealth();

  let label: string;
  let dot: string;
  if (isPending) {
    label = "Checking backend…";
    dot = "bg-fg-4";
  } else if (isError) {
    label = "Backend unreachable";
    dot = "bg-crit";
  } else if (data.status === "UP") {
    label = `Backend online · v${data.version}`;
    dot = "bg-ok";
  } else {
    label = "Backend degraded (database down)";
    dot = "bg-warn";
  }

  return (
    <div
      role="status"
      className="flex items-center gap-2 rounded-xl border border-line bg-subtle px-3 py-2 text-xs text-fg-3"
    >
      <span className={`h-2 w-2 shrink-0 rounded-full ${dot}`} aria-hidden="true" />
      <span>{label}</span>
    </div>
  );
}
