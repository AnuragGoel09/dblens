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

    /**
     * A CTE of {@code cteRows} rows read by one CTE Scan whose filter keeps {@code keptRows}, feeding a
     * Hash Join that returns {@code joinRows}. The CTE takes 900 of the 1,000 ms.
     */
    public static String cteReadOnce(long cteRows, long keptRows, long joinRows) {
        return "[{\"Plan\": {\"Node Type\": \"Hash Join\", \"Join Type\": \"Inner\", \"Plan Rows\": 10,"
                + " \"Actual Rows\": " + joinRows + ", \"Actual Loops\": 1, \"Actual Total Time\": 995, \"Actual Startup Time\": 0,"
                + " \"Hash Cond\": \"(o.id = d.owner_id)\","
                + " \"Plans\": [{\"Node Type\": \"Aggregate\", \"Strategy\": \"Hashed\", \"Parent Relationship\": \"InitPlan\","
                + " \"Subplan Name\": \"CTE details\", \"Plan Rows\": " + cteRows + ", \"Actual Rows\": " + cteRows + ","
                + " \"Actual Loops\": 1, \"Actual Total Time\": 900, \"Actual Startup Time\": 0,"
                + " \"Plans\": [{\"Node Type\": \"Seq Scan\", \"Parent Relationship\": \"Outer\", \"Relation Name\": \"docs\","
                + " \"Plan Rows\": " + cteRows + ", \"Actual Rows\": " + cteRows + ", \"Actual Loops\": 1,"
                + " \"Actual Total Time\": 300, \"Actual Startup Time\": 0}]},"
                + " {\"Node Type\": \"Seq Scan\", \"Parent Relationship\": \"Outer\", \"Relation Name\": \"owners\", \"Alias\": \"o\","
                + " \"Plan Rows\": 100, \"Actual Rows\": 100, \"Actual Loops\": 1, \"Actual Total Time\": 1, \"Actual Startup Time\": 0},"
                + " {\"Node Type\": \"Hash\", \"Parent Relationship\": \"Inner\", \"Plan Rows\": 10, \"Actual Rows\": " + keptRows + ","
                + " \"Actual Loops\": 1, \"Actual Total Time\": 990, \"Actual Startup Time\": 0,"
                + " \"Plans\": [{\"Node Type\": \"CTE Scan\", \"Parent Relationship\": \"Outer\", \"CTE Name\": \"details\","
                + " \"Alias\": \"d\", \"Plan Rows\": 10, \"Actual Rows\": " + keptRows + ", \"Actual Loops\": 1,"
                + " \"Actual Total Time\": 980, \"Actual Startup Time\": 0, \"Filter\": \"(kind = 'a'::text)\","
                + " \"Rows Removed by Filter\": " + (cteRows - keptRows) + "}]}]},"
                + " \"Execution Time\": 1000}]";
    }
}
