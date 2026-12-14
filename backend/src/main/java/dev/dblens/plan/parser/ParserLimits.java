package dev.dblens.plan.parser;

/**
 * Bounds that protect the parser from hostile or accidental huge inputs.
 *
 * @param maxNodes    most plan nodes accepted; real plans rarely exceed a few hundred
 * @param maxDepth    deepest node nesting accepted
 * @param maxJsonDepth deepest raw JSON nesting accepted (each plan level uses about two)
 * @param maxChars    largest input text accepted
 */
public record ParserLimits(int maxNodes, int maxDepth, int maxJsonDepth, int maxChars) {

    public static final ParserLimits DEFAULT = new ParserLimits(20_000, 400, 1_000, 8 * 1024 * 1024);

    public ParserLimits {
        if (maxNodes < 1 || maxDepth < 1 || maxJsonDepth < 1 || maxChars < 1) {
            throw new IllegalArgumentException("Parser limits must be positive");
        }
    }
}
