package dev.dblens.plan;

/** Hand-written plans in PostgreSQL's JSON format for cases that are hard to reproduce on demand. */
public final class SyntheticPlans {

    private SyntheticPlans() {}

    /** Nested loop whose inner side is a sequential scan filtered on the join key, executed 2,000 times. */
    public static String nestedLoopWithSeqScanInner() {
        return "[{\"Plan\": {\"Node Type\": \"Nested Loop\", \"Join Type\": \"Inner\", \"Plan Rows\": 2000, \"Actual Rows\": 2000,"
                + " \"Actual Loops\": 1, \"Actual Total Time\": 4000, \"Actual Startup Time\": 0,"
                + " \"Plans\": [{\"Node Type\": \"Seq Scan\", \"Relation Name\": \"customers\", \"Alias\": \"c\", \"Plan Rows\": 2000,"
                + " \"Actual Rows\": 2000, \"Actual Loops\": 1, \"Actual Total Time\": 2, \"Actual Startup Time\": 0},"
                + " {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"orders\", \"Alias\": \"o\", \"Plan Rows\": 1, \"Actual Rows\": 1,"
                + " \"Actual Loops\": 2000, \"Actual Total Time\": 1.9, \"Actual Startup Time\": 0,"
                + " \"Filter\": \"(c.id = customer_id)\", \"Rows Removed by Filter\": 199999}]},"
                + " \"Execution Time\": 4010}]";
    }
}
