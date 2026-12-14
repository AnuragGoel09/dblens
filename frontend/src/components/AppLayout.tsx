import { useState } from "react";
import { Outlet } from "react-router";
import { Menu, X } from "lucide-react";
import Sidebar from "./Sidebar";
import Logo from "./Logo";

export default function AppLayout() {
  const [mobileOpen, setMobileOpen] = useState(false);

  return (
    <div className="min-h-screen bg-navy-950 lg:grid lg:grid-cols-[240px_1fr]">
      {/* Desktop sidebar */}
      <aside className="sticky top-0 hidden h-screen border-r border-white/8 bg-navy-900/60 lg:block">
        <Sidebar />
      </aside>

      {/* Mobile header + drawer */}
      <header className="flex items-center justify-between border-b border-white/8 bg-navy-900/80 px-4 py-3 lg:hidden">
        <Logo />
        <button
          type="button"
          className="rounded-lg p-2 text-slate-300 hover:bg-white/5"
          aria-label={mobileOpen ? "Close menu" : "Open menu"}
          aria-expanded={mobileOpen}
          onClick={() => setMobileOpen((v) => !v)}
        >
          {mobileOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
        </button>
      </header>
      {mobileOpen && (
        <div className="border-b border-white/8 bg-navy-900 lg:hidden">
          <Sidebar onNavigate={() => setMobileOpen(false)} />
        </div>
      )}

      <main className="min-w-0 px-4 py-6 sm:px-6 lg:px-10 lg:py-8">
        <Outlet />
      </main>
    </div>
  );
}
