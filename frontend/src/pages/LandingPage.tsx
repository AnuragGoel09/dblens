import { Link } from "react-router";
import {
  ArrowRight,
  BarChart3,
  BookOpen,
  Bot,
  Clipboard,
  GitCompare,
  Github,
  Lightbulb,
  Lock,
  Network,
  ScanSearch,
  ShieldCheck,
} from "lucide-react";
import Logo from "../components/Logo";
import { GITHUB_URL } from "../config";

const FEATURES = [
  {
    icon: ScanSearch,
    title: "Execution plan analyzer",
    body: "Parses PostgreSQL EXPLAIN JSON, including ANALYZE and BUFFERS output, and keeps estimated and actual metrics clearly apart.",
  },
  {
    icon: Network,
    title: "Interactive plan graph",
    body: "Zoom, pan and inspect every operation. Expensive nodes stand out so you know where to look first.",
  },
  {
    icon: Lightbulb,
    title: "Evidence-based findings",
    body: "Rule-based checks for row misestimates, costly nested loops, disk sorts and heavy buffer reads, each with the plan evidence behind it.",
  },
  {
    icon: BarChart3,
    title: "Index recommendations",
    body: "Conservative CREATE INDEX suggestions with write-overhead and storage trade-offs. DBLens never runs them for you.",
  },
  {
    icon: GitCompare,
    title: "Before / after comparison",
    body: "Compare two plans to see real improvements and regressions in time, buffers and plan structure.",
  },
  {
    icon: Bot,
    title: "Optional AI explanations",
    body: "Bring your own OpenAI-compatible, Gemini or local Ollama model. Core analysis works without any API key.",
  },
];

const STEPS = [
  {
    title: "Capture the plan",
    body: "Run EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) on your query in psql or any SQL client.",
  },
  { title: "Paste it into DBLens", body: "No sign-up and no database connection. Only the plan JSON is needed." },
  {
    title: "Read the analysis",
    body: "See the plan graph, the slowest operations, evidence-backed findings and what to try next.",
  },
];

// A real-shaped sample of what users paste. This is example *input*, not an analysis result.
const SAMPLE_INPUT = `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)
SELECT o.id, c.email
FROM orders o JOIN customers c ON c.id = o.customer_id
WHERE o.status = 'pending';

[{
  "Plan": {
    "Node Type": "Hash Join",
    "Join Type": "Inner",
    "Hash Cond": "(o.customer_id = c.id)",
    "Plans": [
      { "Node Type": "Seq Scan", "Relation Name": "orders",
        "Filter": "(status = 'pending'::text)", ... },
      { "Node Type": "Hash", "Plans": [ ... ] }
    ]
  },
  "Planning Time": ...,
  "Execution Time": ...
}]`;

export default function LandingPage() {
  return (
    <div className="min-h-screen bg-navy-950">
      <div
        className="pointer-events-none absolute inset-x-0 top-0 h-[520px] bg-[radial-gradient(ellipse_at_top,rgba(139,92,246,0.25),transparent_60%)]"
        aria-hidden="true"
      />

      <header className="relative mx-auto flex max-w-6xl items-center justify-between px-6 py-5">
        <Logo />
        <nav className="flex items-center gap-2 text-sm">
          <Link to="/docs" className="hidden rounded-lg px-3 py-2 text-slate-300 hover:text-white sm:block">
            Docs
          </Link>
          <a href={GITHUB_URL} className="btn-secondary" target="_blank" rel="noreferrer">
            <Github className="h-4 w-4" aria-hidden="true" /> GitHub
          </a>
        </nav>
      </header>

      <main className="relative">
        {/* Hero */}
        <section className="mx-auto max-w-6xl px-6 pb-16 pt-12 text-center sm:pt-20">
          <p className="mx-auto mb-5 inline-flex items-center gap-2 rounded-full border border-white/10 bg-white/5 px-3 py-1 text-xs text-slate-300">
            <span className="h-1.5 w-1.5 rounded-full bg-emerald-400" aria-hidden="true" />
            Free and open source · MIT licensed
          </p>
          <h1 className="mx-auto max-w-3xl text-4xl font-semibold tracking-tight text-white sm:text-6xl">
            Understand your database <span className="text-gradient">before it slows down.</span>
          </h1>
          <p className="mx-auto mt-5 max-w-2xl text-base text-slate-400 sm:text-lg">
            DBLens turns PostgreSQL execution plans into an interactive graph, evidence-backed findings and
            practical index recommendations, so you can fix slow queries with confidence.
          </p>
          <div className="mt-8 flex flex-wrap items-center justify-center gap-3">
            <Link to="/app/analyze" className="btn-primary px-5 py-2.5">
              Analyze a plan <ArrowRight className="h-4 w-4" aria-hidden="true" />
            </Link>
            <Link to="/docs" className="btn-secondary px-5 py-2.5">
              <BookOpen className="h-4 w-4" aria-hidden="true" /> Read the docs
            </Link>
          </div>
          <ul className="mx-auto mt-8 flex max-w-3xl flex-wrap justify-center gap-x-6 gap-y-2 text-sm text-slate-400">
            <li className="flex items-center gap-2"><ShieldCheck className="h-4 w-4 text-accent-blue" aria-hidden="true" /> No sign-up required</li>
            <li className="flex items-center gap-2"><Lock className="h-4 w-4 text-accent-blue" aria-hidden="true" /> No database connection needed</li>
            <li className="flex items-center gap-2"><Clipboard className="h-4 w-4 text-accent-blue" aria-hidden="true" /> Works with pasted EXPLAIN JSON</li>
          </ul>
        </section>

        {/* Product preview: the real dashboard layout, without invented numbers */}
        <section aria-labelledby="preview-heading" className="mx-auto max-w-5xl px-6 pb-20">
          <h2 id="preview-heading" className="sr-only">Product preview</h2>
          <div className="card overflow-hidden p-2 shadow-2xl shadow-accent-purple/10">
            <div className="grid gap-2 rounded-xl bg-navy-950/60 p-4 sm:grid-cols-[160px_1fr]">
              <div className="hidden flex-col gap-2 sm:flex" aria-hidden="true">
                {["Query Analyzer", "Plan History", "Compare Plans", "Settings"].map((l, i) => (
                  <div key={l} className={`rounded-lg px-3 py-2 text-xs ${i === 0 ? "bg-accent-purple/20 text-white" : "text-slate-500"}`}>{l}</div>
                ))}
              </div>
              <div className="grid gap-2">
                <div className="grid grid-cols-3 gap-2">
                  {["Execution time", "Total cost", "Rows processed"].map((l) => (
                    <div key={l} className="rounded-lg border border-white/8 bg-navy-900 p-3 text-left">
                      <div className="text-[10px] uppercase tracking-wide text-slate-500">{l}</div>
                      <div className="mt-2 h-4 w-16 rounded bg-white/10" />
                    </div>
                  ))}
                </div>
                <div className="flex h-40 items-center justify-center gap-6 rounded-lg border border-white/8 bg-navy-900">
                  {["Hash Join", "Seq Scan", "Hash"].map((n, i) => (
                    <div key={n} className={`rounded-lg border px-3 py-2 text-xs ${i === 1 ? "border-amber-400/50 text-amber-200" : "border-white/15 text-slate-300"}`}>{n}</div>
                  ))}
                </div>
              </div>
            </div>
          </div>
          <p className="mt-3 text-center text-xs text-slate-500">Dashboard layout preview. Real values appear only after you analyze a plan.</p>
        </section>

        {/* Features */}
        <section aria-labelledby="features-heading" className="mx-auto max-w-6xl px-6 pb-20">
          <h2 id="features-heading" className="text-center text-2xl font-semibold text-white sm:text-3xl">
            Everything you need to read a query plan
          </h2>
          <div className="mt-10 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {FEATURES.map(({ icon: Icon, title, body }) => (
              <article key={title} className="card p-5">
                <Icon className="h-5 w-5 text-accent-purple" aria-hidden="true" />
                <h3 className="mt-3 font-medium text-white">{title}</h3>
                <p className="mt-1.5 text-sm text-slate-400">{body}</p>
              </article>
            ))}
          </div>
        </section>

        {/* How it works + example input */}
        <section aria-labelledby="how-heading" className="mx-auto grid max-w-6xl gap-10 px-6 pb-20 lg:grid-cols-2">
          <div>
            <h2 id="how-heading" className="text-2xl font-semibold text-white sm:text-3xl">How it works</h2>
            <ol className="mt-8 space-y-6">
              {STEPS.map((s, i) => (
                <li key={s.title} className="flex gap-4">
                  <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-accent-purple to-accent-blue text-sm font-semibold text-white">
                    {i + 1}
                  </span>
                  <div>
                    <h3 className="font-medium text-white">{s.title}</h3>
                    <p className="mt-1 text-sm text-slate-400">{s.body}</p>
                  </div>
                </li>
              ))}
            </ol>
          </div>
          <div aria-labelledby="example-heading">
            <h3 id="example-heading" className="mb-3 text-sm font-medium text-slate-300">Example input (abridged)</h3>
            <pre className="card overflow-x-auto p-4 font-mono text-xs leading-relaxed text-slate-300">
              <code>{SAMPLE_INPUT}</code>
            </pre>
          </div>
        </section>

        {/* CTAs */}
        <section className="mx-auto max-w-6xl px-6 pb-24">
          <div className="card flex flex-col items-center gap-4 bg-gradient-to-br from-accent-purple/15 to-accent-blue/10 p-10 text-center">
            <h2 className="text-2xl font-semibold text-white">Open source, built in the open</h2>
            <p className="max-w-xl text-sm text-slate-400">
              Star the repository, file issues and contribute rules for new performance patterns.
            </p>
            <div className="flex flex-wrap justify-center gap-3">
              <a href={GITHUB_URL} className="btn-primary" target="_blank" rel="noreferrer">
                <Github className="h-4 w-4" aria-hidden="true" /> View on GitHub
              </a>
              <Link to="/docs" className="btn-secondary">
                <BookOpen className="h-4 w-4" aria-hidden="true" /> Documentation
              </Link>
            </div>
          </div>
        </section>
      </main>

      <footer className="border-t border-white/8 py-8 text-center text-xs text-slate-500">
        DBLens · MIT License · Never executes your SQL
      </footer>
    </div>
  );
}
