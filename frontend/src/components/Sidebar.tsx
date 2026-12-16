import { NavLink } from "react-router";
import { BookOpen, GitCompare, History, Home, Search, Settings, type LucideIcon } from "lucide-react";
import Logo from "./Logo";
import BackendStatus from "./BackendStatus";
import ThemeToggle from "./ThemeToggle";

interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
}

const NAV_ITEMS: NavItem[] = [
  { to: "/", label: "Home", icon: Home },
  { to: "/app/analyze", label: "Query Analyzer", icon: Search },
  { to: "/app/history", label: "Plan History", icon: History },
  { to: "/app/compare", label: "Compare Plans", icon: GitCompare },
  { to: "/app/settings", label: "Settings", icon: Settings },
  { to: "/docs", label: "About", icon: BookOpen },
];

export default function Sidebar({ onNavigate }: { onNavigate?: () => void }) {
  return (
    <div className="flex h-full flex-col gap-6 p-4">
      <div className="flex items-center justify-between px-2 pt-1">
        <Logo />
        <ThemeToggle />
      </div>
      <nav aria-label="Main" className="flex flex-1 flex-col gap-1">
        {NAV_ITEMS.map(({ to, label, icon: Icon }) => (
          <NavLink
            key={to}
            to={to}
            end={to === "/"}
            onClick={onNavigate}
            className={({ isActive }) =>
              [
                "flex items-center gap-3 rounded-xl px-3 py-2 text-sm transition",
                isActive
                  ? "bg-accent/10 font-medium text-accent-text"
                  : "text-fg-3 hover:bg-subtle hover:text-fg",
              ].join(" ")
            }
          >
            <Icon className="h-4 w-4" aria-hidden="true" />
            {label}
          </NavLink>
        ))}
      </nav>
      <BackendStatus />
    </div>
  );
}
