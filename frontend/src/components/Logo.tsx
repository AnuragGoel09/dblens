import { Link } from "react-router";

export default function Logo({ to = "/" }: { to?: string }) {
  return (
    <Link to={to} className="flex items-center gap-2 font-semibold tracking-tight text-fg">
      <svg viewBox="0 0 32 32" className="h-7 w-7" aria-hidden="true">
        <rect width="32" height="32" rx="8" className="fill-accent" />
        <circle cx="14" cy="14" r="7" fill="none" className="stroke-on-accent" strokeWidth="3" />
        <path d="M19 19l6 6" className="stroke-on-accent" strokeWidth="3" strokeLinecap="round" />
      </svg>
      <span>DBLens</span>
    </Link>
  );
}
