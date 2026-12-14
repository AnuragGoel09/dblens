import { Link } from "react-router";

export default function Logo({ to = "/" }: { to?: string }) {
  return (
    <Link to={to} className="flex items-center gap-2 font-semibold tracking-tight text-white">
      <svg viewBox="0 0 32 32" className="h-7 w-7" aria-hidden="true">
        <defs>
          <linearGradient id="dblens-logo" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stopColor="#8b5cf6" />
            <stop offset="1" stopColor="#3b82f6" />
          </linearGradient>
        </defs>
        <rect width="32" height="32" rx="8" fill="#151c3a" />
        <circle cx="14" cy="14" r="7" fill="none" stroke="url(#dblens-logo)" strokeWidth="3" />
        <path d="M19 19l6 6" stroke="url(#dblens-logo)" strokeWidth="3" strokeLinecap="round" />
      </svg>
      <span>DBLens</span>
    </Link>
  );
}
