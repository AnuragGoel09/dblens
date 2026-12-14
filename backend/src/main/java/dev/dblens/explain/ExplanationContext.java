package dev.dblens.explain;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;

/**
 * The context sent to the model, plus what is needed to check its answer.
 *
 * @param json       the (possibly anonymized) context
 * @param anonymizer restores real names in the answer
 * @param nodeIds    every node id in the plan, to validate the ids the model cites
 * @param numbers    every number in the context; the answer's numbers must come from here
 */
public record ExplanationContext(JsonNode json, Anonymizer anonymizer, Set<String> nodeIds, Set<Double> numbers) {}
