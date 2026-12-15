package dev.dblens.analysis;

/**
 * Thresholds used by the rules. The defaults are deliberately conservative so that findings stay
 * meaningful; every finding states its limitations because no threshold fits every workload.
 *
 * @param misestimateRatio        estimate off by at least this factor
 * @param misestimateMinRows      ...and by at least this many rows in total
 * @param filterMinScannedRows    scans reading fewer rows than this are not reported
 * @param filterDiscardRatio      fraction of scanned rows discarded by a filter
 * @param repeatedMinLoops        a node executed at least this many times
 * @param significantTimeShare    a node taking at least this fraction of execution time
 * @param hotspotTimeShare        self-time share that makes a node a hotspot
 * @param hotspotMinExecutionMs   hotspots are not reported for queries faster than this
 * @param diskReadMinBlocks       shared blocks read from outside shared buffers
 * @param slowExecutionMs         execution time considered slow
 * @param verySlowExecutionMs     execution time considered critical
 * @param spillMinTempBlocks      temporary blocks a node must write to be reported as a spill when
 *                                PostgreSQL gives no other sign of one (128 blocks = 1 MB)
 * @param cteMinRows              CTEs producing fewer rows than this are not reported as mostly unused
 * @param cteMaxUsedShare         ...and only when at most this fraction of their rows is used
 */
public record AnalyzerThresholds(
        double misestimateRatio,
        long misestimateMinRows,
        long filterMinScannedRows,
        double filterDiscardRatio,
        long repeatedMinLoops,
        double significantTimeShare,
        double hotspotTimeShare,
        double hotspotMinExecutionMs,
        long diskReadMinBlocks,
        double slowExecutionMs,
        double verySlowExecutionMs,
        long spillMinTempBlocks,
        long cteMinRows,
        double cteMaxUsedShare) {

    public static final AnalyzerThresholds DEFAULT =
            new AnalyzerThresholds(10, 1_000, 10_000, 0.9, 1_000, 0.3, 0.4, 10, 10_000, 1_000, 10_000,
                    128, 10_000, 0.1);
}
