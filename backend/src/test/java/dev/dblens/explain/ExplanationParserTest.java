package dev.dblens.explain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ExplanationParserTest {

    @Test
    void readsTheRequestedShape() {
        ExplanationParser.Parsed p = ExplanationParser.parse("""
                {"summary": "S", "facts": [{"text": "F", "nodeIds": ["n1"]}],
                 "hypotheses": [{"text": "H", "nodeIds": []}], "nextSteps": ["N"]}""").orElseThrow();
        assertEquals("S", p.summary());
        assertEquals("F", p.facts().get(0).text());
        assertEquals(List.of("n1"), p.facts().get(0).nodeIds());
        assertEquals("H", p.hypotheses().get(0).text());
        assertEquals(List.of("N"), p.nextSteps());
    }

    @Test
    void toleratesCodeFencesSurroundingTextAndPlainStringItems() {
        ExplanationParser.Parsed p = ExplanationParser.parse("Sure! Here it is:\n```json\n{\"summary\": \"S\", \"facts\": [\"F\"]}\n```")
                .orElseThrow();
        assertEquals("S", p.summary());
        assertEquals("F", p.facts().get(0).text());
    }

    @Test
    void capsLengthsAndCounts() {
        String longText = "x".repeat(5000);
        StringBuilder facts = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            facts.append(i > 0 ? "," : "").append("{\"text\": \"f").append(i).append("\"}");
        }
        ExplanationParser.Parsed p = ExplanationParser.parse("{\"summary\": \"" + longText + "\", \"facts\": [" + facts + "]}").orElseThrow();
        assertTrue(p.summary().length() <= ExplanationParser.MAX_TEXT + 1);
        assertEquals(ExplanationParser.MAX_ITEMS, p.facts().size());
    }

    @Test
    void returnsEmptyForUnusableAnswers() {
        assertTrue(ExplanationParser.parse("I think the plan is fine.").isEmpty());
        assertTrue(ExplanationParser.parse("{not json}").isEmpty());
        assertTrue(ExplanationParser.parse("{\"other\": 1}").isEmpty());
        assertTrue(ExplanationParser.parse(null).isEmpty());
    }
}
