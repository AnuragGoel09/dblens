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

    /** A range separator between two numbers: "37-40k", "37–40 k", "37 to 40k". */
    private static final Pattern RANGE_SEPARATOR = Pattern.compile("\\s*(?:-|\u2010|\u2011|\u2012|\u2013|\u2014|to)\\s*");

    private record Raw(int start, int end, String text, String integerPart, String fraction, String unit) {}

    public static List<Mention> extract(String text) {
        List<Mention> mentions = new ArrayList<>();
        if (text == null) {
            return mentions;
        }
        List<Raw> raws = new ArrayList<>();
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            raws.add(new Raw(m.start(), m.end(), m.group().strip(), m.group(1).replaceAll("[, \\u00A0\\u202F]", ""),
                    m.group(2), m.group(3) == null ? "" : m.group(3).toLowerCase(Locale.ROOT)));
        }
        for (int i = 0; i < raws.size(); i++) {
            Raw r = raws.get(i);
            String unit = r.unit();
            // In a range such as "37-40k" or "37–40 ms" the unit is written once, after the second number.
            if (unit.isEmpty() && i + 1 < raws.size() && !raws.get(i + 1).unit().isEmpty()
                    && RANGE_SEPARATOR.matcher(text.substring(r.end(), raws.get(i + 1).start())).matches()) {
                unit = raws.get(i + 1).unit();
            }
            mentions.add(mention(r, unit));
        }
        return mentions;
    }

    private static Mention mention(Raw r, String unit) {
        String fraction = r.fraction();
        double value = Double.parseDouble(fraction == null ? r.integerPart() : r.integerPart() + "." + fraction);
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
            // "40k" is often written for 40,659: models truncate as well as round, so allow a whole unit.
            case "k" -> candidates.add(new Candidate(value * 1000, 2 * halfUnit * 1000));
            case "m", "million" -> candidates.add(new Candidate(value * 1_000_000, 2 * halfUnit * 1_000_000));
            default -> candidates.add(new Candidate(value, halfUnit));
        }
        boolean ignorable = unit.isEmpty() && fraction == null && value <= IGNORE_SMALL_INTEGERS_UP_TO;
        return new Mention(r.text(), candidates, ratio, ignorable);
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
