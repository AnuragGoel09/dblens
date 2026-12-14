import { fireEvent, screen } from "@testing-library/react";
import { mockFetchJson, renderApp } from "../test/renderApp";
import { checkJson } from "../lib/checkJson";

describe("checkJson", () => {
  it("classifies empty, valid and invalid input", () => {
    expect(checkJson("   ").kind).toBe("empty");
    expect(checkJson('[{"Plan":{}}]').kind).toBe("valid");
    expect(checkJson("{oops").kind).toBe("invalid");
  });
});

describe("AnalyzerPage", () => {
  beforeEach(() => {
    mockFetchJson(200, { status: "UP", version: "0.1.0", database: { status: "UP" } });
  });

  it("never shows fabricated metrics before an analysis exists", () => {
    renderApp("/app/analyze");
    for (const label of ["Execution time", "Total cost", "Rows processed"]) {
      expect(screen.getByLabelText(`${label} value`)).toHaveTextContent("—");
    }
    expect(screen.getAllByText("Not available")).toHaveLength(3);
  });

  it("gives immediate JSON feedback while typing", () => {
    renderApp("/app/analyze");
    const input = screen.getByLabelText(/execution plan \(json\)/i);

    fireEvent.change(input, { target: { value: "{bad" } });
    expect(screen.getByText(/not valid json/i)).toBeInTheDocument();

    fireEvent.change(input, { target: { value: '[{"Plan":{"Node Type":"Seq Scan"}}]' } });
    expect(screen.getByText("Valid JSON.")).toBeInTheDocument();
  });

  it("keeps Analyze disabled until the parser is available", () => {
    renderApp("/app/analyze");
    expect(screen.getByRole("button", { name: /analyze/i })).toBeDisabled();
  });
});
