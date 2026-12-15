import { fireEvent, render, screen } from "@testing-library/react";
import ExportBar from "./ExportBar";

function setup(getMarkdown = vi.fn(async (anonymize: boolean) => (anonymize ? "## table_1" : "## orders"))) {
  const writeText = vi.fn(async () => {});
  Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
  const create = vi.fn(() => "blob:x");
  Object.assign(URL, { createObjectURL: create, revokeObjectURL: vi.fn() });
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
  render(<ExportBar getMarkdown={getMarkdown} jsonData={{ kind: "analysis", analysis: { id: 1 } }} fileBase="dblens-test" />);
  return { getMarkdown, writeText, create };
}

describe("ExportBar", () => {
  it("copies the Markdown report", async () => {
    const { getMarkdown, writeText } = setup();
    fireEvent.click(screen.getByRole("button", { name: /copy markdown/i }));
    expect(await screen.findByText(/Markdown copied/)).toBeInTheDocument();
    expect(getMarkdown).toHaveBeenCalledWith(false);
    expect(writeText).toHaveBeenCalledWith("## orders");
  });

  it("hides names when asked", async () => {
    const { getMarkdown, writeText } = setup();
    fireEvent.click(screen.getByLabelText(/hide table, column and index names/i));
    fireEvent.click(screen.getByRole("button", { name: /copy markdown/i }));
    await screen.findByText(/Markdown copied/);
    expect(getMarkdown).toHaveBeenCalledWith(true);
    expect(writeText).toHaveBeenCalledWith("## table_1");
  });

  it("downloads JSON with the full result", async () => {
    const { create } = setup();
    fireEvent.click(screen.getByRole("button", { name: /download json/i }));
    expect(screen.getByText(/JSON downloaded/)).toBeInTheDocument();
    const blob = (create.mock.calls[0] as unknown as [Blob])[0];
    // jsdom's Blob has no text(); read it the browser way.
    const text = await new Promise<string>((resolve) => {
      const reader = new FileReader();
      reader.onload = () => resolve(String(reader.result));
      reader.readAsText(blob);
    });
    const json = JSON.parse(text);
    expect(json).toMatchObject({ exportedBy: "DBLens", kind: "analysis", analysis: { id: 1 } });
  });

  it("says when the API couldn't make the report", async () => {
    setup(vi.fn(async () => { throw new TypeError("Failed to fetch"); }));
    fireEvent.click(screen.getByRole("button", { name: /download \.md/i }));
    expect(await screen.findByText("Could not reach the DBLens API.")).toBeInTheDocument();
  });

  it("explains when Markdown isn't available but still allows JSON", () => {
    render(<ExportBar getMarkdown={vi.fn()} jsonData={{}} fileBase="x" unavailableReason="The plan text wasn't saved." />);
    expect(screen.getByRole("button", { name: /copy markdown/i })).toBeDisabled();
    expect(screen.getByRole("button", { name: /download json/i })).toBeEnabled();
    expect(screen.getByText("The plan text wasn't saved.")).toBeInTheDocument();
  });
});
