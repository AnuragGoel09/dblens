package dev.dblens.explain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks that every number in a model's text appears in the plan context (allowing for rounding and
 * unit changes), so invented metrics are caught instead of trusted.
 *
 * <p>Deliberately lenient where a number can't be a metric: small whole numbers without a unit (counts,
 * step numbers, "PostgreSQL 14") are ignored. A percentage or ratio not in the context is accepted only when
 * it equals the ratio of two verified numbers written in the same text, as in "4,000 of 200,000 rows (2%)":
 * the model showed where it came from. Allowing ratios of any two context numbers would accept almost any
 * invented percentage by coincidence.
 */
public final class NumberVerifier {

    /** Whole numbers at or below this, without a unit, are not checked. */
    static final double IGNORE_SMALL_INTEGERS_UP_TO = 20;

    private static final Pattern NUMBER = Pattern.compile(
            // Thousands separators: comma, space, no-break space or narrow no-break space ("200,000", "200 000").
            "(?<![A-Za-z0-9_.$])(\\d{1,3}(?:[, \\u00A0\\u202F]\\d{3})+(?!\\d)|\\d+)(?:\\.(\\d+))?(?![\\d.]*[A-Za-z_]*\\d)"
                    + "\\s*(%|percent\\b|ms\\b|milliseconds?\\b|s\\b|sec\\b|seconds?\\b|×|x\\b|k\\b|K\\b|M\\b|million\\b|kB\\b|MB\\b)?");

    private NumberVerifier() {}

    /**
     * A number found in text.
     *
     * @param raw        as written, e.g. "13.2 ms"
     * @param candidates values it could correspond to in the context (unit conversions included), each
     *                   with the rounding tolerance implied by how the number was written
     * @param ratioLike  a percentage or ratio, which may be derived from two numbers in the same text
     * @param ignorable  a small unit-less whole number that is not checked
     */
    public record Mention(String raw, List<Candidate> candidates, boolean ratioLike, boolean ignorable) {

        /** The candidate values alone, e.g. to collect the numbers a context contains. */
        public List<Double> values() {
            return candidates.stream().map(Candidate::value).toList();
        }
    }

    /** One value a written number may stand for, and how far from it the true value may be. */
    public record Candidate(double value, double tolerance) {}

    public static List<Mention> extract(String text) {
        List<Mention> mentions = new ArrayList<>();
        if (text == null) {
            return mentions;
        }
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            String integerPart = m.group(1).replaceAll("[, \\u00A0\\u202F]", "");
            String fraction = m.group(2);
            String unit = m.group(3) == null ? "" : m.group(3).toLowerCase(Locale.ROOT);
            double value = Double.parseDouble(fraction == null ? integerPart : integerPart + "." + fraction);
            double halfUnit = 0.5 * Math.pow(10, fraction == null ? 0 : -fraction.length());
            List<Candidate> candidates = new ArrayList<>();
            boolean ratio = false;
            switch (unit) {
                case "%", "percent" -> {
                    candidates.add(new Candidate(value, halfUnit));
                    candidates.add(new Candidate(value / 100, halfUnit / 100));
                    ratio = true;
                }
                case "×", "x" -> {
                    candidates.add(new Candidate(value, halfUnit));
                    ratio = true;
                }
                case "s", "sec", "second", "seconds" -> {
                    candidates.add(new Candidate(value, halfUnit));
                    candidates.add(new Candidate(value * 1000, halfUnit * 1000));
                }
                case "k" -> candidates.add(new Candidate(value * 1000, halfUnit * 1000));
                case "m", "million" -> candidates.add(new Candidate(value * 1_000_000, halfUnit * 1_000_000));
                default -> candidates.add(new Candidate(value, halfUnit));
            }
            boolean ignorable = unit.isEmpty() && fraction == null && value <= IGNORE_SMALL_INTEGERS_UP_TO;
            mentions.add(new Mention(m.group().strip(), candidates, ratio, ignorable));
        }
        return mentions;
    }

    /** The numbers in {@code text} that can't be matched to the context. */
    public static List<String> unverified(String text, Set<Double> context) {
        List<Mention> mentions = extract(text);
        // Numbers in this text that are themselves in the context: the operands a derived ratio may use.
        List<Double> stated = new ArrayList<>();
        for (Mention m : mentions) {
            if (!m.ratioLike() && inContext(m, context)) {
                stated.addAll(m.values());
            }
        }
        List<String> bad = new ArrayList<>();
        for (Mention mention : mentions) {
            if (!mention.ignorable() && !inContext(mention, context)
                    && !(mention.ratioLike() && derivedFrom(mention, stated))) {
                bad.add(mention.raw());
            }
        }
        return bad;
    }

    static boolean inContext(Mention mention, Set<Double> context) {
        for (Candidate c : mention.candidates()) {
            for (double known : context) {
                if (close(c.value(), known, c.tolerance())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean derivedFrom(Mention mention, List<Double> operands) {
        for (Candidate c : mention.candidates()) {
            for (double a : operands) {
                for (double b : operands) {
                    if (b != 0 && a != b && (close(c.value(), a / b, c.tolerance())
                            || close(c.value(), (b - a) / b, c.tolerance()))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean close(double written, double known, double tolerance) {
        return Math.abs(written - known) <= Math.max(tolerance, Math.abs(known) * 0.005) + 1e-9;
    }
}
