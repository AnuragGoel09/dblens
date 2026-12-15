package dev.dblens.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.plan.Fixtures;
import dev.dblens.plan.parser.PlanParser;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Real plans users shared to report a wrong or missing finding (fixtures/reported), kept fixed. */
class ReportedPlansTest {

    private final AnalysisResult cte = new PlanAnalyzer()
            .analyze(new PlanParser().parse(Fixtures.reported("cte-materialized-whole-table.json")));

    private List<Finding> byRule(String ruleId) {
        return cte.findings().stream().filter(f -> f.ruleId().equals(ruleId)).toList();
    }

    @Test
    void theCteComputedForTheWholeTableIsTheMainFinding() {
        List<Finding> f = byRule("cte-mostly-unused");
        assertEquals(1, f.size());
        Finding finding = f.get(0);
        assertEquals(Severity.WARNING, finding.severity());
        assertEquals("CTE documentdetails computes 319,291 rows, but the query uses at most 3", finding.title());
        assertEquals(List.of("n1", "n19", "n20", "n22"), finding.nodeIds(), "the CTE and its three scans");
        assertTrue(finding.explanation().contains("84% of execution time"), finding.explanation());
        assertTrue(finding.suggestedInvestigation().contains("LATERAL"));
        // The first non-plan-wide finding a reader sees.
        Finding firstNodeFinding = cte.findings().stream().filter(x -> !x.nodeIds().isEmpty()).findFirst().orElseThrow();
        assertEquals("cte-mostly-unused", firstNodeFinding.ruleId());
    }

    @Test
    void computingTheCteIsNotAlsoCountedInTheScanThatTriggersIt() {
        NodeStats aggregate = cte.nodeStats().get("n1");
        NodeStats firstScan = cte.nodeStats().get("n19");
        assertEquals(14815.019, aggregate.selfTimeMs(), 0.001);
        assertEquals(19824.468 - 17948.336, firstScan.selfTimeMs(), 0.001);
        double totalShare = cte.nodeStats().values().stream()
                .filter(s -> s.selfTimeShare() != null).mapToDouble(NodeStats::selfTimeShare).sum();
        assertTrue(totalShare <= 1.01, "self times must not add up to more than the query took: " + totalShare);

        List<Finding> hotspots = byRule("time-hotspot");
        assertEquals(1, hotspots.size(), "only the Aggregate dominates; the scan reads a stored result");
        assertEquals(List.of("n1"), hotspots.get(0).nodeIds());
    }

    @Test
    void misestimatesOnTheCteSayWhyAnalyzeWontHelp() {
        List<Finding> f = byRule("row-misestimate");
        assertEquals(3, f.size());
        for (Finding m : f) {
            assertTrue(m.suggestedInvestigation().contains("will not change this estimate"), m.suggestedInvestigation());
            assertTrue(m.suggestedInvestigation().contains("exactly 0.5% of the 137,150 rows"), m.suggestedInvestigation());
            assertFalse(m.suggestedInvestigation().contains("CREATE STATISTICS"));
        }
    }

    @Test
    void spillsAreReportedWithCorrectTimeAndWithoutNoise() {
        List<Finding> spills = byRule("disk-spill");
        assertEquals(List.of(List.of("n19"), List.of("n21")), spills.stream().map(Finding::nodeIds).toList(),
                "the 881 MB CTE spill and the 32-batch hash; not the 8 kB write on n20");
        Finding cteSpill = spills.get(0);
        assertTrue(cteSpill.explanation().contains("881.0 MB"), cteSpill.explanation());
        assertTrue(cteSpill.explanation().contains("1.88 s, 9% of execution time"), cteSpill.explanation());
        assertTrue(cteSpill.suggestedInvestigation().startsWith("Make the CTE smaller"));
    }
}
