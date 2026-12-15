package dev.dblens.explain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NumberVerifierTest {

    private static final Set<Double> CONTEXT = Set.of(13.021, 8.642, 66.4, 200000.0, 196000.0, 4000.0, 4153.0, 1874.0, 0.631);

    private static List<String> bad(String text) {
        return NumberVerifier.unverified(text, CONTEXT);
    }

    @Test
    void acceptsNumbersFromTheContextAsWrittenOrRounded() {
        assertEquals(List.of(), bad("Execution took 13.021 ms; the scan took 8.64 ms (about 9 ms)."));
        assertEquals(List.of(), bad("It reads 200,000 rows and discards 196,000 to return 4,000."));
        assertEquals(List.of(), bad("The scan accounts for 66.4% of the time, roughly 66%."));
        assertEquals(List.of(), bad("About 200k rows are read and planning took 0.63 ms."));
    }

    @Test
    void acceptsSpaceSeparatedThousandsAsModelsOftenWriteThem() {
        // Real answer from openai/gpt-oss-120b during testing.
        assertEquals(List.of(), bad("Seq Scan on orders read 200 000 rows and removed 196 000 by filter, returning 4 000 rows."));
        assertEquals(List.of(), bad("It reads 200\u202F000 rows (no-break spaces) and 196\u00A0000 are removed."));
    }

    @Test
    void doesNotJoinSeparateNumbersIntoOne() {
        assertEquals(List.of("31.5 ms"), bad("The 2 scans took 31.5 ms."));
    }

    @Test
    void acceptsUnitConversionsAndDerivedRatios() {
        assertEquals(List.of(), bad("That's 0.013 s overall."));
        assertEquals(List.of(), bad("4,000 of 200,000 rows (2%) are kept, so 98% are discarded."));
        assertEquals(List.of(), bad("It removes 196,000 and keeps 4,000: 49× more rows than it keeps."));
    }

    @Test
    void acceptsRangesWithTheUnitWrittenOnceAndTruncatedThousands() {
        // Real answer from openai/gpt-oss-120b: "estimated 686 vs actual 37‑40 k rows" for 37,762 and 40,659.
        Set<Double> context = Set.of(686.0, 37762.0, 40659.0);
        assertEquals(List.of(), NumberVerifier.unverified("estimated 686 vs actual 37\u201140 k rows", context));
        assertEquals(List.of(), NumberVerifier.unverified("between 37-40k rows, or 37 to 40k", context));
        assertEquals(List.of("50k"), NumberVerifier.unverified("between 37-50k rows", context),
                "the unit is shared, but each value is still checked");
    }

    @Test
    void flagsInventedMetrics() {
        assertEquals(List.of("450 ms"), bad("The sort takes 450 ms."));
        assertEquals(List.of("1.2 million"), bad("The table has 1.2 million rows."));
        assertEquals(List.of("73%"), bad("The cache hit ratio is 73%."));
        assertEquals(List.of("49×"), bad("The filter removes 49× more rows than it keeps."), "ratio without its operands");
    }

    @Test
    void ignoresSmallCountsVersionsAndIdentifiers() {
        assertEquals(List.of(), bad("There are 2 joins and 3 steps; PostgreSQL 14 supports this. See node n12 and col_37."));
    }

    @Test
    void reportsEachProblemNumberAsWritten() {
        List<String> found = bad("It took 31.5 ms and read 9,999 blocks.");
        assertEquals(List.of("31.5 ms", "9,999"), found);
        assertTrue(NumberVerifier.extract("12.5% of 3 rows").get(0).ratioLike());
    }
}
