package dev.dblens.explain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.explain.ColumnCatalog.Status;
import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class ColumnCatalogTest {

    // hash-join: orders o (Filter status = 'pending'), customers c, Hash Cond (o.customer_id = c.id)
    private final ParsedPlan plan = new PlanParser().parse(Fixtures.plan("hash-join.json"));
    private final ColumnCatalog catalog = ColumnCatalog.forPlan(plan.root());

    @Test
    void columnsAreAttributedToTheirTableIncludingAliasQualifiedJoinKeys() {
        ColumnCatalog.Check check = catalog.check("orders", List.of("status", "customer_id"), false);
        assertTrue(check.allOnTable());
        assertEquals("orders", check.table());
        assertEquals(List.of(Status.ON_TABLE, Status.ON_TABLE), check.columns().stream().map(ColumnCatalog.Column::status).toList());
    }

    @Test
    void columnSeenOnAnotherTableOrNowhereIsFlagged() {
        ColumnCatalog.Check check = catalog.check("orders", List.of("id", "email"), false);
        assertFalse(check.allOnTable());
        assertEquals(new ColumnCatalog.Column("id", Status.OTHER_TABLE), check.columns().get(0));
        assertEquals(new ColumnCatalog.Column("email", Status.NOT_IN_PLAN), check.columns().get(1));
    }

    @Test
    void acceptsPlaceholdersAndAnyCaseOrQuotes() {
        ColumnCatalog.Check anon = catalog.check("Table_1", List.of("col_3", "COL_1"), true);
        assertTrue(anon.allOnTable());
        assertEquals(List.of("status", "customer_id"), anon.columns().stream().map(ColumnCatalog.Column::name).toList());
        assertTrue(catalog.check("ORDERS", List.of("\"Status\""), false).allOnTable());
    }

    @Test
    void unknownTableFailsTheCheck() {
        ColumnCatalog.Check check = catalog.check("invoices", List.of("status"), false);
        assertFalse(check.tableKnown());
        assertFalse(check.allOnTable());
        assertFalse(catalog.check("alias_1", List.of("col_3"), true).tableKnown(), "an alias is not a table");
    }
}
