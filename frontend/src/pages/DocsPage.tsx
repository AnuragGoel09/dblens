import PageHeader from "../components/PageHeader";
import { GITHUB_URL } from "../config";

export default function DocsPage() {
  return (
    <>
      <PageHeader title="About DBLens" description="Free, open-source PostgreSQL execution-plan analysis." />
      <article className="card max-w-3xl space-y-6 p-6 text-sm leading-relaxed text-slate-300">
        <section>
          <h2 className="mb-2 text-base font-semibold text-white">Input format</h2>
          <p>
            DBLens reads PostgreSQL execution plans in JSON format. For the most useful analysis, include actual
            timings and buffer statistics:
          </p>
          <pre className="mt-3 overflow-x-auto rounded-xl bg-navy-950 p-3 font-mono text-xs">
            <code>EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) SELECT ...;</code>
          </pre>
          <p className="mt-3 text-slate-400">
            <code>EXPLAIN ANALYZE</code> really executes the query. Run it against a non-production copy when the
            statement modifies data, or wrap it in a transaction you roll back. Plain <code>EXPLAIN (FORMAT JSON)</code>{" "}
            works too, but only estimated metrics will be available.
          </p>
        </section>
        <section>
          <h2 className="mb-2 text-base font-semibold text-white">Security model</h2>
          <ul className="list-disc space-y-1 pl-5 text-slate-400">
            <li>DBLens never connects to your database and never executes submitted or generated SQL.</li>
            <li>Plans are analyzed in memory and are not stored on the server.</li>
            <li>Execution plans can reveal table, column and index names. Sharing a report always requires your explicit consent.</li>
            <li>Optional AI provider keys stay in your browser session.</li>
          </ul>
        </section>
        <section>
          <h2 className="mb-2 text-base font-semibold text-white">Current limitations</h2>
          <ul className="list-disc space-y-1 pl-5 text-slate-400">
            <li>PostgreSQL only; JSON plans only (text-format EXPLAIN is not supported yet).</li>
            <li>Recommendations rely on what the plan shows; table statistics and existing indexes are not visible without a database connection.</li>
          </ul>
        </section>
        <p>
          Source code and issue tracker:{" "}
          <a className="text-violet-300 underline-offset-2 hover:underline" href={GITHUB_URL} target="_blank" rel="noreferrer">
            {GITHUB_URL.replace("https://", "")}
          </a>
        </p>
      </article>
    </>
  );
}
