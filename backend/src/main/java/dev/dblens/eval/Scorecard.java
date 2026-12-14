package dev.dblens.eval;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.explain.AgentAnswer;
import dev.dblens.explain.AgentRequest;
import dev.dblens.explain.Explanation;
import dev.dblens.explain.ExplanationRequest;
import dev.dblens.explain.ExplanationScope;
import dev.dblens.explain.ExplanationService;
import dev.dblens.explain.LeakCheck;
import dev.dblens.explain.PlanAgent;
import dev.dblens.explain.Review;
import dev.dblens.explain.ReviewService;
import dev.dblens.explain.llm.ChatMessage;
import dev.dblens.explain.llm.LlmException;
import dev.dblens.explain.llm.LlmProvider;
import dev.dblens.explain.llm.LlmRequest;
import dev.dblens.explain.llm.LlmResponse;
import dev.dblens.explain.llm.OpenAiCompatibleProvider;
import dev.dblens.explain.llm.ProviderPreset;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Measures how well the AI features behave on real plans: whether answers come back as the requested
 * JSON, how many numbers DBLens could not find in the plan, cited operations that don't exist, real names
 * that reached the model (should always be zero), and latency. Writes a Markdown report.
 *
 * <p>Runs outside Spring, against any OpenAI-compatible provider:
 * <pre>
 * DBLENS_EVAL_PROVIDER=GROQ DBLENS_EVAL_MODEL=openai/gpt-oss-120b DBLENS_EVAL_API_KEY=... \
 *   java -Dloader.main=dev.dblens.eval.Scorecard -cp dblens-backend.jar \
 *   org.springframework.boot.loader.launch.PropertiesLauncher fixtures/postgres --limit 6
 * </pre>
 * {@code scripts/scorecard.sh} does this through Docker. Without a key, {@code --dry-run} uses a canned model
 * to check the pipeline and the leak check offline. Nothing here runs SQL.
 */
public final class Scorecard {

    static final String QUESTION = "What is the slowest part of this plan, and what should I check first?";

    /** One task on one fixture. */
    record Run(String fixture, String task, boolean ok, String error, boolean structured, int unverified, int unknownIds,
               List<String> leaks, long latencyMs, int calls, int lookups, String extra) {}

    private final LlmProvider provider;
    private final String model;
    private final Duration pause;
    private final PlanParser parser = new PlanParser();
    private final PlanAnalyzer analyzer = new PlanAnalyzer();

    Scorecard(LlmProvider provider, String model, Duration pause) {
        this.provider = provider;
        this.model = model;
        this.pause = pause;
    }

    public static void main(String[] args) throws Exception {
        List<String> a = new ArrayList<>(Arrays.asList(args));
        boolean dryRun = a.remove("--dry-run");
        int limit = intOption(a, "--limit", Integer.MAX_VALUE);
        int pauseSeconds = intOption(a, "--pause", dryRun ? 0 : 3);
        List<String> tasks = List.of(stringOption(a, "--tasks", "explain,review,ask").split(","));
        String out = stringOption(a, "--out", null);
        if (a.isEmpty()) {
            System.err.println("Usage: Scorecard <fixtures-dir> [--limit N] [--tasks explain,review,ask] [--pause S] [--out file.md] [--dry-run]");
            System.exit(2);
        }

        LlmProvider provider;
        String model;
        if (dryRun) {
            provider = new CannedProvider();
            model = "canned";
        } else {
            ProviderPreset preset = ProviderPreset.valueOf(env("DBLENS_EVAL_PROVIDER", env("DBLENS_DEMO_LLM_PROVIDER", "GROQ"))
                    .toUpperCase(Locale.ROOT));
            String base = env("DBLENS_EVAL_BASE_URL", env("DBLENS_DEMO_LLM_BASE_URL", null));
            URI uri = base != null ? URI.create(base) : preset.baseUrl();
            model = env("DBLENS_EVAL_MODEL", env("DBLENS_DEMO_LLM_MODEL", null));
            String key = env("DBLENS_EVAL_API_KEY", env("DBLENS_DEMO_LLM_KEY", null));
            if (model == null || uri == null || (preset.requiresKey() && key == null)) {
                System.err.println("Set DBLENS_EVAL_PROVIDER, DBLENS_EVAL_MODEL and DBLENS_EVAL_API_KEY (or the DBLENS_DEMO_LLM_* "
                        + "variables), or use --dry-run.");
                System.exit(2);
                return;
            }
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NEVER).build();
            provider = new OpenAiCompatibleProvider(preset.displayName(), uri, key, http, Duration.ofSeconds(90));
        }

        List<Path> fixtures;
        try (Stream<Path> files = Files.list(Path.of(a.get(0)))) {
            fixtures = files.filter(p -> p.toString().endsWith(".json")).sorted().limit(limit).toList();
        }
        Scorecard card = new Scorecard(provider, model, Duration.ofSeconds(pauseSeconds));
        List<Run> runs = card.run(fixtures, tasks);
        String report = report(provider.name(), model, runs, dryRun);
        // UTF-8 whatever the console default, so the report's separators survive redirection.
        new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, java.nio.charset.StandardCharsets.UTF_8)
                .println(report);
        if (out != null) {
            Files.writeString(Path.of(out), report);
            System.err.println("Wrote " + out);
        }
        boolean leaked = runs.stream().anyMatch(r -> !r.leaks().isEmpty());
        System.exit(leaked ? 1 : 0);
    }

    List<Run> run(List<Path> fixtures, List<String> tasks) throws IOException, InterruptedException {
        List<Run> runs = new ArrayList<>();
        for (Path file : fixtures) {
            ParsedPlan plan = parser.parse(Files.readString(file));
            AnalysisResult analysis = analyzer.analyze(plan);
            String name = file.getFileName().toString().replace(".json", "");
            for (String task : tasks) {
                Recorder recorder = new Recorder(provider);
                long start = System.nanoTime();
                Run run;
                try {
                    run = switch (task.strip()) {
                        case "explain" -> {
                            Explanation e = retrying(() -> new ExplanationService().explain(plan, analysis,
                                    new ExplanationRequest(ExplanationScope.plan(), null, true), recorder, model));
                            yield new Run(name, "explain", true, null, e.structured(), e.verification().unverifiedNumbers().size(),
                                    e.verification().unknownNodeIds().size(), List.of(), 0, 0, 0,
                                    e.facts().size() + " facts, " + e.hypotheses().size() + " hypotheses");
                        }
                        case "review" -> {
                            Review r = retrying(() -> new ReviewService().review(plan, analysis, true, recorder, model));
                            long checked = r.indexes().stream().filter(i -> i.suggestion() != null && i.suggestion().checked()).count();
                            long suggested = r.indexes().stream().filter(i -> i.suggestion() != null).count();
                            yield new Run(name, "review", true, null, r.structured(), r.verification().unverifiedNumbers().size(),
                                    r.verification().unknownNodeIds().size(), List.of(), 0, 0, 0,
                                    r.findings().size() + "/" + analysis.findings().size() + " findings reviewed"
                                            + (suggested > 0 ? ", " + checked + "/" + suggested + " index changes pass the column check" : ""));
                        }
                        case "ask" -> {
                            AgentAnswer ans = retrying(() -> new PlanAgent().ask(plan, analysis,
                                    new AgentRequest(List.of(), QUESTION, true), recorder, model));
                            yield new Run(name, "ask", true, null, ans.structured(), ans.verification().unverifiedNumbers().size(),
                                    ans.verification().unknownNodeIds().size(), List.of(), 0, 0, ans.lookups().size(),
                                    ans.nodeIds().size() + " operations cited");
                        }
                        default -> throw new IllegalArgumentException("Unknown task " + task);
                    };
                } catch (LlmException e) {
                    run = new Run(name, task.strip(), false, e.kind() + ": " + e.getMessage(), false, 0, 0, List.of(), 0, 0, 0, "");
                }
                long ms = (System.nanoTime() - start) / 1_000_000;
                List<String> leaks = LeakCheck.leaks(plan.root(), recorder.sent);
                runs.add(new Run(run.fixture(), run.task(), run.ok(), run.error(), run.structured(), run.unverified(),
                        run.unknownIds(), leaks, ms, recorder.calls, run.lookups(), run.extra()));
                System.err.printf("%-28s %-8s %s%n", name, task, run.ok() ? "ok" : run.error());
                if (!pause.isZero()) {
                    Thread.sleep(pause.toMillis());
                }
            }
        }
        return runs;
    }

    /** Waits out a rate limit once (free tiers limit tokens per minute), then gives up. */
    private static <T> T retrying(Supplier<T> call) {
        try {
            return call.get();
        } catch (LlmException e) {
            if (e.kind() != LlmException.Kind.RATE_LIMITED) {
                throw e;
            }
            int wait = e.retryAfterSeconds() != null ? Math.min(e.retryAfterSeconds(), 90) : 60;
            try {
                Thread.sleep(wait * 1000L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw e;
            }
            return call.get();
        }
    }

    static String report(String providerName, String model, List<Run> runs, boolean dryRun) {
        StringBuilder sb = new StringBuilder();
        sb.append("# DBLens AI scorecard\n\n");
        sb.append(providerName).append(" · `").append(model).append("` · ").append(LocalDate.now())
                .append(" · ").append(runs.stream().map(Run::fixture).distinct().count()).append(" real PostgreSQL 16 plans\n\n");
        if (dryRun) {
            sb.append("> Dry run with a canned model: checks the pipeline and anonymization only, not answer quality.\n\n");
        }
        sb.append("All numbers below were measured by this run. \"Numbers not in plan\" counts numbers in answers that DBLens ")
                .append("could not find in the plan or its analysis; they are flagged to the user, never hidden. ")
                .append("\"Leaks\" counts real table, column, index or value names found in what was sent to the model.\n\n");
        sb.append("## Summary\n\n");
        sb.append("| Task | Runs | Succeeded | Valid JSON | Answers with every number in the plan | Unknown operation ids | Leaks | Median latency | Avg model calls |\n");
        sb.append("|---|---|---|---|---|---|---|---|---|\n");
        for (String task : runs.stream().map(Run::task).distinct().toList()) {
            List<Run> rs = runs.stream().filter(r -> r.task().equals(task)).toList();
            List<Run> ok = rs.stream().filter(Run::ok).toList();
            long structured = ok.stream().filter(Run::structured).count();
            long clean = ok.stream().filter(r -> r.structured() && r.unverified() == 0).count();
            int unknown = ok.stream().mapToInt(Run::unknownIds).sum();
            int leaks = rs.stream().mapToInt(r -> r.leaks().size()).sum();
            long[] lat = ok.stream().mapToLong(Run::latencyMs).sorted().toArray();
            String median = lat.length == 0 ? "–" : String.format(Locale.ROOT, "%.1f s", lat[lat.length / 2] / 1000.0);
            double calls = rs.stream().mapToInt(Run::calls).average().orElse(0);
            sb.append(String.format(Locale.ROOT, "| %s | %d | %d | %s | %s | %d | %d | %s | %.1f |%n", task, rs.size(), ok.size(),
                    pct(structured, ok.size()), pct(clean, ok.size()), unknown, leaks, median, calls));
        }
        sb.append("\n## Per plan\n\n");
        sb.append("| Plan | Task | Result | Numbers not in plan | Unknown ids | Leaks | Lookups | Latency | Notes |\n");
        sb.append("|---|---|---|---|---|---|---|---|---|\n");
        for (Run r : runs) {
            sb.append(String.format(Locale.ROOT, "| %s | %s | %s | %s | %s | %s | %s | %.1f s | %s |%n", r.fixture(), r.task(),
                    !r.ok() ? "failed: " + r.error().replace("|", "/") : r.structured() ? "ok" : "not JSON",
                    r.ok() ? r.unverified() : "–", r.ok() ? r.unknownIds() : "–",
                    r.leaks().isEmpty() ? "0" : String.join(", ", r.leaks()), r.task().equals("ask") ? r.lookups() : "–",
                    r.latencyMs() / 1000.0, r.extra()));
        }
        return sb.toString();
    }

    private static String pct(long n, int of) {
        return of == 0 ? "–" : String.format(Locale.ROOT, "%d/%d (%.0f%%)", n, of, 100.0 * n / of);
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v.strip();
    }

    private static int intOption(List<String> args, String name, int fallback) {
        String v = stringOption(args, name, null);
        return v == null ? fallback : Integer.parseInt(v);
    }

    private static String stringOption(List<String> args, String name, String fallback) {
        int i = args.indexOf(name);
        if (i < 0 || i + 1 >= args.size()) {
            return fallback;
        }
        String v = args.get(i + 1);
        args.remove(i + 1);
        args.remove(i);
        return v;
    }

    /** Records every message sent to the model, for the leak check, and counts calls. */
    static final class Recorder implements LlmProvider {
        final LlmProvider delegate;
        final List<ChatMessage> sent = new ArrayList<>();
        int calls;

        Recorder(LlmProvider delegate) {
            this.delegate = delegate;
        }

        public String name() {
            return delegate.name();
        }

        public LlmResponse complete(LlmRequest request) {
            calls++;
            sent.addAll(request.messages());
            return delegate.complete(request);
        }

        public List<String> listModels() {
            return delegate.listModels();
        }
    }

    /** A stand-in model for --dry-run: answers each kind of request with minimal valid JSON. */
    static final class CannedProvider implements LlmProvider {
        public String name() {
            return "Canned";
        }

        public LlmResponse complete(LlmRequest request) {
            String system = request.messages().get(0).content();
            String answer = system.startsWith("You are DBLens's reviewer")
                    ? "{\"summary\": \"ok\", \"findings\": [], \"indexes\": [], \"missed\": []}"
                    : system.contains("answers questions about one PostgreSQL")
                    ? "{\"answer\": \"See n0.\", \"nodeIds\": [\"n0\"], \"hypotheses\": [], \"followUps\": []}"
                    : "{\"summary\": \"ok\", \"facts\": [], \"hypotheses\": [], \"nextSteps\": []}";
            return new LlmResponse(answer, "canned", List.of());
        }

        public List<String> listModels() {
            return List.of("canned");
        }
    }
}
