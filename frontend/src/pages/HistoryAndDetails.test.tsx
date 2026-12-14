import { fireEvent, screen, within } from "@testing-library/react";
import { mockFetchJson, renderApp } from "../test/renderApp";
import { SAMPLE_ANALYSIS } from "../test/sampleAnalysis";
import { loadHistory, saveAnalysis } from "../lib/history";

const HEALTH = { status: "UP", version: "0.1.0", database: { status: "UP" } };

describe("HistoryPage", () => {
  it("explains that history is local when empty", () => {
    mockFetchJson(200, HEALTH);
    renderApp("/app/history");
    expect(screen.getByText(/no analyses yet/i)).toBeInTheDocument();
    expect(screen.getByText(/never uploaded/i)).toBeInTheDocument();
  });

  it("lists saved analyses with links and deletes them", () => {
    mockFetchJson(200, HEALTH);
    saveAnalysis(SAMPLE_ANALYSIS);
    renderApp("/app/history");

    const list = screen.getByRole("list", { name: /saved analyses/i });
    expect(list).toHaveTextContent("Hash Join");
    expect(list).toHaveTextContent("1 finding");
    expect(screen.getByRole("link", { name: /hash join/i })).toHaveAttribute(
      "href",
      `/app/plans/${SAMPLE_ANALYSIS.analysisId}`,
    );

    fireEvent.click(screen.getByRole("button", { name: /delete analysis/i }));
    expect(loadHistory()).toEqual([]);
    expect(screen.getByText(/no analyses yet/i)).toBeInTheDocument();
  });
});

describe("Naming", () => {
  it("renames an analysis in history and shows the name on its details page", () => {
    mockFetchJson(200, HEALTH);
    saveAnalysis(SAMPLE_ANALYSIS);
    renderApp("/app/history");

    fireEvent.click(screen.getByRole("button", { name: /rename analysis hash join/i }));
    fireEvent.change(screen.getByLabelText("New name"), { target: { value: "pending orders, before index" } });
    fireEvent.click(screen.getByRole("button", { name: "Save name" }));

    const list = screen.getByRole("list", { name: /saved analyses/i });
    expect(within(list).getByText("pending orders, before index")).toBeInTheDocument();
    expect(list).toHaveTextContent("Hash Join · orders · 42.5 ms"); // the automatic name stays as a hint
    expect(loadHistory()[0]?.name).toBe("pending orders, before index");
  });

  it("cancels renaming with Escape", () => {
    mockFetchJson(200, HEALTH);
    saveAnalysis(SAMPLE_ANALYSIS);
    renderApp("/app/history");
    fireEvent.click(screen.getByRole("button", { name: /rename analysis/i }));
    fireEvent.keyDown(screen.getByLabelText("New name"), { key: "Escape" });
    expect(screen.queryByLabelText("New name")).not.toBeInTheDocument();
    expect(loadHistory()[0]?.name).toBeUndefined();
  });
});

describe("PlanDetailsPage", () => {
  it("opens a saved analysis with graph, details panel, findings and recommendations", () => {
    mockFetchJson(200, HEALTH);
    saveAnalysis(SAMPLE_ANALYSIS);
    renderApp(`/app/plans/${SAMPLE_ANALYSIS.analysisId}`);

    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Hash Join");
    expect(screen.getByTestId("plan-graph")).toBeInTheDocument();
    // The first node with a finding is selected by default.
    expect(screen.getByTestId("node-detail")).toHaveTextContent("Seq Scan on orders");
    // Appears in the findings panel and in the selected node's details.
    expect(screen.getAllByText("Sequential scan on orders reads 200,000 rows to return 4,000").length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText("CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);")).toBeInTheDocument();
  });

  it("says when the analysis is not in this browser's history", () => {
    mockFetchJson(200, HEALTH);
    renderApp("/app/plans/unknown-id");
    expect(screen.getByText(/isn't in this browser's history/i)).toBeInTheDocument();
  });
});
