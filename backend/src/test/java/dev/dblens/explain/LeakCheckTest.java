package dev.dblens.explain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.explain.llm.ChatMessage;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Proves anonymization end to end: for every real PostgreSQL fixture, nothing DBLens sends to a model
 * for an explanation, a review or an agent conversation (including every tool result) contains a real
 * table, column, index or value name.
 */
class LeakCheckTest {

    private static final String AGENT_ANSWER = "{\"answer\": \"ok\"}";

    private static List<Path> fixtures() throws IOException {
        try (Stream<Path> files = Files.list(Path.of(System.getProperty("dblens.fixtures.dir", "../fixtures"), "postgres"))) {
            return files.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
    }

    /** Everything sent to the model when a user asks a question and the model uses every tool. */
    private static List<ChatMessage> agentConversation(ParsedPlan plan, AnalysisResult analysis, boolean anonymize) {
        String root = plan.root().id();
        ScriptedProvider p = new ScriptedProvider()
                .call("a", "get_node", "{\"nodeId\":\"" + root + "\"}")
                .call("b", "find_nodes", "{\"type\":\"Scan\"}")
                .call("c", "get_index_recommendations", "{}")
                .answer(AGENT_ANSWER);
        new PlanAgent(s -> { }).ask(plan, analysis, new AgentRequest(
                List.of(new AgentRequest.Turn("user", "first question")), "second question", anonymize), p, "m");
        // get_finding is covered by asking for every finding in a second conversation
        ScriptedProvider f = new ScriptedProvider();
        for (int i = 0; i < Math.min(analysis.findings().size(), PlanAgent.MAX_STEPS - 1); i++) {
            f.call("f" + i, "get_finding", "{\"index\":" + i + "}");
        }
        f.answer(AGENT_ANSWER);
        new PlanAgent(s -> { }).ask(plan, analysis, new AgentRequest(List.of(), "findings?", anonymize), f, "m");
        List<ChatMessage> sent = new ArrayList<>();
        p.requests.forEach(r -> sent.addAll(r.messages()));
        f.requests.forEach(r -> sent.addAll(r.messages()));
        return sent;
    }

    @Test
    void nothingRealReachesTheModelForAnyFixtureOrFeature() throws IOException {
        List<String> problems = new ArrayList<>();
        for (Path file : fixtures()) {
            ParsedPlan plan = new PlanParser().parse(Files.readString(file));
            AnalysisResult analysis = new PlanAnalyzer().analyze(plan);
            List<ChatMessage> sent = new ArrayList<>();
            sent.addAll(new ExplanationService().prepare(plan, analysis,
                    new ExplanationRequest(ExplanationScope.plan(), null, true)).messages());
            sent.addAll(new ReviewService().prepare(plan, analysis, true).messages());
            sent.addAll(agentConversation(plan, analysis, true));
            List<String> leaks = LeakCheck.leaks(plan.root(), sent);
            if (!leaks.isEmpty()) {
                problems.add(file.getFileName() + ": " + leaks);
            }
        }
        assertEquals(List.of(), problems);
    }

    @Test
    void comparisonSummariesLeakNothingForEveryPairAndForUnrelatedPlans() throws IOException {
        List<String[]> pairs = new ArrayList<>();
        Path root = Path.of(System.getProperty("dblens.fixtures.dir", "../fixtures"));
        try (Stream<Path> dirs = Files.list(root.resolve("pairs"))) {
            dirs.filter(Files::isDirectory).sorted()
                    .forEach(d -> pairs.add(new String[] {d.resolve("before.json").toString(), d.resolve("after.json").toString()}));
        }
        List<Path> all = fixtures();
        for (int i = 0; i + 1 < all.size(); i += 2) {
            pairs.add(new String[] {all.get(i).toString(), all.get(i + 1).toString()}); // different queries, different names
        }
        List<String> problems = new ArrayList<>();
        for (String[] pair : pairs) {
            ParsedPlan before = new PlanParser().parse(Files.readString(Path.of(pair[0])));
            ParsedPlan after = new PlanParser().parse(Files.readString(Path.of(pair[1])));
            List<ChatMessage> sent = new ComparisonExplainer().prepare(before, new PlanAnalyzer().analyze(before), after,
                    new PlanAnalyzer().analyze(after), "is it faster?", true).messages();
            List<String> leaks = new ArrayList<>(LeakCheck.leaks(before.root(), sent));
            leaks.addAll(LeakCheck.leaks(after.root(), sent));
            if (!leaks.isEmpty()) {
                problems.add(pair[0] + " vs " + pair[1] + ": " + leaks);
            }
        }
        assertEquals(List.of(), problems);
    }

    @Test
    void theCheckDoesCatchNamesWhenAnonymizationIsOff() throws IOException {
        ParsedPlan plan = new PlanParser().parse(Files.readString(fixtures().stream()
                .filter(p -> p.getFileName().toString().equals("hash-join.json")).findFirst().orElseThrow()));
        AnalysisResult analysis = new PlanAnalyzer().analyze(plan);
        List<String> leaks = LeakCheck.leaks(plan.root(), agentConversation(plan, analysis, false));
        assertTrue(leaks.containsAll(List.of("orders", "customers", "customer_id", "status", "pending")), leaks.toString());
    }
}
