package dev.dblens.recommendation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.recommendation.PredicateParser.Kind;
import dev.dblens.recommendation.PredicateParser.Predicate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Conditions exactly as PostgreSQL prints them in plans. */
class PredicateParserTest {

    private static List<Predicate> parse(String condition) {
        return PredicateParser.parse(condition).orElseThrow(() -> new AssertionError("unsupported: " + condition));
    }

    private static void unsupported(String condition) {
        assertTrue(PredicateParser.parse(condition).isEmpty(), "should be unsupported: " + condition);
    }

    @Test
    void equalityWithTypedConstant() {
        Predicate p = parse("(status = 'pending'::text)").get(0);
        assertEquals("status", p.column());
        assertEquals(Kind.EQUALITY, p.kind());
        assertEquals(null, p.qualifier());
    }

    @Test
    void andOfEqualityAndRange() {
        List<Predicate> ps = parse("((status = 'pending'::text) AND (total > '100'::numeric))");
        assertEquals(List.of("status", "total"), ps.stream().map(Predicate::column).toList());
        assertEquals(List.of(Kind.EQUALITY, Kind.RANGE), ps.stream().map(Predicate::kind).toList());
    }

    @Test
    void betweenAsTwoRangeTerms() {
        List<Predicate> ps = parse("((customer_id >= 1) AND (customer_id <= 4000))");
        assertEquals(2, ps.size());
        assertTrue(ps.stream().allMatch(p -> p.kind() == Kind.RANGE && p.column().equals("customer_id")));
    }

    @Test
    void qualifiedAndCastColumns() {
        Predicate p = parse("((o.status)::text = 'new'::text)").get(0);
        assertEquals("o", p.qualifier());
        assertEquals("status", p.column());
    }

    @Test
    void quotedIdentifiers() {
        Predicate p = parse("(\"Status\" = 'x'::text)").get(0);
        assertEquals("\"Status\"", p.column());
    }

    @Test
    void anyArrayAndIsNullAreEqualities() {
        assertEquals(Kind.EQUALITY, parse("(customer_id = ANY ('{17,4242,9001}'::bigint[]))").get(0).kind());
        assertEquals(Kind.EQUALITY, parse("(deleted_at IS NULL)").get(0).kind());
    }

    @Test
    void parametersCountAsConstants() {
        assertEquals(Kind.EQUALITY, parse("(id = $1)").get(0).kind());
    }

    @Test
    void joinKeysRecordBothSides() {
        Predicate p = parse("(c.id = customer_id)").get(0);
        assertEquals(Kind.JOIN, p.kind());
        assertEquals("c", p.qualifier());
        assertEquals("id", p.column());
        assertEquals("customer_id", p.swapped().column());
        assertEquals(null, p.swapped().qualifier());
    }

    @Test
    void constantOnTheLeft() {
        Predicate p = parse("('pending'::text = status)").get(0);
        assertEquals("status", p.column());
        assertEquals(Kind.EQUALITY, p.kind());
    }

    @Test
    void quotesAndParenthesesInsideStringsDoNotConfuseSplitting() {
        List<Predicate> ps = parse("((note = 'a AND (b'::text) AND (kind = 'x OR y'::text))");
        assertEquals(List.of("note", "kind"), ps.stream().map(Predicate::column).toList());
    }

    @Test
    void anythingNotFullyUnderstoodIsUnsupported() {
        unsupported("((a = 1) OR (b = 2))");
        unsupported("((id % '50'::bigint) = 0)");
        unsupported("(lower(email) = 'x'::text)");
        unsupported("((email)::text ~~ 'abc%'::text)");
        unsupported("(status <> 'x'::text)");
        unsupported("(total > (SubPlan 1))");
        unsupported("((a = 1)");
        unsupported("");
        unsupported(null);
    }
}
